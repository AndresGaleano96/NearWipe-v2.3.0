package com.nearwipe.app.ble.nerd

import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * SRP-6a cliente (grupo de 3072 bits de RFC 5054, generador 5) tal y como lo
 * usa el flujo Pair-Setup de recuperación "Nearby" de Apple, más HKDF-SHA512 y
 * ChaCha20-Poly1305. Implementación propia en Kotlin a partir de las fórmulas
 * documentadas por la investigación open source (rhcp011235/erase-tool):
 *
 *   k = SHA512(N || g)            (g con relleno a 384 B)
 *   u = SHA512(A || B)            (A y B con relleno a 384 B)
 *   x = SHA512(salt || SHA512("Pair-Setup:" + código))
 *   S = ((B - k*g^x) mod N) ^ (a + u*x) mod N
 *   K = SHA512(S)
 *   M1 = SHA512((SHA512(N) xor SHA512(g)) || SHA512("Pair-Setup") || salt || A || B || K)
 *   M2 = SHA512(A || M1 || K)
 *
 * El exponente privado es 32 bytes aleatorios + 3072 (como entero).
 */
object Srp6a {

    private const val RFC5054_3072_PRIME_HEX =
        "ffffffffffffffffc90fdaa22168c234c4c6628b80dc1cd129024e088a67cc74020bbea63b139b22514a08798e3404ddef9519b3cd3a431b302b0a6df25f14374fe1356d6d51c245e485b576625e7ec6f44c42e9a637ed6b0bff5cb6f406b7edee386bfb5a899fa5ae9f24117c4b1fe649286651ece45b3dc2007cb8a163bf0598da48361c55d39a69163fa8fd24cf5f83655d23dca3ad961c62f356208552bb9ed529077096966d670c354e4abc9804f1746c08ca18217c32905e462e36ce3be39e772c180e86039b2783a2ec07a28fb5c55df06f4c52c9de2bcbf6955817183995497cea956ae515d2261898fa051015728e5a8aaac42dad33170d04507a33a85521abdf1cba64ecfb850458dbef0a8aea71575d060c7db3970f85a6e1e4c7abf5ae8cdb0933d71e8c94e04a25619dcee3d2261ad2ee6bf12ffa06d98a0864d87602733ec86a64521f2b18177b200cbbe117577a615d6c770988c0bad946e208e24fa074e5ab3143db5bfce0fd108e4b82d120a93ad2caffffffffffffffff"

    private val PRIME_N_BYTES = ByteArray(384).also { bytes ->
        val hex = RFC5054_3072_PRIME_HEX
        for (i in hex.indices step 2) {
            bytes[i / 2] = ((Character.digit(hex[i], 16) shl 4) + Character.digit(hex[i + 1], 16)).toByte()
        }
    }
    private val PRIME_N = BigInteger(1, PRIME_N_BYTES)
    private val GENERATOR_G = BigInteger.valueOf(5)
    private val GENERATOR_G_BYTES = byteArrayOf(5)
    private const val SRP_USERNAME = "Pair-Setup"

    val HKDF_CLIENT_ENCRYPT_INFO = "ClientEncrypt-main".toByteArray(StandardCharsets.UTF_8)
    val HKDF_SERVER_ENCRYPT_INFO = "ServerEncrypt-main".toByteArray(StandardCharsets.UTF_8)

    /** Resultado del lado cliente del Pair-Setup. */
    class ClientKeys(
        val clientPublicA: ByteArray,
        val clientProofM1: ByteArray,
        val expectedServerProofM2: ByteArray,
        val sharedSecretK: ByteArray
    )

