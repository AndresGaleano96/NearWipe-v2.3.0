package com.nearwipe.app.ui

import android.content.Intent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nearwipe.app.ble.ScannedDevice
import com.nearwipe.app.ui.theme.AppColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val devices by viewModel.devices.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val onlyCompatible by viewModel.onlyCompatibleState.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnosticsEnabled.collectAsStateWithLifecycle()

    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showConfirmErase by rememberSaveable { mutableStateOf(false) }
    var pinInput by rememberSaveable { mutableStateOf("") }
    var languageTick by rememberSaveable { mutableStateOf(0) }

    // Diálogo de idioma en el primer arranque
    var showLanguage by rememberSaveable { mutableStateOf(UiStrings.isFirstRun(context)) }
    if (showLanguage) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(UiStrings.t("chooseLanguage")) },
            text = { Text("Español (por defecto) o English") },
            confirmButton = {
                TextButton(onClick = {
                    UiStrings.setLanguage(context, "es")
                    UiStrings.markFirstRunDone(context)
                    languageTick++
                    showLanguage = false
                }) { Text("Español") }
            },
            dismissButton = {
                TextButton(onClick = {
                    UiStrings.setLanguage(context, "en")
                    UiStrings.markFirstRunDone(context)
                    languageTick++
                    showLanguage = false
                }) { Text("English") }
            }
        )
        return
    }

    if (showHistory) {
        HistoryScreen(
            logs = logs,
            onClose = { showHistory = false },
            onExport = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "NearWipe — ${UiStrings.t("auditLog")}")
                    putExtra(Intent.EXTRA_TEXT, viewModel.buildCsv())
                }
                context.startActivity(Intent.createChooser(send, UiStrings.t("exportCsv")))
            }
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🛡", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                UiStrings.t("app"),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "seguro · gratis · sin registro",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    TextButton(onClick = {
                        UiStrings.setLanguage(context, if (UiStrings.language == "es") "en" else "es")
                        languageTick++
                    }) { Text(if (UiStrings.language == "es") "EN" else "ES") }
                    TextButton(onClick = { showHistory = true }) { Text(UiStrings.t("history")) }
                    TextButton(onClick = { showHelp = true }) { Text(UiStrings.t("help")) }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StatusHero(uiState, viewModel.lastIsNerd)

            val ready = uiState is UiState.Ready || uiState is UiState.Connected
            if (ready) {
                EraseBar(
                    isNerd = viewModel.lastIsNerd,
                    onErase = { showConfirmErase = true },
                    onDisconnect = viewModel::disconnect
                )
            } else {
                ScanControls(
                    uiState = uiState,
                    onStartScan = viewModel::startScan,
                    onStopScan = viewModel::stopScan
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(UiStrings.t("onlyCompatible"), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = onlyCompatible, onCheckedChange = viewModel::setOnlyCompatible)
                Spacer(Modifier.width(12.dp))
                Text(UiStrings.t("diagnostics"), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = diagnostics, onCheckedChange = viewModel::setDiagnostics)
            }

            if (uiState is UiState.Scanning) {
                RadarView(devices)
            }

            if (devices.isNotEmpty()) {
                Text(UiStrings.t("nearbyDevices"), style = MaterialTheme.typography.titleSmall)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(devices, key = { it.address }) { device ->
                        DeviceRow(device = device, onConnect = viewModel::requestConnect)
                    }
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("📡", style = MaterialTheme.typography.displaySmall)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            UiStrings.t("emptyScan"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Text(UiStrings.t("auditLog"), style = MaterialTheme.typography.titleSmall)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(0.75f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(logs, key = { it.id }) { log ->
                    Text(
                        "${formatTime(log.timestamp)}  ${log.address.takeLast(5)} — ${log.message}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // ---- Diálogo de PIN -------------------------------------------------------
    val awaitingPin = uiState as? UiState.AwaitingPin
    if (awaitingPin != null) {
        PinDialog(
            isNerd = awaitingPin.isNerd,
            pin = pinInput,
            onPinChange = { s -> if (s.length <= 6 && s.all { it.isDigit() }) pinInput = s },
            onConfirm = {
                viewModel.onPinEntered(pinInput)
                pinInput = ""
            },
            onDismiss = {
                viewModel.cancelPin()
                pinInput = ""
            }
        )
    }

    // ---- Confirmación en dos pasos del borrado --------------------------------
    if (showConfirmErase) {
        ConfirmEraseDialog(
            isNerd = viewModel.lastIsNerd,
            confirmWord = if (UiStrings.language == "es") "BORRAR" else "ERASE",
            onConfirm = {
                showConfirmErase = false
                viewModel.erase()
            },
            onDismiss = { showConfirmErase = false }
        )
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text(UiStrings.t("help")) },
            text = { Text(UiStrings.t("helpText")) },
            confirmButton = {
                TextButton(onClick = { showHelp = false }) { Text(UiStrings.t("ok")) }
            }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text(UiStrings.t("about")) },
            text = { Text(UiStrings.t("aboutText")) },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) { Text(UiStrings.t("ok")) }
            }
        )
    }
}

