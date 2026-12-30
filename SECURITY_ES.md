# Política de Seguridad — USBAnywhere Android

🌐 **Idioma / Language:** [English](SECURITY.md) | **Español**

## Versiones Soportadas

| Versión | Soportada | Estado |
| --- | --- | --- |
| 4.0.0 | Sí | Última versión estable |
| 3.5.x | Sí | Estable activa |
| < 3.5 | No | Sin soporte |

## Modelo de Seguridad
- **Componentes No Intrusivos**: `BootCompletedReceiver` y `UsbAttachedReceiver` están desactivados por defecto y solo se activan si el usuario lo elige.
- **Mediación OTG sin Root**: Usa los permisos estándar de espacio de usuario de Android `UsbManager` (con control en tiempo de ejecución de `horizonos.permission.USB_CAMERA` en Meta Quest / Horizon OS y de `CAMERA` en Android 10+ para dispositivos UVC `USB_CLASS_VIDEO`).
- **Emparejamiento Seguro TLS Mutuo 1.3 / 1.2 (`v4.0.0`, TCP `3243`)**: Identidad ECDSA P-256 en `AndroidKeyStore` con certificado hoja X.509v3 en Kotlin puro, pinning estricto SHA-256 de clientes (`needClientAuth = true`), modo opcional **Solo seguro (`mTLS · 3243`)** que desactiva TCP `3240`/`3241`/mDNS en claro, y desconexión inmediata del socket al revocar un PC o rotar la clave.
- **Validación de `busId` en el Plano de Control y Bloqueo de Emparejamiento (`v4.0.0`)**: `UsbIpServerService` aplica una validación estricta del formato de `busId` (`^\d+-[\d.]+$`) en `BIND`/`UNBIND`, bloqueo de 5 minutos de TTL / 5 intentos en los códigos `PAIR` de 6 dígitos y TLS con certificado fijado.
- **Endurecimiento del Webhook de Sunshine (`v4.0.0+`)**: `SunshineHandoffServer` impone límites estrictos al tamaño de las cabeceras HTTP y autenticación opcional por token (`X-USBAnywhere-Token` / `Authorization: Bearer`) en el puerto `3242`.
- **Copia de Seguridad Desactivada / Endurecida**: Las preferencias sensibles en tiempo de ejecución se excluyen de la copia de seguridad en la nube.

## Notificar una Vulnerabilidad
Notifica las vulnerabilidades de forma privada mediante [GitHub Security Advisories](https://github.com/oscarlosu-lab/USBAnywhere-Android/security/advisories/new) en lugar de abrir una issue pública.
