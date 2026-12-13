package com.nearwipe.app.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Textos de la interfaz con selector de idioma (paridad con LanguageActivity de
 * las apps analizadas). Español por defecto; inglés opcional. Sin dependencias
 * externas: los recursos se resuelven en memoria y se persiste la elección.
 */
object UiStrings {

    var language by mutableStateOf("es")
        private set

    private const val PREFS = "nearwipe_prefs"
    private const val KEY_LANG = "language"

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        language = prefs.getString(KEY_LANG, "es") ?: "es"
    }

    fun setLanguage(context: Context, value: String) {
        language = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_LANG, value).apply()
    }

    /** ¿Es la primera vez que se abre la app (para el diálogo de idioma)? */
    fun isFirstRun(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean("first_run", true)

    fun markFirstRunDone(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("first_run", false).apply()
    }

    private val es = mapOf(
        "app" to "NearWipe",
        "history" to "Historial",
        "help" to "Ayuda",
        "language" to "Idioma",
        "about" to "Acerca de",
        "onlyCompatible" to "Solo compatibles",
        "diagnostics" to "Diagnóstico",
        "nearbyDevices" to "Dispositivos cercanos",
        "auditLog" to "Registro de auditoría",
        "scan" to "Escanear",
        "stopScan" to "Detener escaneo",
        "eraseDevice" to "BORRAR DISPOSITIVO",
        "disconnect" to "Desconectar",
        "connectPair" to "Conectar y emparejar",
        "target" to "objetivo",
        "unnamed" to "Sin nombre",
        "waiting" to "En espera",
        "waitingDetail" to "Sin conexión.",
        "scanning" to "Escaneando…",
        "scanningDetail" to "Buscando dispositivos cercanos.",
        "connecting" to "Conectando…",
        "enterPin" to "Introduce el PIN",
        "enterPinDetail" to "El dispositivo muestra un PIN de 6 dígitos: escríbelo para emparejar",
        "connected" to "Conectado",
        "pairing" to "Emparejando…",
        "pairingDetail" to "Intercambio de claves seguras con",
        "ready" to "Listo",
        "readyDetail" to "Dispositivo listo para borrar:",
        "erasing" to "Borrando…",
        "erased" to "Borrado completado",
        "error" to "Error",
        "pinTitle" to "PIN del dispositivo",
        "pinBody" to "Escribe el PIN de 6 dígitos que muestra el dispositivo (el dispositivo de referencia lo imprime en su consola).",
        "nerdPinBody" to "Escribe el código de 6 dígitos que aparece AHORA en la pantalla del iPhone/iPad. El código caduca en segundos si no lo introduces: si desaparece, vuelve a emparejar.",
        "nerdBadge" to "iPhone/iPad en recovery",
        "confirmEraseNerdBody" to "Se enviará la orden de borrado (EACS) al iPhone/iPad: se borrarán TODOS los datos y el dispositivo se reiniciará. El Bloqueo de activación y la vinculación a la cuenta Apple PERMANECEN. Solo con dispositivos tuyos o autorizados. Para confirmar, escribe BORRAR en mayúsculas.",
        "pair" to "Emparejar",
        "cancel" to "Cancelar",
        "confirmEraseTitle" to "¿Borrar el dispositivo?",
        "confirmEraseBody" to "Esta acción es destructiva: se borrarán todos los datos del dispositivo. El Bloqueo de activación y la vinculación a la cuenta del fabricante permanecen. Para confirmar, escribe BORRAR en mayúsculas.",
        "eraseForever" to "Borrar definitivamente",
        "historyTitle" to "Historial de borrados",
        "exportCsv" to "Exportar CSV",
        "close" to "Cerrar",
        "noHistory" to "Todavía no hay operaciones de borrado registradas.",
        "emptyScan" to "Pulsa \"Escanear\" y acerca el dispositivo.\nSe detectará automáticamente.",
        "helpText" to "1. Pon el dispositivo en modo emparejamiento.\n\n   iPhone/iPad (recovery inalámbrico): desde la pantalla de bloqueo sin contraseña aparece \"Borrar iPhone\" (con modo avión activado), o en la pantalla clásica de recovery pulsa el botón lateral unas 10 veces hasta ver DOS teléfonos superpuestos: ahí se anuncia por BLE.\n\n2. Escanea y elige el dispositivo. Los compatibles aparecen marcados como \"objetivo\".\n\n3. Escribe el PIN/código de 6 dígitos que muestra el dispositivo.\n\n4. Cuando esté \"Listo\", pulsa BORRAR DISPOSITIVO y confirma escribiendo BORRAR.\n\nNota: el protocolo de borrado de iPhone/iPad es propietario de Apple; NearWipe no lo replica. Para eso, usa los proyectos open source de referencia (erase-tool, version-safe-erase).",
        "aboutText" to "NearWipe v2.3.0\n\nApp original y 100% GRATIS: sin licencias, sin registro y sin servidores.\n\n• Protocolo propio NearWipe (ECDH P-256 + PIN + ChaCha20-Poly1305) para dispositivos compatibles.\n• Soporte NeRD: borra iPhones/iPads en modo \"Nearby Recovery\" con el código de 6 dígitos de la pantalla (investigación open source: rhcp011235/erase-tool).\n\nA diferencia de las herramientas comerciales (iAPro, iEZPro), aquí no se pide serial ni código de registro.",
        "chooseLanguage" to "Elige el idioma / Choose language",
        "ok" to "Aceptar"
    )

    private val en = mapOf(
        "app" to "NearWipe",
        "history" to "History",
        "help" to "Help",
        "language" to "Language",
        "about" to "About",
        "onlyCompatible" to "Compatible only",
        "diagnostics" to "Diagnostics",
        "nearbyDevices" to "Nearby devices",
        "auditLog" to "Audit log",
        "scan" to "Scan",
        "stopScan" to "Stop scanning",
        "eraseDevice" to "ERASE DEVICE",
        "disconnect" to "Disconnect",
        "connectPair" to "Connect and pair",
        "target" to "target",
        "unnamed" to "Unnamed",
        "waiting" to "Waiting",
        "waitingDetail" to "No connection.",
        "scanning" to "Scanning…",
        "scanningDetail" to "Looking for nearby devices.",
        "connecting" to "Connecting…",
        "enterPin" to "Enter the PIN",
        "enterPinDetail" to "The device shows a 6-digit PIN: type it to pair",
        "connected" to "Connected",
        "pairing" to "Pairing…",
        "pairingDetail" to "Secure key exchange with",
        "ready" to "Ready",
        "readyDetail" to "Device ready to erase:",
        "erasing" to "Erasing…",
        "erased" to "Erase completed",
        "error" to "Error",
        "pinTitle" to "Device PIN",
        "pinBody" to "Type the 6-digit PIN displayed by the device (the reference device prints it to its console).",
        "nerdPinBody" to "Type the 6-digit code shown NOW on the iPhone/iPad screen. The code expires within seconds if not entered: if it disappears, pair again.",
        "nerdBadge" to "iPhone/iPad in recovery",
        "confirmEraseNerdBody" to "The erase command (EACS) will be sent to the iPhone/iPad: ALL data will be erased and the device will reboot. Activation Lock and Apple account binding REMAIN. Only with devices you own or are authorized to erase. To confirm, type ERASE in capitals.",
        "pair" to "Pair",
        "cancel" to "Cancel",
        "confirmEraseTitle" to "Erase this device?",
        "confirmEraseBody" to "This action is destructive: all data on the device will be erased. Activation Lock and vendor account binding remain. To confirm, type ERASE in capitals.",
        "eraseForever" to "Erase permanently",
        "historyTitle" to "Erase history",
        "exportCsv" to "Export CSV",
        "close" to "Close",
        "noHistory" to "No erase operations recorded yet.",
        "emptyScan" to "Press \"Scan\" and bring the device close.\nIt will be detected automatically.",
        "helpText" to "1. Put the device into pairing mode.\n\n   iPhone/iPad (wireless recovery): from the lock screen without a passcode, \"Erase iPhone\" appears (with Airplane Mode ON), or on the classic recovery screen press the side button ~10 times until you see TWO overlapping phones: it then advertises over BLE.\n\n2. Scan and pick the device. Compatible ones are marked as \"target\".\n\n3. Type the 6-digit PIN/code shown by the device.\n\n4. When \"Ready\", press ERASE DEVICE and confirm by typing ERASE.\n\nNote: the iPhone/iPad erase protocol is proprietary to Apple; NearWipe does not replicate it. For that, use the open-source reference projects (erase-tool, version-safe-erase).",
        "aboutText" to "NearWipe v2.3.0\n\nOriginal and 100% FREE app: no licenses, no registration, no servers.\n\n• Own NearWipe protocol (ECDH P-256 + PIN + ChaCha20-Poly1305) for compatible devices.\n• NeRD support: erases iPhones/iPads in \"Nearby Recovery\" mode with the 6-digit on-screen code (open-source research: rhcp011235/erase-tool).\n\nUnlike commercial tools (iAPro, iEZPro), no serial or registration code is requested.",
        "chooseLanguage" to "Elige el idioma / Choose language",
        "ok" to "OK"
    )

    /** Traduce una clave al idioma activo. */
    fun t(key: String): String = (if (language == "es") es else en)[key] ?: key

    /** Pasos del protocolo que muestra la línea de progreso (stepper). */
    fun protocolSteps(isNerd: Boolean): List<String> =
        if (isNerd) {
            if (language == "es") listOf(
                "Canal de recuperación",
                "Código de 6 dígitos",
                "Verificación (SRP)",
                "Configuración",
                "Borrado"
            ) else listOf(
                "Recovery channel",
                "6-digit code",
                "Verification (SRP)",
                "Configuration",
                "Erase"
            )
        } else {
            if (language == "es") listOf(
                "Conexión",
                "PIN",
                "Claves de sesión",
                "Listo",
                "Borrado"
            ) else listOf(
                "Connection",
                "PIN",
                "Session keys",
                "Ready",
                "Erase"
            )
        }
}
