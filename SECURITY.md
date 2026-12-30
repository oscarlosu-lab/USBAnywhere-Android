# Security Policy — USBAnywhere Android

🌐 **Language / Idioma:** **English** | [Español](SECURITY_ES.md)

## Supported Versions

| Version | Supported | Status |
| --- | --- | --- |
| 4.0.0 | Yes | Latest Stable Release |
| 3.5.x | Yes | Active Stable |
| < 3.5 | No | Unsupported |

## Security Model
- **Non-Intrusive Components**: `BootCompletedReceiver` and `UsbAttachedReceiver` are disabled by default and opt-in only.
- **Rootless OTG Mediation**: Uses standard Android `UsbManager` user-space permissions (with `horizonos.permission.USB_CAMERA` runtime gating on Meta Quest / Horizon OS and `CAMERA` on Android 10+ for `USB_CLASS_VIDEO` UVC devices).
- **Mutual TLS 1.3 / 1.2 Secure Pairing (`v4.0.0`, TCP `3243`)**: Hardware-backed `AndroidKeyStore` ECDSA P-256 identity with pure-Kotlin X.509v3 leaf certificates, strict SHA-256 client-pinning (`needClientAuth = true`), optional **Secure-only (`mTLS · 3243`)** mode that disables plaintext TCP `3240`/`3241`/mDNS, and immediate socket disconnect on client revocation or key rotation.
- **Control Plane `busId` Validation & Pairing Lockout (`v4.0.0`)**: `UsbIpServerService` enforces strict `busId` format validation (`^\d+-[\d.]+$`) on `BIND`/`UNBIND`, 5-minute TTL / 5-attempt lockout on 6-digit `PAIR` codes, and certificate-pinned TLS.
- **Sunshine Webhook Hardening (`v4.0.0+`)**: `SunshineHandoffServer` enforces strict HTTP header size bounds and optional token authentication (`X-USBAnywhere-Token` / `Authorization: Bearer`) on port `3242`.
- **Backup Disabled / Hardened**: Sensitive runtime preferences are excluded from cloud backup.

## Reporting a Vulnerability
Please report security vulnerabilities privately via [GitHub Security Advisories](https://github.com/oscarlosu-lab/USBAnywhere-Android/security/advisories/new) instead of opening a public issue.
