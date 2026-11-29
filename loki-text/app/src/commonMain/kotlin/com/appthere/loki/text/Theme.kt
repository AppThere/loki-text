package com.appthere.loki.text

import com.appthere.loki.kit.*

import com.appthere.loki.kit.CraftTheme
import com.appthere.loki.kit.LocalBaseColors
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import com.appthere.loki.text.res.Res
import com.appthere.loki.text.res.atkinson_hyperlegible_next
import com.appthere.loki.text.res.atkinson_hyperlegible_next_italic

/** A pale indigo theme for the controls: tinted surfaces, one clear indigo for the accent. */
val LokiColors = lightColorScheme(
    primary = Color(0xFF5763C6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE2FB),
    onPrimaryContainer = Color(0xFF2C336C),
    secondary = Color(0xFF5A6286),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE2FB),
    onSecondaryContainer = Color(0xFF272D50),
    background = Color(0xFFF4F6FD),
    onBackground = Color(0xFF222534),
    surface = Color(0xFFEEF1FD),
    onSurface = Color(0xFF222534),
    surfaceVariant = Color(0xFFE3E7F9),
    onSurfaceVariant = Color(0xFF4B526F),
    surfaceTint = Color(0xFF5763C6),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F6FD),
    surfaceContainer = Color(0xFFECEFFB),
    surfaceContainerHigh = Color(0xFFE6EAFA),
    surfaceContainerHighest = Color(0xFFDFE4F8),
    outline = Color(0xFF7B82A1),
    outlineVariant = Color(0xFFC9CFEB),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

/** [LokiColors] for a dark room: the same indigo accent, lifted so it reads on near-black surfaces. */
val LokiDarkColors = darkColorScheme(
    primary = Color(0xFFABB9F7),
    onPrimary = Color(0xFF262C60),
    primaryContainer = Color(0xFF3A437D),
    onPrimaryContainer = Color(0xFFDCE2FB),
    secondary = Color(0xFFBDC4E1),
    onSecondary = Color(0xFF282E48),
    secondaryContainer = Color(0xFF3A4164),
    onSecondaryContainer = Color(0xFFDCE2FB),
    background = Color(0xFF14161D),
    onBackground = Color(0xFFE4E7F0),
    surface = Color(0xFF191B23),
    onSurface = Color(0xFFE4E7F0),
    surfaceVariant = Color(0xFF2F3240),
    onSurfaceVariant = Color(0xFFC4C8DB),
    surfaceTint = Color(0xFFABB9F7),
    surfaceContainerLowest = Color(0xFF0F1016),
    surfaceContainerLow = Color(0xFF191B23),
    surfaceContainer = Color(0xFF1E212B),
    surfaceContainerHigh = Color(0xFF282B38),
    surfaceContainerHighest = Color(0xFF343746),
    outline = Color(0xFF9298AF),
    outlineVariant = Color(0xFF404454),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

/**
 * The app's theme: light, dark, or the system's choice (the start), from the kit's [CraftTheme]
 * with Loki Text's two palettes and its interface font.
 */
@Composable
internal fun AppTheme(initialChoice: String = "system", content: @Composable (choice: String, setChoice: (String) -> Unit, dark: Boolean) -> Unit) =
    CraftTheme(LokiColors, LokiDarkColors, typographyWith(uiFontFamily()), initialChoice, content)

/** The ribbon's tab bar and the status bar: the deep indigo of the app icon, framing the page. */
val BarBlue = Color(0xFF2E3192)

/** [LokiColors] for content on [BarBlue]: white text and buttons, a soft red for errors. */
val OnBarColors: ColorScheme = LokiColors.copy(primary = Color.White, onSurface = Color.White, error = Color(0xFFFFB4AB))

private val UI_WEIGHTS = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

/**
 * Atkinson Hyperlegible Next (Braille Institute; SIL OFL 1.1), bundled as a variable font in
 * composeResources/font. The control text uses it; the page is drawn by the engine, so documents
 * keep their own fonts.
 */
@Composable
fun uiFontFamily(): FontFamily = FontFamily(
    UI_WEIGHTS.flatMap { w ->
        val settings = FontVariation.Settings(FontVariation.weight(w.weight))
        listOf(
            Font(Res.font.atkinson_hyperlegible_next, w, FontStyle.Normal, settings),
            Font(Res.font.atkinson_hyperlegible_next_italic, w, FontStyle.Italic, settings),
        )
    },
)

/** Material's default type scale with [family] on every style. */
fun typographyWith(family: FontFamily): Typography {
    val d = Typography()
    fun TextStyle.ui() = copy(fontFamily = family)
    return Typography(
        displayLarge = d.displayLarge.ui(), displayMedium = d.displayMedium.ui(), displaySmall = d.displaySmall.ui(),
        headlineLarge = d.headlineLarge.ui(), headlineMedium = d.headlineMedium.ui(), headlineSmall = d.headlineSmall.ui(),
        titleLarge = d.titleLarge.ui(), titleMedium = d.titleMedium.ui(), titleSmall = d.titleSmall.ui(),
        bodyLarge = d.bodyLarge.ui(), bodyMedium = d.bodyMedium.ui(), bodySmall = d.bodySmall.ui(),
        labelLarge = d.labelLarge.ui(), labelMedium = d.labelMedium.ui(), labelSmall = d.labelSmall.ui(),
    )
}
