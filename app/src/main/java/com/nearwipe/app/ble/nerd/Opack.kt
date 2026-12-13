package com.nearwipe.app.ble.nerd

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Codec OPACK (serialización binaria de diccionarios usada por el flujo de
 * recuperación "Nearby" de Apple). Implementación propia en Kotlin a partir de
 * la especificación documentada por la investigación open source
 * (rhcp011235/erase-tool): esquema de tags little-endian con tabla de UIDs.
 *
 * Tags:
 *  0x01 true, 0x02 false, 0x04 null
 *  7..47   entero pequeño (v = tag - 8, rango [-1, 39])
 *  48..51  enteros con signo de 1/2/4/8 bytes (LE)
 *  53/54   float32 / float64
 *  64..100 cadena UTF-8 (64..96 longitud inline 0..32; 97..100 con longitud 1/2/4/8)
 *  112..148 bytes (112..144 inline; 145..148 longitud 1/2/4/8)
 *  160..196 referencia a UID (índice en la tabla)
 *  208..223 lista (208..222 inline; 223 indefinida, terminada en 0x03)
 *  224..239 mapa (224..238 inline; 239 indefinido, terminado en 0x03)
 */
object OpackCodec {

    fun encode(value: Any?): ByteArray {
        val out = ByteArrayOutputStream()
        encodeObject(value, out)
        return out.toByteArray()
    }

    fun decode(data: ByteArray): Any? = Decoder(data).readObject()

    private fun encodeObject(obj: Any?, out: ByteArrayOutputStream) {
        when (obj) {
            null -> out.write(4)
            is Boolean -> out.write(if (obj) 1 else 2)
            is Int -> encodeObject(obj.toLong(), out)
            is Long -> {
                val v = obj
                when {
                    v in -1..39 -> out.write((v + 8).toInt())
                    v in -128..127 -> { out.write(48); out.write(v.toInt() and 0xFF) }
                    v in -32768..32767 -> { out.write(49); writeLe(out, v, 2) }
                    v in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() -> { out.write(50); writeLe(out, v, 4) }
                    else -> { out.write(51); writeLe(out, v, 8) }
                }
            }
            is String -> {
                val bytes = obj.toByteArray(StandardCharsets.UTF_8)
                val len = bytes.size
                when {
                    len <= 32 -> out.write(len or 64)
                    len <= 255 -> { out.write(97); out.write(len) }
                    len <= 65535 -> { out.write(98); writeLe(out, len.toLong(), 2) }
                    else -> { out.write(99); writeLe(out, len.toLong(), 4) }
                }
                out.write(bytes, 0, len)
            }
            is ByteArray -> {
                val len = obj.size
                when {
                    len <= 32 -> out.write(len + 112)
                    len <= 255 -> { out.write(145); out.write(len) }
                    len <= 65535 -> { out.write(146); writeLe(out, len.toLong(), 2) }
                    else -> { out.write(147); writeLe(out, len.toLong(), 4) }
                }
                out.write(obj, 0, len)
            }
            is List<*> -> {
                val size = obj.size
                if (size < 15) {
                    out.write(size or 208)
                    obj.forEach { encodeObject(it, out) }
                } else {
                    out.write(223)
                    obj.forEach { encodeObject(it, out) }
                    out.write(3)
                }
            }
            is Map<*, *> -> {
                val size = obj.size
                if (size < 15) {
                    out.write(size or 224)
                    for ((k, v) in obj) { encodeObject(k, out); encodeObject(v, out) }
                } else {
                    out.write(239)
                    for ((k, v) in obj) { encodeObject(k, out); encodeObject(v, out) }
                    out.write(3)
                }
            }
            else -> throw IllegalArgumentException("Tipo OPACK no soportado: ${obj.javaClass.name}")
        }
    }

    private fun writeLe(out: ByteArrayOutputStream, value: Long, size: Int) {
        for (i in 0 until size) out.write(((value ushr (i * 8)) and 0xFF).toInt())
    }

    private class Decoder(private val buffer: ByteArray) {
        private val uidTable = ArrayList<Any>()
        private var offset = 0

