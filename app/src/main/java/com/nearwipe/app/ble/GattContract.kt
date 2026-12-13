package com.nearwipe.app.ble

import java.util.UUID

/**
 * Contrato GATT PROPIO para el comando "erase" (diseño original, no copiado de la
 * app analizada ni de HomeKit/HAP).
 *
 * Todo el intercambio viaja por UNA sola característica de control, usando tramas
 * definidas en [SecureSession]. El dispositivo debe implementar este mismo contrato.
 */
object GattContract {

    /** Servicio que debe anunciar el dispositivo para ser detectado. */
    val SERVICE_UUID: UUID =
        UUID.fromString("A1B2C3D4-0000-1000-8000-00805F9B34FB")

    /** Característica de control (write + notify): aquí van todas las tramas. */
    val CONTROL_CHARACTERISTIC: UUID =
        UUID.fromString("A1B2C3D5-0000-1000-8000-00805F9B34FB")

    /** Descriptor de notificación (CCCD). */
    val CCC_DESCRIPTOR: UUID =
        UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    /** MTU negociado; necesario porque la clave pública P-256 (~91 B) no cabe en 23 B. */
    const val MTU = 517

    /** Tipos de trama (ver SecureSession). */
    const val TYPE_HELLO = 0x01
    const val TYPE_PUBLIC_KEY = 0x02
    const val TYPE_ERASE_REQ = 0x03
    const val TYPE_ERASE_ACK = 0x04
    const val TYPE_STATUS = 0x05
    const val TYPE_ERROR = 0x06

    /** Payload del comando de borrado. */
    const val CMD_ERASE = 0x01

    /** Códigos de estado que el dispositivo devuelve en TYPE_STATUS. */
    const val STATUS_IDLE: Byte = 0x00
    const val STATUS_ERASING: Byte = 0x01
    const val STATUS_ERASED: Byte = 0x02
    const val STATUS_FAILED: Byte = 0xFF.toByte()

    /**
     * Filtro de detección opcional. Solo se muestran los dispositivos cuyo nombre
     * anunciado empieza por este prefijo. Vacío = cualquier dispositivo que anuncie
     * SERVICE_UUID.
     */
    const val DEVICE_NAME_PREFIX: String = "NW"

    /** Longitud del PIN que muestra el dispositivo durante el emparejamiento. */
    const val PIN_LENGTH = 6
}
