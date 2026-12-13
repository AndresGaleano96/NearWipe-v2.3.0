# Notas de la release v2.3.0

**Nombre sugerido del release (tag):** `v2.3.0`
**Título:** NearWipe v2.3.0 — NeRD (iPhone/iPad) + rediseño visual

## Qué incluye

### 🍎 Soporte NeRD: borrar iPhones/iPads en "Nearby Recovery"
- Detección automática del anuncio Apple (badge 🍎 en la lista).
- Emparejamiento con el **código de 6 dígitos** que muestra el propio teléfono
  (SRP-6a 3072 bits + OPACK, especificación documentada por la investigación
  open source [rhcp011235/erase-tool](https://github.com/rhcp011235/erase-tool)).
- Comando de borrado **EACS** con re-auditoría previa del perfil del teléfono
  y doble confirmación en la app (los tools comerciales lo envían sin
  comprobar los flags del dispositivo; NearWipe no).
- Aviso permanente: el **Bloqueo de activación** permanece tras el borrado.

### 🎨 Rediseño visual completo
- Tema oscuro técnico con colores por estado, tarjeta de estado hero con
  **línea de pasos del protocolo**, radar con estela y blips por tipo,
  botón de borrado con vibración, icono de app propio.

### 🔐 Protocolo propio NearWipe (para dispositivos compatibles)
- ECDH P-256 + PIN anti-MITM + ChaCha20-Poly1305 + anti-replay.
- Robustez: cola GATT, fragmentación por MTU, reintento 133, reconexión automática.

### 📋 Auditoría y utilidades
- Historial de borrados + exportación CSV, modo diagnóstico (log GATT crudo),
  ayuda integrada ES/EN, tests de cripto (16/16).

## Artefactos

| Archivo | Descripción |
|---|---|
| `nearwipe-v2.3-release.apk` | Recomendado: firmado, optimizado (Android 9+) |
| `nearwipe-v2.3-debug.apk` | Debug con logs más detallados |

## Instalación

Descarga el APK → ábrelo en el móvil → acepta "instalar de origen desconocido".
Necesita un móvil **físico** (el emulador no tiene BLE).

## Verificación de firma

El APK release está firmado con el keystore del proyecto; el SHA-256 de la
firma se publica en cada release (pestaña *Artifacts* / `keytool -printcert -jarfile nearwipe-v2.3-release.apk`).

---

## Comandos para publicar (para el mantenedor)

```bash
# Subir el repositorio
git init && git add . && git commit -m "NearWipe v2.3.0"
git branch -M main
git remote add origin git@github.com:TU_USUARIO/nearwipe.git
git push -u origin main

# Crear el release con los APKs
gh release create v2.3.0 nearwipe-v2.3-release.apk nearwipe-v2.3-debug.apk \
  --title "NearWipe v2.3.0" --notes-file RELEASE_NOTES.md
```
