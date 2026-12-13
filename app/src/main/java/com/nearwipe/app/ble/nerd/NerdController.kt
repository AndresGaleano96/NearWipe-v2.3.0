package com.nearwipe.app.ble.nerd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanRecord
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

/**
 * Glue BLE para el protocolo NeRD: detección del anuncio "Nearby Action" de
 * Apple y conexión L2CAP (PSM 0x82) al canal de recuperación.
 *
 * Detalles clave (documentados por la investigación open source
 * rhcp011235/erase-tool y verificados por su autor contra un iPhone real):
 *  - Anuncio: datos de fabricante de Apple (company ID 0x004C) con AD type
 *    0x0F ("Nearby Action") y subtipo 0x25.
 *  - La dirección BLE rota entre ráfagas de advertising: hay que conectar con
 *    el objeto BluetoothDevice de LA MISMA sesión de escaneo, nunca con una
 *    MAC guardada de antes.
 *  - Transporte: createInsecureL2capChannel(0x82) (API 29+, nuestro minSdk).
 */
object NerdDetector {

    /** ¿Estos datos de fabricante de Apple corresponden a un Nearby Recovery? */
    fun isNearbyRecoveryAdvertisement(data: ByteArray?): Boolean {
        if (data == null || data.size < 2) return false
        var offset = 0
        while (offset + 2 <= data.size) {
            val type = data[offset].toInt() and 255
            val length = data[offset + 1].toInt() and 255
            val valueStart = offset + 2
            if (length > data.size - valueStart) return false
            if (type == 0x0F && length >= 3) {
                val flags = data[valueStart].toInt() and 255
                val subtype = data[valueStart + 1].toInt() and 255
                if (subtype == 0x25) return (flags and 0x80) == 0 || length >= 5
            }
            offset = valueStart + length
        }
        return false
    }

    fun matches(scanRecord: ScanRecord?): Boolean {
        // 0x004C = Apple, Inc. getManufacturerSpecificData devuelve el payload
        // SIN los 2 bytes del company ID.
        val data = scanRecord?.getManufacturerSpecificData(0x004C) ?: return false
        return isNearbyRecoveryAdvertisement(data)
    }
}

/**
 * Orquesta: conectar L2CAP -> [NerdSession.pairAndCheck] (deja sesión abierta)
 * -> [eraseOnHeldSession]. El PIN se pide al UI con un latch bloqueante
 * (el teléfono muestra el código justo entonces).
 */
class NerdController {

    private var heldSocket: BluetoothSocket? = null
    private var heldSession: NerdSession? = null

    val isHolding: Boolean get() = heldSession != null

    /** Empareja y deja la sesión abierta. Se llama desde un hilo de trabajo. */
    @SuppressLint("MissingPermission")
    fun pairAndHold(
        device: BluetoothDevice,
        pinSupplier: () -> String?,
        log: (String) -> Unit,
        onBasicConfig: (Map<String, Any?>, Boolean) -> Unit,
        onFinished: (Boolean, String) -> Unit
    ): Boolean {
        closeHeld()
        var socket: BluetoothSocket? = null
        return try {
            log("Abriendo canal L2CAP de recuperación (PSM 0x82)…")
            socket = device.createInsecureL2capChannel(L2CAP_PSM_NERD)
            socket.connect()
            log("Canal de recuperación abierto. Iniciando emparejamiento…")
            val session = NerdSession(socket.getInputStream(), socket.getOutputStream(),
                object : NerdSession.Callback {
                    override fun onLog(message: String) = log(message)
                    override fun onRequestPairingPin(): String? = pinSupplier()
                    override fun onBasicConfigReceived(profile: Map<String, Any?>, ready: Boolean) =
                        onBasicConfig(profile, ready)
                    override fun onSessionFinished(success: Boolean, message: String) =
                        onFinished(success, message)
                })
            val ok = session.pairAndCheck()
            if (ok) {
                heldSocket = socket
                heldSession = session
                socket = null // propiedad transferida: se mantiene abierto para el borrado
                true
            } else {
                false
            }
        } catch (e: Exception) {
            log("Conexión fallida: ${e.message ?: e.javaClass.simpleName}")
            false
        } finally {
            try { socket?.close() } catch (ignored: Exception) {}
        }
    }

    /** Envía el borrado por la sesión retenida. Se llama desde un hilo de trabajo. */
    fun eraseOnHeldSession(): Boolean {
        val session = heldSession ?: return false
        session.eraseOnHeldSession()
        return true
    }

    fun closeHeld() {
        heldSession = null
        val socket = heldSocket
        heldSocket = null
        try { socket?.close() } catch (ignored: Exception) {}
    }

    companion object {
        const val L2CAP_PSM_NERD = 0x82
    }
}

/** Latch utilitario para pedir el PIN desde el hilo de protocolo al hilo de UI. */
class PinRequestLatch(
    private val requester: (latch: PinRequestLatch) -> Unit
) {
    private val latch = CountDownLatch(1)
    private val answer = AtomicReference<String?>(null)

    /** Llamado desde el hilo de protocolo: bloquea hasta la respuesta del usuario. */
    fun await(): String? {
        requester(this)
        latch.await()
        return answer.get()
    }

    /** Llamado desde el hilo de UI con el PIN (o null si cancela). */
    fun complete(pin: String?) {
        answer.set(pin)
        latch.countDown()
    }
}
