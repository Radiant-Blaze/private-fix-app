# Material 3 Design System — Quiet Instrument

**Last updated:** 2026-11-28
**Implementation:** `ui/theme/Color.kt`, `Theme.kt`, `Type.kt`, `Shapes.kt`, `DesignTokens.kt`;
`ui/components/ScreenHeader.kt`, `SectionHeader.kt`, `StatusPill.kt`, `MetricCard.kt`,
`ConsoleComponents.kt`.
**Research and source links:** [`UI_REDESIGN_RESEARCH.md`](UI_REDESIGN_RESEARCH.md).

This document replaces the previous warm/teal description. The shipped palette is the calm teal
instrument palette below; the purple/violet values previously in `Color.kt` are gone.

---

## 1. Direction: Quiet Instrument

A precise printed report, not a card dashboard. Typography-led; rules and space replace section
cards.

- The page background is the composition. Group content by `SectionHeader` + 24 dp space and/or one
  divider, not by a rounded rectangle around every section.
- **One dominant signal per screen.** Exactly one number/status uses `EmphasizedMetricStyle`; do not
  repeat title, count and freshness at equal weight.
- **Cards are rare, single-subject objects.** A card holds one thing (hero reading, one candidate,
  one report). It is never a section wrapper or a grid of independent facts.
- One accent (primary teal) for the main action and selected state.
- Status is semantic and is always **dot + glyph + label**.
- Typography carries hierarchy; no uppercase kickers on normal cards.
- Prefer M3 `ListItem`, `SegmentedButton`, `FilledTonalButton`, `HorizontalDivider`,
  `ModalBottomSheet`, and the shared components in this document.
- No nested cards. No 1 dp borders on ordinary surfaces. Use tonal `surfaceContainer*` roles when
  containment is genuinely needed.
- Settings with 15+ controls become an overview index + subscreens; on wide layouts use list-detail.
  Never stretch one settings column across a tablet.

## 2. Color

### 2.1 Supplied seeds

The exact values from the design brief are kept as `*Seed` constants in `Color.kt`. They are seeds,
not unrestricted component colors.

| Light seed | Hex | Role / decision |
|---|---|---|
| Background | `#F8F5EF` | `background` |
| Surface | `#FFFDF8` | `surface` |
| Primary | `#477F7D` | `LightPrimarySeed`; role derived to `#457C7A` for 4.5:1 text |
| Secondary | `#948979` | `LightSecondarySeed`; role derived to `#6E6354` for text |
| Primary text | `#292D30` | `onBackground` / `onSurface` |
| Secondary text | `#676B69` | `onSurfaceVariant` |
| Warning | `#B77938` | `LightWarningSeed`; status text derived to `#8A571F` |
| Error | `#BA514B` | `error` |
| Success | `#4C8269` | `LightSuccessSeed`; status text derived to `#3E6E56` |

| Dark seed | Hex | Role / decision |
|---|---|---|
| Background | `#222831` | `background` |
| Surface | `#393E46` | `surface` |
| Primary | `#82B9B3` | `primary` |
| Secondary | `#948979` | decorative seed; secondary role `#B7B5AD` |
| Primary text | `#F1EADF` | `onBackground` / `onSurface` |
| Secondary text | `#B7B5AD` | `onSurfaceVariant` / secondary |
| Warning | `#E2B36E` | warning status |
| Error | `#E58B83` | `DarkErrorSeed`; error role derived to `#F2A59D` |
| Success | `#91C5A5` | success status |

### 2.2 Role map and measured contrast

Ratios are computed against the role's actual surface. Normal text needs ≥ 4.5:1; icons/graphics
need ≥ 3:1.

#### Light theme