        fun readObject(): Any? {
            val tag = readByte()
            when {
                tag == 1 -> return true
                tag == 2 -> return false
                tag == 4 -> return null
                tag in 7..47 -> return (tag - 8).toLong()
                tag == 48 -> return remember(readSignedInt(1))
                tag == 49 -> return remember(readSignedInt(2))
                tag == 50 -> return remember(readSignedInt(4))
                tag == 51 -> return remember(readSignedInt(8))
                tag == 53 -> return remember(Float.fromBits(readUnsignedInt(4).toInt()))
                tag == 54 -> return remember(Double.fromBits(readUnsignedInt(8)))
                tag in 64..100 -> {
                    val length = when {
                        tag <= 96 -> tag - 64
                        tag == 97 -> readUnsignedInt(1).toInt()
                        tag == 98 -> readUnsignedInt(2).toInt()
                        tag == 99 -> readUnsignedInt(4).toInt()
                        else -> readUnsignedInt(8).toInt()
                    }
                    val s = String(readBytes(length), StandardCharsets.UTF_8)
                    if (s.isNotEmpty()) uidTable.add(s)
                    return s
                }
                tag in 112..148 -> {
                    val length = when {
                        tag <= 144 -> tag - 112
                        tag == 145 -> readUnsignedInt(1).toInt()
                        tag == 146 -> readUnsignedInt(2).toInt()
                        tag == 147 -> readUnsignedInt(4).toInt()
                        else -> readUnsignedInt(8).toInt()
                    }
                    val bytes = readBytes(length)
                    if (bytes.size >= 2) uidTable.add(bytes)
                    return bytes
                }
                tag in 160..196 -> {
                    val index = when {
                        tag <= 192 -> tag - 160
                        tag == 193 -> readUnsignedInt(1).toInt()
                        tag == 194 -> readUnsignedInt(2).toInt()
                        tag == 195 -> readUnsignedInt(3).toInt()
                        else -> readUnsignedInt(4).toInt()
                    }
                    if (index < 0 || index >= uidTable.size)
                        throw IllegalArgumentException("Índice OPACK UID inválido: $index")
                    return uidTable[index]
                }
                tag in 208..223 -> {
                    val list = ArrayList<Any>()
                    if (tag < 223) {
                        repeat(tag - 208) { list.add(readObject() as Any) }
                    } else {
                        while (offset < buffer.size && (buffer[offset].toInt() and 0xFF) != 3) list.add(readObject() as Any)
                        readByte()
                    }
                    return list
                }
                tag in 224..239 -> {
                    val map = LinkedHashMap<Any, Any?>()
                    if (tag < 239) {
                        repeat(tag - 224) { map[readObject() as Any] = readObject() }
                    } else {
                        while (offset < buffer.size && (buffer[offset].toInt() and 0xFF) != 3) map[readObject() as Any] = readObject()
                        readByte()
                    }
                    return map
                }
                else -> throw IllegalArgumentException("Tag OPACK no soportado: 0x${Integer.toHexString(tag)}")
            }
        }

        private fun remember(v: Any): Any { uidTable.add(v); return v }

        private fun readByte(): Int {
            if (offset >= buffer.size) throw IllegalArgumentException("EOF inesperado en OPACK")
            return buffer[offset++].toInt() and 0xFF
        }

        private fun readBytes(length: Int): ByteArray {
            if (length < 0 || buffer.size - offset < length)
                throw IllegalArgumentException("EOF leyendo $length bytes OPACK")
            val result = ByteArray(length)
            System.arraycopy(buffer, offset, result, 0, length)
            offset += length
            return result
        }

        private fun readUnsignedInt(size: Int): Long {
            if (buffer.size - offset < size) throw IllegalArgumentException("EOF en entero OPACK")
            var value = 0L
            for (i in 0 until size) value = value or ((buffer[offset++].toLong() and 0xFF) shl (i * 8))
            return value
        }

        private fun readSignedInt(size: Int): Long {
            val value = readUnsignedInt(size)
            if (size >= 8) return value
            val signBit = 1L shl (size * 8 - 1)
            return if (value and signBit != 0L) value or (-(signBit shl 1)) else value
        }
    }
}
