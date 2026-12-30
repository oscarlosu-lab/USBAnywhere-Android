# 🗺️ USBAnywhere Android — Hoja de Ruta Técnica Estratégica

[🇬🇧 English](ROADMAP.md) | **🇪🇸 Español**

> **Versión objetivo**: v4.0.0 Estable  
> **Orientación**: Impulsada por la comunidad (r/UsbAnywhere, r/MoonlightStreaming, r/cloudygamer, r/simracing y r/selfhosted)  
> **Estado**: Activa y publicada (`v4.0.0` Estable)

---

## 📌 Resumen de hitos

```mermaid
flowchart TD
    P1["Fase 1: Motor dual base y TV<br><b>[COMPLETADO ✓]</b>"] --> P2["Fase 2: Sinergia gaming y baja latencia<br><b>[COMPLETADO ✓]</b>"]
    P2 --> P3["Fase 3: WAN y seguridad Zero-Trust<br><b>[COMPLETADO ✓]</b>"]
    P3 --> P4["Fase 4: Distribución y endurecimiento<br><b>[COMPLETADO ✓]</b>"]

    subgraph "Fase 1: Fundamentos (Completado ✓)"
        A1[Servidor USB/IP sin root 3240]
        A2[Descubrimiento cero-config mDNS + UDP]
        A3[Catálogo y clasificador 20.5K dispositivos]
        A4[HUD Gamepad Esports 1000Hz]
        A5[UI Android TV Leanback y D-Pad]
    end

    subgraph "Fase 2: Necesidades comunitarias (Completado ✓)"
        B1["Sunshine Auto-Handoff y cambio rápido<br><i>(Guide+Select 2.5s / Webhook HTTP 3242)</i>"]
        B2["Gatillos adaptativos y háptica DualSense<br><i>(Búfer isócrono USB Audio)</i>"]
        B3["Protección jitter FFB para volantes<br><i>(Cola Logitech/Fanatec/Thrustmaster)</i>"]
        B4["Bloqueo de slots multijugador<br><i>(Asignación determinista P1-P4)</i>"]
    end

    subgraph "Fase 3: WAN y red endurecida (Completado ✓)"
        C1["Tailscale / WireGuard WAN cero-config<br><i>(CGNAT 100.64.0.0/10 y token QR)</i>"]
        C2["USB/IP directo y TLS 1.3<br><i>(Protocolo estándar RFC)</i>"]
        C3["Puente audio UAC2 y micrófono<br><i>(PCM 48kHz/16-bit + búfer 2/4/8ms)</i>"]
    end

    subgraph "Fase 4: Release y endurecimiento (Completado ✓)"
        D1["Auto-inicio opt-in en arranque y USB<br><i>(Componentes dinámicos)</i>"]
        D2["Puertos configurables y preferencias UX<br><i>(Puerto 3240/3242 + toasts y háptica)</i>"]
        D3["Firma de producción y reducción R8<br><i>(APK minificado + AAB)</i>"]
        D4["QA Zero-Trust y tests unitarios en verde"]
    end
```

---

## 🟢 Fase 1: Motor dual base y Android TV (Completado ✓)

- [x] **Servidor USB/IP sin root (Puerto 3240)**: mediación OTG en espacio de usuario con `android.hardware.usb.UsbManager`, `PARTIAL_WAKE_LOCK` y `WIFI_MODE_FULL_HIGH_PERF`.
- [x] **Cliente cero-config y auto-roaming**: descubrimiento mDNS (`_usbanywhere._tcp.`) y UDP 3241 con reconexión exponencial de 5 etapas.
- [x] **Identificación de hardware y semántica**: base SQLite embebida con 20.551 productos y 3.427 fabricantes en 9 categorías.
- [x] **Probador de Gamepad Esports**: medidor de frecuencia en **Hz**, jitter ($\sigma$ en ms) y simulador a 1000 Hz / 8000 Hz.
- [x] **Soporte Android TV / Google TV**: banner Leanback y navegación D-Pad de 10 pies con foco `NeonCyan`.

---

## 🟢 Fase 2: Prioridades comunitarias y sinergia gaming (Completado ✓)

- [x] **2.1. Sunshine Auto-Handoff y cambio rápido**: webhook HTTP local (puerto `3242`) y combinación `Guide + Select` (2.5s) con HUD reactivo.
- [x] **2.2. Motor mejorado Sony DualSense**: perfiles para DualSense, DualSense Edge y DualShock 4 con `IsochronousJitterBuffer`.
- [x] **2.3. Jitter-Guard FFB para Sim Racing y HOTAS**: orden monótono para Logitech, Thrustmaster, Fanatec y Moza.
- [x] **2.4. Gestor multijugador P1-P4**: asignación determinista de slots por topología de puerto USB.

---

## 🟢 Fase 3: WAN, seguridad Zero-Trust y audio (Completado ✓)

- [x] **3.1. Descubrimiento nativo Tailscale y WireGuard**: `WanInterfaceDetector`, tokens `UA1:`/`UA2:` y `CyberQrGenerator`.
- [x] **3.2. Protocolo estándar RFC y TLS 1.3**: compatibilidad plug-and-play con Linux, Windows y Android más cifrado TLS 1.3 / 1.2.
- [x] **3.3. Puente de audio virtual UAC2 y micrófono**: PCM 48 kHz / 16-bit estéreo con perfiles de **2ms**, **4ms** y **8ms**.

---

## 🟢 Fase 4: Distribución y endurecimiento de producción (Completado ✓)

- [x] **4.1. Auto-inicio no intrusivo y modo kiosco TV**: listeners deshabilitados por defecto (`android:enabled="false"`), activables solo bajo consentimiento.
- [x] **4.2. Puertos de red avanzados y ajustes UX**: puertos USB/IP (`3240`) y webhook (`3242`) configurables con controles de notificaciones y háptica.
- [x] **4.3. Empaquetado de producción y optimización R8**: reducción drástica del APK conservando el catálogo completo de 20.551 dispositivos.

---

## 🟢 Fase 5: Permisos UVC, Horizon OS, seguridad webhook e inventario dinámico (`v4.0.0`)

- [x] **Soporte `horizonos.permission.USB_CAMERA` para Meta Quest / Horizon OS**: detección en tiempo de ejecución para cámaras UVC externas.
- [x] **Encadenado de permiso `CAMERA` para UVC / HTC Vive Facial Tracker** en Android 10+.
- [x] **Autenticación por token en webhook Sunshine y límites de cabecera HTTP**.
- [x] **Parser de inventario dinámico TCP `3241`** (`DynamicInventoryParser.kt`).

---

## 🟢 Fase 6: Emparejamiento Zero-Trust, handoff multi-proveedor y updater en 1 clic (`v4.0.0`)

- [x] **Token `UA2:` de 6 dígitos y QR (`WanMeshCard`)** con huella TLS 1.3 fijada y regeneración en un toque.
- [x] **Handoff multi-proveedor**: `Apollo`, `Vibepollo`, `Vibeshine`, `Sunshine`, `Parsec` y `Steam Remote Play` con política por dispositivo.
- [x] **Ámbito `BindAddress`** configurable para listeners `3240` y `3242`.
- [x] **Actualizador en 1 clic desde GitHub Releases** (`AppUpdateChecker.kt`) con verificación `SHA256SUMS.txt`.
- [x] **Emparejamiento seguro mTLS 1.3/1.2 (`#48`), persistencia Auto-Share (`#19`) y diagnóstico ZIP censurado**: 112/112 pruebas unitarias en verde.
