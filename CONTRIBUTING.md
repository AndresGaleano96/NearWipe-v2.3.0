# Contribuir a NearWipe

¡Gracias por tu interés! Cualquier ayuda es bienvenida: código, traducciones,
documentación, pruebas en más dispositivos o reportes de bugs.

## Cómo reportar bugs

1. Abre un **Issue** con:
   - Modelo de móvil y versión de Android.
   - Dispositivo objetivo (tipo: dispositivo NearWipe / modelo de iPhone-iPad y modo).
   - Pasos para reproducir.
   - **Captura del registro de auditoría** (activa el interruptor *Diagnóstico*
     antes de repetir el problema: aporta el log GATT crudo).
2. No incluyas datos personales ni seriales.

## Pull Requests

1. Haz fork y crea una rama: `git checkout -b feature/mi-mejora`.
2. Mantén el estilo del proyecto (Kotlin, Compose, comentarios en español).
3. **Los tests deben seguir pasando**: `gradle :app:testDebugUnitTest` (16 tests).
   Si tocas cripto o formatos de trama, añade vectores de test nuevos
   (`tools/gen_nerd_vector.py` regenera los de SRP).
4. Actualiza `CHANGELOG.md` bajo la sección "No lanzado".
5. PRs pequeños y con un propósito claro se revisan antes.

## Reglas del proyecto

- **Sin marcas**: nada de nombres/logos de terceros (Apple, iAPro, etc.) en
  código o recursos; referencias textuales de compatibilidad son aceptables.
- **Sin backdoors ni telefonía home**: ningún componente que se comunique con
  servidores de activación o licencias. La app es 100 % local y gratuita.
- **Seguridad primero**: cualquier cambio en el protocolo debe mantener
  (o mejorar) los portones de seguridad: auditoría previa al EACS, doble
  confirmación del borrado y aviso de Bloqueo de activación.
- Licencia: al contribuir aceptas que tu código se publique bajo [MIT](LICENSE).

## Áreas donde se agradece ayuda

- 🌍 Traducciones (añadir idioma a `ui/UiStrings.kt`).
- 📱 Pruebas en más modelos de iPhone/iPad (reportar con log de diagnóstico).
- 🧪 Más vectores de test y fuzzing del codec OPACK.
- 🖥 Mejoras del simulador `tools/reference_device.py`.
- 📦 Publicación en F-Droid.
