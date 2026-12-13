import struct
from cryptography.hazmat.primitives.asymmetric.ec import derive_private_key, SECP256R1, ECDH
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import ChaCha20Poly1305

SALT = b"NearWipe-v1-salt"
INFO_TAG = b"NearWipe-session-key-v1"
PIN = "135790"

# Par ECDH fijo para vectores reproducibles
priv_a = derive_private_key(0x1A2B3C4D5E6F1728394A5B6C7D8E9F0A1B2C3D4E5F60718293A4B5C6D7E8F90A, SECP256R1())
priv_b = derive_private_key(0x0F1E2D3C4B5A69788796A5B4C3D2E1F00F1E2D3C4B5A69788796A5B4C3D2E1F0, SECP256R1())
point_a = priv_a.public_key().public_bytes(Encoding.X962, PublicFormat.UncompressedPoint) if False else None
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat
point_a = priv_a.public_key().public_bytes(Encoding.X962, PublicFormat.UncompressedPoint)
point_b = priv_b.public_key().public_bytes(Encoding.X962, PublicFormat.UncompressedPoint)
shared = priv_a.exchange(ECDH(), priv_b.public_key())
info = INFO_TAG + b":" + PIN.encode()
key = HKDF(algorithm=hashes.SHA256(), length=32, salt=SALT, info=info).derive(shared)

nonce = bytes.fromhex("AABBCCDD") + (7).to_bytes(8, "big")
pt = bytes([0x01])  # STATUS_ERASING
ct = ChaCha20Poly1305(key).encrypt(nonce, pt, None)
frame = struct.pack(">HBBH", 0x4E57, 0x02, 0x05, len(ct)) + nonce + ct

def hx(b): return b.hex()
kotlin = f'''package com.nearwipe.app

/** Vectores cripto generados por la implementación de referencia en Python
 *  (tools/gen_vectors.py). NO editar a mano: regenerar. */
object CryptoVectors {{
    const val HKDF_IKM = "{hx(shared)}"
    const val HKDF_SALT = "{SALT.hex()}"
    const val HKDF_INFO = "{info.hex()}"
    const val HKDF_OKM = "{hx(key)}"
    const val AEAD_KEY = "{hx(key)}"
    const val AEAD_NONCE = "{hx(nonce)}"
    const val AEAD_PLAINTEXT = "{hx(pt)}"
    const val AEAD_CIPHERTEXT = "{hx(ct)}"
    const val FRAME_STATUS_HEX = "{hx(frame)}"
    const val PIN = "{PIN}"
    const val POINT_A_HEX = "{hx(point_a)}"
    const val POINT_B_HEX = "{hx(point_b)}"
}}
'''
import os
os.makedirs("app/src/test/java/com/nearwipe/app", exist_ok=True)
open("app/src/test/java/com/nearwipe/app/CryptoVectors.kt", "w").write(kotlin)
open("tools/gen_vectors.py", "w").write(open("/tmp/gen_vectors.py").read().replace('open("app/src/test/java/com/nearwipe/app/CryptoVectors.kt", "w")', "pass\n# regenerado").split("def hx")[0])  # guarda el generador sin el embebido
print("vectores OK: shared", hx(shared)[:16], "… key", hx(key)[:16], "… frame", len(frame), "B")
