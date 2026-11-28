# Accessibility and golden UI coverage (W6)

Scope: shared charts (`ui/components/AdvancedCharts.kt`, `ui/components/Charts.kt`)
and the instrumentation tests that exercise their semantics and pixels.

## Chart semantics contract

| Surface | Summary | State | Stepping / selection | Non-colour cue |
|---|---|---|---|---|
| `DetailedLineChart` | sample count, min/max, latest, hatched-gap count, tap/point-action hint | selected point index + value + time, or latest point | tap nearest sample; `Previous point`, `Next point`, `Select point`, `Clear point selection`; visible `Latest` reset | hatched charging bands, dotted gap segments, guide line + ringed marker + value bubble |
| `LineChart` / `LabeledLineChart` / `Sparkline` | sample count, latest, min, max, tap/point-action hint | selected point index + value + time, or latest point | tap nearest sample; same point custom actions | guide line + ringed marker + value bubble |
| `NormalizedComparisonChart` | X range, Y range, sample counts per series | selected 10% step with per-series values | tap maps X to the nearest 10% step; `Previous/Next 10 percent`, `Clear point selection`; visible selected step text | dash pattern per series, line-style legend, selected-value text |
| `HourlyHeatmap` | rows, sample count, value range, warmest/coolest cell, hour-action hint | selected hour with every row value, or “No hour selected” | tap a strip maps X to an hour; `Previous hour`, `Next hour`, `Clear hour selection`; visible selected-hour text | cell border on the selected hour, warmest/coolest named in text |
| `ChartLegend` | — | — | — | line style (solid/dashed/dotted) drawn and spoken, not just colour |
| `ChartStats` | min/max/average/sample count as text | — | — | values are text, not colour |

Tap-to-select is implemented by a gesture recogniser that never consumes pointer
events: down/up without movement beyond touch slop selects the nearest sample;
a vertical drag cancels the tap so parent scroll containers keep working. The
recogniser is only attached when the plot is in scrub mode; brush and pan modes
keep their own gestures and never attach it (a gesture block that returns without
awaiting a pointer would spin `awaitEachGesture` and stop Compose from going
idle). The existing long-press scrub, pan and brush gestures are unchanged. In
`ScrubActivation.LongPress` screens (for example Battery Lab), a plain tap now
also selects a point instead of requiring a long press.

## Automated coverage

Run on a device/emulator (no Gradle changes required):

- `ChartAccessibilityTest` — `DetailedLineChart` summary, state, point actions,
  boundary clamping, live-region selected text, reset.
- `ChartSemanticsTest` — `LineChart` summary/state/stepping/clamping,
  `NormalizedComparisonChart` ten-percent stepping + visible readout,
  `HourlyHeatmap` warmest/coolest summary + hour stepping + clear,
  `ChartLegend` spoken line styles.
- `ChartTapSelectionTest` — tap maps X to the nearest point in LongPress mode,
  the detail label and state update, a vertical drag does not change the
  selection, `Clear point selection` resets to the latest-point state, and the
  same behaviour for `LineChart` and the normalized comparison chart. Taps and
  drags are injected as real `MotionEvent`s at the plot’s accessibility bounds.
- `LargeFontChartTest` — 2.0x axis labels do not overlap, plot height doubles,
  table alternative remains reachable.
- `ChartGoldenMatrixTest` — light/dark × 1.0x/2.0x × LTR/RTL chart-gallery PNG
  comparison.

These tests read `AccessibilityNodeInfo` from the active window rather than
using `createComposeRule`: compose-ui-test’s Espresso injection cannot initialise
on the API 37 image, while `AccessibilityNodeInfo` is the exact tree and action
id set TalkBack consumes. Custom actions are invoked via the same ids the
accessibility service uses.

## Manual TalkBack checklist (not automatable here)

- Speech content of the summary/state is sensible, not merely present; check
  verbosity with both “short” and “verbose” TalkBack settings.
- Custom actions are reachable from TalkBack’s actions menu and the spoken
  feedback after invoking one is timely (state announcement/live region is
  service-dependent).
- Focus order: title → plot → legend/stats → table toggle; no focus traps and
  no duplicate focus on axis labels.
- Vertical scrolling over the chart in Battery Lab does not select a point and
  does not require a second swipe to scroll.
- Switch Access and Voice Access can reach the plot and its actions.
- Real colour-blind and high-contrast rendering; the hatching, line styles and
  selection ring must remain distinguishable in grayscale.
- Haptic scrub ticks and the value bubble are visible/usable at 2.0x and RTL.

## Golden images

Location: `app/src/androidTest/assets/goldens/chart-<theme>-<scale>-<direction>.png`.
The matrix is eight files: `light|dark`, `1x|2x`, `ltr|rtl`. The directory starts
empty; the first regeneration run creates the eight baselines, and from then on
the comparison is enforced.

Capture path: the test renders a fixed 360dp × 760dp chart gallery at a fixed
density of 2.0, fixed `Locale.US`, UTC, and stable month-span sample data (so the
device 12/24-hour setting cannot change text). It waits for the semantics node
and two compositor frames, screenshots the activity, and crops to the gallery
bounds. The comparison allows a channel delta of 4 on at most 0.05% of pixels
for anti-aliasing; any size change or larger drift fails with the mismatch
count, max channel delta, first differing coordinate, and the captured PNG path.

Baselines are pinned to one emulator image and font renderer; they are a drift
alarm, not a cross-device rendering contract. Regenerate after an intentional
visual change:

```bash
adb shell am instrument -w \
  -e class com.privatefix.app.ui.components.ChartGoldenMatrixTest \
  -e golden.regenerate true \
  com.privatefix.app.qa.test/androidx.test.runner.AndroidJUnitRunner

adb pull /sdcard/Android/data/com.privatefix.app.qa/files/goldens \
  app/src/androidTest/assets/goldens
```

Without `-e golden.regenerate true`, a missing baseline fails with the external
files path and the pull command, and every candidate PNG is still written so a
single run can bootstrap all eight files.

## Build files

No build-file changes were made and no new dependency was added. The golden
mechanism uses Android’s `uiAutomation.takeScreenshot()` and PNG assets already
packaged into the androidTest APK.
