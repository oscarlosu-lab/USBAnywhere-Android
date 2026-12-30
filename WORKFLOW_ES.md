# 🔄 USBAnywhere Android — Flujo de Ingeniería y Estándares de Calidad

[🇬🇧 English](WORKFLOW.md) | **🇪🇸 Español**

> **Estándar**: Ingeniería Android Open-Source Profesional  
> **Repositorio objetivo**: `https://github.com/oscarlosu-lab/USBAnywhere-Android`  
> **Estándar de calidad**: Compilación 100 % limpia + Tests unitarios automatizados + Validación en hardware real

---

## 🔁 1. Ciclo de vida de ingeniería en 6 etapas

```mermaid
flowchart LR
    A["1. ESPECIFICAR<br><i>Diseño</i>"] --> B["2. IMPLEMENTAR<br><i>Kotlin + Compose</i>"]
    B --> C["3. CALIDAD QA<br><i>Tests y Lint</i>"]
    C --> D["4. PRUEBAS REALES<br><i>Dispositivo y ADB</i>"]
    D --> E["5. COMMIT LOCAL<br><i>Conventional Commits</i>"]
    E --> F["6. RELEASE GATE<br><i>Aprobación Humana</i>"]
```

### Etapa 1: Especificación y modelado de amenazas
- Definir los límites de cada función (Servidor vs Cliente vs Subsistema).
- Identificar restricciones de hardware: permisos OTG, Android TV sin pantalla táctil, prioridad de hilo (`THREAD_PRIORITY_URGENT_AUDIO`), consumo energético y búfers de jitter de red.
- Garantizar la alineación con la hoja de ruta comunitaria ([ROADMAP_ES.md](ROADMAP_ES.md)).

### Etapa 2: Implementación y estándares de código
- **Lenguaje**: Kotlin 2.0+ con modismos modernos (`data object`, `sealed interface`).
- **Interfaz**: Jetpack Compose Material 3 con navegación D-Pad de 10 pies enfocable en todos los controles.
- **Concurrencia**: Corrutinas estructuradas (`viewModelScope`, `Dispatchers.IO` para sockets, `Dispatchers.Default` para traducción URB).
- **Higiene de recursos USB**:
  - Cada `UsbDeviceConnection` debe reclamarse con `claimInterface(intf, true)` y liberarse en un bloque `finally` con `releaseInterface(intf)` y `close()`.
  - Cada `WakeLock` y `WifiLock` debe vincularse explícitamente al ciclo de vida con liberación garantizada.
- **Gestión de errores**:
  - **Cero excepciones desnudas**: prohibidos los bloques `catch` vacíos. Registrar o envolver siempre en estado estructurado (`Result<T>` o `TunnelState.Error`).
  - Los sockets configuran timeouts (`SO_TIMEOUT`) y `TCP_NODELAY = true` para transmisión de ultra baja latencia.

### Etapa 3: Compuertas automatizadas de calidad y pruebas
Antes de cada commit deben superarse todas las compuertas:
```powershell
# 1. Ejecutar toda la suite de tests unitarios
.\gradlew.bat test

# 2. Verificar compilación Release y lint
.\gradlew.bat assembleRelease
```
- **Gate 1 (AST / Sintaxis)**: Kotlin y XML analizados sin errores ni imports faltantes.
- **Gate 2 (Higiene y codificación)**: todos los archivos en UTF-8 sin BOM con saltos de línea LF.
- **Gate 3 (Seguridad y privacidad)**: cero secretos, tokens, contraseñas o rutas privadas.
- **Gate 4 (Tests unitarios y de protocolo)**: ejecución completa con código de salida 0.

### Etapa 4: Pruebas en vivo y validación por ADB
```powershell
# Compilar APK debug
.\gradlew.bat assembleDebug

# Instalar en dispositivo objetivo
adb install -r app\build\outputs\apk\debug\app-debug.apk

# Iniciar actividad principal
adb shell am start -n com.usbanywhere/.MainActivity
```
- Validar la interfaz:
  - Capturar evidencia: `adb exec-out screencap -p > screenshot.png`.
  - Probar navegación D-Pad para Android TV (`KEYCODE_DPAD_DOWN`, `KEYCODE_DPAD_CENTER`).
  - Verificar la persistencia del servicio en primer plano y los canales de notificación.

### Etapa 5: Commit local con Conventional Commits
- Revisar `git status -s`.
- Hacer commit descriptivo: `feat(...)`, `fix(...)`, `docs(...)`, `refactor(...)`, `test(...)`.

### Etapa 6: Compuerta de lanzamiento (Autorización humana)
- Los lanzamientos y pushes remotos requieren autorización explícita.
- Solo se publica cuando todos los hitos de la versión están verificados y documentados.

---

## 🛠️ Referencia rápida de verificación y diagnóstico

| Comando | Propósito |
|---|---|
| `.\gradlew.bat test` | Ejecutar todos los tests unitarios (protocolo, catálogo, estado, tracker) |
| `.\gradlew.bat assembleDebug` | Compilar APK debug (`app-debug.apk`) |
| `.\gradlew.bat assembleRelease` | Compilar APK release minificado (`app-release.apk`) |
| `.\gradlew.bat bundleRelease` | Compilar Google Play App Bundle (`app-release.aab`) |
| `adb devices` | Listar emuladores y dispositivos físicos activos |
| `adb logcat -s USBAnywhere:*` | Ver logs de la app en tiempo real |
| `adb exec-out screencap -p > <img.png>` | Capturar pantalla para validación visual |