| Role | Hex | On | Ratio | Use |
|---|---|---:|---:|---|
| `background` | `#F8F5EF` | — | — | Page background |
| `surface` | `#FFFDF8` | — | — | Base content surface |
| `surfaceContainerLow` | `#FBF8F1` | — | — | Grouped sections / panels |
| `surfaceContainer` | `#F5F0E7` | — | — | Slightly stronger grouping |
| `surfaceContainerHigh` | `#EFE9DE` | — | — | Selected/raised group |
| `onSurface` / `onBackground` | `#292D30` | `surface` | 13.66:1 | Primary text |
| `onSurfaceVariant` | `#676B69` | `surface` | 5.32:1 | Secondary text |
| `primary` | `#457C7A` | `surface` | 4.68:1 | Accent, main action |
| `onPrimary` | `#FFFFFF` | `primary` | 5.03:1 | Button label |
| `primaryContainer` | `#B7E3DF` | — | — | Selected container |
| `secondary` | `#6E6354` | `surface` | 5.78:1 | Secondary accent |
| `tertiary` | `#6E6354` | `surface` | 5.78:1 | Rare accent (neutral) |
| `outline` | `#7A756B` | `surface` | 4.51:1 | Focus / selected outline |
| `outlineVariant` | `#948E84` | `surface` | 3.20:1 | Dividers, non-text graphics |
| `error` | `#BA514B` | `surface` | 4.73:1 | Error text/icon |
| Success | `#3E6E56` | `surface` | 5.79:1 | Healthy status |
| Warning | `#8A571F` | `surface` | 5.96:1 | Warning status |
| Critical | `#A94A44` | `surface` | 5.51:1 | Critical status |

#### Dark theme

| Role | Hex | On | Ratio | Use |
|---|---|---:|---:|---|
| `background` | `#222831` | — | — | Page background |
| `surface` | `#393E46` | — | — | Base content surface |
| `surfaceContainerLow` | `#20252B` | — | — | Grouped sections / panels |
| `surfaceContainer` | `#262C33` | — | — | Slightly stronger grouping |
| `surfaceContainerHigh` | `#303740` | — | — | Selected/raised group |
| `onSurface` / `onBackground` | `#F1EADF` | `surface` | 9.01:1 | Primary text |
| `onSurfaceVariant` | `#B7B5AD` | `surface` | 5.24:1 | Secondary text |
| `primary` | `#82B9B3` | `surface` | 4.89:1 | Accent, main action |
| `onPrimary` | `#003735` | `primary` | ~7:1 | Button label |
| `primaryContainer` | `#24504E` | — | — | Selected container |
| `secondary` | `#B7B5AD` | `surface` | 5.24:1 | Secondary accent |
| `tertiary` | `#C9C2B5` | `surface` | ~6.9:1 | Rare accent (neutral) |
| `outline` | `#B7B5AD` | `surface` | 5.24:1 | Focus / selected outline |
| `outlineVariant` | `#948E84` | `surface` | 3.31:1 | Dividers, non-text graphics |
| `error` | `#F2A59D` | `surface` | 5.45:1 | Error text/icon |
| Success | `#91C5A5` | `surface` | 5.50:1 | Healthy status |
| Warning | `#E2B36E` | `surface` | 5.59:1 | Warning status |
| Critical | `#F2A59D` | `surface` | 5.45:1 | Critical status |

**AMOLED mode** replaces dark surfaces with black / near-black containers. Text, status and
outline roles still clear the test thresholds on pure black.

**High contrast** raises `onSurface`, `onSurfaceVariant`, `outline` and `outlineVariant` without
changing the accent identity.

**Dynamic color** (existing Settings preference) uses `dynamicLightColorScheme` /
`dynamicDarkColorScheme` on Android 12+ and falls back to this custom scheme. Semantic status
colors remain fixed so “warning” does not become a random wallpaper hue.

## 3. Status treatments

Never render a bare colored dot or plain colored text. Every status has a dot, a glyph and a label.
The glyphs are semantic, not decorative:

| Status | Glyph | Light | Dark | Typical label |
|---|---|---|---:|---|
| Healthy | `✓` | `#3E6E56` | `#91C5A5` | Healthy / Normal |
| Warning | `!` | `#8A571F` | `#E2B36E` | Warning / Needs attention |
| Critical | `✕` | `#A94A44` | `#F2A59D` | Critical |
| Unavailable | `—` | `onSurfaceVariant` | `onSurfaceVariant` | Unavailable / Not available |

APIs: `StatusPill(label, status, modifier)` for a pill, `StatusLabel(status, modifier, label)` for an
inline metric row, and `statusTreatment(status)` when a screen needs the `StatusTreatment`
(color/symbol/label). `LocalColorBlindSafeStatus` remains `true` by default; the shared components
already pair color with non-color cues, so they do not need to branch on it.

## 4. Typography

