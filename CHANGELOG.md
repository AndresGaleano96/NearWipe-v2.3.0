# Changelog

Formato basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/)
y [SemVer](https://semver.org/lang/es/).

## [2.3.0] — Rediseño visual

### Añadido
- Tema oscuro "herramienta técnica" con paleta semántica por estado
  (cian/verde/ámbar/rojo/lavanda).
- Tarjeta de estado "hero" con icono, barra de progreso y chip 🍎 para NeRD.
- **Línea de pasos del protocolo** (stepper): qué fase va en cada momento.
- Radar de escaneo v2: estela con degradado, blips por tipo con anillo pulsante.
- Barra de borrado prominente con vibración háptica.
- Icono de aplicación propio (todas las densidades).
- Diálogo de PIN con código en grande y monoespaciado.

## [2.2.0] — Soporte NeRD (iPhone/iPad en Nearby Recovery)

### Añadido
- Protocolo **NeRD** completo: detección del anuncio Apple (0x4C / 0x0F / 0x25),
  canal **L2CAP PSM 0x82**, Pair-Setup **SRP-6a** (grupo 3072 RFC 5054) con el
  código de 6 dígitos del teléfono, serialización **OPACK**, lectura de
  BasicConfig y comando **NeRDCommandEACS** con confirmación
  `NeRDStateEACSSuccess/Failed` (`ble/nerd/`).
- Portones de seguridad: re-auditoría del perfil justo antes del EACS,
  doble confirmación en la UI y aviso de que el Bloqueo de activación permanece.
- Tests `NerdProtocolTest` (OPACK + SRP) con vector generado por un servidor
  de referencia en Python (`tools/gen_nerd_vector.py`).

## [2.1.0] — Producto y auditoría

### Añadido
- Selector de idioma ES/EN al primer arranque (español por defecto).
- Radar de escaneo, interruptores "solo compatibles" y "diagnóstico".
- Historial de borrados en pantalla dedicada + **exportación CSV**.
- Ayuda integrada y pantalla "Acerca de" (100 % gratis, sin registro).
- Build **release firmado** (keystore local) y especificación formal del
  protocolo (`PROTOCOLO.md`).

## [2.0.0] — Protocolo seguro propio v2 y robustez BLE

### Añadido
- Protocolo NearWipe v2: ECDH P-256 + **PIN de 6 dígitos anti-MITM** +
  HKDF-SHA256 + ChaCha20-Poly1305, nonces contador (anti-replay).
- Cola de operaciones GATT, **fragmentación/reensamblado** según MTU,
  reintento del fallo 133, reconexión automática (3 intentos), timeouts.
- Confirmación en dos pasos del borrado (escribir BORRAR).
- Tests de cripto con vectores compartidos app ↔ referencia Python.

### Corregido
- Permisos: `neverForLocation`, pantalla de permisos paso a paso, activación
  de Bluetooth/ubicación; escaneo sin filtro (aparecían todos los BLE).
- Nombres "Desconocido": ahora se usa el nombre anunciado en el advertising.
- Handshake app ↔ dispositivo de referencia (formato de clave pública unificado).

## [1.0.0] — Prototipo inicial

- Escaneo BLE, conexión GATT, comando de borrado y registro de auditoría (Room).