// ---- Estado → (icono, color, título, detalle) --------------------------------

private data class StatusVisual(val icon: String, val color: Color, val title: String, val detail: String, val showProgress: Boolean)

@Composable
private fun statusVisual(uiState: UiState, isNerd: Boolean): StatusVisual {
    val eraseWord = if (UiStrings.language == "es") "BORRAR" else "ERASE"
    return when (uiState) {
        UiState.Idle -> StatusVisual("⏸", MaterialTheme.colorScheme.onSurfaceVariant, UiStrings.t("waiting"), UiStrings.t("waitingDetail"), false)
        UiState.Scanning -> StatusVisual("📡", AppColors.Info, UiStrings.t("scanning"), UiStrings.t("scanningDetail"), false)
        is UiState.Connecting -> StatusVisual("🔗", AppColors.Info, UiStrings.t("connecting"), uiState.address, false)
        is UiState.AwaitingPin -> StatusVisual("🔢", AppColors.Warning, UiStrings.t("enterPin"),
            if (uiState.isNerd) UiStrings.t("nerdPinBody")
            else "${UiStrings.t("enterPinDetail")} (${uiState.address}).", false)
        is UiState.Connected -> StatusVisual("🔗", AppColors.Info, UiStrings.t("connected"), uiState.address, false)
        is UiState.Pairing -> StatusVisual("🔑", AppColors.Info, UiStrings.t("pairing"),
            "${UiStrings.t("pairingDetail")} ${uiState.address}", true)
        is UiState.Ready -> StatusVisual("✅", AppColors.Success, UiStrings.t("ready"),
            "${UiStrings.t("readyDetail")} ${uiState.address}", false)
        is UiState.Erasing -> StatusVisual("🗑", AppColors.Danger, UiStrings.t("erasing"),
            uiState.address + if (isNerd) " (EACS)" else "", true)
        is UiState.Erased -> StatusVisual("🎉", AppColors.Success, UiStrings.t("erased"), uiState.address, false)
        is UiState.Error -> StatusVisual("⚠", AppColors.Danger, UiStrings.t("error"), uiState.message, false)
    }
}

/** Tarjeta "hero" de estado: icono grande + título + línea de pasos del protocolo. */
@Composable
private fun StatusHero(uiState: UiState, isNerd: Boolean) {
    val v = statusVisual(uiState, isNerd)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, v.color.copy(alpha = 0.35f))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(12),
                    color = v.color.copy(alpha = 0.15f)
                ) {
                    Text(
                        v.icon,
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        v.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = v.color
                    )
                    Text(
                        v.detail,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isNerd && (uiState is UiState.Connecting || uiState is UiState.AwaitingPin ||
                    uiState is UiState.Pairing || uiState is UiState.Ready || uiState is UiState.Erasing ||
                    uiState is UiState.Erased)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = AppColors.Nerd.copy(alpha = 0.15f)
                    ) {
                        Text(
                            "🍎 ${UiStrings.t("nerdBadge")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.Nerd,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            if (v.showProgress) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = v.color,
                    trackColor = v.color.copy(alpha = 0.15f)
                )
            }
            val stepIndex = stepIndexFor(uiState)
            if (stepIndex >= 0) {
                Spacer(Modifier.height(14.dp))
                StepTimeline(
                    steps = UiStrings.protocolSteps(isNerd),
                    current = stepIndex,
                    failed = uiState is UiState.Error
                )
            }
        }
    }
}

