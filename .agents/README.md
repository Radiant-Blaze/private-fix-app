# Private Fix App — Agent Project Notes

Private Fix App is a local-first Android diagnostics and maintenance app.

## Read first

- `PROJECT.md` — purpose, stack, constraints.
- `ARCHITECTURE.md` — modules, state, data flow.
- `FILES.md` — where things live.
- `CONTENT.md` — copy/design rules.
- `COMPATIBILITY.md` — SDK/API/OEM behavior.
- `ROUTES.md` — navigation destinations.
- `TESTING.md` — JVM/device/golden/benchmark commands.
- `WORKFLOWS.md` — CI, release, repo conventions.
- `DECISIONS.md` — durable architectural decisions.

## Non-negotiables

- No `INTERNET` permission, analytics, ads, accounts, tracking, or remote servers.
- No Accessibility, Device Administrator, VPN, or root requirements.
- SAF/MediaStore first; destructive actions require explicit review.
- Preserve history/migrations and user data.
- Keep the app buildable with the Gradle wrapper and documented SDK.
