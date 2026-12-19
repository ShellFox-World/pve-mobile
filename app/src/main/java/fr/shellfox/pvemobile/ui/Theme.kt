package fr.shellfox.pvemobile.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import android.app.Activity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import fr.shellfox.pvemobile.data.AppPrefs

// Palette ShellFox (celle du blog) : anthracite et orange renard
val FoxOrange = Color(0xFFF26B1D)
private val FoxOrangeDeep = Color(0xFFC9500B)

private val ShellFoxDark = darkColorScheme(
    primary = FoxOrange, onPrimary = Color(0xFF16181D),
    primaryContainer = Color(0xFF4A2410), onPrimaryContainer = Color(0xFFFFDBC9),
    secondary = Color(0xFFFFB28A), onSecondary = Color(0xFF16181D),
    secondaryContainer = Color(0xFF2E3138), onSecondaryContainer = Color(0xFFE6E6E6),
    tertiary = Color(0xFF4FB3FF),
    background = Color(0xFF16181D), onBackground = Color(0xFFE6E6E6),
    surface = Color(0xFF16181D), onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF2A2E36), onSurfaceVariant = Color(0xFFA9AEB8),
    surfaceContainerLowest = Color(0xFF111317), surfaceContainerLow = Color(0xFF1A1D23),
    surfaceContainer = Color(0xFF1E2128), surfaceContainerHigh = Color(0xFF252931), surfaceContainerHighest = Color(0xFF2C3039),
    outline = Color(0xFF4A4F59), outlineVariant = Color(0xFF30343C),
    error = Color(0xFFFF6B6B),
)

private val ShellFoxLight = lightColorScheme(
    primary = FoxOrangeDeep, onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC9), onPrimaryContainer = Color(0xFF3A1600),
    secondary = Color(0xFF8A4A26), secondaryContainer = Color(0xFFF2E6DE),
    tertiary = Color(0xFF1F6FB2),
    background = Color(0xFFFBF8F6), surface = Color(0xFFFBF8F6),
    surfaceContainer = Color(0xFFF1ECE8), surfaceContainerHigh = Color(0xFFEAE4DF),
)

@Composable
fun PveTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val theme by AppPrefs.get(ctx).theme.collectAsState()
    val language by AppPrefs.get(ctx).language.collectAsState()
    val sysDark = isSystemInDarkTheme()
    val scheme = when (theme) {
        AppPrefs.Theme.SHELLFOX_DARK -> ShellFoxDark
        AppPrefs.Theme.SHELLFOX_LIGHT -> ShellFoxLight
        AppPrefs.Theme.SYSTEM -> if (sysDark) ShellFoxDark else ShellFoxLight
        AppPrefs.Theme.DYNAMIC -> when {
            Build.VERSION.SDK_INT >= 31 -> if (sysDark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            sysDark -> ShellFoxDark
            else -> ShellFoxLight
        }
    }
    val activity = ctx as? Activity
    if (activity != null) SideEffect {
        // icônes de la barre d'état lisibles sur le fond choisi
        val light = scheme.background.luminance() > 0.5f
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light
        }
    }
    // changer de langue recompose toute l'appli
    androidx.compose.runtime.key(language) { MaterialTheme(colorScheme = scheme, content = content) }
}
