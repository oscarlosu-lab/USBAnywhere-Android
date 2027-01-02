# 🌐 USBAnywhere Android — La Alternativa Libre y Gratuita a VirtualHere para Android y Android TV

🌐 **Idioma / Language:** [English](README.md) | **Español**

**v4.0.1** | **Parte del [Ecosistema USBAnywhere](https://github.com/oscarlosu-lab/USBAnywhere)**  
[🌍 Web Oficial](https://oscarlosu-lab.github.io/USBAnywhere/) | [📦 Releases y APK](https://github.com/oscarlosu-lab/USBAnywhere-Android/releases/latest) | [🔗 USBAnywhere Cliente Windows](https://github.com/oscarlosu-lab/USBAnywhere) | [🖥️ USBAnywhere Servidor Windows](https://github.com/oscarlosu-lab/USBAnywhere-Server) | [💬 Comunidad Reddit](https://www.reddit.com/r/UsbAnywhere/) | [☀️ Guía Sunshine & Moonlight](docs/SUNSHINE_MOONLIGHT_INTEGRATION_ES.md) | [📖 Roadmap Estratégico](ROADMAP.md) | [🔄 Workflow de Ingeniería](WORKFLOW.md)

> [!CAUTION]
> **Aviso de Seguridad — Solo Descargas Oficiales:** Las versiones oficiales se distribuyen **exclusivamente** a través de [oscarlosu-lab/USBAnywhere/releases](https://github.com/oscarlosu-lab/USBAnywhere/releases), [oscarlosu-lab/USBAnywhere-Server/releases](https://github.com/oscarlosu-lab/USBAnywhere-Server/releases), [oscarlosu-lab/USBAnywhere-Android/releases](https://github.com/oscarlosu-lab/USBAnywhere-Android/releases), [oscarlosu-lab/USBAnywhere-Downloads](https://github.com/oscarlosu-lab/USBAnywhere-Downloads) y [oscarlosu-lab/SnakeUSBIP/releases](https://github.com/oscarlosu-lab/SnakeUSBIP/releases). **No** descargues archivos desde espejos de terceros ni clones de suplantación (como `kingakov2908/USBAnywhere`, `kingakov2908.github.io`, `Sabinsuborderhyperoartia354/USBAnywhere-Android` o `sabinsuborderhyperoartia354.github.io`). Verifica siempre las sumas SHA-256.

[![Android CI](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/ci.yml)
[![CodeQL SAST](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/codeql.yml)
[![Gitleaks Secret Scan](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/security.yml/badge.svg?branch=main)](https://github.com/oscarlosu-lab/USBAnywhere-Android/actions/workflows/security.yml)
[![Latest Release](https://img.shields.io/github/v/release/oscarlosu-lab/USBAnywhere-Android?style=flat-square&logo=github&color=0ea5e9)](https://github.com/oscarlosu-lab/USBAnywhere-Android/releases/latest)
[![Suite Downloads](https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/oscarlosu-lab/oscarlosu-lab/main/badges/usbanywhere-suite.json&style=flat-square&logo=github&label=Descargas%20Suite)](https://github.com/oscarlosu-lab/USBAnywhere/releases)
[![Android Downloads](https://img.shields.io/github/downloads/oscarlosu-lab/USBAnywhere-Android/total?style=flat-square&logo=github&color=blue&label=Descargas%20Android)](https://github.com/oscarlosu-lab/USBAnywhere-Android/releases)
[![Mirror Downloads](https://img.shields.io/github/downloads/oscarlosu-lab/USBAnywhere-Downloads/total?style=flat-square&logo=github&color=0ea5e9&label=Descargas%20Mirror)](https://github.com/oscarlosu-lab/USBAnywhere-Downloads/releases)
[![Last Commit](https://img.shields.io/github/last-commit/oscarlosu-lab/USBAnywhere-Android?style=flat-square&color=10b981)](https://github.com/oscarlosu-lab/USBAnywhere-Android/commits/main)
[![Security Policy](https://img.shields.io/badge/Security-Policy%20%26%20Zero--Root-10b981?style=flat-square&logo=shield&logoColor=white)](SECURITY.md)
[![GitHub Stars](https://img.shields.io/github/stars/oscarlosu-lab/USBAnywhere-Android?style=flat-square&logo=github&color=yellow)](https://github.com/oscarlosu-lab/USBAnywhere-Android/stargazers)
[![Web Oficial](https://img.shields.io/badge/Web-USBAnywhere-06B6D4?style=flat-square&logo=googlechrome&logoColor=white)](https://oscarlosu-lab.github.io/USBAnywhere/)
[![Comunidad Reddit](https://img.shields.io/badge/Reddit-r%2FUsbAnywhere-FF4500?style=flat-square&logo=reddit&logoColor=white)](https://www.reddit.com/r/UsbAnywhere/)
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Apoyar%20Proyecto-FF5E5B?style=flat-square&logo=ko-fi&logoColor=white)](https://ko-fi.com/oscarlosu)
[![Plataforma](https://img.shields.io/badge/Plataforma-Android%208.0%2B%20(API%2026%2B)-green.svg)](https://developer.android.com)
[![Android TV](https://img.shields.io/badge/Android%20TV-Leanback%20Soportado-blue.svg)](https://developer.android.com/tv)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20Material%203-purple.svg)](https://developer.android.com/jetpack/compose)
[![Protocolo](https://img.shields.io/badge/Protocolo-USB%2FIP%20(Borrador%20RFC)-orange.svg)](https://docs.kernel.org/usb/usbip_protocol.html)
[![Licencia](https://img.shields.io/badge/Licencia-GPL--3.0-red.svg)](LICENSE)
[![Pruebas](https://img.shields.io/badge/Pruebas-102%2F102%20Superadas-brightgreen.svg)]()
[![Tamaño APK](https://img.shields.io/badge/Tamaño%20APK-2.07%20MB%20(90%25%20Reducido)-success.svg)]()

> **¿Por qué conformarte con 1 dispositivo en la edición gratuita o pagar 49,00 $ por servidor?**  
> **USBAnywhere Android** es el motor USB-over-IP libre y definitivo para móviles, tablets y **Android TV / Google TV (Nvidia Shield)**. Se integra de forma nativa en la **Suite USBAnywhere**, permitiendo tunelizar periféricos USB sin coste alguno entre tu salón y PCs gaming remotos con Sunshine/Moonlight o el cliente Windows de USBAnywhere.

---

## ⚔️ ¿Por qué elegir USBAnywhere frente a VirtualHere?

| Característica | **USBAnywhere Android** | **VirtualHere Android** |
| :--- | :---: | :---: |
| **Precio y Licencia** | **100% Gratis y Código Abierto (GPLv3)** | 💰 49,00 USD / servidor (atado al hardware) |
| **Dispositivos Simultáneos** | **♾️ Ilimitados** | ⚠️ Solo 1 dispositivo en versión de prueba |
| **Requisito de Root** | 🛡️ **Cero Root Requerido** (mediación en espacio de usuario OTG) | ⚠️ Driver genérico |
| **Integración con Sunshine & Moonlight** | ⚡ **Webhook integrado (Puerto 3242) + Auto-Handoff** | ❌ Scripts batch complejos y desconexiones |
| **Conmutador Rápido de Mando** | 🎮 **`Guide + Select` (2.5s)** alterna TV / PC | ❌ Inexistente |
| **DualSense & Sim Racing** | 🏎️ **Búfer de hápticos dedicado & FFB Jitter-Guard** | ⚠️ Caídas de paquetes y temblores de volante |
| **Interfaz 10-Foot para Android TV** | 📺 **Foco D-Pad interactivo & Banner Leanback** | 🕰️ Interfaz clásica de teléfono |
| **Seguridad WAN & Privacidad** | 🔒 **TLS mutuo 1.3/1.2 (Puerto 3243), Tailscale y WireGuard** | ❌ Reenvío de puertos manual sin cifrar |
| **Tamaño del Paquete** | 🚀 **APK de 2.07 MB** (Incluye catálogo de 20.5K dispositivos) | ~6 MB |

---

## 🌐 La Tríada USBAnywhere: Sinergia Multiplataforma

```mermaid
flowchart LR
    subgraph Salon ["🛋️ Salón (Android TV / Nvidia Shield)"]
        ATV["<b>USBAnywhere Android</b><br><i>(Servidor Rootless / Cliente)</i>"]
        GP["🎮 Gamepad / Volante Sim / Hotas"]
        DAC["🎧 DAC USB / Micrófono"]
        GP --> ATV
        DAC --> ATV
    end

    subgraph Red ["🌐 Red de Baja Latencia (LAN / Tailscale VPN)"]
        direction TB
        NET["Puerto TCP 3240 (USB/IP)<br>Puerto HTTP 3242 (Webhook Sunshine)<br>Descubrimiento mDNS (_usbanywhere._tcp)"]
    end

    subgraph PCGaming ["🖥️ Habitación Gaming / Host Cloud"]
        WIN_C["<b>USBAnywhere Windows Client</b><br><i>(Driver WHQL + Motor WSK)</i>"]
        WIN_S["<b>USBAnywhere Windows Server</b><br><i>(GUI para usbipd-win)</i>"]
        SUN["☀️ Servidor de Streaming Sunshine"]
    end

    ATV <==> Red
    Red <==> WIN_C
    Red <==> WIN_S
    Red <==> SUN
```

1. **Android como Servidor USB de Salón**: Conecta volantes de carreras (Logitech G29, Fanatec, Thrustmaster), joysticks HOTAS o mandos DualSense a tu Nvidia Shield o Android TV box. Transmite el juego con Sunshine/Moonlight mientras el [Cliente Windows de USBAnywhere](https://github.com/oscarlosu-lab/USBAnywhere) recibe los paquetes USB nativos con force feedback completo y gatillos adaptativos.
2. **Android como Cliente para Periféricos Remotos**: Usa **mandos, ratones y teclados HID** remotos en vivo dentro de la app (con comando `adb` opcional una vez por reinicio desde un PC o acceso root para usarlos en todo Android), enlaza **adaptadores serie USB** (`CDC-ACM`, `CH340`, `CP210x`, `FTDI`) mediante puente TCP local en `127.0.0.1` para impresoras 3D/CNC y envía trabajos a **impresoras USB RAW** por `127.0.0.1`. El resto de clases USB (cámaras, almacenamiento, audio, SDR, etc.) no pueden exponerse a otras apps de Android sin root: para esos dispositivos usa Windows o Linux.
3. **Sinergia con Sunshine**: Sunshine dispara `POST /api/stream/start` al iniciar la partida y `POST /api/stream/stop` al cerrar el juego, transfiriendo el control del gamepad entre la tele y el PC de forma 100% transparente.

### 🔗 Componentes del Ecosistema USBAnywhere

| Componente | Plataforma / Rol | Descripción |
|---|---|---|
| **[USBAnywhere Cliente](https://github.com/oscarlosu-lab/USBAnywhere)** | 🖥️ Windows 10/11 (x64 / ARM64) | Conecta dispositivos USB remotos con drivers WHQL y motor WSK |
| **[USBAnywhere Servidor](https://github.com/oscarlosu-lab/USBAnywhere-Server)** | 🌐 Windows 10/11 (.NET 9.0) | Comparte periféricos USB locales por red con GUI y Auto-Bind |
| **[USBAnywhere Android](https://github.com/oscarlosu-lab/USBAnywhere-Android)** | 📱 Android y Android TV | Servidor USB/IP rootless, integración Sunshine y hápticos DualSense |
| **[Web Oficial](https://oscarlosu-lab.github.io/USBAnywhere/)** | 🌍 Portal Web | Guías interactivas, documentación y centro de descargas |
| **[Comunidad Reddit](https://www.reddit.com/r/UsbAnywhere/)** | 💬 r/UsbAnywhere | Soporte, debates, configuraciones de la comunidad y anuncios |
| **[Apoyar en Ko-fi](https://ko-fi.com/oscarlosu)** | ☕ Comunidad | Apoya el hosting, pruebas de hardware y desarrollo libre |
| **[Descargas y Mirrors](https://github.com/oscarlosu-lab/USBAnywhere-Downloads)** | 📦 Archivo Backup | Mirror de distribución centralizado y verificación de checksums |

---

## ⚡ Capacidades Principales

### 🔌 Servidor USB/IP Rootless (Puerto 3240)
- **Cero Root Requerido**: Funciona en espacio de usuario con `android.hardware.usb.UsbManager` (`UsbDeviceConnection`, `controlTransfer`, `bulkTransfer`).
- Comparte mandos, volantes, impresoras 3D y webcams conectadas por USB-OTG o hubs USB-C.
- Servicio en primer plano con `WakeLock` y `WifiLock` de alto rendimiento para evitar reposo por ahorro de batería.

### 🎮 Sinergia Gaming y Motor de Sondeo Esports

### 📱 Ejecución en Segundo Plano y Juegos Móviles
- **Persistencia mediante Foreground Service**:
  - Se ejecuta como un servicio en primer plano persistente (`UsbIpServerService`) con `android:foregroundServiceType="connectedDevice"`.
  - Mantiene un `WakeLock` de CPU y un `WifiLock` de alto rendimiento (`WIFI_MODE_FULL_HIGH_PERF`), garantizando que Android nunca mate el servidor ni reduzca las frecuencias mientras juegas en el móvil o alternas entre aplicaciones.
  - Notificación informativa permanente en la barra de estado con métricas de conexión en tiempo real.

### 🎮 HUD Visual Esports y Simulador
- **Auto-Handoff Sunshine & Atajo de Mando**:
  - Microservidor HTTP integrado (Puerto 3242) para comandos `do` y `undo` de Sunshine.
  - Atajo de mando (`Guide + Select` durante 2.5s) para alternar el control entre Android TV y el PC remoto.
- **Motor Sony DualSense**:
  - Búfer de audio isócrono circular que previene micro-cortes y artefactos en vibración háptica y gatillos adaptativos sobre Wi-Fi.
- **Jitter-Guard para Sim Racing y HOTAS**:
  - Ordenación monotónica de secuencias y descarte de paquetes obsoletos para evitar sacudidas bruscas de Force Feedback (FFB).
- **Asignación Fija de Slots Multijugador (P1-P4)**:
  - Reserva fija de ranuras ligada a la topología física del puerto USB; los mandos no intercambian número de jugador al suspenderse.
- **HUD Visual Esports**:
  - Frecuencímetro en vivo en **Hz**, límites mín/máx, jitter ($\sigma$ en ms), punto de mira analógico y simulador sintético a 1000/8000 Hz.

### 🔒 Seguridad WAN Zero-Trust & Puente de Audio
- **Detección Nativa de Tailscale y WireGuard**:
  - Detección automática de rangos CGNAT (`100.64.0.0/10`) y adaptadores VPN.
  - Generador de tokens compactos (`UA1:...`) y renderizador de códigos QR Cyber 25x25 directamente en Jetpack Compose sin librerías externas.
- **Conexión Directa WAN Mesh & TLS 1.3**:
  - Negociación USB/IP estándar compatible con el borrador RFC sobre túneles seguros (Tailscale/WireGuard) sin fricción de PIN.
- **Puente de Audio USB UAC2 & Micrófono**:
  - Puente estéreo PCM a 48 kHz / 16 bits con latencia seleccionable: **2ms** (Esports en LAN), **4ms** (Wi-Fi), **8ms** (Internet WAN).

### 📺 Interfaz 10-Foot para Android TV y Google TV
- Banner Leanback oficial de alto contraste (`tv_banner.xml`).
- Declaración de pantalla no táctil (`android.hardware.touchscreen=false`) cumpliendo normativas de Google Play para TV.
- Navegación D-Pad con mando a distancia y resplandor `NeonCyan` en elementos enfocados.

### 🗄️ Base de Datos de 20,551 Dispositivos Integrada
- Catálogo SQLite offline con 3,427 fabricantes y 20,551 productos oficiales USB-IF.
- Clasificación semántica automática: 🎮 Gamepad, 🏎️ Volante, 🖱️ Ratón, ⌨️ Teclado, 📷 Cámara, 🖨️ Impresora 3D, 🎧 Audio, 💾 Almacenamiento, 🔌 Genérico.

### 🛡️ Política de No Intrusión (Opt-In Estricto)
- Receptores de arranque (`BootCompletedReceiver`) y conexión USB (`UsbAttachedReceiver`) desactivados por defecto en el Manifest (`android:enabled="false"`).
- Activación dinámica mediante `PackageManager.setComponentEnabledSetting` solo cuando el usuario lo habilita voluntariamente en Ajustes.

---

---

## 📱 Navegación y Arquitectura de la Aplicación

La interfaz de usuario está desarrollada íntegramente en **Jetpack Compose Material 3** con foco interactivo D-Pad de alto contraste para Android TV / Google TV:

| Pestaña | Icono | Propósito |
|---|:---:|---|
| **Servidor** | 🔌 | Control del servidor USB/IP rootless con un toque, detección OTG en tiempo real y tarjeta principal de estado. |
| **Cliente** | 💻 | Auto-descubrimiento (escaneo TCP 3240, UDP 3241 y mDNS), conexión manual por IP, entrada HID remota en vivo (más modo global opcional por `adb`/root), puente TCP local `127.0.0.1` para serie (`CDC-ACM`/`CH340`/`CP210x`/`FTDI`) e impresoras RAW, y aviso claro para clases no soportadas. |
| **Gamepad** | 🎮 | Monitor de sondeo en vivo (Hz, jitter, mín/máx), simulador a 1000/8000 Hz, alternancia Sunshine y slots multijugador fijos. |
| **Ajustes** | ⚙️ | Optimización de baja latencia (`TCP_NODELAY`, búfers circulares), arranque opcional en inicio/USB, modo kiosco y puertos (:3240, :3242). |

## 📁 Estructura del Código Fuente

```text
app/src/main/
├── AndroidManifest.xml                  # Leanback, Non-Touch, USB Host, Foreground Service
├── assets/
│   └── usb_catalog.db                   # Base SQLite (3.427 fabricantes, 20.551 productos)
├── java/com/usbanywhere/
│   ├── MainActivity.kt                  # Host Compose edge-to-edge y control D-Pad
│   ├── audio/                           # Puente de audio UAC2 y búfer de jitter
│   ├── catalog/                         # Motor semántico de clasificación (SQLite)
│   ├── client/                          # Cliente USB/IP (mDNS, UDP, roaming)
│   ├── data/                            # Preferencias persistentes y modelos USB
│   ├── gamepad/                         # Motor de pruebas y polling rate de gamepads
│   ├── gaming/sunshine/                 # Webhook Sunshine (puerto 3242) y handoff
│   ├── network/wan/                     # Tailscale/WireGuard WAN y QR
│   ├── protocol/                        # Protocolo binario USB/IP estándar (RFC)
│   ├── receiver/                        # Receptores opt-in de arranque y USB
│   ├── security/                        # Fábrica TLS 1.3/1.2 y emparejamiento mTLS
│   ├── server/                          # Servidor USB/IP sin root (puerto 3240)
│   └── ui/                              # Jetpack Compose Material 3 (tema Cyber Neon)
└── res/drawable/
    └── tv_banner.xml                    # Banner Leanback 320x180 dp para Android TV
```

---

## 🛠️ Compilación y Verificación

### Requisitos previos
- **JDK**: JDK 17+ o JDK 21 (Microsoft Hotspot)
- **Android SDK**: Build Tools 35.0.0+, Platform API 35/36
- **Gradle**: 8.9+ (wrapper incluido)

### Comandos de compilación
```powershell
# 1. Ejecutar suite de pruebas unitarias (112 pruebas)
.\gradlew.bat test

# 2. Compilar APK Release minificado y firmado
.\gradlew.bat assembleRelease

# 3. Compilar Google Play App Bundle
.\gradlew.bat bundleRelease
```

### Pruebas automatizadas y compuerta de calidad
```powershell
# Ejecutar suite completa de pruebas unitarias (112 pruebas)
.\gradlew.bat test
```

---

## 🆕 Novedades en v4.0.1

- 🎬 **Las políticas por dispositivo ya se aplican**: **Solo transmisión** y las demás deciden qué dispositivos pueden ver y usar los clientes. Todos empiezan en **Siempre PC**, así que nada cambia si no eliges otra.
- 🔐 **Permiso USB al arrancar (`#20`)**: Android pide el permiso en cuanto arranca el servidor, para los dispositivos que ya habías elegido compartir.
- 📶 **Los chips internos siguen siendo privados**: El Bluetooth y el wifi internos del aparato no se comparten salvo que tú lo elijas.
- 🔔 **Aviso de actualización**: Un aviso te informa de las versiones nuevas, con opción de posponer 24 horas o saltar la versión.

> 📜 Historial completo de versiones anteriores: [CHANGELOG.md](CHANGELOG.md).

---


## 📸 Capturas Reales (v4.0.0)

| Servidor USB Android | Emparejamiento mTLS 1.3 | Modo Esports 8000 Hz |
|---|---|---|
| ![USBAnywhere Android v4.0.0](docs/assets/captures/capture_01_android_server.png) | ![USBAnywhere Android v4.0.0 mTLS](docs/assets/captures/capture_02_android_mtls.png) | ![USBAnywhere Android v4.0.0 Esports](docs/assets/captures/capture_03_android_esports.png) |

> **Novedades clave en v4.0.0**: Emparejamiento seguro mTLS 1.3/1.2 (puerto 3243), persistencia de Auto-Compartir tras reconexiones y protección BIND/UNBIND remota (#19), modo Esports 8000 Hz, 15 idiomas y diagnóstico ZIP completamente censurado.

## 🙏 Créditos

- **[@MoisQT](https://github.com/MoisQT)** — Corrección de persistencia de Auto-Share ante `BIND`/`UNBIND` USB/IP y tests de regresión (`#19`); petición del permiso USB al arrancar el servidor (`#20`).
- **[@Syntax-Read3r](https://github.com/Syntax-Read3r)** — Inspiración para el flujo de emparejamiento seguro por TLS mutuo (`#48`), sondas TCP keepalive nativas, revisión inicial `bcdDevice` en el listado y controles opcionales de compartición extendida en segundo plano.
- **[@DaydreamerPP](https://github.com/DaydreamerPP)** — Inspiración para el filtro persistente `device_filter.xml` (`DaydreamerPP/USBAnywhere-Android@bf9f0a8c`: FTDI/Digilent SMT2, ASIX AX88179 y Xilinx Platform Cable II).
- Comunidad **r/UsbAnywhere** — Pruebas en hardware real, comentarios y reportes en Android, Android TV y Meta Quest.

---

## 🔒 Política de Seguridad y Contribuciones

Este repositorio sigue las directivas estrictas de seguridad y calidad de código. Se admiten contribuciones, auditorías de seguridad y reportes de incidencias a través de Pull Requests e Issues en GitHub.

---

## 📄 Licencia

Este proyecto está bajo la licencia **GNU General Public License v3.0 (GPLv3)**.

> **USBAnywhere Android es 100% software libre y código abierto.** Eres libre de ejecutar, estudiar, compartir y modificar el software bajo los términos de la Licencia Pública General de GNU publicada por la Free Software Foundation. **El copyleft de GPLv3 prohíbe la reutilización comercial propietaria de código cerrado** y exige conservar todos los avisos de copyright con atribución visible a **oscarlosu-lab** (`https://github.com/oscarlosu-lab`) ante cualquier reutilización total o parcial.

Consulta el archivo [LICENSE](LICENSE) para ver el texto completo de la licencia.
