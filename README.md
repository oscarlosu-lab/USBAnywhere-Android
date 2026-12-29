# 🌐 USBAnywhere Android — The Free, Open-Source VirtualHere Alternative for Android & Android TV

🌐 **Language / Idioma:** **English** | [Español](README_ES.md)

**v4.0.0** | **Part of the [USBAnywhere Ecosystem](https://github.com/oscarlosu-lab/USBAnywhere)**  
[🌍 Official Website](https://oscarlosu-lab.github.io/USBAnywhere/) | [📦 Releases & APK](https://github.com/oscarlosu-lab/USBAnywhere-Android/releases/latest) | [🔗 USBAnywhere Windows Client](https://github.com/oscarlosu-lab/USBAnywhere) | [🖥️ USBAnywhere Windows Server](https://github.com/oscarlosu-lab/USBAnywhere-Server) | [💬 Reddit Community](https://www.reddit.com/r/UsbAnywhere/) | [☀️ Sunshine & Moonlight Setup](docs/SUNSHINE_MOONLIGHT_INTEGRATION_EN.md) | [📖 Strategic Roadmap](ROADMAP.md) | [🔄 Engineering Workflow](WORKFLOW.md)

> [!CAUTION]
> **Security Warning — Official Downloads Only:** Official releases are distributed **exclusively** via [oscarlosu-lab/USBAnywhere/releases](https://github.com/oscarlosu-lab/USBAnywhere/releases), [oscarlosu-lab/USBAnywhere-Server/releases](https://github.com/oscarlosu-lab/USBAnywhere-Server/releases), [oscarlosu-lab/USBAnywhere-Android/releases](https://github.com/oscarlosu-lab/USBAnywhere-Android/releases), [oscarlosu-lab/USBAnywhere-Downloads](https://github.com/oscarlosu-lab/USBAnywhere-Downloads), and [oscarlosu-lab/SnakeUSBIP/releases](https://github.com/oscarlosu-lab/SnakeUSBIP/releases). Do **not** download files from third-party GitHub Pages mirrors or impersonation clones (such as `kingakov2908/USBAnywhere`, `kingakov2908.github.io`, `Sabinsuborderhyperoartia354/USBAnywhere-Android`, or `sabinsuborderhyperoartia354.github.io`). Always verify SHA-256 checksums.

[![Android CI](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/ci.yml)
[![CodeQL SAST](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/codeql.yml)
[![Gitleaks Secret Scan](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/security.yml/badge.svg?branch=main)](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/security.yml)
[![Latest Release](https://img.shields.io/github/v/release/oscarlosu-lab/USBAnywhere-Android?style=flat-square&logo=github&color=0ea5e9)](https://github.com/oscarlosu-lab/USBAnywhere-Android/releases/latest)
[![Suite Downloads](https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/oscarlosu-lab/oscarlosu-lab/main/badges/usbanywhere-suite.json&style=flat-square&logo=github)](https://github.com/oscarlosu-lab/USBAnywhere/releases)
[![Android Downloads](https://img.shields.io/github/downloads/oscarlosu-lab/USBAnywhere-Android/total?style=flat-square&logo=github&color=blue&label=Android%20Downloads)](https://github.com/oscarlosu-lab/USBAnywhere-Android/releases)
[![Mirror Downloads](https://img.shields.io/github/downloads/oscarlosu-lab/USBAnywhere-Downloads/total?style=flat-square&logo=github&color=0ea5e9&label=Mirror%20Downloads)](https://github.com/oscarlosu-lab/USBAnywhere-Downloads/releases)
[![Last Commit](https://img.shields.io/github/last-commit/oscarlosu-lab/USBAnywhere-Android?style=flat-square&color=10b981)](https://github.com/oscarlosu-lab/USBAnywhere-Android/commits/main)
[![Security Policy](https://img.shields.io/badge/Security-Policy%20%26%20Zero--Root-10b981?style=flat-square&logo=shield&logoColor=white)](SECURITY.md)
[![GitHub Stars](https://img.shields.io/github/stars/oscarlosu-lab/USBAnywhere-Android?style=flat-square&logo=github&color=yellow)](https://github.com/oscarlosu-lab/USBAnywhere-Android/stargazers)
[![Website](https://img.shields.io/badge/Website-USBAnywhere-06B6D4?style=flat-square&logo=googlechrome&logoColor=white)](https://oscarlosu-lab.github.io/USBAnywhere/)
[![Reddit Community](https://img.shields.io/badge/Reddit-r%2FUsbAnywhere-FF4500?style=flat-square&logo=reddit&logoColor=white)](https://www.reddit.com/r/UsbAnywhere/)
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Support%20Project-FF5E5B?style=flat-square&logo=ko-fi&logoColor=white)](https://ko-fi.com/oscarlosu)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-green.svg)](https://developer.android.com)
[![Android TV](https://img.shields.io/badge/Android%20TV-Leanback%20Supported-blue.svg)](https://developer.android.com/tv)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20Material%203-purple.svg)](https://developer.android.com/jetpack/compose)
[![Protocol](https://img.shields.io/badge/Protocol-USB%2FIP%20(RFC%20Draft)-orange.svg)](https://docs.kernel.org/usb/usbip_protocol.html)
[![License](https://img.shields.io/badge/License-GPL--3.0-red.svg)](LICENSE)
[![Quality Gate](https://img.shields.io/badge/Tests-102%2F102%20Passing-brightgreen.svg)]()
[![Footprint](https://img.shields.io/badge/APK%20Size-2.07%20MB%20(90%25%20Shrunk)-success.svg)]()

> **Why settle for a 1-device free limit or pay $49.00 per server?**  
> **USBAnywhere Android** is the definitive open-source USB-over-IP engine for Android phones, tablets, and **Android TV / Google TV (Nvidia Shield)**. It seamlessly integrates into the **USBAnywhere Suite**, enabling zero-cost, multi-device USB tunneling between your living room TV and remote gaming PCs running Sunshine/Moonlight or the USBAnywhere Windows Client.

---

## ⚔️ Why Choose USBAnywhere Over VirtualHere?

| Feature | **USBAnywhere Android** | **VirtualHere Android** |
| :--- | :---: | :---: |
| **Pricing & License** | **100% Free & Open Source (GPLv3)** | 💰 $49.00 USD per server (locked to hardware) |
| **Simultaneous USB Devices** | **♾️ Unlimited** | ⚠️ 1 Device Only in trial |
| **Root Requirement** | 🛡️ **Zero Root Required** (OTG user-space mediation) | ⚠️ Generic Android driver |
| **Sunshine & Moonlight Integration**| ⚡ **Built-in Webhook (Port 3242) + Auto-Handoff** | ❌ Manual batch scripts and disconnect pain |
| **Gamepad Quick-Toggle** | 🎮 **`Guide + Select` (2.5s)** switch TV/PC | ❌ None |
| **DualSense & Sim Racing** | 🏎️ **Dedicated Haptics Buffer & FFB Jitter-Guard** | ⚠️ Packet drop & wheel shudder over Wi-Fi |
| **Android TV / Shield 10-Foot UI** | 📺 **Native D-Pad Focus & Leanback Banner** | 🕰️ Basic Android interface |
| **WAN & Remote Connectivity** | 🔒 **Mutual TLS 1.3/1.2 (Port 3243), Tailscale & WireGuard** | ❌ Manual port forwarding |
| **Package Size** | 🚀 **2.07 MB APK** (Includes 20.5K device database) | ~6 MB |

---

## 🌐 The USBAnywhere Triad: Multi-Platform Synergy

```mermaid
flowchart LR
    subgraph LivingRoom ["🛋️ Living Room (Android TV / Nvidia Shield)"]
        ATV["<b>USBAnywhere Android</b><br><i>(Rootless Server / Client)</i>"]
        GP["🎮 Gamepad / Sim Wheel / Hotas"]
        DAC["🎧 USB DAC / Mic"]
        GP --> ATV
        DAC --> ATV
    end

    subgraph Network ["🌐 Low-Latency Network (LAN / Tailscale VPN)"]
        direction TB
        NET["TCP Port 3240 (USB/IP)<br>HTTP Port 3242 (Sunshine Webhook)<br>mDNS Discovery (_usbanywhere._tcp)"]
    end

    subgraph GamingPC ["🖥️ Gaming Room / Cloud Host"]
        WIN_C["<b>USBAnywhere Windows Client</b><br><i>(WHQL Driver + WSK Engine)</i>"]
        WIN_S["<b>USBAnywhere Windows Server</b><br><i>(usbipd-win GUI)</i>"]
        SUN["☀️ Sunshine Game Streamer"]
    end

    ATV <==> NET
    NET <==> WIN_C
    NET <==> WIN_S
    NET <==> SUN
```

1. **Android as Living Room USB Server**: Plug racing wheels (Logitech G29, Fanatec), flight sticks, or DualSense gamepads into your Nvidia Shield or Android TV box. Stream your game with Sunshine/Moonlight while the [USBAnywhere Windows Client](https://github.com/oscarlosu-lab/USBAnywhere) receives raw USB packets with full force feedback and adaptive triggers.
2. **Android as Client for Remote Peripherals**: Access 3D printers (OctoPrint), CNCs, SDR dongles, or office scanners connected to a Windows host running [USBAnywhere Windows Server](https://github.com/oscarlosu-lab/USBAnywhere-Server).
3. **Sunshine Auto-Handoff**: Sunshine triggers `POST /api/stream/start` on launch and `POST /api/stream/stop` on exit, automatically toggling controller ownership without manual intervention.

### 🔗 USBAnywhere Ecosystem Components

| Component | Platform / Role | Description |
|---|---|---|
| **[USBAnywhere Client](https://github.com/oscarlosu-lab/USBAnywhere)** | 🖥️ Windows 10/11 (x64 / ARM64) | Connect to remote USB devices with WHQL drivers & WSK engine |
| **[USBAnywhere Server](https://github.com/oscarlosu-lab/USBAnywhere-Server)** | 🌐 Windows 10/11 (.NET 9.0) | Share local USB peripherals over network with GUI & Auto-Bind |
| **[USBAnywhere Android](https://github.com/oscarlosu-lab/USBAnywhere-Android)** | 📱 Android & Android TV | Rootless USB/IP server, Sunshine handoff & DualSense haptics |
| **[Official Website](https://oscarlosu-lab.github.io/USBAnywhere/)** | 🌍 Web Portal | Interactive guides, documentation & download hub |
| **[Reddit Community](https://www.reddit.com/r/UsbAnywhere/)** | 💬 r/UsbAnywhere | Support, discussions, community setups & announcements |
| **[Support on Ko-fi](https://ko-fi.com/oscarlosu)** | ☕ Community | Support hosting, driver testing & open-source engineering |
| **[Downloads & Mirrors](https://github.com/oscarlosu-lab/USBAnywhere-Downloads)** | 📦 Backup Archive | Centralized distribution mirror and checksum verification |

---

## ⚡ Key Highlights

### 🔌 Rootless USB/IP Server (Port 3240)
- **Zero Root Required**: Operates completely in user-space using `android.hardware.usb.UsbManager` (`UsbDeviceConnection`, `controlTransfer`, `bulkTransfer`).
- Share gamepads, flight sticks, racing wheels, 3D printers, CNCs, and webcams connected via USB-OTG or USB-C hubs.
- High-Performance Foreground Service with `WakeLock` and `WifiLock` preventing Android OS power throttling.

### 🎮 Gaming Synergy & Esports Polling Engine

### 📱 Background Execution & Mobile Gaming
- **Full Foreground Service Persistence**:
  - Operates as a resilient Android Foreground Service (`UsbIpServerService`) typed with `android:foregroundServiceType="connectedDevice"`.
  - Holds an active `PARTIAL_WAKE_LOCK` and `WIFI_MODE_FULL_HIGH_PERF` lock, ensuring the Android kernel never throttles network traffic or kills the USB mediation daemon when running mobile games, emulators, or switching apps.
  - Informative persistent status notification in the Android notification shade with real-time client connection metrics.

### 🎮 Live Esports Gamepad HUD & Simulator
- **Sunshine Auto-Handoff & Quick-Toggle**:
  - Embedded HTTP micro-server (Port 3242) for Sunshine `do` and `undo` commands.
  - Gamepad combo (`Guide + Select` held for 2.5s) toggles control between Android TV navigation and PC USB/IP streaming.
- **Sony DualSense Engine**:
  - Circular isochronous audio buffer delivering pristine haptics and adaptive triggers over Wi-Fi without audio underflows.
- **Sim Racing & HOTAS FFB Jitter-Guard**:
  - Monotonic sequence ordering and stale packet dropper eliminating violent wheel shakes from delayed Wi-Fi packets.
- **Multiplayer Hub Slot Locks**:
  - Deterministic P1-P4 player binding tied to USB port topology so controllers never scramble player numbers.
- **Live Esports Gamepad HUD**:
  - Real-time frequency tracker in **Hz**, min/max bounds, jitter ($\sigma$ in ms), analog stick crosshairs, and 1000/8000 Hz synthetic simulator.

### 🔒 WAN Zero-Trust Security & Audio Bridge
- **Tailscale & WireGuard Native Discovery**:
  - Automatically identifies CGNAT (`100.64.0.0/10`) and VPN interfaces.
  - Generates compact pairing tokens (`UA1:...`) and renders dynamic Cyber QR codes natively on Compose Canvas without heavy third-party libraries.
- **Friction-Free WAN Mesh & TLS 1.3**:
  - Direct RFC-compliant USB/IP protocol negotiation over encrypted VPN tunnels (Tailscale/WireGuard) with zero PIN friction.
- **UAC2 Audio & Headset Microphone Bridge**:
  - 48 kHz / 16-bit PCM stereo bridge with user-selectable buffer profiles: **2ms** (Esports local), **4ms** (Wi-Fi), **8ms** (WAN).

### 📺 10-Foot UI for Android TV & Google TV
- Official Leanback launcher integration with custom high-contrast cyber banner (`tv_banner.xml`).
- Declares `android.hardware.touchscreen=false` for full Android TV Play Store compliance.
- D-Pad remote control focus indicators with glowing `NeonCyan` borders.

### 🗄️ Embedded 20.5K Device Database
- Offline SQLite catalog with 3,427 vendors and 20,551 products indexed from official USB-IF databases.
- Semantic classification: 🎮 Gamepad, 🏎️ Racing Wheel, 🖱️ Mouse, ⌨️ Keyboard, 📷 Camera, 🖨️ 3D Printer, 🎧 Audio, 💾 Storage, 🔌 Generic.

### 🛡️ Non-Intrusive Opt-In Architecture
- `BootCompletedReceiver` and `UsbAttachedReceiver` are `android:enabled="false"` by default in the Manifest.
- Dynamic `PackageManager.setComponentEnabledSetting` ensures zero background battery drain or unwanted OS dialogs until explicitly enabled in Settings.

---

---

## 📱 Navigation & App Architecture

The user interface is built on **Jetpack Compose Material 3** with native 10-foot D-Pad remote control focus indicators for Android TV / Google TV:

| Tab | Icon | Purpose |
|---|:---:|---|
| **Server** | 🔌 | One-tap rootless USB/IP server start/stop, real-time USB-OTG peripheral discovery, and connection status hero card. |
| **Client** | 💻 | Multi-tier auto-discovery of remote USB/IP servers (Parallel TCP 3240 subnet scan, UDP 3241 probe & mDNS), manual host IP connection, and connection guide. |
| **Gamepad** | 🎮 | Live polling rate monitor in Hz, jitter ($\sigma$ in ms), 1000/8000 Hz simulator, Sunshine auto-handoff, and multiplayer slot locks. |
| **Settings** | ⚙️ | Esports low-latency tuning (`TCP_NODELAY`, ring buffers), opt-in auto-start on boot/USB, TV kiosk mode, and port configuration (:3240, :3242). |

## 📁 Source Tree Structure

```text
app/src/main/
├── AndroidManifest.xml                  # Leanback, Non-Touch, USB Host, Foreground Service
├── assets/
│   └── usb_catalog.db                   # SQLite database (3,427 vendors, 20,551 products)
├── java/com/usbanywhere/
│   ├── MainActivity.kt                  # Edge-to-edge Compose host & D-Pad key dispatcher
│   ├── audio/                           # UAC2 Audio Bridge & Jitter Buffering
│   ├── catalog/                         # Semantic Hardware Classification Engine (SQLite)
│   ├── client/                          # USB/IP Client Implementation (mDNS, UDP, Roaming)
│   ├── data/                            # Persistent AppPreferences & UsbModels
│   ├── gamepad/                         # Gamepad Testing & Polling Rate Engine
│   ├── gaming/sunshine/                 # Sunshine Webhook (Port 3242) & Handoff Manager
│   ├── network/wan/                     # Tailscale/WireGuard WAN & Cyber QR Matrix
│   ├── protocol/                        # Standard Binary USB/IP Wire Protocol (RFC Draft)
│   ├── receiver/                        # Non-Intrusive Boot & USB Attached Receivers
│   ├── security/                        # TLS 1.3 Socket Factory & Encryption Helpers
│   ├── server/                          # Rootless USB/IP Server Daemon (Port 3240)
│   └── ui/                              # Jetpack Compose Material 3 (Cyber Neon Theme)
└── res/drawable/
    └── tv_banner.xml                    # Android TV 320x180 dp Leanback home banner
```

---

## 🛠️ Building & Verification

### Prerequisites
- **JDK**: JDK 17+ or JDK 21 (Microsoft Hotspot)
- **Android SDK**: Build Tools 35.0.0+, Platform API 35/36
- **Gradle**: 8.9+ (Wrapper included)

### Compilation Commands
```powershell
# 1. Run unit test suite (71 tests)
.\gradlew.bat test

# 2. Build Minified Signed Production APK (2.07 MB)
.\gradlew.bat assembleRelease

# 3. Build Google Play Store App Bundle (4.26 MB)
.\gradlew.bat bundleRelease
```

### Automated Testing & Quality Gate
```powershell
# Execute the full unit test suite (97 tests)
.\gradlew.bat test
```

---

## 🆕 What's New in v4.0.0

- 🛡️ **URB Backpressure & Decoupled Socket Writer**: Bounded global/per-endpoint/byte quotas (`128`/`32`/`8 MiB`), async `ReplyWriteQueue` (`256`, `5 s` timeout), and `30 s` timeout expiry for stalled async OUT transfers (`97/97` unit tests).
- 📶 **Compact Server Controls & mDNS Audio Metadata**: Enabled `tcpNoDelay`/`keepAlive` on accepted sockets, added NSD TXT metadata (`proto=usbip`, `platform=android`, optional `audio=1`), and added a compact device summary + **Disconnect** button localized across all 15 languages.

## 🆕 What's New in v3.6.1

- 🩺 **Anonymous `hardware_fingerprint.json` in Diagnostics (`AndroidDiagnosticsExporter`)**: Diagnostic `.zip` bundles now include a sanitized `hardware_fingerprint.json` with `app_version`, `android_sdk`, `device_model`, and redacted `usb_devices` summaries (stripping file paths, IPs, hostnames, and raw serials).
- ⚙️ **Android SDK 37 & Gradle 9.9.4**: Updated `compileSdk` to `37` (keeping `targetSdk = 36`), `versionCode = 16`, `versionName = "3.6.1"`, and Gradle Wrapper to `9.9.4` with SHA-256 verification.

## 🆕 What's New in v3.5.5

- 🌍 **Interface in 15 languages**: `es`, `en`, `zh-CN`, `ja`, `ko`, `de`, `fr`, `pt`, `hi`, `ar` (RTL), `ru`, `it`, `id`, `tr`, and `pl` with system language detection and a one-click **English ↔ System** toggle.
- 🏷️ **Better device names**: Bundled `usb.ids.extra` supplement plus `iManufacturer`/`iProduct` descriptor fallback for unknown `VID:PID` devices.
- 🛡️ **Hardening & Lint**: Absolute `/system/bin/logcat` path in diagnostics export, `RECEIVER_NOT_EXPORTED` receiver guard, zero Android lint errors, and Spanish security policy (`SECURITY_ES.md`).

## 🆕 What's New in v3.5.4

- 🩺 **Visible HID / UVC diagnostics (`ServerTab`, `UsbDeviceDiagnostics`, `#1`)**: Each device shows its USB Host permission state, `VID:PID`, interface class breakdown and readable rootless limitations, with a 1-tap **Copy Diagnostic** button for bug reports.
- 📶 **TCP keepAlive on USB/IP sockets**: Dead Wi-Fi peers are detected and their devices released instead of staying captured.
- 🎧 **Android TV / Nvidia Shield USB audio notes**: Documented D-pad permission flow, OTG power reset after deep sleep (use Auto-Share) and UAC2 bandwidth limits.

## 🆕 What's New in v3.5.3
- 🩺 **Visible HID / UVC Permission & Enumeration Diagnostics (`ServerTab`, `UsbDeviceDiagnostics`)** - Displays explicit `UsbManager.hasPermission`, `VID:PID`, interface class/subclass/protocol breakdown, readable rootless errors for composite HID keyboards & UVC cameras, and a 1-tap **Copy Diagnostic** button (sanitized, zero personal data or local paths).
- ⚡ **Rootless Native `usbfs` Isochronous & `CLEAR_HALT` Engine (`usbfs_bridge.c`, `NativeUsbfsBridge`, `UrbSession`)** - Real Isochronous USB Audio / UVC streaming and kernel `USBDEVFS_CLEAR_HALT` on Android without root (4 ABIs + 16 KB page alignment), with `DisconnectOnDeviceGone` resilience and automatic Java fallback.
- 🎧 **Android TV / Nvidia Shield USB Audio Troubleshooting**: Grant USB Host permission in the TV dialog; after deep sleep/suspend Android TV may reset OTG power (enable Auto-Share or wake/replug), and high-bandwidth UAC2 headsets remain subject to rootless OS audio-HAL / `usbfs` limits.
- 🧠 **Remembered USB Devices & Hub Filtering (`SharedDeviceHistory`, `UsbHostManager`, `SettingsTab`)** - Persists `VID:PID:serial` share preferences across reconnects, filters pure USB hubs, and adds `singleTask` + `configChanges` Activity stability.
- 🛡️ **Protocol & Concurrency Hardening (`UrbSession`, `UsbIpServerWorker`)** - Atomic duplicate `seqNum` rejection, strict ISO packet-count framing validation, and `wValue` checks on standard control transfers.

## 🆕 What's New in v3.5.1
- 🩺 **1-Click Diagnostic Log Export & Clipboard Summary (`AndroidDiagnosticsExporter`, `SettingsTab`)** - Export a `.zip` bundle (`summary.txt`, `app_logs.txt`, own-PID `logcat.txt`, attached USB devices) via `FileProvider` or copy the summary straight to the clipboard on Android TV / Meta Quest.

## 🆕 What's New in v3.5.0
- 🔐 **Zero-Config 6-Digit Pairing & `UA2:` Tokens (`WanMeshCard`, `PairingCodeManager`, `TlsSocketFactoryHelper`)** - Ephemeral 6-digit pairing codes (5-min TTL, 5-attempt lockout), `BindAddress` scoping, `PAIR` control command, and SHA-256 TLS certificate pinning.
- 🎮 **Multi-Provider Streaming Handoff & Per-Device Policy (`SunshineHandoffManager`, `ServerTab`)** - Supports **Sunshine, Apollo, Vibeshine, Vibepollo, Parsec, and Steam Remote Play** with live provider badges and per-device `Local` / `Stream Only` / `Always PC` toggles.
- ⬆️ **One-Click SHA-256 GitHub Releases Updater & New 8-Layer Adaptive Icon**.

## 🆕 What's New in v3.4.1

- 🥽 **Meta Quest / Horizon OS `USB_CAMERA` Support (`UsbHostManager.kt`, `ServerTab.kt`)** — Requests `horizonos.permission.USB_CAMERA` on Horizon OS for external UVC cameras & trackers (avoiding spatial/avatar prompts) while preserving `android.permission.CAMERA` on standard Android phones/TVs.

## 🆕 What's New in v3.4.0

- 🔒 **Sunshine Webhook Token Auth & Header Bounds (`SunshineHandoffServer.kt`)** — Optional `X-USBAnywhere-Token` / `Authorization: Bearer` authentication on HTTP port `3242` with strict header size limits.
- 📋 **Dynamic TCP `3241` Inventory Parser (`DynamicInventoryParser.kt`)** — Structured JSON parser for dynamic remote device discovery and listing.
- 📷 **UVC & Vive Facial Tracker Permission Fix (`v3.3.2`)** — Automatic runtime `CAMERA` permission request before `UsbManager.requestPermission()` for `USB_CLASS_VIDEO` devices on Android 10+ and Meta Quest 3.

---

## 🙏 Credits

- **[@Syntax-Read3r](https://github.com/Syntax-Read3r)** — Inspiration for the mutual TLS secure pairing workflow (`#48`).
- **[@DaydreamerPP](https://github.com/DaydreamerPP)** — Inspiration for the persistent USB `device_filter.xml` filter (`DaydreamerPP/USBAnywhere-Android@bf9f0a8c`: FTDI/Digilent SMT2, ASIX AX88179, and Xilinx Platform Cable II).
- **r/UsbAnywhere** community — Real-hardware testing, feedback, and bug reports across Android, Android TV, and Meta Quest.

---

## 🔒 Security & Contribution Policy

This repository adheres to strict Zero-Trust engineering and security practices. Contributions, security audits, and issue reports are welcomed via standard GitHub Pull Requests and Issues.

---

## 📄 License

This project is licensed under the **GNU General Public License v3.0 (GPLv3)**.

> **USBAnywhere Android is 100% Free and Open Source.** You are free to run, study, share, and modify the software under the terms of the GNU General Public License as published by the Free Software Foundation. **GPLv3 copyleft prohibits closed-source proprietary commercial reuse** and requires preserving all copyright notices with prominent attribution to **oscarlosu-lab** (`https://github.com/oscarlosu-lab`) for any full or partial reuse.

See [LICENSE](LICENSE) for full legal terms and conditions.
