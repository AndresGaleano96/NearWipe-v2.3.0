package com.nearwipe.app.ble

/**
 * Modelo de un dispositivo detectado durante el escaneo BLE.
 *
 * @param address  MAC del dispositivo (identificador estable para conectar).
 * @param name     Nombre anunciado (puede ser null si el dispositivo no lo emite).
 * @param rssi     Intensidad de señal; valores más altos = más cerca.
 * @param isTarget True si anuncia el servicio NearWipe propio.
 * @param isNerd   True si es un dispositivo Apple en modo "Nearby Recovery"
 *                 (anuncio 0x0F/0x25 de Apple) — protocolo NeRD.
 */
data class ScannedDevice(
    val address: String,
    val name: String?,
    val rssi: Int,
    val isTarget: Boolean,
    val isNerd: Boolean = false,
    val lastSeen: Long = System.currentTimeMillis()
)