/** Índice del paso actual (-1 = sin stepper). */
private fun stepIndexFor(uiState: UiState): Int = when (uiState) {
    is UiState.Connecting -> 0
    is UiState.Connected -> 0
    is UiState.AwaitingPin -> 1
    is UiState.Pairing -> 2
    is UiState.Ready -> 3
    is UiState.Erasing -> 4
    is UiState.Erased -> 5
    else -> -1
}

/** Línea de pasos vertical con círculos, conectores y checkmarks. */
@Composable
private fun StepTimeline(steps: List<String>, current: Int, failed: Boolean) {
    Column {
        steps.forEachIndexed { index, label ->
            val done = index < current
            val isCurrent = index == current
            val color = when {
                failed && isCurrent -> AppColors.Danger
                done -> AppColors.Success
                isCurrent -> AppColors.Info
                else -> MaterialTheme.colorScheme.outline
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(color.copy(alpha = if (done || isCurrent) 0.18f else 0.08f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        when {
                            done -> "✓"
                            isCurrent -> "●"
                            else -> "○"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = color,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (done || isCurrent) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                )
            }
            if (index < steps.lastIndex) {
                Row {
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .width(2.dp)
                            .height(10.dp)
                            .background(if (done) AppColors.Success.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    )
                }
            }
        }
    }
}

/** Barra de acción cuando hay dispositivo listo: BORRAR prominente + desconectar. */
@Composable
private fun EraseBar(isNerd: Boolean, onErase: () -> Unit, onDisconnect: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = AppColors.Danger.copy(alpha = 0.08f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Danger.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onErase()
                },
                modifier = Modifier.weight(2f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.Danger,
                    contentColor = Color(0xFF1F0505)
                )
            ) {
                Text("${UiStrings.t("eraseDevice")} ✕", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = onDisconnect, modifier = Modifier.weight(1f)) {
                Text(UiStrings.t("disconnect"))
            }
        }
    }
}

@Composable
private fun ScanControls(
    uiState: UiState,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit
) {
    val scanning = uiState is UiState.Scanning
    Button(
        onClick = if (scanning) onStopScan else onStartScan,
        modifier = Modifier.fillMaxWidth(),
        colors = if (scanning) ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) else ButtonDefaults.buttonColors()
    ) {
        Text(if (scanning) UiStrings.t("stopScan") else "📡 ${UiStrings.t("scan")}")
    }
}

