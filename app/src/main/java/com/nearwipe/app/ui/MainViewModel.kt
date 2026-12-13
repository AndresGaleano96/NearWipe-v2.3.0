package com.nearwipe.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nearwipe.app.ble.BleController
import com.nearwipe.app.ble.BleEvent
import com.nearwipe.app.ble.GattContract
import com.nearwipe.app.ble.ScannedDevice
import com.nearwipe.app.ble.nerd.NerdController
import com.nearwipe.app.ble.nerd.PinRequestLatch
import com.nearwipe.app.data.AuditLog
import com.nearwipe.app.data.AuditRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Estado de la interfaz, modelado como máquina de estados. */
sealed interface UiState {
    data object Idle : UiState
    data object Scanning : UiState
    data class Connecting(val address: String) : UiState
    data class AwaitingPin(val address: String, val isNerd: Boolean = false) : UiState
    data class Connected(val address: String) : UiState
    data class Pairing(val address: String) : UiState
    data class Ready(val address: String) : UiState
    data class Erasing(val address: String) : UiState
    data class Erased(val address: String) : UiState
    data class Error(val message: String) : UiState
}

/**
 * Orquesta ambos perfiles:
 *  - NearWipe (protocolo propio): escaneo -> PIN -> conexión GATT/emparejamiento
 *    -> "erase" cifrado -> confirmación.
 *  - NeRD (iPhone/iPad en Nearby Recovery): escaneo -> conexión L2CAP PSM 0x82
 *    -> Pair-Setup SRP con el código de 6 dígitos de la pantalla -> BasicConfig
 *    -> NeRDCommandEACS (solo con confirmación explícita).
 * Incluye reconexión automática (3 intentos), filtro "solo compatibles",
 * modo diagnóstico y exportación CSV del registro.
 */
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val ble = BleController(app)
    private val nerd = NerdController()
    private val repo = AuditRepository(app)

    private val _devices = MutableStateFlow<List<ScannedDevice>>(emptyList())
    private val onlyCompatible = MutableStateFlow(false)
    val onlyCompatibleState: StateFlow<Boolean> = onlyCompatible.asStateFlow()

    val devices: StateFlow<List<ScannedDevice>> =
        combine(_devices, onlyCompatible) { list, only ->
            if (only) list.filter { it.isTarget || it.isNerd } else list
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow<UiState>(UiState.Idle)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    val diagnosticsEnabled = MutableStateFlow(false)

    private var scanJob: Job? = null
    private var connectJob: Job? = null

    private var lastAddress: String? = null
    private var lastPin: String? = null
    private var reconnectAttempts = 0
    private var userCancelled = false

    // Perfil del dispositivo actual: NeRD (Apple Nearby Recovery) o NearWipe.
    var lastIsNerd: Boolean = false
        private set

    private val nerdAddresses = mutableSetOf<String>()
    private var nerdLatch: PinRequestLatch? = null
    private var nerdErasing = false

    val logs: StateFlow<List<AuditLog>> = repo.logs.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        emptyList()
    )

    fun setOnlyCompatible(value: Boolean) {
        onlyCompatible.value = value
    }

    fun setDiagnostics(value: Boolean) {
        diagnosticsEnabled.value = value
    }

    fun startScan() {
        if (!ble.isBluetoothEnabled()) {
            _uiState.value = UiState.Error("Activa Bluetooth para continuar.")
            return
        }
        _devices.value = emptyList()
        nerdAddresses.clear()
        _uiState.value = UiState.Scanning
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            try {
                ble.scan().collect { device ->
                    if (device.isNerd) nerdAddresses.add(device.address)
                    _devices.update { list ->
                        (list.filter { it.address != device.address } + device)
                            .sortedByDescending { it.rssi }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // cancelación normal (stopScan): no la tratamos como error
            } catch (e: SecurityException) {
                _uiState.value = UiState.Error("Faltan permisos de Bluetooth: ${e.message}")
            } catch (e: Exception) {
                _uiState.value = UiState.Error("No se pudo escanear: ${e.message}")
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (_uiState.value is UiState.Scanning) {
            _uiState.value = UiState.Idle
        }
    }

    /** Paso 1 de la conexión: para NeRD, conectar+emparejar pide el PIN a mitad. */
    fun requestConnect(address: String) {
        userCancelled = false
        lastAddress = address
        lastIsNerd = address in nerdAddresses
        if (lastIsNerd) {
            nerdErasing = false
            _uiState.value = UiState.Connecting(address)
            viewModelScope.launch(Dispatchers.IO) { nerdConnect(address) }
        } else {
            _uiState.value = UiState.AwaitingPin(address, isNerd = false)
        }
    }

    private suspend fun nerdConnect(address: String) {
        val device = ble.recentDevices[address] ?: ble.getDevice(address)
        if (device == null) {
            withContext(Dispatchers.Main) {
                _uiState.value = UiState.Error("Dispositivo no encontrado: $address")
            }
            return
        }
        val latch = PinRequestLatch { l ->
            viewModelScope.launch {
                _uiState.value = UiState.AwaitingPin(address, isNerd = true)
                nerdLatch = l
            }
        }
        nerdLatch = latch
        val log: (String) -> Unit = { msg -> viewModelScope.launch { repo.log(address, msg) } }
        val ok = nerd.pairAndHold(
            device,
            pinSupplier = { latch.await() },
            log = log,
            onBasicConfig = { profile, ready ->
                viewModelScope.launch {
                    val flags = profile.entries.joinToString { "${it.key}=${it.value}" }
                    repo.log(address, "BasicConfig: $flags (${if (ready) "compatible" else "no compatible"})")
                }
            },
            onFinished = { success, message ->
                viewModelScope.launch {
                    repo.log(address, message)
                    when {
                        success -> {
                            nerdErasing = false
                            _uiState.value = UiState.Erased(address)
                        }
                        else -> _uiState.value = UiState.Error(message)
                    }
                }
            }
        )
        withContext(Dispatchers.Main) {
            nerdLatch = null
            if (ok && !userCancelled) {
                _uiState.value = UiState.Ready(address)
            } else if (!ok && _uiState.value !is UiState.Error) {
                _uiState.value = UiState.Error("No se pudo completar el emparejamiento con $address.")
            }
        }
    }

    fun cancelPin() {
        if (_uiState.value is UiState.AwaitingPin) {
            nerdLatch?.complete(null)
            nerdLatch = null
            if (lastIsNerd) {
                nerd.closeHeld()
                _uiState.value = UiState.Idle
            } else {
                _uiState.value = UiState.Idle
            }
        }
    }

    /** El usuario introdujo el PIN/código: alimenta el latch (NeRD) o inicia el handshake propio. */
    fun onPinEntered(pin: String) {
        val latch = nerdLatch
        if (latch != null) {
            latch.complete(pin)
            nerdLatch = null
            _uiState.value = UiState.Pairing(lastAddress ?: "")
            return
        }
        val address = lastAddress ?: return
        lastPin = pin
        reconnectAttempts = 0
        startConnect(address, pin)
    }

    private fun startConnect(address: String, pin: String) {
        val device = ble.getDevice(address) ?: run {
            _uiState.value = UiState.Error("Dispositivo no encontrado: $address")
            return
        }
        connectJob?.cancel()
        _uiState.value = UiState.Connecting(address)
        connectJob = viewModelScope.launch {
            try {
                ble.connect(device, pin).collect { event ->
                    handleEvent(address, event)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // reconexión o desconexión manual: no es un error
            } catch (e: SecurityException) {
                _uiState.value = UiState.Error("Faltan permisos de Bluetooth: ${e.message}")
            } catch (e: Exception) {
                _uiState.value = UiState.Error("Error de conexión: ${e.message}")
            }
        }
    }

    private suspend fun handleEvent(address: String, event: BleEvent) {
        when (event) {
            is BleEvent.Connected -> {
                _uiState.value = UiState.Connected(address)
                repo.log(address, "Conectado")
            }
            is BleEvent.ServicesDiscovered -> {
                _uiState.value = UiState.Connecting(address)
                repo.log(address, "Servicios descubiertos")
            }
            is BleEvent.Diagnostic -> {
                if (diagnosticsEnabled.value) {
                    repo.log(address, "⚙ ${event.text}")
                }
            }
            is BleEvent.Pairing -> {
                _uiState.value = UiState.Pairing(address)
                repo.log(address, "Emparejando (ECDH + PIN)…")
            }
            is BleEvent.Ready -> {
                reconnectAttempts = 0
                _uiState.value = UiState.Ready(address)
                repo.log(address, "Emparejado y listo")
            }
            is BleEvent.StatusUpdate -> handleStatus(address, event.code)
            is BleEvent.EraseAck -> {
                _uiState.value = UiState.Erasing(address)
                repo.log(address, "Comando de borrado enviado")
            }
            is BleEvent.Disconnected -> {
                repo.log(address, "Desconectado")
                if (userCancelled) return

                val active = _uiState.value
                val inProgress = active is UiState.Connected ||
                    active is UiState.Pairing || active is UiState.Ready ||
                    active is UiState.Erasing
                when {
                    active is UiState.Error -> Unit // no pisamos un error visible
                    !inProgress -> _uiState.value = UiState.Idle
                    reconnectAttempts < 3 && lastPin != null -> {
                        // Reconexión automática (p. ej. se cayó a mitad del borrado).
                        reconnectAttempts++
                        repo.log(address, "Conexión perdida; reconectando ($reconnectAttempts/3)…")
                        _uiState.value = UiState.Connecting(address)
                        delay(1_500)
                        startConnect(address, lastPin!!)
                    }
                    else -> _uiState.value =
                        UiState.Error("Se perdió la conexión con el dispositivo.")
                }
            }
            is BleEvent.Error -> {
                _uiState.value = UiState.Error(event.message)
                repo.log(address, "Error: ${event.message}")
            }
        }
    }

    fun erase() {
        val state = _uiState.value
        val address = when (state) {
            is UiState.Ready -> state.address
            is UiState.Connected -> state.address
            else -> null
        } ?: return

        if (lastIsNerd) {
            if (!nerd.isHolding) {
                _uiState.value = UiState.Error("La sesión de recuperación ya no está abierta; vuelve a emparejar.")
                return
            }
            nerdErasing = true
            _uiState.value = UiState.Erasing(address)
            viewModelScope.launch(Dispatchers.IO) {
                nerd.eraseOnHeldSession()
            }
        } else {
            ble.sendErase()
            _uiState.value = UiState.Erasing(address)
        }
    }

    fun disconnect() {
        userCancelled = true
        nerdErasing = false
        nerd.closeHeld()
        ble.disconnect()
        _uiState.value = UiState.Idle
    }

    private suspend fun handleStatus(address: String, code: Byte) {
        when (code) {
            GattContract.STATUS_ERASING -> {
                _uiState.value = UiState.Erasing(address)
                repo.log(address, "Dispositivo borrando…")
            }
            GattContract.STATUS_ERASED -> {
                _uiState.value = UiState.Erased(address)
                repo.log(address, "Borrado completado")
            }
            GattContract.STATUS_FAILED -> {
                _uiState.value = UiState.Error("El dispositivo reportó fallo en el borrado.")
                repo.log(address, "Borrado fallido")
            }
            else -> Unit // STATUS_IDLE u otro: sin cambios visibles
        }
    }

    /** CSV del registro de auditoría completo (para "Exportar"). */
    fun buildCsv(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return buildString {
            appendLine("fecha_hora,direccion,evento")
            logs.value.sortedBy { it.timestamp }.forEach { row ->
                val msg = row.message.replace("\"", "'")
                appendLine("${fmt.format(Date(row.timestamp))},\"${row.address}\",\"$msg\"")
            }
        }
    }
}
