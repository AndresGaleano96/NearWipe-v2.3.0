# NearWipe — Especificación del protocolo BLE (v2)

Diseño **original** (no derivado de la app analizada, HomeKit/HAP ni otros).
Cualquier firmware que implemente esta spec será compatible con la app NearWipe.

## 1. Identificadores

| Elemento | Valor |
|---|---|
| Servicio GATT | `A1B2C3D4-0000-1000-8000-00805F9B34FB` |
| Característica de control | `A1B2C3D5-0000-1000-8000-00805F9B34FB` (write + notify + read) |
| CCCD | `00002902-0000-1000-8000-00805F9B34FB` |
| Nombre anunciado | prefijo recomendado `NW` (p. ej. `NW-Ref`) |
| MTU negociado | 517 |

El dispositivo debe anunciar el SERVICE_UUID en su paquete de advertising.

## 2. Formato de trama

Todas las tramas viajan por la característica de control, en ambos sentidos:

```
[magic:2 = 0x4E57 ("NW")][version:1 = 0x02][type:1][length:2 BE][nonce:12][body:length]
```

- Cabecera fija: 18 bytes con el nonce incluido.
- Si la MTU no alcanza para una trama completa, el emisor la **fragmenta** en
  escrituras de (MTU − 3) bytes; el receptor **reensambla** usando `length`.

### Tipos de trama

| type | Nombre | Cifrado | Sentido |
|---|---|---|---|
| 0x01 | HELLO | no | reservado |
| 0x02 | PUBLIC_KEY | no | ambos (handshake) |
| 0x03 | ERASE_REQ | sí | central → dispositivo |
| 0x04 | ERASE_ACK | sí | dispositivo → central |
| 0x05 | STATUS | sí | dispositivo → central |
| 0x06 | ERROR | sí | dispositivo → central |

## 3. Emparejamiento (handshake)

1. El central conecta, negocia MTU y habilita notificaciones (CCCD).
2. El central envía `PUBLIC_KEY` con su clave pública EC P-256 como **punto crudo
   sin comprimir** X9.62: `0x04 ‖ X(32 B) ‖ Y(32 B)` = 65 bytes.
3. El dispositivo muestra un **PIN de 6 dígitos** al usuario (pantalla o consola).
4. El dispositivo responde con su `PUBLIC_KEY` (mismo formato, 65 B).
5. Ambos derivan la clave de sesión:
   ```
   shared = ECDH(priv_local, pub_peer)            # X coordinate, 32 B
   info   = "NearWipe-session-key-v1:" ‖ PIN_ASCII
   sessionKey = HKDF-SHA256(ikm=shared, salt="NearWipe-v1-salt", info, L=32)
   ```
   El PIN se mezcla en `info` → un atacante activo (MITM) sin el PIN deriva otra
   clave y el primer comando cifrado no se descifra en el receptor.
6. La sesión queda lista (`READY`). Si el receptor no puede descifrar, responde
   `ERROR` con texto explicativo (el emisor con PIN erróneo no podrá leerlo).

## 4. Cifrado y anti-replay

- Algoritmo: **ChaCha20-Poly1305** (AEAD), texto asociado vacío.
- Nonce de 12 B = `prefijo_aleatorio_sesión(4 B) ‖ contador(8 B BE)`.
- Cada emisión cifrada incrementa el contador propio; el **receptor** guarda el
  último contador aceptado por dirección y **rechaza** (`replay`) toda trama con
  contador ≤ al último visto.
- Los nonces de tramas en claro (PUBLIC_KEY) van a cero y no cuentan.

## 5. Comandos

### ERASE_REQ (0x03)
- body: `[0x01]` (CMD_ERASE).

### ERASE_ACK (0x04)
- body vacío. Confirma la recepción del comando.

### STATUS (0x05)
- body: un byte de estado:

| Valor | Significado |
|---|---|
| 0x00 | IDLE |
| 0x01 | ERASING (borrando) |
| 0x02 | ERASED (completado) |
| 0xFF | FAILED (fallo) |

### ERROR (0x06)
- body: texto UTF-8 con el motivo.

## 6. Flujo completo