System sans (Roboto/Noto) with tabular numerals (`tnum`) for measurements. No downloaded font
assets and no runtime font loading.

| Role | Size / line | Use |
|---|---|---|
| `EmphasizedMetricStyle` | 40 / 44 sp, medium, tabular | **Exactly one dominant number/status per screen** |
| `displaySmall` | 34 / 40 sp, semibold | Rare dashboard hero; do not repeat with the emphasized metric |
| `headlineLarge` | 28 / 36 sp, semibold | Very large feature title |
| `headlineMedium` | 24 / 32 sp, semibold | Large reading |
| **`headlineSmall`** | **22 / 28 sp, semibold** | **Screen title** |
| **`titleLarge`** | **22 / 28 sp, semibold** | **Hero number / primary reading** |
| **`titleMedium`** | **16 / 24 sp, semibold** | **Section title** |
| `titleSmall` | 14 / 20 sp, medium | Compact row title |
| `bodyLarge` | 16 / 24 sp | Primary body / settings row title |
| **`bodyMedium`** | **14 / 20 sp** | **Explanations and supporting text** |
| `bodySmall` | 12 / 18 sp | Dense captions |
| `labelLarge` | 14 / 20 sp, medium | Button label |
| **`labelMedium`** | **12 / 16 sp, medium** | **Metadata** |
| `labelSmall` | 11 / 15 sp, medium | Only where space is genuinely constrained |

Rules:

- Use `EmphasizedMetricStyle` once per screen. It is the only "loud" type; everything else stays
  quiet.
- No uppercase transformation. Metadata is sentence case.
- Do not use `displaySmall`/`headlineLarge` as a screen title; use `headlineSmall`.
- Do not use arbitrary `fontSize = ...sp` in screens; use a role.
- Values use `titleLarge` or `EmphasizedMetricStyle`; supporting text must not drop below
  `bodySmall` 12 sp.
- Respect system font scaling; never lock `fontScale`.

## 5. Spacing

4 dp base. Legacy token names point at the new rhythm.

| Token | Value | Use |
|---|---:|---|
| `Spacing.xxs` / `xs` | 4 dp | Icon↔text, hairline gaps |
| `Spacing.sm` | 8 dp | Compact intra-group |
| `Spacing.md` | 12 dp | Component spacing |
| `Spacing.lg` | 16 dp | Screen padding, standard content |
| `Spacing.xl` / `section` | 24 dp | Section separation |
| `Spacing.xxl` | 32 dp | Major layout separation |
| `Spacing.screenHorizontal` | 16 dp | Page left/right |
| `Spacing.screenBottom` | 32 dp | Scroll end breathing room |

Grid: 16 dp screen margins; grouped content separated by 24 dp; rows inside a group 8–12 dp.

## 6. Shape

Scale **12 / 16 / 20 dp**. Do not introduce 6/10 dp one-offs.

| Shape | Value | Use |
|---|---:|---|
| `MaterialTheme.shapes.small` | 12 dp | Buttons, chips, segmented controls, inputs, status pills |
| `MaterialTheme.shapes.medium` | 16 dp | Cards, metric tiles, grouped list surfaces |
| `MaterialTheme.shapes.large` | 20 dp | Full-width feature panels, sheets |
| `Radii.pill` | 50% | Circular indicators only |

Avoid rounded rectangles for every row. Prefer a divider or tonal group.

## 7. Surfaces, dividers and elevation

- Use `surface` / `background` for the page.
- Use `surfaceContainerLow` for a grouped section or panel.
- Use `surfaceContainer`/`High` only when a selected or raised group needs distinction.
- Use `outlineVariant` for a 1 dp separator (`ConsoleDivider` / `HorizontalDivider`), not a full
  card border.
- No nested cards. No 1 dp `BorderStroke` on standard surfaces.
- Elevation is used sparingly; prefer tonal hierarchy.

## 8. Component library

All shared components are theme-aware, use the roles above, and keep existing public signatures
compatible (new parameters have defaults).

### Screen header — `ScreenHeader`

```kotlin
ScreenHeader(
    title = "Battery Lab",
    subtitle = "Live measurements and history",
    modifier = Modifier,
    actions = { /* optional trailing controls */ },
)
```

