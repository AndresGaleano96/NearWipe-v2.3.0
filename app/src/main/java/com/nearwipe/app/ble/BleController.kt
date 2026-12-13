package com.nearwipe.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.nearwipe.app.ble.nerd.NerdDetector
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * Controlador BLE estándar de Android (BluetoothGatt) con sesión segura propia (v2).
 *
 * Flujo: escaneo -> conexión (TRANSPORT_LE) -> MTU -> discover services ->
 * CCCD (una operación GATT cada vez, vía cola) -> handshake ECDH (PUBLIC_KEY en
 * punto crudo) -> listo para enviar "erase" cifrado con PIN y nonces contador.
 *
 * Robustez: cola de operaciones GATT centralizada, fragmentación de tramas salientes
 * según MTU negociado, reensamblado de entrantes, reintento del fallo 133 inicial,
 * timeouts y mensajes claros.
 */
class BleController(private val context: Context) {

    private val manager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
    private val adapter = manager?.adapter
    private var activeGatt: BluetoothGatt? = null
    private var session: SecureSession? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Dispositivos vistos en la sesión de escaneo actual (para NeRD: MAC rotante). */
    val recentDevices = mutableMapOf<String, android.bluetooth.BluetoothDevice>()

    fun isBluetoothEnabled(): Boolean = adapter?.isEnabled == true

    fun getDevice(address: String): BluetoothDevice? = adapter?.getRemoteDevice(address)

    @SuppressLint("MissingPermission")
    fun scan(): Flow<ScannedDevice> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner ?: run {
            close(IllegalStateException("Bluetooth LE no disponible"))
            return@callbackFlow
        }

