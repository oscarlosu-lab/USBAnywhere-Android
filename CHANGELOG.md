# CHANGELOG - USBAnywhere Android

## [Unreleased]

### Added
- **Use remote USB devices on Android**: connecting to a remote device now makes it work on the phone, tablet or TV, without root.
  - **Gamepads, mice and keyboards** work live inside the app. To use them in every app and game, run the `adb` command shown in the app once after each restart, or use root.
  - **USB serial adapters** (`CDC-ACM`, `CH340`, `CP210x`, `FTDI`) and **RAW printers** are offered to other apps on the same device as a local port on `127.0.0.1`.
  - Devices that Android cannot use this way, such as disks, webcams or audio, are released at once and the app explains why.
- **Native TCP keepalive on Android 10+**: client connections in both classic LAN and mTLS modes now apply kernel TCP keepalive probes (`60s` idle, `10s` interval, `4` retries) so dead Wi-Fi peers release USB devices quickly instead of waiting ~2 hours. Android 8–9 keeps the safe system fallback.
- **Initial `bcdDevice` before import**: `OP_REP_DEVLIST` now reports the device revision from `UsbDevice.version` before the first attach (falling back to `0x0100` when unavailable or malformed).
- **Opt-in background sharing and notification controls**: added a **Keep running in background** toggle (off by default, available in all server modes) with bounded wake-lock renewals past 12 hours, a quick **Stop** button and active client count in the server notification, and one-tap **Battery settings** / **Notifications** shortcuts (automatically hidden on devices without those screens, such as some Android TV builds).
- **Community Credits**: Thanks to **[@Syntax-Read3r](https://github.com/Syntax-Read3r)** for inspiring the native TCP keepalive, pre-import `bcdDevice` revision, and extended background sharing controls.

- **Clearer device labels**: printers and serial adapters (Arduino, laser and CNC boards) now have their own label instead of a generic one.

### Fixed
- **Devices on Windows and Linux servers are all listed**: the app only showed the devices that were already shared on the server. It now also shows the ones you can share by connecting to them.
- **Logitech joysticks and wheels**: some Android versions refused them as system-wide input devices. The app now hands them to the generic driver when that happens.
- **Device list header**: with long addresses, the number of devices was drawn one letter per line and pushed the list off the screen.
- **Client presence heartbeat for Linux servers**: while a remote USB device is attached, the Android client now sends `POLL_REQUESTS <device>` to TCP `3241` every 10 seconds (non-blocking, ignored if the server does not respond, stopped on disconnect, and skipped on local loopback tunnels).
- **Dynamic server version fallback**: the TCP `3241` `STATUS` reply now falls back to `BuildConfig.VERSION_NAME` instead of a hardcoded version string.

## [4.0.1] - 2027-01-01

### Added
- **Update notice**: the app checks for new versions when it opens, at most every 12 hours, and shows a banner with **Update now**, **Later (24h)** and **Skip**. The banner also shows the download progress and lets you retry if it fails. You can turn the check off in Settings.

### Fixed
- **Device policies now apply**: **Stream Only** and the other per-device policies were saved but had no effect. They now decide which devices clients can see and use, and a device is disconnected as soon as its policy no longer allows it. Every device starts on **Always PC**, so nothing changes unless you choose another policy; choose it again if you had set one before.
- **Internal Bluetooth and Wi-Fi chips are not shared by default**: wireless chips connected inside the phone, tablet or TV box stay private until you share them yourself.
- **Devices no longer stay marked as in use** after a stream ends.
- **USB permission requested when the server starts (`#20`)**: Android is now asked for permission as soon as the server starts for USB devices you already chose to share, one dialog at a time and once per connection. If you deny it, the app does not ask again on its own; the **Grant Android USB Permission** button still does.
- **Community Credits**: Thanks to **[@MoisQT](https://github.com/MoisQT)** for reporting `#20` and for the idea (`MoisQT/USBAnywhere-Android@5b57ffb9`).

## [4.0.0] - 2026-12-29

### Added & Fixed
- **Unified Ecosystem Version (`v4.0.0`, `versionCode 19`)**: Aligned `USBAnywhere-Android` with `USBAnywhere` and `USBAnywhere-Server`.
- **Mutual TLS 1.3 / 1.2 Secure Pairing (`#48`)**: Added pure-Kotlin ASN.1 DER X.509v3 leaf encoder (`MinimalX509DerEncoder`), `AndroidKeyStore`-backed ECDSA P-256 identity (`SecurePairingIdentity`), dual-stack `SecureTlsUsbServer` on TCP `3243` (`Secure-only · mTLS · 3243` mode skipping plaintext `3240`/`3241`/mDNS), `SecurePairingCard` UI with SHA-256 fingerprint copy/approve/revoke/rotate, instant active-socket disconnect on pin revocation, active-port foreground notification, sanitized mTLS diagnostic summary, and full 15-language localization (`102/102` unit tests).
- **Bulk-Only Toggle Reset & Clean Session Release**: Reset data toggles strictly on non-EP0 Bulk endpoints on `SET_CONFIGURATION` (preserving Interrupt/Isochronous HID, joysticks, wheels, audio, and cameras), release active sessions cleanly on worker close, scope `closeDevice` to the owning connection, and fix Spanish `'Copiar diag.'` button layout.
- **Opt-In Persistent USB Host Auto-Permission (`device_filter.xml`)**: Added a disabled-by-default `.UsbAutoPermissionActivity` `<activity-alias>` tied to **Auto-start on USB** with curated USB classes (excluding hubs) plus FTDI/Digilent, Xilinx Platform Cable II, ASIX AX88179, CH340/CP210x/ST-LINK/ESP32/RTL-SDR filters and `MainActivity.onNewIntent` refresh.
- **Preserve Auto-Share Across USB/IP `BIND` / `UNBIND` (`#19`)**: Separated temporary control-plane export state from the persistent local Auto-Share preference (`UsbExportedDevice.autoShare`), rejected `BIND` against locally blocked devices, refused sessionless `UNBIND` while an import is active, and pruned stale device state on re-enumeration. Thanks to **[@MoisQT](https://github.com/MoisQT)** for investigating, submitting the fix, and adding the regression tests.
- **Community Credits**: Thanks to **[@Syntax-Read3r](https://github.com/Syntax-Read3r)** for inspiring the mutual TLS secure pairing workflow (`#48`) and **[@DaydreamerPP](https://github.com/DaydreamerPP)** (`DaydreamerPP/USBAnywhere-Android@bf9f0a8c`) for inspiring the persistent USB `device_filter.xml` filter for FTDI/Digilent SMT2, ASIX AX88179, and Xilinx Platform Cable II.

## [3.6.2] - 2026-12-26

### Added & Hardened
- **URB Backpressure & Decoupled Reply Writer (`UrbSession`)**: Added `EAGAIN = -11`, `EndpointBackpressureTracker` (global `128`, per-endpoint `32`, `8 MiB`), bounded `ReplyWriteQueue` (`256` queue, `5 s` timeout) so slow sockets cannot stall the reaper thread, and `30 s` timeout expiry for stalled async OUT `UsbRequest` transfers.
- **Socket Hardening, NSD Audio Metadata & Compact Server Controls (`UsbIpServerService`, `ServerTab`)**: Enabled `tcpNoDelay` and `keepAlive` on accepted USB/IP sockets, added `ACTION_DISCONNECT_CLIENTS`, NSD TXT attributes (`proto=usbip`, `platform=android`, optional `audio=1`), and a compact device summary + **Disconnect** button across all 15 languages (`97/97` unit tests, `0` lint errors).

## [3.6.1] - 2026-12-21
### Fixed & Hardened
- Enforced complete `CMD_SUBMIT` frame reassembly (`readCmdSubmitFrame` with `readFully`) to tolerate arbitrarily fragmented TCP reads without desynchronizing the stream.
- Added strict upper bounds on `OP_REP_DEVLIST` device/interface counts, transfer buffer lengths (1 MB), transfer directions, and ISO packet counts.
- Added High-Speed `bInterval` microframe conversion (`2^(bInterval - 1) * 125 us`) and descriptor sanitization clamping `0 -> 1` and HS `>16 -> 16`.
- Updated `androidx.core:core-ktx` to `1.20.0`.

## [3.6.0] - 2026-12-16

### Added & Updated
- **Anonymous Hardware Fingerprint in Diagnostic ZIP (`AndroidDiagnosticsExporter`)**: Added `hardware_fingerprint.json` inside `createDiagnosticZip(...)` containing `app_version`, `android_sdk`, `device_model`, and a redacted `usb_devices` summary without IPs, hostnames, file paths, or raw serials, covered by unit tests in `AndroidDiagnosticsExporterTest`.
- **Platform & Build Toolchain**: Updated `compileSdk` to `37` (keeping `targetSdk = 36`), bumped `versionCode` to `16` and `versionName` to `"3.6.0"`, and upgraded Gradle Wrapper to `9.9.4` with SHA-256 checksum verification.

## [3.5.5] - 2026-12-15

### Added & Fixed
- **Interface in 15 languages**: English, Spanish, Simplified Chinese, Japanese, Korean, German, French, Portuguese, Hindi, Arabic (right-to-left), Russian, Italian, Indonesian, Turkish and Polish, detected from the system language, with a one-click English ↔ System toggle.
- **Better device names**: an extra USB ID database plus a fallback to the device's own descriptor strings when a VID:PID is unknown.
- **Hardening & Android Lint**: diagnostics export runs `/system/bin/logcat` by absolute path, `ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED)` in `UsbHostManager`, zero lint errors (`formatted="false"` / `app_name`), Gradle `ignore` guards, and Spanish security policy (`SECURITY_ES.md`).

## [3.5.4] - 2026-12-10

### Added & Fixed
- **Visible HID / UVC diagnostics (`ServerTab`, `UsbDeviceDiagnostics`, `#1`)**: Each device shows its USB Host permission state, `VID:PID`, interface class breakdown and readable rootless limitations, with a 1-tap **Copy Diagnostic** button for bug reports.
- **TCP keepAlive on USB/IP sockets**: Dead Wi-Fi peers are detected and their devices released instead of staying captured.
- **Android TV / Nvidia Shield USB audio notes**: Documented D-pad permission flow, OTG power reset after deep sleep (use Auto-Share) and UAC2 bandwidth limits.

## [3.5.3] - 2026-12-08

### Added & Fixed
- **Native `usbfs` Error & Device-Gone Hardening (`usbfs_bridge.c`, `UrbSession.kt`, `UsbIpServerLogicTest.kt`)**: Added explicit `EOVERFLOW` (`-75`), `EACCES`, and `EPERM` handling in the native `usbfs` bridge plus `isFatalDeviceGoneError` classification so transient errors do not prematurely drop active sessions.
- **OLED Keep-Awake Dim Mode**: Added OLED dim mode support for Keep-Awake screen-on sessions.

## [3.5.2] - 2026-12-08

### Added
- **Rootless Native `usbfs` Isochronous & `CLEAR_HALT` Engine (`usbfs_bridge.c`, `NativeUsbfsBridge`, `UrbSession`)**:
  - Added a clean-room C JNI bridge compiled across all 4 Android ABIs (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) with 16 KB page alignment (`-Wl,-z,max-page-size=16384`).
  - Routes all async transfers (Bulk, Interrupt, and Isochronous) through a unified native `usbfs` reaper on `UsbDeviceConnection.fileDescriptor`, enabling real USB Audio / UVC Isochronous streaming and kernel `USBDEVFS_CLEAR_HALT` without root permissions, with automatic Java `UsbRequest` fallback in JVM test environments.
  - Implements `DisconnectOnDeviceGone` resilience (transient `EIO` returns `EPIPE` per-URB without dropping the session; only `ENODEV` terminates), manual ISO `actual_length` summation across packets, and contiguous ISO IN compaction.
- **Persistent Remembered USB Devices & Settings UI (`SharedDeviceHistory`, `UsbHostManager`, `SettingsTab`)**:
  - Persists device share preferences by `VID:PID:serial`, restores share state across reconnects/reboots, auto-requests permission on reconnect when opted in, and adds a **Remembered USB Devices** management card + native `usbfs` engine indicator in Settings.

### Fixed
- **Protocol & Concurrency Hardening (`UrbSession`, `UsbIpServerWorker`, `UsbHostManager`, `AndroidManifest.xml`)**:
  - Atomic duplicate `seqNum` rejection (`pending.putIfAbsent`), strict `number_of_packets` framing bounds before reading ISO descriptors, `wValue` validation on `SET_CONFIGURATION`/`SET_INTERFACE`, and zero-payload guarantee on error `RET_SUBMIT` replies.
  - Filtered pure `USB_CLASS_HUB` topology nodes from exported device lists while preserving composite devices.
  - Added `launchMode="singleTask"` and `configChanges="keyboard|keyboardHidden|navigation|orientation|screenSize|screenLayout|uiMode"` on `MainActivity` to prevent Activity recreation when attaching USB HID peripherals or granting permissions.

## [3.5.1] - 2026-12-08

### Added
- **1-Click Detailed Diagnostic Log Export & Clipboard Copy (`AndroidDiagnosticsExporter`, `SettingsTab`, `SettingsViewModel`)**:
  - Added an **`Export`** button in *Settings → Live Diagnostic Log* that packages `summary.txt`, `app_logs.txt`, own-PID `logcat.txt`, and live `UsbManager` attached device summaries into a `.zip` shared via `FileProvider` (`cache/diagnostics/`).
  - Added a 1-tap **Copy** button to copy the diagnostic summary directly to the clipboard on Android TV / Meta Quest.
- **Verification**: `58/58` JVM unit tests passing (`gradlew testDebugUnitTest`).

## [3.5.0] - 2026-11-27

### Added
- **Zero-Config `UA2:` Tokens, 6-Digit Pairing & Certificate-Pinned TLS (`WanPairingToken`, `PairingCodeManager`, `TlsSocketFactoryHelper`)**:
  - Added ephemeral 6-digit pairing codes (5-minute TTL, 5-attempt lockout) in `WanMeshCard`, `PAIR <code>` control handler, `BindAddress` listener scoping, and `createPinnedTlsContext` SHA-256 verification.
- **Multi-Provider Streaming Handoff & Per-Device Policies (`SunshineHandoffManager`, `SunshineHandoffServer`, `ServerTab`)**:
  - Extended webhook & UI badge support to **Sunshine, Apollo, Vibeshine, Vibepollo, Parsec, and Steam Remote Play** (`?provider=...`), plus per-device `DeviceHandoffPolicy` (`Local` / `Stream Only` / `Always PC`).
- **One-Click SHA-256 GitHub Releases Updater (`AndroidUpdateChecker`) & Updated 8-Layer Adaptive Icon**.

### Fixed
- **Pre-Release E2E & Stress Hardening (`UsbIpServerService`, `MainActivity`, `AppPreferences`, `SettingsTab`)**:
  - Enforced strict `busId` format validation (`^\d+-[\d.]+$`) on TCP `3241` `BIND`/`UNBIND` commands and added `"token"`/`"control_token"`/`"server"`/`"server_name"` pairing payload aliases.
  - Moved `syncComponentState`, `UsbDeviceCatalog.initialize`, and `CyberQrGenerator.generateMatrix` off the UI thread to eliminate main-thread ANRs under load.

## [3.4.1] - 2026-11-27

### Fixed
- **Meta Quest / Horizon OS `horizonos.permission.USB_CAMERA` Support (`AndroidManifest.xml`, `UsbHostManager.kt`, `ServerTab.kt`)**:
  - Added `horizonos.permission.USB_CAMERA` and runtime detection (`resolveVideoDevicePermission()`) so Meta Quest devices request Horizon OS's external USB camera permission instead of `android.permission.CAMERA` (which Horizon OS routes to spatial/avatar prompts), while preserving `android.permission.CAMERA` on standard Android phones and TVs. Verified end-to-end on real Meta Quest 3S hardware with UVC video + audio streaming to Windows.

## [3.4.0] - 2026-11-26

### Added
- **Sunshine Webhook Token Authentication & Header Bounds (`SunshineHandoffServer.kt`)**:
  - Added optional `X-USBAnywhere-Token` / `Authorization: Bearer` authentication on HTTP port `3242` and strict HTTP header size bounds.
- **Dynamic TCP `3241` Inventory Parser (`DynamicInventoryParser.kt`)**:
  - Structured JSON parser for dynamic remote device discovery and listing over TCP `3241`.

## [3.3.2] - 2026-11-20

### Fixed
- **UVC / HTC Vive Facial Tracker USB Permission (`CAMERA`)**: Added `android.permission.CAMERA` and chained runtime `CAMERA` permission prompts before `UsbManager.requestPermission()` for `USB_CLASS_VIDEO` devices on Android 10+ and Meta Quest 3.

## [3.3.1] - 2026-11-15

### Fixed
- **USB Configuration `bInterval` Clamping (`UrbSession.sanitizeConfigDescriptor`)**:
  - Clamps zero `bInterval` values on Interrupt (`0x03`) and Isochronous (`0x01`) endpoints inside both live EP0 and fallback `0x02` Configuration descriptors to `1` so strict Windows `USBHUB3` host validation enumerates non-compliant USB peripherals cleanly.
- **USB String Descriptor Fallback Synthesis (`UrbSession.extractDescriptorFallback`)**:
  - Synthesizes `0x03` String descriptors (`0x0409` en-US LANGID and UTF-16LE Manufacturer, Product, and SerialNumber strings from Android `UsbDevice` metadata) when control IN EP0 `GET_DESCRIPTOR` stalls on hardware keyboards, mice, or hubs.

---

## [3.3.0] - 2026-11-10

### Added
- **Android TV / Nvidia Shield D-Pad & Gamepad Navigation (`TvFocus.kt`)**:
  - Full remote control and gamepad navigation across all tabs, top bar actions, switches, buttons, and device cards with high-contrast focus borders (`#D2F800`) and subtle scaling (`1.02x`).

### Fixed
- **USB Keyboard & Pure HID Enumeration on Windows UDE Clients (Issue #8)**:
  - Fixed `USB\VID_0000&PID_0002` enumeration failure when attaching USB keyboards and composite HID peripherals exported from Android:
    - Accurate USB speed deduction (`USB_SPEED_LOW` / `USB_SPEED_FULL` / `USB_SPEED_HIGH`) instead of hardcoding `USB_SPEED_HIGH`.
    - Cleared `URB_SHORT_NOT_OK` (`0x0001`) on USBDEVFS Bulk/Interrupt IN URBs to prevent short-packet stalls on `usbip2_ude.sys`.
    - Skipped `0x0600` (`DEVICE_QUALIFIER`) control probes on pure HID devices in `UsbHostManager.refineDevice`.
    - Added `extractDescriptorFallback` serving cached `0x01` (Device), `0x02` (Configuration), and `0x21` (HID) descriptors from `UsbDeviceConnection.getRawDescriptors()`, plus synthesized `0x22` HID Report Descriptors (Boot Keyboard, Boot Mouse, Gamepad) and benign `USBIP_STATUS_OK` completion for stalled `SET_IDLE` / `SET_PROTOCOL` requests.

---

## [3.2.0] - 2026-11-01

### Added
- **Obsidian Precision Design System (v3.2.0)**:
  - High-contrast dark obsidian surfaces (`#0B0C0E` / `#121418`), electric lime primary actions (`#D2F800`), and On-Demand Dynamic Control API (`TCP 3241` `LIST` / `BIND` / `UNBIND` + `UDP 3241` LAN discovery).
