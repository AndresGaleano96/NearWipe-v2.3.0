package com.nearwipe.app.ble.nerd

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Capa de tramas sobre el flujo L2CAP: 1 byte de tipo + 3 bytes de longitud
 * big-endian + payload. Formato documentado por la investigación open source
 * (rhcp011235/erase-tool), verificado contra un dispositivo real por su autor.
 */
class NerdFraming(
    private val inputStream: InputStream,
    private val outputStream: OutputStream
) {
    companion object {
        const val FRAME_INVALID = 0
        const val FRAME_NOOP = 1
        const val FRAME_PS_START = 2
        const val FRAME_PS_NEXT = 3
        const val FRAME_U_OPACK = 4
        const val FRAME_E_OPACK = 5
        const val FRAME_PV_START = 6
        const val FRAME_PV_NEXT = 7
        const val FRAME_PS_CONFIG = 8

        fun buildHeader(frameType: Int, frameLength: Int): ByteArray {
            require(frameLength in 0..0xFFFFFF) { "Longitud de trama inválida: $frameLength" }
            return byteArrayOf(
                (frameType and 255).toByte(),
                ((frameLength shr 16) and 255).toByte(),
                ((frameLength shr 8) and 255).toByte(),
                (frameLength and 255).toByte()
            )
        }
    }

    class Frame(val frameType: Int, val header4: ByteArray, val payload: ByteArray)

    /**
     * Claves ChaCha20-Poly1305 de sesión + nonces que se incrementan en
     * little-endian, uno por dirección.
     */
    class StreamCipherState(encryptKey: ByteArray, decryptKey: ByteArray) {
        val encryptKey: ByteArray = encryptKey.copyOf(32)
        val decryptKey: ByteArray = decryptKey.copyOf(32)
        val txNonce = ByteArray(12)
        val rxNonce = ByteArray(12)

        fun incrementTxNonce() { incrementLittleEndianNonce(txNonce) }
        fun incrementRxNonce() { incrementLittleEndianNonce(rxNonce) }

        private fun incrementLittleEndianNonce(nonce: ByteArray) {
            for (i in nonce.indices) {
                val v = (nonce[i].toInt() and 255) + 1
                nonce[i] = v.toByte()
                if ((v and 255) != 0) return
            }
        }
    }

    @Throws(IOException::class)
    fun readFrame(): Frame {
        val header = readExact(4)
        val frameType = header[0].toInt() and 255
        val length = ((header[1].toInt() and 255) shl 16) or
            ((header[2].toInt() and 255) shl 8) or
            (header[3].toInt() and 255)
        return Frame(frameType, header, if (length > 0) readExact(length) else ByteArray(0))
    }

    @Synchronized
    @Throws(IOException::class)
    fun writeFrame(header: ByteArray, payload: ByteArray?) {
        outputStream.write(header)
        if (payload != null && payload.isNotEmpty()) outputStream.write(payload)
        outputStream.flush()
    }

    @Throws(IOException::class)
    private fun readExact(size: Int): ByteArray {
        val result = ByteArray(size)
        var read = 0
        while (read < size) {
            val n = inputStream.read(result, read, size - read)
            if (n < 0) throw EOFException("Flujo cerrado leyendo $size bytes (recibidos $read)")
            read += n
        }
        return result
    }
}
