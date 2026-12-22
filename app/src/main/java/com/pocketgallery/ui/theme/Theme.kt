package com.pocketgallery.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Curated appearance presets. Meadow matches the design prototype palette
 * (soft green surfaces, dark green primary); Dynamic follows Material You;
 * Ocean, Sunset and Ink are additional sets reachable from Settings → Style.
 */
enum class ThemeStyle(val key: String) {
    MEADOW("meadow"),
    DYNAMIC("dynamic"),
    OCEAN("ocean"),
    SUNSET("sunset"),
    INK("ink"),
    ;

    companion object {
        fun fromKey(key: String?): ThemeStyle =
            entries.firstOrNull { it.key == key } ?: MEADOW
    }
}

@Composable
fun PocketGalleryTheme(
    style: ThemeStyle = ThemeStyle.MEADOW,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = colorSchemeFor(style, darkTheme, context)
    MaterialTheme(colorScheme = colorScheme, content = content)
}

@Composable
fun colorSchemeFor(style: ThemeStyle, dark: Boolean): ColorScheme {
    val context = LocalContext.current
    return colorSchemeFor(style, dark, context)
}

private fun colorSchemeFor(
    style: ThemeStyle,
    dark: Boolean,
    context: android.content.Context,
): ColorScheme {
    if (style == ThemeStyle.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    return when (style) {
        ThemeStyle.MEADOW -> if (dark) meadowDark() else meadowLight()
        ThemeStyle.OCEAN -> if (dark) oceanDark() else oceanLight()
        ThemeStyle.SUNSET -> if (dark) sunsetDark() else sunsetLight()
        ThemeStyle.INK -> if (dark) inkDark() else inkLight()
        // Dynamic fallback on unsupported API (unreachable at minSdk 31).
        ThemeStyle.DYNAMIC -> if (dark) meadowDark() else meadowLight()
    }
}

private fun meadowLight() = lightColorScheme(
    primary = Color(0xFF1B6B58),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB9F0DD),
    onPrimaryContainer = Color(0xFF00382C),
    secondary = Color(0xFF4D6459),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEAE2),
    onSecondaryContainer = Color(0xFF152C22),
    tertiary = Color(0xFF436278),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC8E7FF),
    onTertiaryContainer = Color(0xFF001E2E),
    background = Color(0xFFF6FAF7),
    onBackground = Color(0xFF16201B),
    surface = Color.White,
    onSurface = Color(0xFF16201B),
    surfaceVariant = Color(0xFFECF3EE),
    onSurfaceVariant = Color(0xFF54635B),
    outline = Color(0xFFC4D0C9),
    outlineVariant = Color(0xFFDDE7E1),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF2A332E),
    inverseOnSurface = Color(0xFFEAF1EC),
    inversePrimary = Color(0xFF7DD8BC),
    scrim = Color(0xFF0A120E),
    surfaceTint = Color(0xFF1B6B58),
)

private fun meadowDark() = darkColorScheme(
    primary = Color(0xFF7DD8BC),
    onPrimary = Color(0xFF00382C),
    primaryContainer = Color(0xFF0E5645),
    onPrimaryContainer = Color(0xFFBDF4E2),
    secondary = Color(0xFFB5CCBF),
    onSecondary = Color(0xFF21372D),
    secondaryContainer = Color(0xFF243831),
    onSecondaryContainer = Color(0xFFD9EFE6),
    tertiary = Color(0xFF86C7E8),
    onTertiary = Color(0xFF0A3447),
    tertiaryContainer = Color(0xFF204B5F),
    onTertiaryContainer = Color(0xFFC8E7FF),
    background = Color(0xFF0D1411),
    onBackground = Color(0xFFE4EFE9),
    surface = Color(0xFF151E1A),
    onSurface = Color(0xFFE4EFE9),
    surfaceVariant = Color(0xFF1C2823),
    onSurfaceVariant = Color(0xFFA9BCB2),
    outline = Color(0xFF374A42),
    outlineVariant = Color(0xFF2A3832),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF6B1B16),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE4EFE9),
    inverseOnSurface = Color(0xFF1A211D),
    inversePrimary = Color(0xFF1B6B58),
    scrim = Color.Black,
    surfaceTint = Color(0xFF7DD8BC),
)

private fun oceanLight() = lightColorScheme(
    primary = Color(0xFF1B5E8C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9E6FF),
    onPrimaryContainer = Color(0xFF001E31),
    secondary = Color(0xFF50606E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E5F5),
    onSecondaryContainer = Color(0xFF0C1D29),
    tertiary = Color(0xFF65597B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEBDDFF),
    onTertiaryContainer = Color(0xFF201635),
    background = Color(0xFFF5F9FD),
    onBackground = Color(0xFF171C20),
    surface = Color.White,
    onSurface = Color(0xFF171C20),
    surfaceVariant = Color(0xFFE7F0F7),
    onSurfaceVariant = Color(0xFF4B5D6B),
    outline = Color(0xFFBACAD6),
    outlineVariant = Color(0xFFD8E3EC),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF2B3135),
    inverseOnSurface = Color(0xFFEDF1F5),
    inversePrimary = Color(0xFF96CCF5),
    scrim = Color(0xFF06121A),
    surfaceTint = Color(0xFF1B5E8C),
)

