#!/usr/bin/env python3
"""
Dispositivo de REFERENCIA para NearWipe (protocolo propio v2, funcional extremo a extremo).

Simula un dispositivo BLE que:
  1. Anuncia el servicio NearWipe (SERVICE_UUID) con nombre "NW-Ref".
  2. Genera un PIN de 6 dígitos (FIJO mientras este proceso viva) y lo imprime.
  3. Acepta el handshake ECDH (tipo PUBLIC_KEY, clave pública como punto crudo 65 B)
     y deriva la clave de sesión con HKDF-SHA256 mezclando el PIN.
  4. Al recibir ERASE_REQ cifrado (ChaCha20-Poly1305 con nonces contador), responde
     ERASE_ACK, STATUS=borrando y STATUS=borrado OK. Rechaza replays y PIN erróneo.

Requisitos:
    pip install bleak cryptography

Ejecutar en un equipo con Bluetooth LE. El teléfono con NearWipe lo detectará al
escanear; el PIN de la consola se pide en la app al emparejar.

NOTA: los UUID/constantes DEBEN coincidir con GattContract.kt / SecureSession.kt.
El servidor BLE de bleak es experimental y depende de Linux/BlueZ; lo importante es
el protocolo (cripto y tramas), que refleja SecureSession.kt v2.
"""

import asyncio
import secrets
import struct
import sys

from cryptography.hazmat.primitives.asymmetric.ec import (
    EllipticCurvePrivateKey,
    ECDH,
    generate_private_key,
    SECP256R1,
    EllipticCurvePublicKey,
)
from cryptography.hazmat.primitives.serialization import (
    Encoding,
    PublicFormat,
)
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import ChaCha20Poly1305

from bleak import BleakServer, BleakGATTService, BleakGATTCharacteristic

# --- Constantes (deben coincidir con GattContract.kt) ---
SERVICE_UUID = "A1B2C3D4-0000-1000-8000-00805F9B34FB"
CONTROL_UUID = "A1B2C3D5-0000-1000-8000-00805F9B34FB"
DEVICE_NAME = "NW-Ref"

MAGIC = 0x4E57
VERSION = 0x02  # v2: PIN + nonces contador + puntos crudos
HEADER_LEN = 18
TYPE_HELLO = 0x01
TYPE_PUBLIC_KEY = 0x02
TYPE_ERASE_REQ = 0x03
TYPE_ERASE_ACK = 0x04
TYPE_STATUS = 0x05
TYPE_ERROR = 0x06

CMD_ERASE = 0x01
STATUS_ERASING = 0x01
STATUS_ERASED = 0x02
STATUS_FAILED = 0xFF

HKDF_SALT = b"NearWipe-v1-salt"
HKDF_INFO_TAG = b"NearWipe-session-key-v1"


class ReplayError(Exception):
    pass


class DecryptError(Exception):
    pass


class FrameError(Exception):
    pass


# --- Cripto propia (paralela a SecureSession.kt v2) ---
class SecureSession:
    def __init__(self, pin: str):
        self.pin = pin.encode()
        self.priv: EllipticCurvePrivateKey = generate_private_key(SECP256R1())
        self.session_key = None
        self.tx_prefix = secrets.token_bytes(4)
        self.tx_counter = 0
        self.rx_last = -1

    def our_public_key(self) -> bytes:
        return self.priv.public_key().public_bytes(
            Encoding.X962, PublicFormat.UncompressedPoint
        )

    def complete_handshake(self, peer_point: bytes):
        if len(peer_point) != 65 or peer_point[0] != 0x04:
            raise FrameError("clave pública no es punto P-256 sin comprimir")
        peer = EllipticCurvePublicKey.from_encoded_point(SECP256R1(), peer_point)
        shared = self.priv.exchange(ECDH(), peer)
        hkdf = HKDF(
            algorithm=hashes.SHA256(),
            length=32,
            salt=HKDF_SALT,
            info=HKDF_INFO_TAG + b":" + self.pin,
        )
        self.session_key = hkdf.derive(shared)

    def build_frame(self, type_: int, payload: bytes, encrypt: bool) -> bytes:
        if encrypt:
            if self.session_key is None:
                raise FrameError("handshake no completado")
            nonce = self.tx_prefix + self.tx_counter.to_bytes(8, "big")
            self.tx_counter += 1
            ct = ChaCha20Poly1305(self.session_key).encrypt(nonce, payload, None)
        else:
            nonce = b"\x00" * 12
            ct = payload
        return (
            struct.pack(">HBBH", MAGIC, VERSION, type_, len(ct)) + nonce + ct
        )

    def parse_frame(self, frame: bytes):
        if len(frame) < HEADER_LEN:
            raise FrameError("trama demasiado corta")
        magic, version, type_, length = struct.unpack(">HBBH", frame[:6])
        if magic != MAGIC:
            raise FrameError("magic incorrecto")
        nonce = frame[6:18]
        body = frame[18:18 + length]
        if type_ in (TYPE_HELLO, TYPE_PUBLIC_KEY):
            return type_, body
        if self.session_key is None:
            raise FrameError("handshake no completado")
        counter = int.from_bytes(nonce[4:12], "big")
        if counter <= self.rx_last:
            raise ReplayError(f"contador {counter} <= último {self.rx_last}")
        try:
            pt = ChaCha20Poly1305(self.session_key).decrypt(nonce, body, None)
        except Exception:
            raise DecryptError("fallo de descifrado (¿PIN incorrecto?)")
        self.rx_last = counter
        return type_, pt


