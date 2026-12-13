package com.nearwipe.app

import com.nearwipe.app.ble.nerd.NerdFraming
import com.nearwipe.app.ble.nerd.OpackCodec
import com.nearwipe.app.ble.nerd.Srp6a
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests del protocolo NeRD: codec OPACK (incluye los casos del test C de la
 * investigación open source) y SRP-6a contra un vector generado por un
 * servidor de referencia en Python (misma fórmula del dispositivo Apple).
 */
class NerdProtocolTest {

    private fun hex(s: String): ByteArray =
        ByteArray(s.length / 2) { i ->
            ((Character.digit(s[2 * i], 16) shl 4) + Character.digit(s[2 * i + 1], 16)).toByte()
        }

    // ---- OPACK --------------------------------------------------------------

    @Test
    fun `opack enteros pequeños y grandes round-trip`() {
        for (v in longArrayOf(-1, 0, 7, 31, 39, 40, -128, 127, 128, -32768, 32767,
            Int.MAX_VALUE.toLong(), Int.MAX_VALUE.toLong() + 1, Long.MAX_VALUE)) {
            val enc = OpackCodec.encode(v)
            val dec = OpackCodec.decode(enc)
            assertEquals(v, dec)
        }
    }

    @Test
    fun `opack valor 256 usa 2 bytes little-endian`() {
        val enc = OpackCodec.encode(256L)
        // tag 49 (int16 LE) + 0x00 0x01
        assertArrayEquals(byteArrayOf(49, 0x00, 0x01), enc)
    }

    @Test
    fun `opack primitivas y estructuras round-trip`() {
        val values: List<Any?> = listOf(
            true, false, null,
            "abc", "", "a".repeat(33), "ñandú 🍎",
            ByteArray(0), byteArrayOf(1, 2, 3),
            listOf(1L, "dos", true),  // pequeña
            linkedMapOf<Any, Any?>(1L to "abc", 3L to 127L)  // {1:"abc",3:127} como el test C
        )
        for (v in values) {
            val enc = OpackCodec.encode(v)
            val dec = OpackCodec.decode(enc)
            if (v is ByteArray) assertArrayEquals(v, dec as ByteArray) else assertEquals(v, dec)
        }
    }

    @Test
    fun `opack mapa grande usa formato indefinido con terminador`() {
        val big = linkedMapOf<Any, Any?>()
        for (i in 0 until 15) big[i.toLong()] = i.toLong()
        val enc = OpackCodec.encode(big)
        assertEquals(239, enc[0].toInt() and 0xFF)
        assertEquals(3, enc[enc.size - 1].toInt() and 0xFF)
        @Suppress("UNCHECKED_CAST")
        val dec = OpackCodec.decode(enc) as Map<Any, Any?>
        assertEquals(big, dec)
    }

    @Test
    fun `opack referencias UID reutilizan strings anteriores`() {
        // Dos strings iguales: el decodificador guarda en tabla; codificador
        // nuestros mensajes no usa UIDs al codificar, pero el decode sí resuelve.
        val map = linkedMapOf<Any, Any?>(1L to "osrEventID", 2L to "osrEventID")
        @Suppress("UNCHECKED_CAST")
        val dec = OpackCodec.decode(OpackCodec.encode(map)) as Map<Any, Any?>
        assertEquals("osrEventID", dec[1L])
        assertEquals("osrEventID", dec[2L])
    }

    @Test
    fun `opack mensaje BasicConfig del flujo real round-trip`() {
        val message = linkedMapOf<Any, Any?>(
            1L to 2L,
            2L to linkedMapOf<String, Any?>(
                "NeRDVersionKey" to 2L,
                "NeRDSupportsMessaging" to true,
                "NeRDSupportsOOBMessaging" to true
            ),
            3L to "_bsCf",
            4L to 123456789L
        )
        @Suppress("UNCHECKED_CAST")
        val dec = OpackCodec.decode(OpackCodec.encode(message)) as Map<Any, Any?>
        assertEquals(2L, dec[1L])
        assertEquals("_bsCf", dec[3L])
        assertEquals(123456789L, dec[4L])
        @Suppress("UNCHECKED_CAST")
        val body = dec[2L] as Map<String, Any?>
        assertTrue(body["NeRDSupportsMessaging"] as Boolean)
    }

    // ---- Framing ------------------------------------------------------------

    @Test
    fun `cabecera de trama 1+3 bytes`() {
        val h = NerdFraming.buildHeader(NerdFraming.FRAME_E_OPACK, 0x010203)
        assertArrayEquals(
            byteArrayOf(NerdFraming.FRAME_E_OPACK.toByte(), 0x01, 0x02, 0x03),
            h
        )
    }

    // ---- SRP-6a -------------------------------------------------------------

    @Test
    fun `srp cliente produce A y M2 que el servidor Python verifica`() {
        val salt = hex(NerdVectors.SRP_SALT)
        val serverB = hex(NerdVectors.SRP_SERVER_B)
        val clientPriv = hex(NerdVectors.SRP_CLIENT_A_PRIVATE)

        val keys = Srp6a.computeClientKeys(
            salt, serverB, NerdVectors.SRP_CODE,
            privateExponentOverride = clientPriv
        )
        // A debe coincidir exactamente con el A que usó el servidor de referencia
        assertArrayEquals(hex(NerdVectors.SRP_EXPECTED_A), keys.clientPublicA)
        // M2 = SHA512(A || M1 || K): si coincide, K y M1 del cliente son los que
        // el servidor espera → secreto compartido y pruebas correctas.
        assertArrayEquals(hex(NerdVectors.SRP_EXPECTED_M2), keys.expectedServerProofM2)
    }

    @Test
    fun `hkdf-sha512 produce 32 bytes y es determinista`() {
        val ikm = ByteArray(64) { it.toByte() }
        val a = Srp6a.hkdfSha512(ikm, null, "ClientEncrypt-main".toByteArray())
        val b = Srp6a.hkdfSha512(ikm, null, "ClientEncrypt-main".toByteArray())
        assertEquals(32, a.size)
        assertArrayEquals(a, b)
        val c = Srp6a.hkdfSha512(ikm, null, "ServerEncrypt-main".toByteArray())
        assertTrue(!a.contentEquals(c))
    }
}
