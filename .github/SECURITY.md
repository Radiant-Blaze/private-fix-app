# Security Policy

## Supported versions

Security updates are provided for the latest version on the `main` branch.

| Version | Supported |
|---|---|
| Latest `main` | ✅ |
| Older commits/releases | ❌ |

## Reporting a vulnerability

Do **not** disclose vulnerabilities through public issues or pull requests.

Use GitHub **Security → Report a vulnerability** on this repository. If private
reporting is unavailable, open a minimal issue asking the maintainer for a
private channel without including exploit details.

Include:

- Description and affected component/version.
- Reproduction steps.
- Impact.
- Proof of concept, if safe to share.
- Suggested mitigation.

### Response

- Acknowledgment target: 7 days.
- Investigation and remediation as appropriate.
- Declined reports receive an explanation where possible.

## Security model

Private Fix App is local-only and declares no `INTERNET` permission. It uses
scoped storage/SAF by default, explicit review before deletion, SQLCipher for the
Room database, and encrypted backups. It does not request Accessibility,
Device Administrator, or VPN permissions.

Third-party dependencies and their advisories are tracked in
`docs/THIRD_PARTY_LICENSES.md`. The repository security settings (Dependabot
alerts, secret scanning, push protection, CodeQL) must be enabled in GitHub
**Settings → Security and analysis**; YAML cannot enable them.

## Dependency automation

Dependabot checks Gradle and GitHub Actions weekly. CI runs JVM tests, lint, and a
debug build for pushes and pull requests.