PIN = f"{secrets.randbelow(1_000_000):06d}"
session = SecureSession(PIN)


def type_name(t: int) -> str:
    return {
        TYPE_HELLO: "HELLO",
        TYPE_PUBLIC_KEY: "PUBLIC_KEY",
        TYPE_ERASE_REQ: "ERASE_REQ",
        TYPE_ERASE_ACK: "ERASE_ACK",
        TYPE_STATUS: "STATUS",
        TYPE_ERROR: "ERROR",
    }.get(t, hex(t))


# --- Servidor GATT ---
class ControlCharacteristic(BleakGATTCharacteristic):
    def __init__(self):
        super().__init__(uuid=CONTROL_UUID, properties=["write", "notify", "read"])
        self._value = bytearray()
        self._notify = None  # se asigna por Bleak al arrancar

    async def write(self, value: bytearray):
        # Acumulamos por si el central fragmenta la trama en varias escrituras.
        self._value += bytes(value)
        while len(self._value) >= 6:
            length = int.from_bytes(self._value[4:6], "big")
            total = HEADER_LEN + length
            if len(self._value) < total:
                return  # falta fragmento
            frame = bytes(self._value[:total])
            del self._value[:total]
            await self.handle_frame(frame)

    async def handle_frame(self, frame: bytes):
        try:
            type_, payload = session.parse_frame(frame)
        except ReplayError as e:
            print(f"[NW] REPLAY ignorado: {e}")
            return
        except DecryptError as e:
            print(f"[NW] {e}; notificando ERROR")
            err = session.build_frame(TYPE_ERROR, "PIN incorrecto o trama corrupta".encode(), True)
            await self._notify(err)
            return
        except FrameError as e:
            print(f"[NW] trama inválida: {e}")
            return

        print(f"[NW] RX {type_name(type_)} ({len(payload)} B)")

        if type_ == TYPE_PUBLIC_KEY:
            try:
                session.complete_handshake(payload)
            except Exception as e:
                print(f"[NW] handshake fallido: {e}")
                return
            resp = session.build_frame(TYPE_PUBLIC_KEY, session.our_public_key(), encrypt=False)
            print(f"[NW] TX PUBLIC_KEY ({len(resp)} B) — sesión establecida")
            await self._notify(resp)

        elif type_ == TYPE_ERASE_REQ and payload[:1] == bytes([CMD_ERASE]):
            ack = session.build_frame(TYPE_ERASE_ACK, b"", True)
            await self._notify(ack)
            status1 = session.build_frame(TYPE_STATUS, bytes([STATUS_ERASING]), True)
            await self._notify(status1)
            await asyncio.sleep(1.5)
            status2 = session.build_frame(TYPE_STATUS, bytes([STATUS_ERASED]), True)
            await self._notify(status2)
            print("[NW] borrado simulado completado")


async def main():
    server = BleakServer()
    svc = BleakGATTService(uuid=SERVICE_UUID, primary=True)
    ctrl = ControlCharacteristic()
    ctrl._notify = lambda data: asyncio.ensure_future(server.update_value(CONTROL_UUID, bytearray(data)))
    svc.add_characteristic(ctrl)
    server.add_service(svc)
    await server.add_device(DEVICE_NAME)  # anuncia nombre
    await server.start()
    print("=" * 60)
    print(f"NearWipe reference device '{DEVICE_NAME}' anunciando {SERVICE_UUID}")
    print(f"  PIN DE EMPAREJAMIENTO: {PIN}")
    print("=" * 60)
    print("Pulsa Ctrl+C para salir.")
    try:
        while True:
            await asyncio.sleep(1)
    except KeyboardInterrupt:
        await server.stop()


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except Exception as e:
        print(f"No se pudo iniciar el servidor BLE ({e}).", file=sys.stderr)
        print("Nota: el servidor de bleak es experimental y requiere Linux con BlueZ.", file=sys.stderr)
        sys.exit(1)