        // Sin filtro por UUID: mostramos todos los dispositivos BLE cercanos; el ajuste
        // fino (solo compatibles) lo hace el usuario desde la interfaz.
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device
                // Nombre ANUNCIADO (device.name es caché local, vacía hasta conectar).
                val name = result.scanRecord?.deviceName ?: device.name
                val advertisesService = result.scanRecord?.serviceUuids
                    ?.any { it.uuid == GattContract.SERVICE_UUID } == true
                val isTarget = advertisesService ||
                    (name != null && name.startsWith(GattContract.DEVICE_NAME_PREFIX, ignoreCase = true))
                // Dispositivo Apple en modo Nearby Recovery (protocolo NeRD).
                val isNerd = NerdDetector.matches(result.scanRecord)
                // Guardamos el objeto device DE ESTA sesión de escaneo: las
                // direcciones BLE de recovery rotan entre ráfagas.
                if (isNerd) recentDevices[device.address] = device
                trySend(
                    ScannedDevice(
                        address = device.address,
                        name = name,
                        rssi = result.rssi,
                        isTarget = isTarget,
                        isNerd = isNerd
                    )
                )
            }

            override fun onScanFailed(errorCode: Int) {
                close(RuntimeException("Escaneo fallido (código $errorCode)"))
            }
        }

        scanner.startScan(null, settings, callback)
        awaitClose { scanner.stopScan(callback) }
    }.conflate()

    private fun gattStatusMessage(status: Int): String = when (status) {
        133 -> "error genérico de BLE (status 133); a veces es intermitente: reintenta"
        8 -> "conexión agotada (timeout de la pila BLE)"
        19 -> "el dispositivo remoto cerró la conexión"
        22 -> "conexión rechazada por el dispositivo"
        257 -> "error interno de la pila BLE"
        else -> "código $status"
    }

    private fun frameTypeName(type: Int): String = when (type) {
        GattContract.TYPE_HELLO -> "HELLO"
        GattContract.TYPE_PUBLIC_KEY -> "PUBLIC_KEY"
        GattContract.TYPE_ERASE_REQ -> "ERASE_REQ"
        GattContract.TYPE_ERASE_ACK -> "ERASE_ACK"
        GattContract.TYPE_STATUS -> "STATUS"
        GattContract.TYPE_ERROR -> "ERROR"
        else -> "0x%02X".format(type)
    }

    private fun frameTypeOf(frame: ByteArray): Int = frame[3].toInt() and 0xFF

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice, pin: String): Flow<BleEvent> = callbackFlow {
        val session = SecureSession(pin)
        this@BleController.session = session
        val producer = this

        var ctrlRef: BluetoothGattCharacteristic? = null
        var everConnected = false
        var retried = false
        var timeoutJob: Job? = null
        var callbackRef: BluetoothGattCallback? = null

        var negotiatedMtu = 23

        fun emit(event: BleEvent) {
            trySend(event)
        }

        fun cancelTimeout() {
            timeoutJob?.cancel()
            timeoutJob = null
        }

        fun armHandshakeTimeout() {
            cancelTimeout()
            timeoutJob = producer.launch {
                delay(15_000)
                emit(
                    BleEvent.Error(
                        "El dispositivo no respondió al emparejamiento (handshake sin " +
                            "respuesta). ¿Es un dispositivo NearWipe y su PIN es correcto?"
                    )
                )
                close()
            }
        }

        // ---- Cola de operaciones GATT (una sola en vuelo) ----------------------
        val opQueue = ArrayDeque<() -> Unit>()
        var opRunning = false

        fun pumpQueue() {
            if (opRunning) return
            val next = opQueue.removeFirstOrNull() ?: return
            opRunning = true
            next()
        }

        fun opDone() {
            opRunning = false
            pumpQueue()
        }

        // ---- Escritura de tramas con fragmentación ------------------------------
        var writeBytes: ByteArray? = null
        var writeOffset = 0

        fun writeNextChunk(g: BluetoothGatt) {
            val ctrl = ctrlRef ?: return
            val bytes = writeBytes ?: return
            val chunkSize = negotiatedMtu - 3
            val end = minOf(writeOffset + chunkSize, bytes.size)
            val chunk = bytes.copyOfRange(writeOffset, end)
            @Suppress("DEPRECATION")
            ctrl.value = chunk
            ctrl.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            val ok = g.writeCharacteristic(ctrl)
            if (!ok) {
                writeBytes = null
                emit(BleEvent.Error("Fallo al escribir en el dispositivo."))
                opDone()
            }
        }

        fun enqueueFrame(g: BluetoothGatt, frame: ByteArray) {
            emit(
                BleEvent.Diagnostic(
                    "TX ${frameTypeName(frameTypeOf(frame))} (${frame.size} B, fragmentos de ${negotiatedMtu - 3} B)"
                )
            )
            opQueue.add {
                writeBytes = frame
                writeOffset = 0
                writeNextChunk(g)
            }
            pumpQueue()
        }

        // ---- Reensamblado de tramas entrantes -----------------------------------
        var rxBuf = ByteArray(0)

        fun consumeRx(value: ByteArray) {
            rxBuf = rxBuf + value
            while (rxBuf.size >= 6) {
                val total = runCatching { SecureSession.frameTotalLength(rxBuf) }.getOrElse {
                    rxBuf = ByteArray(0) // basura: reiniciamos buffer
                    return
                }
                if (rxBuf.size < total) break
                val frame = rxBuf.copyOf(total)
                rxBuf = rxBuf.copyOfRange(total, rxBuf.size)
                handleFrame(device, session, frame) { emit(it) }
            }
        }

        val callback = object : BluetoothGattCallback() {

            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                emit(BleEvent.Diagnostic("onConnectionStateChange status=$status newState=$newState"))
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        everConnected = true
                        activeGatt = g
                        emit(BleEvent.Connected(device.address))
                        g.requestMtu(GattContract.MTU)
                    }

                    BluetoothProfile.STATE_DISCONNECTED -> {
                        cancelTimeout()
                        activeGatt = null
                        when {
                            status == BluetoothGatt.GATT_SUCCESS -> {
                                emit(BleEvent.Disconnected(device.address))
                                g.close()
                                close()
                            }
                            !everConnected && !retried -> {
                                // El fallo 133 antes de llegar a conectar es habitual en
                                // Android: un único reintento con un pequeño retardo.
                                retried = true
                                emit(BleEvent.Diagnostic("Conexión inicial fallida (status=$status): reintentando"))
                                g.close()
                                mainHandler.postDelayed({
                                    callbackRef?.let {
                                        activeGatt = device.connectGatt(
                                            context, false, it, BluetoothDevice.TRANSPORT_LE
                                        )
                                    }
                                }, 400)
                            }
                            else -> {
                                emit(BleEvent.Error("No se pudo conectar: ${gattStatusMessage(status)}"))
                                g.close()
                                close()
                            }
                        }
                    }
                }
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) negotiatedMtu = mtu
                emit(BleEvent.Diagnostic("MTU negociado: $mtu"))
                g.discoverServices()
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    emit(BleEvent.Error("Fallo al descubrir servicios: ${gattStatusMessage(status)}"))
                    return
                }
                val uuids = g.services.map { it.uuid.toString().take(8) }
                emit(BleEvent.Diagnostic("Servicios: ${uuids.joinToString()}"))
                val ctrl = g.getService(GattContract.SERVICE_UUID)
                    ?.getCharacteristic(GattContract.CONTROL_CHARACTERISTIC)
                if (ctrl == null) {
                    emit(
                        BleEvent.Error(
                            "Este dispositivo no es compatible con NearWipe: no expone el " +
                                "servicio NearWipe. Solo se puede borrar un dispositivo que " +
                                "ejecute el firmware NearWipe (p. ej. el dispositivo de referencia)."
                        )
                    )
                    g.disconnect()
                    return
                }
                ctrlRef = ctrl
                emit(BleEvent.ServicesDiscovered(device.address))

                g.setCharacteristicNotification(ctrl, true)
                val cccd = ctrl.getDescriptor(GattContract.CCC_DESCRIPTOR)
                if (cccd == null) {
                    emit(BleEvent.Error("El servicio no tiene descriptor de notificaciones."))
                    return
                }
                @Suppress("DEPRECATION")
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                opQueue.add {
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(cccd) // continúa en onDescriptorWrite
                }
                pumpQueue()
            }

            override fun onDescriptorWrite(
                g: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                if (descriptor.uuid != GattContract.CCC_DESCRIPTOR) return
                opDone()
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    emit(BleEvent.Error("No se pudieron activar las notificaciones: ${gattStatusMessage(status)}"))
                    return
                }
                emit(BleEvent.Diagnostic("CCCD activado (notificaciones ON)"))
                // CCCD activado: AHORA enviamos nuestra clave pública (handshake ECDH).
                emit(BleEvent.Pairing(device.address))
                val frame = session.buildFrame(
                    GattContract.TYPE_PUBLIC_KEY,
                    session.ourPublicKey(),
                    encrypt = false
                )
                enqueueFrame(g, frame)
                armHandshakeTimeout()
            }

            // Escritura completada (por fragmento)
            @Suppress("DEPRECATION")
            @Deprecated("Sustituida por la versión con valor en API 33")
            override fun onCharacteristicWrite(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                val bytes = writeBytes ?: return
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    writeBytes = null
                    opDone()
                    emit(BleEvent.Error("Fallo al escribir (status=$status): ${gattStatusMessage(status)}"))
                    return
                }
                writeOffset += negotiatedMtu - 3
                if (writeOffset >= bytes.size) {
                    writeBytes = null
                    opDone()
                } else {
                    writeNextChunk(g)
                }
            }

            // Notificación entrante: API 33+
            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                if (characteristic.uuid != GattContract.CONTROL_CHARACTERISTIC) return
                consumeRx(value)
            }

            // Notificación entrante: Android 12 y anteriores
            @Suppress("DEPRECATION")
            @Deprecated("Sustituida por la versión con valor en API 33")
            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (characteristic.uuid != GattContract.CONTROL_CHARACTERISTIC) return
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                consumeRx(value)
            }
        }

        activeGatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        callbackRef = callback
        awaitClose {
            cancelTimeout()
            activeGatt?.disconnect()
            activeGatt?.close()
            activeGatt = null
        }
    }.conflate()

    private fun handleFrame(
        device: BluetoothDevice,
        session: SecureSession,
        frame: ByteArray,
        emit: (BleEvent) -> Unit
    ) {
        val (t, payload) = try {
            session.parseFrame(frame)
        } catch (e: ReplayException) {
            emit(BleEvent.Diagnostic("RX trama repetida ignorada: ${e.message}"))
            return
        } catch (e: DecryptionException) {
            emit(BleEvent.Error(e.message ?: "Fallo de descifrado"))
            return
        } catch (e: Exception) {
            emit(BleEvent.Diagnostic("RX trama inválida: ${e.message}"))
            return
        }
        emit(BleEvent.Diagnostic("RX ${frameTypeName(t)} (${payload.size} B)"))
        when (t) {
            GattContract.TYPE_PUBLIC_KEY -> {
                runCatching { session.completeHandshake(payload) }
                    .onFailure {
                        emit(BleEvent.Error("Handshake fallido: formato de clave inválido (${it.message})"))
                    }
                    .onSuccess {
                        emit(BleEvent.Ready(device.address))
                    }
            }
            GattContract.TYPE_STATUS -> {
                payload.firstOrNull()?.let { emit(BleEvent.StatusUpdate(it)) }
            }
            GattContract.TYPE_ERASE_ACK -> emit(BleEvent.EraseAck)
            GattContract.TYPE_ERROR -> emit(BleEvent.Error("Dispositivo: ${payload.decodeToString()}"))
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeFrame(g: BluetoothGatt, type: Int, payload: ByteArray, encrypt: Boolean) {
        val frame = session?.buildFrame(type, payload, encrypt) ?: return
        val ctrl = g.getService(GattContract.SERVICE_UUID)
            ?.getCharacteristic(GattContract.CONTROL_CHARACTERISTIC) ?: return
        @Suppress("DEPRECATION")
        ctrl.value = frame
        ctrl.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        g.writeCharacteristic(ctrl)
    }

    /** Envía el comando de borrado (cifrado con la clave de sesión). */
    @SuppressLint("MissingPermission")
    fun sendErase() {
        val gatt = activeGatt ?: return
        if (session?.isReady() != true) return
        writeFrame(
            gatt,
            GattContract.TYPE_ERASE_REQ,
            byteArrayOf(GattContract.CMD_ERASE.toByte()),
            encrypt = true
        )
    }

    fun disconnect() {
        activeGatt?.disconnect()
    }
}

/** Eventos emitidos por [BleController.connect]. */
sealed interface BleEvent {
    data class Connected(val address: String) : BleEvent
    data class ServicesDiscovered(val address: String) : BleEvent
    data class Pairing(val address: String) : BleEvent
    data class Ready(val address: String) : BleEvent
    data class StatusUpdate(val code: Byte) : BleEvent
    data object EraseAck : BleEvent
    data class Disconnected(val address: String) : BleEvent
    data class Error(val message: String) : BleEvent

    /** Mensaje técnico para el modo diagnóstico (log GATT crudo). */
    data class Diagnostic(val text: String) : BleEvent
}
