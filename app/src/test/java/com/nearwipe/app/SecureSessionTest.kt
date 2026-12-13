package com.nearwipe.app

import com.nearwipe.app.ble.GattContract
import com.nearwipe.app.ble.DecryptionException
import com.nearwipe.app.ble.ReplayException
import com.nearwipe.app.ble.SecureSession
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests de la sesión segura contra vectores generados por la implementación de
 * referencia en Python (tools/gen_vectors.py). Garantizan que la app y el
 * dispositivo de referencia concuerdan bit a bit en HKDF, AEAD y formato de trama.
 */
class SecureSessionTest {

    private fun hex(s: String): ByteArray =
        ByteArray(s.length / 2) { i ->
            ((Character.digit(s[2 * i], 16) shl 4) + Character.digit(s[2 * i + 1], 16)).toByte()
        }

    @Test
    fun `hkdf deriva la misma clave que la referencia Python`() {
        val okm = SecureSession.hkdfSha256(
            hex(CryptoVectors.HKDF_IKM),
            hex(CryptoVectors.HKDF_SALT),
            hex(CryptoVectors.HKDF_INFO),
            32
        )
        assertArrayEquals(hex(CryptoVectors.HKDF_OKM), okm)
    }

    @Test
    fun `chacha20-poly1305 cifra y descifra como la referencia Python`() {
        val ct = SecureSession.aeadEncrypt(
            hex(CryptoVectors.AEAD_KEY),
            hex(CryptoVectors.AEAD_NONCE),
            hex(CryptoVectors.AEAD_PLAINTEXT)
        )
        assertArrayEquals(hex(CryptoVectors.AEAD_CIPHERTEXT), ct)

        val pt = SecureSession.aeadDecrypt(
            hex(CryptoVectors.AEAD_KEY),
            hex(CryptoVectors.AEAD_NONCE),
            hex(CryptoVectors.AEAD_CIPHERTEXT)
        )
        assertArrayEquals(hex(CryptoVectors.AEAD_PLAINTEXT), pt)
    }

    @Test
    fun `handshake ECDH entre dos sesiones deriva claves y cifran igual`() {
        val a = SecureSession(CryptoVectors.PIN)
        val b = SecureSession(CryptoVectors.PIN)

        // Claves públicas en punto crudo sin comprimir (0x04||X||Y, 65 B)
        val pubA = a.ourPublicKey()
        val pubB = b.ourPublicKey()
        assertEquals(65, pubA.size)
        assertEquals(0x04, pubA[0].toInt() and 0xFF)

        a.completeHandshake(pubB)
        b.completeHandshake(pubA)
        assertTrue(a.isReady() && b.isReady())

        // Frame cifrado construido por A se descifra en B
        val frame = a.buildFrame(GattContract.TYPE_STATUS, byteArrayOf(0x01), encrypt = true)
        val (type, payload) = b.parseFrame(frame)
        assertEquals(GattContract.TYPE_STATUS, type)
        assertArrayEquals(byteArrayOf(0x01), payload)
    }

    @Test(expected = ReplayException::class)
    fun `reenviar la misma trama cifrada se rechaza como replay`() {
        val a = SecureSession(CryptoVectors.PIN)
        val b = SecureSession(CryptoVectors.PIN)
        a.completeHandshake(b.ourPublicKey())
        b.completeHandshake(a.ourPublicKey())
        val frame = a.buildFrame(GattContract.TYPE_STATUS, byteArrayOf(0x01), encrypt = true)
        b.parseFrame(frame) // primera vez OK
        b.parseFrame(frame) // segunda vez → replay
    }

    @Test
    fun `pin incorrecto impide descifrar`() {
        val a = SecureSession(CryptoVectors.PIN) // PIN correcto
        val b = SecureSession("000000") // PIN erróneo
        a.completeHandshake(b.ourPublicKey())
        b.completeHandshake(a.ourPublicKey())
        val frame = a.buildFrame(GattContract.TYPE_ERASE_REQ, byteArrayOf(0x01), encrypt = true)
        try {
            b.parseFrame(frame)
            throw AssertionError("debía fallar el descifrado con PIN erróneo")
        } catch (e: DecryptionException) {
            assertTrue(e.message!!.contains("PIN"))
        }
    }

    @Test
    fun `frameTotalLength calcula la longitud total desde la cabecera`() {
        val frame = hex(CryptoVectors.FRAME_STATUS_HEX)
        assertEquals(frame.size, SecureSession.frameTotalLength(frame.copyOf(6)))
        assertEquals(frame.size, SecureSession.frameTotalLength(frame))
    }

    @Test
    fun `trama de la referencia Python se parsea y descifra`() {
        // Vectores: clave de sesión derivada con PIN fijo; el frame STATUS fue
        // cifrado por Python con el nonce contador 7.
        val a = SecureSession(CryptoVectors.PIN)
        // Clonamos el estado "handshake completado" y contadores vía reflexión no es
        // posible; en su lugar verificamos el frame con las primitivas compartidas.
        val frame = hex(CryptoVectors.FRAME_STATUS_HEX)
        val nonce = frame.copyOfRange(6, 18)
        val body = frame.copyOfRange(18, frame.size)
        val pt = SecureSession.aeadDecrypt(hex(CryptoVectors.HKDF_OKM), nonce, body)
        assertArrayEquals(hex(CryptoVectors.AEAD_PLAINTEXT), pt)
    }
}
