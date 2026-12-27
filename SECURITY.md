# Security Policy

## Local-First Privacy Guarantees
`sKanner` is designed to process sensitive personal documents (ID cards, passports, receipts, legal contracts) **100% on-device**:
- Scans are stored exclusively in app-private internal storage (`filesDir/documents/`).
- No proprietary backend, telemetry, crash-reporting SDK, or cloud account is required.
- Temporary PDF/JPEG shares are exposed strictly through scoped `FileProvider` grants (`content://` URIs).
- Network access (`INTERNET`) is used **only** when the user explicitly triggers *Check for Updates* (GitHub Releases API) or configures an optional personal Google Drive OAuth token.

## Supported Versions
| Version | Supported |
| :--- | :--- |
| `1.0.x` | ✅ Supported |

## Reporting a Vulnerability
Please **do not** disclose security vulnerabilities in public GitHub issues.

Instead, report them privately using [**GitHub Security Advisories**](https://github.com/kamru1i/sKanner/security/advisories/new) with:
- A clear description of the vulnerability and potential impact
- Steps to reproduce (and Android version / device model)
- Any suggested fix or patch

We aim to acknowledge reports within **72 hours** and ship fixes promptly in a patch release.
