package com.nearwipe.app.ui

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Comprueba todo lo que NearWipe necesita y muestra una pantalla con acciones
 * concretas mientras falte algo. Solo cuando TODO está listo se muestra el
 * contenido real (HomeScreen). Se re-evalúa al volver de Ajustes o de los
 * diálogos del sistema.
 */
private data class Readiness(
    val hasBle: Boolean,
    val missingPermissions: List<String>,
    val canAskAgain: Boolean, // falso = denegado "no volver a preguntar" → abrir ajustes
    val bluetoothEnabled: Boolean,
    val locationNeeded: Boolean,
    val locationEnabled: Boolean
)

private fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

private fun read(context: Context, askedOnce: Boolean): Readiness {
    val hasBle = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
    val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter: BluetoothAdapter? = manager?.adapter

    val missing = requiredPermissions().filter {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    }
    val activity = context as? Activity
    val rationaleShown = missing.any { p ->
        activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, p) } ?: true
    }
    val canAskAgain = !askedOnce || rationaleShown

    val locationNeeded = Build.VERSION.SDK_INT < Build.VERSION_CODES.S
    val locationEnabled = if (locationNeeded) {
        try {
            Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.LOCATION_MODE
            ) != Settings.Secure.LOCATION_MODE_OFF
        } catch (e: Exception) {
            true // si no se puede leer, no bloqueamos por esto
        }
    } else {
        true
    }

    return Readiness(
        hasBle = hasBle,
        missingPermissions = missing,
        canAskAgain = canAskAgain,
        bluetoothEnabled = adapter?.isEnabled == true,
        locationNeeded = locationNeeded,
        locationEnabled = locationEnabled
    )
}

@Composable
fun PermissionsGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var askedOnce by remember { mutableStateOf(false) }
    var readiness by remember { mutableStateOf(read(context, askedOnce = false)) }

    // Refrescar el estado al volver de Ajustes o de un diálogo del sistema.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                readiness = read(context, askedOnce)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        askedOnce = true
        readiness = read(context, askedOnce)
    }

    val enableBtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { readiness = read(context, askedOnce) }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { readiness = read(context, askedOnce) }

    when {
        !readiness.hasBle -> GateScreen(
            title = "Bluetooth LE no disponible",
            detail = "Este dispositivo no tiene Bluetooth de bajo consumo (BLE), " +
                "que NearWipe necesita para detectar y comunicarse con el dispositivo cercano."
        )

        readiness.missingPermissions.isNotEmpty() -> GateScreen(
            title = "Permisos necesarios",
            detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                "NearWipe necesita el permiso de Bluetooth (\"Cerca de dispositivos\") para " +
                    "buscar y conectarse al dispositivo cercano. No se accede a tu ubicación."
            } else {
                "NearWipe necesita el permiso de ubicación para buscar dispositivos " +
                    "Bluetooth cercanos: es un requisito de Android y no se registra tu posición."
            },
            primaryLabel = "Conceder permisos",
            onPrimary = { permLauncher.launch(requiredPermissions()) },
            secondaryLabel = if (readiness.canAskAgain) null else "Abrir ajustes de la app",
            onSecondary = {
                settingsLauncher.launch(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(Uri.fromParts("package", context.packageName, null))
                )
            }
        )

        !readiness.bluetoothEnabled -> GateScreen(
            title = "Bluetooth apagado",
            detail = "Activa el Bluetooth del teléfono para poder buscar el dispositivo.",
            primaryLabel = "Activar Bluetooth",
            onPrimary = {
                enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            },
            secondaryLabel = "Abrir ajustes de Bluetooth",
            onSecondary = {
                settingsLauncher.launch(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
        )

        readiness.locationNeeded && !readiness.locationEnabled -> GateScreen(
            title = "Ubicación desactivada",
            detail = "En tu versión de Android, el escaneo Bluetooth requiere que los " +
                "servicios de ubicación estén activados (requisito del sistema).",
            primaryLabel = "Abrir ajustes de ubicación",
            onPrimary = {
                settingsLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
        )

        else -> content()
    }
}

@Composable
private fun GateScreen(
    title: String,
    detail: String,
    primaryLabel: String? = null,
    onPrimary: () -> Unit = {},
    secondaryLabel: String? = null,
    onSecondary: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(detail, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (primaryLabel != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = onPrimary, modifier = Modifier.fillMaxWidth()) {
                Text(primaryLabel)
            }
        }
        if (secondaryLabel != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth()) {
                Text(secondaryLabel)
            }
        }
    }
}
