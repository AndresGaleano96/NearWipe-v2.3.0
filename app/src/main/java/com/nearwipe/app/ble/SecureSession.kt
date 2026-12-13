package com.nearwipe.app.ble

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** La trama cifrada es un intento de replay (contador no creciente). */
class ReplayException(message: String) : Exception(message)

/** El AEAD no validó la etiqueta (clave/PIN distinto o trama corrupta). */
class DecryptionException(message: String) : Exception(message)

/**
 * Sesión segura ORIGINAL (no derivada del protocolo propietario de la app analizada).
 *
 * Diseño propio (protocolo v2):
 *  - Intercambio de claves:  ECDH P-256 (secp256r1); claves públicas en formato
 *                            punto crudo X9.62 sin comprimir (0x04||X||Y, 65 B).
 *  - PIN de emparejamiento:  el dispositivo muestra un PIN de 6 dígitos; se mezcla
 *                            en la derivación (info HKDF) → mitiga MITM.
 *  - Derivación de clave:    HKDF-SHA256 (salt e info propios).
 *  - Cifrado de comandos:    ChaCha20-Poly1305 (AEAD).
 *  - Nonces anti-replay:     nonce de 12 B = prefijo aleatorio de sesión (4 B) +
 *                            contador de 8 B (BE) que solo crece; el receptor rechaza
 *                            tramas con contador <= al último aceptado.
 *  - Formato de trama:       [magic:2][version:1][type:1][length:2][nonce:12][body].
 *
 * El handshake (HELLO / PUBLIC_KEY) viaja en claro; los comandos (ERASE_REQ /
 * ERASE_ACK / STATUS / ERROR) viajan cifrados.
 */
class SecureSession(private val pin: String) {

    private val random = SecureRandom()

    private val keyPair: KeyPair = run {
        val gen = KeyPairGenerator.getInstance("EC")
        gen.initialize(ECGenParameterSpec("secp256r1"))
        gen.generateKeyPair()
    }

    /** Prefijo aleatorio de sesión para los nonces de transmisión. */
    private val txPrefix = ByteArray(4).also { random.nextBytes(it) }
    private var txCounter: Long = 0

    /** Último contador aceptado del par (-1 = ninguno todavía). */
    private var rxLastCounter: Long = -1

    private var sessionKey: ByteArray? = null

    /**
     * Clave pública local como punto crudo sin comprimir (65 B: 0x04 + X + Y),
     * formato acordado del protocolo v2.
     */
    fun ourPublicKey(): ByteArray = encodePoint(keyPair.public as ECPublicKey)

    /** Completa el ECDH con el punto crudo del par y deriva la clave de sesión (con PIN). */
    fun completeHandshake(peerPointBytes: ByteArray) {
        val peer = decodePoint(peerPointBytes)

        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(keyPair.private)
        agreement.doPhase(peer, true)
        val sharedSecret = agreement.generateSecret()

        val info = INFO_TAG + ":".toByteArray() + pin.toByteArray(Charsets.UTF_8)
        sessionKey = hkdfSha256(sharedSecret, SALT, info, 32)
    }

    fun isReady(): Boolean = sessionKey != null

    // ---- Formato de trama ----------------------------------------------------

    fun buildFrame(type: Int, payload: ByteArray, encrypt: Boolean): ByteArray {
        val (nonce, body) = if (encrypt) {
            val n = ByteArray(12)
            System.arraycopy(txPrefix, 0, n, 0, 4)
            val c = txCounter++
            for (i in 0 until 8) n[4 + i] = (c ushr (8 * (7 - i))).toByte()
            n to aeadEncrypt(sessionKey ?: error("handshake no completado"), n, payload)
        } else {
            ByteArray(12) to payload
        }

        val buf = ByteBuffer.allocate(2 + 1 + 1 + 2 + 12 + body.size).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(MAGIC)
        buf.put(VERSION)
        buf.put(type.toByte())
        buf.putShort(body.size.toShort())
        buf.put(nonce)
        buf.put(body)
        return buf.array()
    }

