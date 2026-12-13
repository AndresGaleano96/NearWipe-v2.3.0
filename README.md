# 🛡 NearWipe

![Version](https://img.shields.io/badge/versión-2.3.0-blue) ![Platform](https://img.shields.io/badge/plataforma-Android%209%2B-green) ![License](https://img.shields.io/badge/licencia-MIT-yellow) ![CI](https://img.shields.io/badge/CI-GitHub_Actions-2088FF) ![Price](https://img.shields.io/badge/precio-GRATIS-success)

**[English version](README_EN.md)** · Documentación del protocolo: [`PROTOCOLO.md`](PROTOCOLO.md) · Historial: [`CHANGELOG.md`](CHANGELOG.md)

<p align="center"><img src="docs/banner.png" alt="NearWipe" width="640"/></p>

**NearWipe** es una app Android **original y 100 % gratuita** (sin licencias, sin registro, sin servidores) para **borrar de forma segura dispositivos cercanos por Bluetooth LE**, con registro de auditoría completo. Soporta dos protocolos:

| Perfil | Dispositivos | Protocolo |
|---|---|---|
| **NearWipe** (propio) | Cualquier dispositivo que ejecute el firmware/dispositivo de referencia (`tools/reference_device.py`) | ECDH P-256 + PIN anti-MITM + HKDF-SHA256 + ChaCha20-Poly1305, nonces contador (anti-replay) |
| **NeRD** (Apple Nearby Recovery) | **iPhones/iPads** en modo "Nearby Recovery" (pantalla de los dos teléfonos superpuestos) | SRP-6a 3072 bits con el código de 6 dígitos de la pantalla + OPACK + `NeRDCommandEACS` |

> ⚠️ **Aviso importante**: el borrado es **destructivo e irreversible**. Úsalo solo con dispositivos **de tu propiedad o con autorización expresa**. En iPhones/iPads, el **Bloqueo de activación y la cuenta Apple permanecen** tras el borrado. Este proyecto es educativo/de investigación y no está afiliado a Apple.

---

## ✨ Funciones

- 📡 **Escaneo abierto** de BLE con radar animado: los compatibles se marcan como objetivo (🛡) y los iPhones en recovery con 🍎.
- 🔐 **Seguridad seria**: PIN de emparejamiento (mitiga MITM), nonces contador, AEAD, y en NeRD: re-auditoría del perfil del teléfono **justo antes** de enviar el comando (a diferencia de las herramientas comerciales, que lo envían sin comprobar los flags).
- 🧱 **Robustez BLE**: cola GATT (una operación en vuelo), fragmentación/reensamblado según MTU, reintento del fallo 133, reconexión automática (3 intentos), timeouts con mensajes claros.
- 🧭 **UX guiada**: pantalla de permisos paso a paso, línea de pasos del protocolo (stepper), doble confirmación del borrado (escribir BORRAR), ayuda integrada en ES/EN.
- 📋 **Auditoría**: registro persistente (Room), historial de borrados y **exportación CSV**.
- 🔍 **Modo diagnóstico**: log GATT crudo (MTU, servicios, tramas TX/RX, status codes).
- 🆓 **Gratis para siempre**: sin activación, sin serial, sin "registration code".

## 📱 Instalar

Descarga el APK de la sección **[Releases](../../releases)** de este repositorio (`nearwipe-vX.Y.Z-release.apk`), pásalo al móvil y ábrelo (Android 9+; se pedirá instalar de origen desconocido).

> El emulador no sirve: necesitas un móvil **físico** con Bluetooth.

## 🚀 Uso rápido

### Con el dispositivo de referencia (protocolo NearWipe)
1. En un portátil con Bluetooth: `pip install bleak cryptography` y `python3 tools/reference_device.py` → anuncia **NW-Ref** y muestra un **PIN** en consola.
2. App: **Escanear** → toca **NW-Ref** → introduce el PIN → **Listo** → **BORRAR DISPOSITIVO** → confirma escribiendo `BORRAR`.

### Con un iPhone/iPad en recovery (protocolo NeRD)
1. Pon el iPhone en modo Nearby Recovery:
   - **Vía pantalla de bloqueo**: sin red (modo avión), deja la pantalla de bloqueo hasta que ofrezca **"Borrar iPhone"**; o
   - **Vía recovery clásico**: en la pantalla del cable+ordenador, pulsa el **botón lateral ~10 veces** hasta ver **dos teléfonos superpuestos**.
2. App: **Escanear** → aparecerá con el badge **🍎 iPhone/iPad en recovery** → **Conectar y emparejar**.
3. El iPhone mostrará un **código de 6 dígitos**: escríbelo en la app (caduca rápido).
4. Al llegar a **Listo**, pulsa **BORRAR DISPOSITIVO** y confirma. El iPhone reportará el resultado y se reiniciará borrándose.

## 🛠 Compilar desde el código fuente

Requisitos: **JDK 17**, **Android SDK** (platform 34, build-tools 34.0.0) y **Gradle 8.9**.

```bash
# debug (no requiere keystore)
gradle :app:assembleDebug

# tests (cripto de ambos protocolos: 16 tests)
gradle :app:testDebugUnitTest

# release firmado (genera primero tu keystore)
keytool -genkeypair -v -keystore app/keystore/nearwipe-release.jks \
  -alias nearwipe -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass TU_CLAVE -keypass TU_CLAVE -dname "CN=NearWipe"
gradle :app:assembleRelease
```

En CI: el workflow [`.github/workflows/build.yml`](.github/workflows/build.yml) compila y ejecuta los tests en cada push y sube el APK como artefacto.

## 🧪 Estructura del proyecto

```
app/src/main/java/com/nearwipe/app/
├── ble/
│   ├── GattContract.kt        # contrato GATT del protocolo propio
│   ├── SecureSession.kt       # ECDH + PIN + HKDF + ChaCha20-Poly1305 + anti-replay
│   ├── BleController.kt       # escaneo + GATT robusto (cola, fragmentación, reintentos)
│   ├── ScanResultModel.kt     # modelo de dispositivos detectados
│   └── nerd/                  # ★ protocolo NeRD (iPhone/iPad Nearby Recovery)
│       ├── OpackCodec.kt      #   serialización binaria OPACK de Apple
│       ├── Srp6a.kt           #   SRP-6a 3072 + HKDF-SHA512 + AEAD
│       ├── NerdFraming.kt     #   tramas [tipo:1][len:3] + nonces LE por dirección
│       ├── NerdSession.kt     #   Pair-Setup M1..M4 + BasicConfig + EACS
│       └── NerdController.kt  #   detección del anuncio Apple + L2CAP PSM 0x82
├── data/                      # Room: registro de auditoría
└── ui/                        # Compose: tema, pantallas, permisos, i18n ES/EN
tools/
├── reference_device.py        # dispositivo de referencia BLE (protocolo NearWipe)
└── gen_nerd_vector.py         # genera vectores de test SRP (servidor Python)
app/src/test/                  # 16 tests: cripto de ambos protocolos
```

## 📐 Documentación técnica

- **[PROTOCOLO.md](PROTOCOLO.md)** — especificación completa: formato de tramas, handshake, claves, comandos y el anexo NeRD (UUIDs, PSM, SRP, OPACK, EACS).
- **[CHANGELOG.md](CHANGELOG.md)** — evolución de la app versión a versión.

## 🤝 Contribuir

Consulta [`CONTRIBUTING.md`](CONTRIBUTING.md). Ideas de contribución buscadas: más idiomas, pruebas en más modelos de iPhone/iPad, mejoras del simulador de referencia, F-Droid.

## 🔒 Seguridad

Reporta vulnerabilidades según [`SECURITY.md`](SECURITY.md) (no abras issues públicas para fallos de seguridad).

## ⚖️ Licencia y aviso legal

[MIT](LICENSE) con nota adicional: herramienta destinada a dispositivos propios o autorizados; los autores no se responsabilizan de usos indebidos ni de pérdida de datos. No afiliado a Apple.

## 🙏 Créditos

- Investigación open source que documentó el protocolo NeRD y lo verificó contra hardware real: **[rhcp011235/erase-tool](https://github.com/rhcp011235/erase-tool)** — nuestra implementación en Kotlin es propia, escrita desde su especificación (el repo original no incluye licencia, por eso no se copió su código).
- Las fórmulas SRP-6a provienen del estándar público **RFC 5054**.
- Comunidad Android/AOSP y Jetpack Compose.
