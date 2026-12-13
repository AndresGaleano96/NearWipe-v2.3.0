package com.nearwipe.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Tema "herramienta técnica" de NearWipe: SIEMPRE oscuro (dark-first),
 * fondos azul-negro profundo, acento cian y colores semánticos por estado.
 */
object AppColors {
    val Info = Color(0xFF22D3EE)      // cian: escaneo / conexión
    val Success = Color(0xFF34D399)   // verde: listo / completado
    val Warning = Color(0xFFF59E0B)   // ámbar: PIN / atención
    val Danger = Color(0xFFEF4444)    // rojo: borrado / error
    val Nerd = Color(0xFFA5B4FC)      // lavanda: dispositivo Apple NeRD
    val TextMuted = Color(0xFF94A3B8)
}

private val DarkScheme = darkColorScheme(
    primary = AppColors.Info,
    onPrimary = Color(0xFF06222B),
    primaryContainer = Color(0xFF0E3A47),
    onPrimaryContainer = Color(0xFFB8ECF7),
    secondary = AppColors.Success,
    onSecondary = Color(0xFF062B1D),
    secondaryContainer = Color(0xFF0E3B2B),
    onSecondaryContainer = Color(0xFFB9F2D7),
    tertiary = AppColors.Warning,
    onTertiary = Color(0xFF2E1E05),
    tertiaryContainer = Color(0xFF4A3208),
    onTertiaryContainer = Color(0xFFFFDDA8),
    error = AppColors.Danger,
    onError = Color(0xFF2B0808),
    errorContainer = Color(0xFF4A1414),
    onErrorContainer = Color(0xFFFFB9B9),
    background = Color(0xFF0B0F14),
    onBackground = Color(0xFFE7EDF3),
    surface = Color(0xFF10161D),
    onSurface = Color(0xFFE7EDF3),
    surfaceVariant = Color(0xFF1A222B),
    onSurfaceVariant = Color(0xFF9FB0BF),
    outline = Color(0xFF2C3A47),
    outlineVariant = Color(0xFF223040)
)

private val NearWipeShapes = Shapes(
    extraSmall = RoundedCornerShape(8),
    small = RoundedCornerShape(12),
    medium = RoundedCornerShape(16),
    large = RoundedCornerShape(24),
    extraLarge = RoundedCornerShape(28)
)

@Composable
fun NearWipeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        shapes = NearWipeShapes,
        content = content
    )
}
