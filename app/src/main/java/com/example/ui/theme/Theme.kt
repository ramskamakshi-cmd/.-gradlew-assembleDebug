package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = UltramarinePrimary,
    onPrimary = UltramarineOnPrimary,
    primaryContainer = UltramarineContainer,
    onPrimaryContainer = UltramarineOnContainer,
    secondary = TangerineSecondary,
    onSecondary = TangerineOnSecondary,
    secondaryContainer = TangerineContainer,
    onSecondaryContainer = TangerineOnContainer,
    tertiary = JadeTertiary,
    onTertiary = JadeOnTertiary,
    tertiaryContainer = JadeContainer,
    onTertiaryContainer = JadeOnContainer,
    background = SkyMistBackground,
    onBackground = DeepObsidianText,
    surface = PureCardSurface,
    onSurface = DeepObsidianText,
    surfaceVariant = SoftIndigoSurfaceVariant,
    onSurfaceVariant = SlateBlueMuted,
    surfaceContainerLowest = PureCardSurface,
    surfaceContainerLow = Color(0xFFEEF2FD),
    surfaceContainer = SoftIndigoSurfaceVariant,
    surfaceContainerHigh = Color(0xFFDCE3F6),
    outline = CrispIndigoOutline,
    outlineVariant = SoftIndigoOutlineVariant,
    error = VividCrimson,
    onError = Color.White,
    errorContainer = VividErrorContainerLight,
    onErrorContainer = Color(0xFF7A271A)
)

private val DarkColorScheme = darkColorScheme(
    primary = NeonSkyPrimaryDark,
    onPrimary = DeepNavyOnPrimaryDark,
    primaryContainer = RoyalNavyContainerDark,
    onPrimaryContainer = IceBlueOnContainerDark,
    secondary = NeonCoralSecondaryDark,
    onSecondary = DeepRustOnSecondaryDark,
    secondaryContainer = EmberContainerDark,
    onSecondaryContainer = PeachOnContainerDark,
    tertiary = NeonMintTertiaryDark,
    onTertiary = DeepTealOnTertiaryDark,
    tertiaryContainer = LagoonContainerDark,
    onTertiaryContainer = MintGlowOnContainerDark,
    background = VelvetNightBackground,
    onBackground = FrostWhiteOnBackgroundDark,
    surface = MidnightCardSurface,
    onSurface = FrostWhiteOnBackgroundDark,
    surfaceVariant = MidnightElevatedSurface,
    onSurfaceVariant = SilverBlueMutedDark,
    surfaceContainerLowest = VelvetNightBackground,
    surfaceContainerLow = MidnightCardSurface,
    surfaceContainer = MidnightElevatedSurface,
    surfaceContainerHigh = Color(0xFF253052),
    outline = MidnightIndigoOutline,
    outlineVariant = MidnightOutlineSubtle,
    error = NeonRedDark,
    onError = Color(0xFF55160C),
    errorContainer = DarkErrorContainer,
    onErrorContainer = Color(0xFFFEE4E2)
)

val LinguaShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp)
)

@Composable
fun LinguaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = LinguaTypography,
        shapes = LinguaShapes,
        content = content
    )
}
