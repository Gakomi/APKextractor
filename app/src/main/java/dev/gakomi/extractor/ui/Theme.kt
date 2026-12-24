package dev.gakomi.extractor.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

@Composable
fun ExtractorTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary = Color(0xFF79D9BC), onPrimary = Color(0xFF00382D),
            secondaryContainer = Color(0xFF234C42), onSecondaryContainer = Color(0xFFB2FFDE),
            surface = Color(0xFF101513), surfaceContainer = Color(0xFF1D2522),
            surfaceContainerLow = Color(0xFF171E1C)
        )
        else -> lightColorScheme(
            primary = Color(0xFF006B59), secondaryContainer = Color(0xFFCCF3E6),
            onSecondaryContainer = Color(0xFF004D40), surface = Color(0xFFF7FBF9),
            surfaceContainer = Color(0xFFE6EFEB), surfaceContainerLow = Color(0xFFEEF5F2)
        )
    }
    MaterialTheme(colorScheme = colors, content = content)
}