- `headlineSmall` title, `bodyMedium` subtitle, no uppercase.
- Kicker is optional quiet metadata (`labelMedium`, `onSurfaceVariant`).
- Exposes heading semantics.
- Do not repeat the same title in the global top app bar.

### Section header — `SectionHeader` / `PanelHeader`

```kotlin
SectionHeader(
    title = "Recent activity",
    hint = "Last 7 days",
    action = { TextButton(onClick = onViewAll) { Text("View all") } },
)
```

- `titleMedium`, 24 dp top spacing, optional hint/action.
- `compact = true` inside a panel.
- `PanelHeader(kicker, title, ...)` is retained for source compatibility and delegates here; it
  never uppercases the kicker.

### Status pill / label

```kotlin
StatusPill(label = "Needs attention", status = DiagnosticStatus.WARNING)
StatusLabel(status = DiagnosticStatus.NORMAL, label = "Healthy")
```

- Dot + glyph + label; tonal fill; 12 dp shape.
- Never use color alone. If you only need the color/glyph, use `statusTreatment(status)`.

### Metric tile — `MetricCard` / `MetricCell`

```kotlin
MetricCard(
    title = "Battery",
    value = "78",
    unit = "%",
    caption = "Discharging · 3.9 V",
    status = DiagnosticStatus.NORMAL,
    onClick = { onOpenBattery() },
)
```

- `titleLarge` value, `labelMedium` label/unit, `bodyMedium` caption.
- Optional `onClick` gets a 48 dp target and a button role.
- `MetricCell` is the compact inline variant for dense panels.

### Grouped panel — `ConsolePanel`

```kotlin
ConsolePanel(accent = statusColor) {
    PanelHeader(kicker = "", title = "Thermal") { /* trailing */ }
    // content
}
```

- Tonal 20 dp panel, no border.
- `accent` is rendered as a 4 dp leading strip (previously ignored). Pass `null` for no strip.
- Use `ConsolePanel` only when one subject genuinely needs containment; for a section of rows use
  `SectionHeader` + plain rows + `ConsoleDivider` instead.
- Do not place a card inside a `ConsolePanel`; use rows and dividers.

### Settings — `SettingsSection` / `SettingsRow`

```kotlin
SettingsSection(title = "Appearance") {
    SettingsRow(
        title = "Dynamic color",
        supportingText = "Use the system wallpaper palette when available",
        trailingContent = { Switch(checked = dynamic, onCheckedChange = onToggle) },
    )
    ConsoleDivider()
    SettingsRow(
        title = "Theme",
        supportingText = "System default",
        onClick = { onOpenTheme() },
        trailingContent = { Text("System") },
    )
}
```

- Uses M3 `ListItem`, not a bespoke card.
- Rows are separated by `ConsoleDivider`; the group uses one 16 dp tonal surface.
- `SettingsRow` click is optional (info rows vs navigable rows).
- With 15+ controls, the settings overview is an index: group related controls under subscreens and
  keep the overview short. On medium/expanded windows use list-detail (overview pane + detail pane)
  rather than one wide column. See the official settings pattern in the source list below.

### Action buttons — `ActionButton`

```kotlin
ActionButton("Scan & review", onClick = onScan, style = ActionButtonStyle.Primary)
ActionButton("Export", onClick = onExport) // Tonal default
```

- `Primary` only for the one main action on a screen.
- `Tonal` is the default secondary action; `Outlined` and `Text` for lower emphasis.
- 12 dp shape, 48 dp minimum height, optional leading icon.

### Segmented control — `SegmentedControl`

```kotlin
SegmentedControl(
    options = listOf("24H", "7D", "30D"),
    selectedIndex = rangeIndex,
    onSelected = { rangeIndex = it },
)
```

- Stable `SingleChoiceSegmentedButtonRow`; use for mutually exclusive ranges/profiles/filters.
- 2–5 options. More than five → chips or a sheet.
- Not a substitute for a navigation bar.

### Loading / empty / error states

```kotlin
ConsoleLoadingState(message = "Scanning storage…", title = "Working")
ConsoleEmptyState(
    title = "No reports yet",
    message = "Run an audit to create the first report.",
    actionLabel = "Run audit",
    onAction = onRunAudit,
)
ConsoleErrorState(message = "Export failed.", onRetry = onRetry)
```