```
central                                    dispositivo
  |-- conect + MTU 517 + CCCD ------------->|
  |-- PUBLIC_KEY (65 B) ------------------->|  muestra PIN de 6 dígitos
  |<------------------- PUBLIC_KEY (65 B) --|
  |  (ambos derivan sessionKey con el PIN)  |
  |-- ERASE_REQ [0x01] ------------------->|
  |<------------------------- ERASE_ACK ----|
  |<--------------------- STATUS ERASING ---|
  |<---------------------- STATUS ERASED ---|
```

## 7. Compatibilidad de implementaciones

- **App Android**: `NearWipe/app/src/main/java/com/nearwipe/app/ble/`
  (`SecureSession.kt`, `BleController.kt`, `GattContract.kt`).
- **Referencia Python**: `tools/reference_device.py` (bleak, Linux/BlueZ).
- **Vectores de prueba compartidos**: `tools/gen_vectors.py` regenera
  `app/src/test/java/com/nearwipe/app/CryptoVectors.kt`; los tests
  `SecureSessionTest` verifican concordancia bit a bit.

## 8. Notas de seguridad

- El PIN mitigado-MITM depende de un canal fuera de banda (pantalla del dispositivo).
- Nonces contador: nunca reutilizar (prefijo aleatorio por sesión + contador).
- El comando ERASE es destructivo: el dispositivo debe exigir la sesión segura
  completa (handshake + PIN) antes de ejecutarlo; la app además exige una
  confirmación explícita del usuario ("BORRAR").
- No hay secreto embebido en el cliente: la seguridad vive en el ECDH + PIN.

---

## Anexo: soporte NeRD (iPhone/iPad en "Nearby Recovery") — añadido en v2.2.0

Además del protocolo propio NearWipe anterior, la app implementa el flujo
**NeRD** que usan los iPhones/iPads en el modo "Nearby Recovery" (la pantalla
de los dos teléfonos superpuestos, o "Borrar iPhone" en la pantalla de bloqueo
sin red). Especificación implementada (documentada por la investigación open
source `rhcp011235/erase-tool`, verificada por su autor contra un iPhone real):

- **Detección**: datos de fabricante Apple (company ID `0x004C`), AD type
  `0x0F` (Nearby Action), subtipo `0x25`.
- **Transporte**: L2CAP CoC en **PSM 0x82** (`createInsecureL2capChannel`),
  conectando SIEMPRE con el objeto `BluetoothDevice` de la misma sesión de
  escaneo (la dirección BLE rota entre ráfagas).
- **Pair-Setup**: SRP-6a, grupo de 3072 bits RFC 5054, g=5, usuario
  `Pair-Setup`; el código de 6 dígitos lo muestra el propio iPhone.
  TLV8 dentro de OPACK `{"_pd": ...}` por tramas PS_START/PS_NEXT/U_OPACK.
- **Claves**: `HKDF-SHA512(K, info="ClientEncrypt-main"/"ServerEncrypt-main")`
  → 32 B por dirección; ChaCha20-Poly1305 con AAD = cabecera de trama y nonces
  incrementales little-endian por dirección.
- **Configuración**: mensaje OPACK cifrado `{1:2, 2:{NeRDVersionKey:2,
  NeRDSupportsMessaging:true, NeRDSupportsOOBMessaging:true}, 3:"_bsCf", 4:txn}`
  → respuesta `{1:3, 2:{perfil}}`. Portón: solo se considera "compatible" un
  dispositivo con `NeRDIntent=NeRDIntentRecoveryMenu`, versión 2 y mensajería OOB.
- **Borrado**: `{1:1, 2:{NeRDCommand:"NeRDCommandEACS"}, 3:"osrEventID", 4:txn}`
  → el teléfono responde `NeRDStateEACSSuccess`/`NeRDStateEACSFailed`.
- **Seguridad añadida** (mejor que las herramientas comerciales): re-auditoría
  justo antes del EACS, doble confirmación en la UI, aviso de que el Bloqueo de
  activación permanece, y todo queda en el registro de auditoría.
- **Tests**: `NerdProtocolTest` valida OPACK y SRP-6a contra un vector generado
  por un servidor de referencia en Python (`tools/gen_nerd_vector.py`).

Implementación: `app/src/main/java/com/nearwipe/app/ble/nerd/` (Opack, Srp6a,
NerdFraming, NerdSession, NerdController).