private fun oceanDark() = darkColorScheme(
    primary = Color(0xFF96CCF5),
    onPrimary = Color(0xFF00344F),
    primaryContainer = Color(0xFF0E4B6C),
    onPrimaryContainer = Color(0xFFC9E6FF),
    secondary = Color(0xFFB7C9D9),
    onSecondary = Color(0xFF22323E),
    secondaryContainer = Color(0xFF2A3B47),
    onSecondaryContainer = Color(0xFFD3E5F5),
    tertiary = Color(0xFFD0C0E8),
    onTertiary = Color(0xFF352B49),
    tertiaryContainer = Color(0xFF4C4261),
    onTertiaryContainer = Color(0xFFEBDDFF),
    background = Color(0xFF0D1419),
    onBackground = Color(0xFFE1E8EE),
    surface = Color(0xFF141D24),
    onSurface = Color(0xFFE1E8EE),
    surfaceVariant = Color(0xFF1A2630),
    onSurfaceVariant = Color(0xFFA9BAC8),
    outline = Color(0xFF384854),
    outlineVariant = Color(0xFF293843),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF6B1B16),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE1E8EE),
    inverseOnSurface = Color(0xFF1A242B),
    inversePrimary = Color(0xFF1B5E8C),
    scrim = Color.Black,
    surfaceTint = Color(0xFF96CCF5),
)

private fun sunsetLight() = lightColorScheme(
    primary = Color(0xFF9A4A2B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCCB),
    onPrimaryContainer = Color(0xFF371100),
    secondary = Color(0xFF76584B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDCCB),
    onSecondaryContainer = Color(0xFF2B160C),
    tertiary = Color(0xFF6C5D2E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF6E1A6),
    onTertiaryContainer = Color(0xFF221B00),
    background = Color(0xFFFDF8F5),
    onBackground = Color(0xFF201A18),
    surface = Color.White,
    onSurface = Color(0xFF201A18),
    surfaceVariant = Color(0xFFF4EAE4),
    onSurfaceVariant = Color(0xFF5F554F),
    outline = Color(0xFFD1C3BB),
    outlineVariant = Color(0xFFE8DDD7),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF372E2B),
    inverseOnSurface = Color(0xFFFCEEE8),
    inversePrimary = Color(0xFFFFB594),
    scrim = Color(0xFF1D0E07),
    surfaceTint = Color(0xFF9A4A2B),
)

private fun sunsetDark() = darkColorScheme(
    primary = Color(0xFFFFB594),
    onPrimary = Color(0xFF5A1F05),
    primaryContainer = Color(0xFF7A3217),
    onPrimaryContainer = Color(0xFFFFDCCB),
    secondary = Color(0xFFE6BEB0),
    onSecondary = Color(0xFF432B21),
    secondaryContainer = Color(0xFF5B4135),
    onSecondaryContainer = Color(0xFFFFDCCB),
    tertiary = Color(0xFFD9C58C),
    onTertiary = Color(0xFF3A2F04),
    tertiaryContainer = Color(0xFF52461A),
    onTertiaryContainer = Color(0xFFF6E1A6),
    background = Color(0xFF17110F),
    onBackground = Color(0xFFEDE0DB),
    surface = Color(0xFF1F1916),
    onSurface = Color(0xFFEDE0DB),
    surfaceVariant = Color(0xFF29221E),
    onSurfaceVariant = Color(0xFFC9B8B1),
    outline = Color(0xFF50453F),
    outlineVariant = Color(0xFF382F2B),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF6B1B16),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFEDE0DB),
    inverseOnSurface = Color(0xFF372E2B),
    inversePrimary = Color(0xFF9A4A2B),
    scrim = Color.Black,
    surfaceTint = Color(0xFFFFB594),
)

private fun inkLight() = lightColorScheme(
    primary = Color(0xFF3F4A45),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE5E0),
    onPrimaryContainer = Color(0xFF141C18),
    secondary = Color(0xFF55615B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE5DF),
    onSecondaryContainer = Color(0xFF141C18),
    tertiary = Color(0xFF5C6068),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0E2EA),
    onTertiaryContainer = Color(0xFF181A20),
    background = Color(0xFFF6F7F6),
    onBackground = Color(0xFF1A1D1B),
    surface = Color.White,
    onSurface = Color(0xFF1A1D1B),
    surfaceVariant = Color(0xFFEBEEEB),
    onSurfaceVariant = Color(0xFF575E5A),
    outline = Color(0xFFC5CBC6),
    outlineVariant = Color(0xFFDDE2DE),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF2F3230),
    inverseOnSurface = Color(0xFFF0F2F0),
    inversePrimary = Color(0xFFC2CCC6),
    scrim = Color(0xFF0C0E0D),
    surfaceTint = Color(0xFF3F4A45),
)

private fun inkDark() = darkColorScheme(
    primary = Color(0xFFC2CCC6),
    onPrimary = Color(0xFF2C3531),
    primaryContainer = Color(0xFF3D4742),
    onPrimaryContainer = Color(0xFFDDE5E0),
    secondary = Color(0xFFBFC9C3),
    onSecondary = Color(0xFF2A332E),
    secondaryContainer = Color(0xFF3D4742),
    onSecondaryContainer = Color(0xFFDCE5DF),
    tertiary = Color(0xFFC4C6CF),
    onTertiary = Color(0xFF2D3037),
    tertiaryContainer = Color(0xFF44474E),
    onTertiaryContainer = Color(0xFFE0E2EA),
    background = Color(0xFF101211),
    onBackground = Color(0xFFE2E5E2),
    surface = Color(0xFF171A18),
    onSurface = Color(0xFFE2E5E2),
    surfaceVariant = Color(0xFF212522),
    onSurfaceVariant = Color(0xFFAEB7B1),
    outline = Color(0xFF3C443F),
    outlineVariant = Color(0xFF2B322E),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF6B1B16),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE2E5E2),
    inverseOnSurface = Color(0xFF2F3230),
    inversePrimary = Color(0xFF3F4A45),
    scrim = Color.Black,
    surfaceTint = Color(0xFFC2CCC6),
)