- Loading is only for a real wait.
- Empty states keep specific copy; never replace “no data” with a spinner.
- Errors are visible, polite live regions; retry is a manual action.

### Divider

`ConsoleDivider()` — 1 dp `outlineVariant`, full width. Use between `ListItem` rows and between
tight sections; do not draw one around every card.

### Sheets and dialogs

Use M3 `ModalBottomSheet`, `AlertDialog`, and `ListItem` directly. The shared library intentionally
does not wrap them in custom containers. Keep the default M3 shape, insets and scrim; use 12/16/20
only when a custom surface is unavoidable.

## 9. Page composition rules

1. `Scaffold`/app shell owns the top bar and navigation.
2. `ScreenHeader` is the only in-page title.
3. Wrap sections with `SectionHeader`; separate them with 24 dp.
4. Prefer a plain `Column`/`LazyColumn` over a column of cards.
5. Use one `ConsolePanel`/`SettingsSection` per group, not per row.
6. Put the one primary action near the top of the decision flow; secondary actions are tonal/text.
7. Show status with `StatusLabel`/`StatusPill`; label the metric and the freshness.
8. Put technical evidence behind progressive disclosure.
9. Keep charts on their detail screens; one chart per screen, with axes/units and a table or
   summary alternative.
10. Use `WindowSizeClass` breakpoints; compact bottom nav, medium/expanded rail or two-pane.

## 10. Motion

- `Motion.shortMillis = 150`, `Motion.mediumMillis = 220`.
- Use `Motion.duration(reducedMotion)` / `Motion.crossfadeSpec(reducedMotion)`; reduced motion
  resolves to a zero-length animation.
- No infinite decorative motion. No animation that delays an important action.
- State changes may fade/slide; navigation and sheets use M3 defaults.

## 11. Accessibility

- 48 dp minimum interactive target (`ActionButton`, `SettingsRow`, metric tiles with `onClick`).
- Scalable `sp` text; test at 2.0× font.
- Headings expose `heading()`; errors use `liveRegion = Polite`; charts/rings have text summaries.
- Icon-only controls need `contentDescription`; decorative icons pass `null`.
- Status is never color-only.
- Contrast gate: `ThemeContrastTest` covers text, graphics, AMOLED and red-green color blindness.
- Focus order follows layout order; do not create focus traps in custom rows.

## 12. Theme behavior (unchanged preferences)

`PhoneMonitorTheme` keeps its public signature:

```kotlin
PhoneMonitorTheme(
    themeMode = ThemeMode.SYSTEM,
    dynamicColor = false,
    amoledDark = false,
    highContrast = false,
    reducedMotion = false,
    colorBlindSafeStatus = true,
    content = { ... },
)
```

- `ThemeMode.SYSTEM/LIGHT/DARK` still comes from the existing Settings/DataStore flow.
- `dynamicColor` still uses the system scheme on API 31+; otherwise the custom fallback.
- `amoledDark` only changes dark surfaces; `highContrast` raises text/outline contrast.
- Status colors stay semantic in every mode.

## 13. Adoption checklist for feature screens

- [ ] Replace local `RoundedCornerShape(12.dp)` + 1 dp `BorderStroke` cards with
      `ConsolePanel`/`SettingsSection`/`MetricCard` or a plain grouped column.
- [ ] Replace uppercase kickers with `SectionHeader` (or omit them).
- [ ] Ensure only one screen title (`ScreenHeader`) exists below the app bar.
- [ ] Replace bare status dots with `StatusLabel`/`StatusPill`.
- [ ] Move ranges/profiles/filters to `SegmentedControl`.
- [ ] Replace ad-hoc primary/secondary buttons with `ActionButton`.
- [ ] Use `ConsoleLoadingState`/`ConsoleEmptyState`/`ConsoleErrorState` for explicit states.
- [ ] Use `SettingsSection`/`SettingsRow` for settings groups.
- [ ] Verify 2.0× font, dark/light, compact/expanded, RTL and TalkBack.
- [ ] Do not edit `ui/theme/*` from a feature screen; request a token/component change instead.

## 14. Known limitations in this pass

- Feature screens are owned by other agents and still contain local cards, uppercase kickers and
  some color-only status dots until they migrate.
