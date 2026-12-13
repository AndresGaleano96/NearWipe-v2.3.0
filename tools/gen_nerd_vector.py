#!/usr/bin/env python3
"""Genera el vector SRP-6a (grupo RFC5054 3072) para NerdVectors.kt usando un
servidor de referencia en Python (misma fórmula del flujo Pair-Setup NeRD).
Uso: python3 tools/gen_nerd_vector.py  (regenera app/src/test/.../NerdVectors.kt)"""
import hashlib

N_HEX = ("ffffffffffffffffc90fdaa22168c234c4c6628b80dc1cd129024e088a67cc74020bbea63b139b22514a08798e3404ddef9519b3cd3a431b302b0a6df25f14374fe1356d6d51c245e485b576625e7ec6f44c42e9a637ed6b0bff5cb6f406b7edee386bfb5a899fa5ae9f24117c4b1fe649286651ece45b3dc2007cb8a163bf0598da48361c55d39a69163fa8fd24cf5f83655d23dca3ad961c62f356208552bb9ed529077096966d670c354e4abc9804f1746c08ca18217c32905e462e36ce3be39e772c180e86039b2783a2ec07a28fb5c55df06f4c52c9de2bcbf6955817183995497cea956ae515d2261898fa051015728e5a8aaac42dad33170d04507a33a85521abdf1cba64ecfb850458dbef0a8aea71575d060c7db3970f85a6e1e4c7abf5ae8cdb0933d71e8c94e04a25619dcee3d2261ad2ee6bf12ffa06d98a0864d87602733ec86a64521f2b18177b200cbbe117577a615d6c770988c0bad946e208e24fa074e5ab3143db5bfce0fd108e4b82d120a93ad2caffffffffffffffff")
N = int(N_HEX, 16); g = 5
def H(*parts):
    h = hashlib.sha512()
    for p in parts: h.update(p)
    return h.digest()
def pad384(x): return x.rjust(384, b"\0")
def unpad(x): return x.lstrip(b"\0") or b"\0"

code = "246810"
salt = bytes(range(16))
A_priv_bytes = bytes(range(32))
B_priv_bytes = bytes(reversed(range(32)))

x = int.from_bytes(H(salt, H(b"Pair-Setup:" + code.encode())), "big")
v = pow(g, x, N)
A_priv = int.from_bytes(A_priv_bytes, "big") + 3072
B_priv = int.from_bytes(B_priv_bytes, "big") + 3072
A = pow(g, A_priv, N)
k = int.from_bytes(H(pad384(N.to_bytes(384, "big")), pad384(g.to_bytes(1, "big"))), "big")
B = (k * v + pow(g, B_priv, N)) % N
u = int.from_bytes(H(pad384(unpad(A.to_bytes(384, "big"))), pad384(unpad(B.to_bytes(384, "big")))), "big")
S = pow(A * pow(v, u, N) % N, B_priv, N)
K = H(unpad(S.to_bytes(384, "big")))
A_bytes = unpad(A.to_bytes(384, "big")); B_bytes = unpad(B.to_bytes(384, "big"))
hn, hg = H(N.to_bytes(384, "big")), H(g.to_bytes(1, "big"))
mixed = bytes(a ^ b for a, b in zip(hn, hg))
M1 = H(mixed, H(b"Pair-Setup"), salt, A_bytes, B_bytes, K)
M2 = H(A_bytes, M1, K)

def hx(b): return b.hex()
kotlin = f'''package com.nearwipe.app

/** Vector SRP-6a (grupo RFC5054 3072) generado por un servidor de referencia
 *  en Python (tools/gen_nerd_vector.py). NO editar a mano: regenerar. */
object NerdVectors {{
    const val SRP_SALT = "{hx(salt)}"
    const val SRP_SERVER_B = "{hx(B_bytes)}"
    const val SRP_CLIENT_A_PRIVATE = "{hx(A_priv_bytes)}"
    const val SRP_CODE = "{code}"
    const val SRP_EXPECTED_A = "{hx(A_bytes)}"
    const val SRP_EXPECTED_M2 = "{hx(M2)}"
}}
'''
import pathlib
out = pathlib.Path(__file__).resolve().parent.parent / "app/src/test/java/com/nearwipe/app/NerdVectors.kt"
out.write_text(kotlin)
print("NerdVectors.kt regenerado:", out)