    /** Parsea una trama completa. Devuelve (tipo, payload-en-claro). */
    fun parseFrame(frame: ByteArray): Pair<Int, ByteArray> {
        require(frame.size >= HEADER_LEN) { "Trama demasiado corta" }
        val bb = ByteBuffer.wrap(frame).order(ByteOrder.BIG_ENDIAN)
        val magic = bb.short
        require(magic == MAGIC) { "Magic incorrecto" }
        bb.get() // version
        val type = bb.get().toInt() and 0xFF
        val len = bb.short.toInt() and 0xFFFF
        require(frame.size >= HEADER_LEN + len) { "Trama incompleta" }
        val nonce = ByteArray(12).also { bb.get(it) }
        val body = ByteArray(len).also { bb.get(it) }

        val plaintext = if (type == GattContract.TYPE_HELLO || type == GattContract.TYPE_PUBLIC_KEY) {
            body // handshake en claro
        } else {
            val key = sessionKey ?: error("handshake no completado")
            val counter = nonceCounter(nonce)
            if (counter <= rxLastCounter) {
                throw ReplayException("Trama repetida (contador $counter <= $rxLastCounter)")
            }
            val pt = try {
                aeadDecrypt(key, nonce, body)
            } catch (e: Exception) {
                throw DecryptionException("Fallo de descifrado: comprueba el PIN de emparejamiento")
            }
            rxLastCounter = counter
            pt
        }
        return type to plaintext
    }

    // ---- Primitivas compartidas (visibles para los tests de vectores) ---------

    private fun nonceCounter(nonce: ByteArray): Long {
        var c = 0L
        for (i in 4 until 12) c = (c shl 8) or (nonce[i].toLong() and 0xFF)
        return c
    }

    companion object {
        const val MAGIC: Short = 0x4E57 // "NW"
        const val VERSION: Byte = 0x02 // v2: PIN + nonces con contador + punto crudo

        /** magic(2)+version(1)+type(1)+length(2)+nonce(12) */
        const val HEADER_LEN = 18

        private val SALT = "NearWipe-v1-salt".toByteArray()
        private val INFO_TAG = "NearWipe-session-key-v1".toByteArray()

        /** Longitud total de la trama a partir de los primeros >=6 bytes recibidos. */
        fun frameTotalLength(prefix: ByteArray): Int {
            require(prefix.size >= 6) { "Faltan bytes de cabecera" }
            val len = ((prefix[4].toInt() and 0xFF) shl 8) or (prefix[5].toInt() and 0xFF)
            return HEADER_LEN + len
        }

        fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(salt, "HmacSHA256"))
            val prk = mac.doFinal(ikm)

            val out = ByteArray(length)
            var t = ByteArray(0)
            var pos = 0
            var i = 1
            while (pos < length) {
                mac.init(SecretKeySpec(prk, "HmacSHA256"))
                mac.update(t)
                mac.update(info)
                mac.update(i.toByte())
                t = mac.doFinal()
                val n = minOf(t.size, length - pos)
                System.arraycopy(t, 0, out, pos, n)
                pos += n
                i++
            }
            return out
        }

        fun aeadEncrypt(key: ByteArray, nonce: ByteArray, plaintext: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("ChaCha20-Poly1305")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
            return cipher.doFinal(plaintext)
        }

        fun aeadDecrypt(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("ChaCha20-Poly1305")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
            return cipher.doFinal(ciphertext)
        }

        // ---- Puntos EC sin comprimir (formato del protocolo v2) ---------------

        /** Serializa una clave pública EC P-256 como 0x04||X||Y (65 B). */
        fun encodePoint(key: ECPublicKey): ByteArray {
            val w = key.w
            val x = to32(w.affineX)
            val y = to32(w.affineY)
            val out = ByteArray(65)
            out[0] = 0x04
            System.arraycopy(x, 0, out, 1, 32)
            System.arraycopy(y, 0, out, 33, 32)
            return out
        }

        /** Carga un punto crudo 0x04||X||Y como clave pública EC P-256. */
        fun decodePoint(data: ByteArray): java.security.PublicKey {
            require(data.size == 65 && data[0] == 0x04.toByte()) {
                "Clave pública no es un punto P-256 sin comprimir válido"
            }
            val x = BigInteger(1, data.copyOfRange(1, 33))
            val y = BigInteger(1, data.copyOfRange(33, 65))
            val params = AlgorithmParameters.getInstance("EC")
            params.init(ECGenParameterSpec("secp256r1"))
            val spec: ECParameterSpec = params.getParameterSpec(ECParameterSpec::class.java)
            return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), spec))
        }

        private fun to32(v: BigInteger): ByteArray {
            val b = v.toByteArray() // puede traer bit de signo
            val out = ByteArray(32)
            when {
                b.size == 32 -> System.arraycopy(b, 0, out, 0, 32)
                b.size > 32 -> System.arraycopy(b, b.size - 32, out, 0, 32) // signo extra
                else -> System.arraycopy(b, 0, out, 32 - b.size, b.size)
            }
            return out
        }
    }
}