    fun computeClientKeys(
        salt: ByteArray,
        serverPublicB: ByteArray,
        sixDigitCode: String,
        privateExponentOverride: ByteArray? = null
    ): ClientKeys {
        require(salt.isNotEmpty()) { "La sal SRP está vacía" }
        require(serverPublicB.isNotEmpty() && serverPublicB.size <= 384) { "Clave pública B inválida" }

        val b = BigInteger(1, serverPublicB)
        require(b.signum() > 0 && b < PRIME_N) { "B fuera de rango del grupo SRP" }

        val privateBytes = privateExponentOverride ?: ByteArray(32).also { SecureRandom().nextBytes(it) }
        val a = BigInteger(1, privateBytes).add(BigInteger.valueOf(3072L))
        val publicA = GENERATOR_G.modPow(a, PRIME_N)
        check(publicA.mod(PRIME_N).signum() != 0) { "Clave pública A degenerada" }
        val aBytes = unsignedBytes(publicA)

        val k = BigInteger(1, sha512(PRIME_N_BYTES, pad384(GENERATOR_G_BYTES)))
        check(k.signum() != 0) { "Multiplicador SRP k == 0" }
        val u = BigInteger(1, sha512(pad384(aBytes), pad384(serverPublicB)))
        check(u.signum() != 0) { "Parámetro SRP u == 0" }
        val x = BigInteger(
            1,
            sha512(
                salt,
                sha512(
                    "$SRP_USERNAME:".toByteArray(StandardCharsets.UTF_8),
                    sixDigitCode.toByteArray(StandardCharsets.UTF_8)
                )
            )
        )

        val base = b.subtract(k.multiply(GENERATOR_G.modPow(x, PRIME_N)).mod(PRIME_N)).mod(PRIME_N)
        val exponent = a.add(u.multiply(x))
        val sharedK = sha512(unsignedBytes(base.modPow(exponent, PRIME_N)))

        val hn = sha512(PRIME_N_BYTES)
        val hg = sha512(GENERATOR_G_BYTES)
        val mixed = ByteArray(64) { i -> (hn[i].toInt() xor hg[i].toInt()).toByte() }
        val m1 = sha512(
            mixed,
            sha512(SRP_USERNAME.toByteArray(StandardCharsets.UTF_8)),
            salt, aBytes, serverPublicB, sharedK
        )
        val m2 = sha512(aBytes, m1, sharedK)
        return ClientKeys(aBytes, m1, m2, sharedK)
    }

    fun hkdfSha512(inputKeyMaterial: ByteArray, salt: ByteArray?, info: ByteArray?): ByteArray {
        val realSalt = if (salt == null || salt.isEmpty()) ByteArray(64) else salt
        val extract = Mac.getInstance("HmacSHA512")
        extract.init(SecretKeySpec(realSalt, "HmacSHA512"))
        val prk = extract.doFinal(inputKeyMaterial)

        val expand = Mac.getInstance("HmacSHA512")
        expand.init(SecretKeySpec(prk, "HmacSHA512"))
        val output = ByteArray(32)
        var previous = ByteArray(0)
        var written = 0
        var counter = 1
        while (written < 32) {
            expand.reset()
            if (previous.isNotEmpty()) expand.update(previous)
            if (info != null && info.isNotEmpty()) expand.update(info)
            expand.update(counter.toByte())
            previous = expand.doFinal()
            val chunk = minOf(previous.size, 32 - written)
            System.arraycopy(previous, 0, output, written, chunk)
            written += chunk
            counter++
        }
        return output
    }

    fun chachaEncrypt(key: ByteArray, nonce: ByteArray, aad: ByteArray?, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("ChaCha20-Poly1305")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
        if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    fun chachaDecrypt(key: ByteArray, nonce: ByteArray, aad: ByteArray?, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("ChaCha20-Poly1305")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
        if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    private fun pad384(data: ByteArray): ByteArray {
        if (data.size == 384) return data
        require(data.size < 384) { "Entero supera 384 bytes" }
        val padded = ByteArray(384)
        System.arraycopy(data, 0, padded, 384 - data.size, data.size)
        return padded
    }

    private fun sha512(vararg parts: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-512")
        for (part in parts) if (part.isNotEmpty()) digest.update(part)
        return digest.digest()
    }

    private fun unsignedBytes(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        if (bytes.size <= 1 || bytes[0] != 0.toByte()) return bytes
        var i = 0
        while (i < bytes.size - 1 && bytes[i].toInt() == 0) i++
        return bytes.copyOfRange(i, bytes.size)
    }
}