- `DiagnosticsCard` still uses a 1 dp border; it was outside this slice's file ownership. It should
  become a `ConsolePanel` or a plain grouped section.
- The app-level `TopAppBar` still exists; the rule is that `ScreenHeader` is the only *in-page*
  title, not that the app bar disappears.
- Material 3 Expressive `ButtonGroup` and the expressive loading indicator are not in the pinned
  Material 3 1.3.2 artifact (BOM 2025.08.00). They are deferred; no dependency upgrade was made.
- Emulator screenshots, TalkBack walkthrough and full device QA are parent/QA work. This pass
  reports build risk and component contracts, not visual sign-off.

## Notifications

- Use one standard `BigTextStyle` contract for the battery monitor. No custom `RemoteViews`; Live Updates explicitly reject them.
- Title: `Battery 64% · Charging`; subtext: `Battery monitor`; compact: source · power · temperature.
- Expanded: charging source/state, power · voltage · current · temperature, updated time.
- Determinate progress bar reflects battery level; no fake ETA or fabricated zero.
- Actions: **Open Battery Lab**, **Stop monitor**. `setOnlyAlertOnce`, silent, low priority, ongoing.
- Promotion only on API 36.1+ when permission/eligibility and `hasPromotableCharacteristics()` pass; otherwise the same standard notification is used without the promotion extra.
- Status chip uses `shortCriticalText` (percentage/temperature/power by focus), capped for the 96 dp chip.

Sources: [Live Updates](https://developer.android.com/develop/ui/compose/notifications/live-update), [ProgressStyle](https://developer.android.com/about/versions/16/features/progress-centric-notifications), [notification anatomy](https://developer.android.com/design/ui/mobile/guides/home-screen/notifications).

## Verification and source links

- Contrast/color-vision regression: `ThemeContrastTest` (JVM).
- Compose testing guidance:
  <https://developer.android.com/develop/ui/compose/testing>
- Material 3 in Compose:
  <https://developer.android.com/develop/ui/compose/designsystems/material3>
- M3 color roles: <https://m3.material.io/styles/color/roles>
- M3 cards (single-subject containment): <https://m3.material.io/components/cards/overview>
- M3 lists: <https://m3.material.io/components/lists/overview>
- Android settings pattern:
  <https://developer.android.com/design/ui/mobile/guides/patterns/settings>
- M3 typography: <https://m3.material.io/styles/typography/overview>
- M3 shape: <https://m3.material.io/styles/shape/corner-radius-scale>
- M3 spacing: <https://m3.material.io/styles/spacing/tokens>
- M3 motion: <https://m3.material.io/styles/motion/easing-and-duration/tokens-specs>
- Compose accessibility: <https://developer.android.com/develop/ui/compose/accessibility>
- Window size classes:
  <https://developer.android.com/develop/ui/compose/layouts/adaptive/use-window-size-classes>
- Segmented buttons:
  <https://developer.android.com/develop/ui/compose/components/segmented-button>
- ListItem:
  <https://developer.android.com/reference/kotlin/androidx/compose/material3/ListItem.composable>
- Compose Material 3 releases:
  <https://developer.android.com/jetpack/androidx/releases/compose-material3>

## Charts

- Scale must tell the truth: no clamping sign-ambiguous values to zero; no silent auto-zoom; print non-obvious ranges.
- Continuous series use lines; discrete sessions use points, never interpolated lines.
- Color is never the only encoding: charging bands use hatch + edge + caption; A/B series use solid vs dashed + markers; status uses dot + glyph + label.
- One chart, one sentence: one stat line, direct labels where useful, method/caveats behind disclosure.
- Meaningful graphics need 3:1 non-text contrast (WCAG 2.2 SC 1.4.11); gridlines carrying value count as graphics.
- Every chart exposes a text summary and a table/CSV alternative; interactive charts expose point stepping.
- Missing data is unavailable, never zero. Scale with font size; controls reflow or scroll.

Battery mapping: live status → one dominant percentage; live signals → one chart + connected signal selector; history → one primary chart + grouped controls + method disclosure; capacity → explicit ≥5% span; sessions → dots + solid/dashed comparison; thermal/electrical → concise range/summary.

Performance evidence: `docs/perf/privatefix-ui.perfetto-trace`, `docs/perf/gfxinfo.txt`, `docs/TEST_RESULTS.md`.
