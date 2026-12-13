package com.nearwipe.app.ble.nerd

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sesión NeRD: Pair-Setup (SRP-6a M1..M4) + lectura de BasicConfig +
 * NeRDCommandEACS (borrado), sobre los flujos de un socket L2CAP ya conectado
 * (PSM 0x82). Implementación propia en Kotlin a partir del flujo documentado
 * por la investigación open source (rhcp011235/erase-tool) y verificado por su
 * autor contra un iPhone real.
 *
 * Seguridad incorporada (mejoras frente a las herramientas comerciales):
 *  - El borrado requiere llamada EXPLÍCITA a [eraseOnHeldSession] (doble
 *    confirmación en la UI aparte).
 *  - Re-audita BasicConfig justo antes de enviar EACS.
 *  - Registra todo en el log de la sesión para el historial de auditoría.
 *  - Aviso al usuario de que el Bloqueo de activación permanece.
 */
class NerdSession(
    input: InputStream,
    output: OutputStream,
    private val callback: Callback
) {
    interface Callback {
        fun onLog(message: String)

        /** Bloquea hasta que el usuario introduce el código de 6 dígitos (o null para cancelar). */
        fun onRequestPairingPin(): String?

        fun onBasicConfigReceived(profile: Map<String, Any?>, ready: Boolean)

        fun onSessionFinished(success: Boolean, message: String)
    }

    private val framing = NerdFraming(input, output)
    private var cipherState: NerdFraming.StreamCipherState? = null
    private var transactionId: Int
    private val eacsAlreadySent = AtomicBoolean(false)

    init {
        var seed = SecureRandom().nextInt() and Int.MAX_VALUE
        if (seed == 0) seed = 1
        transactionId = seed
    }

    private fun nextTransactionId(): Int {
        transactionId = (transactionId + 1) and Int.MAX_VALUE
        if (transactionId == 0) transactionId = 1
        return transactionId
    }

    /**
     * Portón de auditoría: el perfil que el teléfono reporta en BasicConfig debe
     * corresponder a un dispositivo en el menú de recuperación con mensajería
     * activa ("NeRDIntentRecoveryMenu", versión 2).
     */
    fun isRecoveryMenuProfile(profile: Map<String, Any?>?): Boolean {
        if (profile == null) return false
        if ("NeRDIntentRecoveryMenu" != profile["NeRDIntent"]) return false
        if (true != profile["NeRDSupportsMessaging"]) return false
        if (true != profile["NeRDSupportsOOBMessaging"]) return false
        val version = profile["NeRDVersionKey"]
        val versionValue = (version as? Number)?.toLong() ?: -1L
        return versionValue == 2L
    }

    /** Empareja (SRP con código de 6 dígitos), lee BasicConfig y DEJA LA SESIÓN ABIERTA. */
    fun pairAndCheck(): Boolean {
        return try {
            establishSession()
            val profile = fetchBasicConfig()
            val ready = isRecoveryMenuProfile(profile)
            callback.onBasicConfigReceived(profile, ready)
            if (!ready) {
                callback.onSessionFinished(false, "El dispositivo no está en modo de recuperación compatible. No se envió ninguna orden.")
                return false
            }
            callback.onLog("Sesion establecida y abierta. El borrado reutilizará este emparejamiento (sin segundo código).")
            true
        } catch (e: Exception) {
            callback.onSessionFinished(false, describe(e))
            false
        }
    }

    /**
     * Envía el borrado por la sesión ya establecida por [pairAndCheck]. Re-lee y
     * re-audita BasicConfig inmediatamente antes de enviar EACS.
     */
    fun eraseOnHeldSession() {
        try {
            val profile = fetchBasicConfig()
            val ready = isRecoveryMenuProfile(profile)
            callback.onBasicConfigReceived(profile, ready)
            if (!ready) {
                callback.onSessionFinished(false, "El dispositivo ya no está en modo compatible. No se envió ninguna orden.")
                return
            }
            sendEacsAndAwait()
        } catch (e: Exception) {
            callback.onSessionFinished(false, describe(e))
        }
    }

    private fun describe(e: Exception): String {
        val base = e.message ?: "Conexión interrumpida."
        val suffix = if (eacsAlreadySent.get()) {
            " (La orden de borrado ya fue enviada: observa la pantalla del dispositivo.)"
        } else ""
        return base + suffix
    }

    /** Pair-Setup (SRP M1..M4) hasta sesión cifrada con claves. */
    @Throws(IOException::class)
    private fun establishSession() {
        val m1Tlv = ByteArrayOutputStream()
        writeTlv8(m1Tlv, 0, byteArrayOf(0))
        writeTlv8(m1Tlv, 6, byteArrayOf(1))
        writeTlv8(m1Tlv, 19, byteArrayOf(16))
        callback.onLog("Solicitando código de emparejamiento al dispositivo…")
        sendUnencryptedPairSetup(NerdFraming.FRAME_PS_START, m1Tlv.toByteArray())

        val m2 = readPairSetupTlv()
        val salt = m2[2] ?: throw IOException("El dispositivo no envió la sal SRP.")
        val serverPublicB = m2[3] ?: throw IOException("El dispositivo no envió su clave SRP.")

        callback.onLog("El dispositivo ya está mostrando el código de 6 dígitos.")
        val code = callback.onRequestPairingPin() ?: throw IOException("Operación cancelada por el usuario.")
        if (!Regex("^[0-9]{6}$").matches(code)) throw IOException("PIN inválido: introduce 6 dígitos.")

        callback.onLog("Verificando el código de 6 dígitos…")
        val srp = Srp6a.computeClientKeys(salt, serverPublicB, code)

        val m3Tlv = ByteArrayOutputStream()
        writeTlv8(m3Tlv, 6, byteArrayOf(3))
        writeTlv8(m3Tlv, 3, srp.clientPublicA)
        writeTlv8(m3Tlv, 4, srp.clientProofM1)
        sendUnencryptedPairSetup(NerdFraming.FRAME_PS_NEXT, m3Tlv.toByteArray())

        val serverProofM2 = readPairSetupTlv()[4]
            ?: throw IOException("Falta la prueba del servidor.")
        if (!MessageDigest.isEqual(serverProofM2, srp.expectedServerProofM2)) {
            throw IOException("PIN incorrecto (la prueba del servidor no coincide). Revisa la pantalla e inténtalo de nuevo.")
        }
        callback.onLog("Emparejamiento verificado correctamente.")

        cipherState = NerdFraming.StreamCipherState(
            Srp6a.hkdfSha512(srp.sharedSecretK, null, Srp6a.HKDF_CLIENT_ENCRYPT_INFO),
            Srp6a.hkdfSha512(srp.sharedSecretK, null, Srp6a.HKDF_SERVER_ENCRYPT_INFO)
        )
        callback.onLog("Sesión segura establecida (ChaCha20-Poly1305).")
    }

    @Throws(IOException::class)
    private fun fetchBasicConfig(): Map<String, Any?> {
        val request = linkedMapOf<String, Any?>(
            "NeRDVersionKey" to 2L,
            "NeRDSupportsMessaging" to true,
            "NeRDSupportsOOBMessaging" to true
        )
        val txn = nextTransactionId()
        callback.onLog("Comprobando la configuración de recuperación del dispositivo…")
        val message = linkedMapOf<Any, Any?>(
            1L to 2L,
            2L to request,
            3L to "_bsCf",
            4L to txn.toLong()
        )
        sendEncryptedOpack(message)
        return readBasicConfigResponse(txn)
    }

    @Throws(IOException::class)
    private fun sendEacsAndAwait() {
        if (!eacsAlreadySent.compareAndSet(false, true)) {
            throw IllegalStateException("La orden de borrado ya fue enviada.")
        }
        val command = linkedMapOf<String, Any?>("NeRDCommand" to "NeRDCommandEACS")
        val txn = nextTransactionId()
        callback.onLog("Enviando la orden de borrado (EACS) al dispositivo…")
        val message = linkedMapOf<Any, Any?>(
            1L to 1L,
            2L to command,
            3L to "osrEventID",
            4L to txn.toLong()
        )
        sendEncryptedOpack(message)

        callback.onLog("Esperando la confirmación del dispositivo…")
        val reportedState: String
        while (true) {
            val m = readEncryptedOpack()
            val type = (m[1L] as? Number)?.toLong() ?: -1L
            if (type != 1L) continue
            val event = m[3L]
            val body = m[2L]
            if (event == "osrEventID" && body is Map<*, *>) {
                val state = body["NeRDState"]
                if (state is String) { reportedState = state; break }
            }
        }
        when (reportedState) {
            "NeRDStateEACSSuccess" -> {
                callback.onLog("El dispositivo confirmó la orden de borrado. Finalizando…")
                callback.onSessionFinished(true, "Borrado iniciado correctamente. El dispositivo se reiniciará y se borrará. El Bloqueo de activación permanece.")
            }
            "NeRDStateEACSFailed" ->
                callback.onSessionFinished(false, "El dispositivo rechazó la orden de borrado.")
            else ->
                callback.onSessionFinished(false, "Estado inesperado del dispositivo: $reportedState")
        }
    }

    @Throws(IOException::class)
    private fun sendUnencryptedPairSetup(frameType: Int, tlv: ByteArray) {
        val wrapper = linkedMapOf<String, Any?>("_pd" to tlv)
        val encoded = OpackCodec.encode(wrapper)
        framing.writeFrame(NerdFraming.buildHeader(frameType, encoded.size), encoded)
    }

    /** Lee una respuesta Pair-Setup (tipo PS_NEXT) y devuelve el TLV8 de "_pd". */
    @Throws(IOException::class)
    private fun readPairSetupTlv(): Map<Int, ByteArray> {
        val frame = framing.readFrame()
        if (frame.frameType == NerdFraming.FRAME_NOOP || frame.frameType == NerdFraming.FRAME_PS_CONFIG) {
            return readPairSetupTlv()
        }
        if (frame.frameType != NerdFraming.FRAME_PS_NEXT) {
            throw IOException("Respuesta inesperada del dispositivo durante el emparejamiento (tipo ${frame.frameType}).")
        }
        val decoded = OpackCodec.decode(frame.payload)
        if (decoded !is Map<*, *>) throw IOException("Formato de respuesta de emparejamiento inválido.")
        if (decoded.containsKey("_ec") || decoded.containsKey("_em")) {
            throw IOException("El dispositivo rechazó la solicitud de emparejamiento.")
        }
        val pairingData = decoded["_pd"]
        if (pairingData !is ByteArray) throw IOException("Faltan los datos de emparejamiento.")
        val tlv = parseTlv8(pairingData)
        val errorCode = tlv[7]
        if (errorCode != null && errorCode.isNotEmpty()) throw IOException(pairSetupErrorName(errorCode[0].toInt() and 255))
        return tlv
    }

    @Throws(IOException::class)
    private fun sendEncryptedOpack(message: Map<Any, Any?>) {
        val state = cipherState ?: throw IOException("Sesión no establecida.")
        val encoded = OpackCodec.encode(message)
        val header = NerdFraming.buildHeader(NerdFraming.FRAME_E_OPACK, encoded.size + 16)
        val ciphertext = Srp6a.chachaEncrypt(state.encryptKey, state.txNonce, header, encoded)
        state.incrementTxNonce()
        framing.writeFrame(header, ciphertext)
    }

    @Throws(IOException::class)
    private fun readEncryptedOpack(): Map<Any, Any?> {
        val state = cipherState ?: throw IOException("Sesión no establecida.")
        var frame = framing.readFrame()
        while (frame.frameType == NerdFraming.FRAME_NOOP) frame = framing.readFrame()
        if (frame.frameType != NerdFraming.FRAME_E_OPACK) {
            throw IOException("Tipo de trama inesperado esperando respuesta cifrada (${frame.frameType}).")
        }
        val plaintext = Srp6a.chachaDecrypt(state.decryptKey, state.rxNonce, frame.header4, frame.payload)
        state.incrementRxNonce()
        val decoded = OpackCodec.decode(plaintext)
        @Suppress("UNCHECKED_CAST")
        return decoded as? Map<Any, Any?> ?: throw IOException("Respuesta cifrada inválida.")
    }

    @Throws(IOException::class)
    private fun readBasicConfigResponse(transaction: Int): Map<String, Any?> {
        val message: Map<Any, Any?>
        while (true) {
            val m = readEncryptedOpack()
            val type = (m[1L] as? Number)?.toLong() ?: -1L
            val id = (m[4L] as? Number)?.toLong() ?: -1L
            if (type == 3L && id == transaction.toLong()) { message = m; break }
        }
        if (message.containsKey("_ec") || message.containsKey("_em")) {
            throw IOException("El dispositivo rechazó la comprobación de estado.")
        }
        val body = message[2L]
        if (body !is Map<*, *>) throw IOException("Faltan los detalles de estado del dispositivo.")
        val profile = LinkedHashMap<String, Any?>()
        for ((k, v) in body) if (k is String) profile[k] = v
        return profile
    }

    companion object {
        private fun writeTlv8(out: ByteArrayOutputStream, type: Int, value: ByteArray) {
            if (value.isEmpty()) {
                out.write(type and 255)
                out.write(0)
                return
            }
            var offset = 0
            while (offset < value.size) {
                val chunk = minOf(255, value.size - offset)
                out.write(type and 255)
                out.write(chunk)
                out.write(value, offset, chunk)
                offset += chunk
            }
        }

        private fun parseTlv8(data: ByteArray): Map<Int, ByteArray> {
            val chunks = LinkedHashMap<Int, ByteArrayOutputStream>()
            var offset = 0
            while (offset < data.size) {
                if (data.size - offset < 2) throw IllegalArgumentException("Datos de emparejamiento incompletos.")
                val type = data[offset].toInt() and 255
                val length = data[offset + 1].toInt() and 255
                offset += 2
                if (length > data.size - offset) throw IllegalArgumentException("Datos de emparejamiento incompletos.")
                chunks.getOrPut(type) { ByteArrayOutputStream() }.apply { write(data, offset, length) }
                offset += length
            }
            val result = LinkedHashMap<Int, ByteArray>()
            for ((k, v) in chunks) result[k] = v.toByteArray()
            return result
        }

        private fun pairSetupErrorName(code: Int): String = when (code) {
            2 -> "PIN incorrecto. Inténtalo de nuevo."
            3 -> "Demasiados intentos. Espera un momento y reintenta."
            4 -> "Número máximo de sesiones de emparejamiento en el dispositivo."
            5 -> "Número máximo de intentos de PIN superado."
            6 -> "Emparejamiento no disponible en el dispositivo."
            7 -> "El dispositivo está ocupado actualmente."
            else -> "Emparejamiento fallido (código $code)."
        }
    }
}