/** Radar de escaneo con estela rotatoria y blips por tipo. */
@Composable
private fun RadarView(devices: List<ScannedDevice>) {
    val transition = rememberInfiniteTransition(label = "radar")
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep"
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse"
    )
    val primary = MaterialTheme.colorScheme.primary
    val dim = primary.copy(alpha = 0.16f)

    Canvas(modifier = Modifier.fillMaxWidth().height(170.dp)) {
        val cx = size.width / 2
        val cy = size.height / 2
        val r = minOf(cx, cy) - 8.dp.toPx()

        // anillos concéntricos
        for (i in 1..3) {
            drawCircle(
                color = dim,
                radius = r * i / 3f,
                center = Offset(cx, cy),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        // estela del barrido: sector con degradado cuyo ángulo de inicio rota
        drawArc(
            brush = Brush.sweepGradient(
                0f to primary.copy(alpha = 0.0f),
                0.7f to primary.copy(alpha = 0.10f),
                1f to primary.copy(alpha = 0.35f)
            ),
            startAngle = sweep - 60f,
            sweepAngle = 60f,
            useCenter = true,
            topLeft = Offset(cx - r, cy - r),
            size = androidx.compose.ui.geometry.Size(r * 2, r * 2)
        )
        // haz (línea) apuntando al ángulo actual
        val beamRad = Math.toRadians((sweep - 90).toDouble())
        drawLine(
            color = primary,
            start = Offset(cx, cy),
            end = Offset(
                cx + r * kotlin.math.cos(beamRad).toFloat(),
                cy + r * kotlin.math.sin(beamRad).toFloat()
            ),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )

        // blips: objetivo (verde), NeRD (lavanda), resto (tenue)
        devices.take(8).forEachIndexed { idx, dev ->
            val norm = ((100 + dev.rssi) / 70f).coerceIn(0.15f, 1f)
            val a = Math.toRadians(((idx * 47 + 25) % 360).toDouble())
            val px = cx + r * norm * kotlin.math.cos(a).toFloat()
            val py = cy + r * norm * kotlin.math.sin(a).toFloat()
            val color = when {
                dev.isNerd -> AppColors.Nerd
                dev.isTarget -> AppColors.Success
                else -> dim
            }
            if (dev.isNerd || dev.isTarget) {
                // anillo pulsante alrededor del blip
                drawCircle(
                    color = color.copy(alpha = (1f - pulse) * 0.6f),
                    radius = 6.dp.toPx() + 10.dp.toPx() * pulse,
                    center = Offset(px, py),
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
            drawCircle(color = color, radius = 4.dp.toPx(), center = Offset(px, py))
        }
    }
}

@Composable
private fun DeviceRow(device: ScannedDevice, onConnect: (String) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (device.isNerd || device.isTarget)
                MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface
        ),
        border = if (device.isNerd)
            androidx.compose.foundation.BorderStroke(1.dp, AppColors.Nerd.copy(alpha = 0.4f))
        else null
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        device.isNerd -> "🍎"
                        device.isTarget -> "🛡"
                        else -> "•"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    device.name ?: "${UiStrings.t("unnamed")} (${device.address.takeLast(5)})",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${device.rssi} dBm",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                device.address,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (device.isNerd) Badge("🍎 ${UiStrings.t("nerdBadge")}", AppColors.Nerd)
                if (device.isTarget) Badge(UiStrings.t("target"), AppColors.Success)
            }
            Button(
                onClick = { onConnect(device.address) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Text(UiStrings.t("connectPair"))
            }
        }
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.15f)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun PinDialog(
    isNerd: Boolean,
    pin: String,
    onPinChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(UiStrings.t("pinTitle")) },
        text = {
            Column {
                Text(UiStrings.t(if (isNerd) "nerdPinBody" else "pinBody"))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = onPinChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 4.sp
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = pin.length == 6) { Text(UiStrings.t("pair")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(UiStrings.t("cancel")) }
        }
    )
}

@Composable
private fun ConfirmEraseDialog(
    isNerd: Boolean,
    confirmWord: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var text by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🗑 " + UiStrings.t("confirmEraseTitle")) },
        text = {
            Column {
                Text(UiStrings.t(if (isNerd) "confirmEraseNerdBody" else "confirmEraseBody"))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = text == confirmWord) {
                Text(UiStrings.t("eraseForever"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(UiStrings.t("cancel")) }
        }
    )
}

@Composable
private fun HistoryScreen(
    logs: List<com.nearwipe.app.data.AuditLog>,
    onClose: () -> Unit,
    onExport: () -> Unit
) {
    val erased = logs.filter {
        it.message.contains("Borrado") || it.message.contains("borrado") ||
            it.message.contains("Erase") || it.message.contains("erase")
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(UiStrings.t("historyTitle"), style = MaterialTheme.typography.titleLarge)
            Row {
                OutlinedButton(onClick = onExport) { Text(UiStrings.t("exportCsv")) }
                TextButton(onClick = onClose) { Text(UiStrings.t("close")) }
            }
        }
        if (erased.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🗂", style = MaterialTheme.typography.displaySmall)
                    Spacer(Modifier.height(8.dp))
                    Text(UiStrings.t("noHistory"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(erased, key = { it.id }) { row ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                formatFull(row.timestamp),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${row.address.takeLast(5)} · ${row.message}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatTime(ts: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ts))

private fun formatFull(ts: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date(ts))
