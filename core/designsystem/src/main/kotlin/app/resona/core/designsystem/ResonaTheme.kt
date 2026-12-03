package app.resona.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val HeadlineWeight = FontWeight(ResonaTokens.HEADLINE_WEIGHT)

/**
 * Bold headlines and regular body text, sized from the shared design tokens. The system font is used
 * deliberately: it ships no licence obligation and stays legible in every script Resona localizes
 * to, including Tamil, where a Latin-only display face would fall back mid-screen.
 */
private val ResonaTypography = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = HeadlineWeight, letterSpacing = ResonaTokens.HEADLINE_LETTER_SPACING_SP.sp),
        headlineLarge = headlineLarge.copy(
            fontSize = ResonaTokens.HEADLINE_SP.sp,
            fontWeight = HeadlineWeight,
            letterSpacing = ResonaTokens.HEADLINE_LETTER_SPACING_SP.sp,
        ),
        headlineMedium = headlineMedium.copy(fontWeight = HeadlineWeight),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Normal),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Normal),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.Normal),
        bodyLarge = TextStyle(
            fontFamily = FontFamily.Default,
            fontWeight = FontWeight.Normal,
            fontSize = ResonaTokens.BODY_LARGE_SP.sp,
            lineHeight = ResonaTokens.BODY_LINE_HEIGHT_SP.sp,
        ),
        bodyMedium = bodyMedium.copy(fontSize = ResonaTokens.BODY_SP.sp),
    )
}

/** Maps one theme's tokens onto Material 3 roles; both themes use the same mapping. */
private fun ResonaColorTokens.toNightScheme() = darkColorScheme(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = accentContainer,
    onPrimaryContainer = onAccentContainer,
    secondary = textMuted,
    onSecondary = background,
    secondaryContainer = surfaceRaisedHigh,
    onSecondaryContainer = text,
    background = background,
    onBackground = text,
    surface = surface,
    onSurface = text,
    surfaceVariant = surfaceRaised,
    onSurfaceVariant = textMuted,
    surfaceContainerLowest = background,
    surfaceContainerLow = surfaceContainer,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceRaised,
    surfaceContainerHighest = surfaceRaisedHigh,
    outline = hairline,
    outlineVariant = hairline,
    error = danger,
    onError = background,
    scrim = scrim,
)

private fun ResonaColorTokens.toDayScheme() = lightColorScheme(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = accentContainer,
    onPrimaryContainer = onAccentContainer,
    secondary = textMuted,
    onSecondary = surfaceRaised,
    secondaryContainer = surfaceRaisedHigh,
    onSecondaryContainer = text,
    background = background,
    onBackground = text,
    surface = surface,
    onSurface = text,
    surfaceVariant = surfaceRaisedHigh,
    onSurfaceVariant = textMuted,
    surfaceContainerLowest = surfaceRaised,
    surfaceContainerLow = surfaceContainer,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceRaisedHigh,
    surfaceContainerHighest = hairline,
    outline = hairline,
    outlineVariant = hairline,
    error = danger,
    onError = onAccent,
    scrim = scrim,
)

private val Night = ResonaTokens.Dark.toNightScheme()
private val Day = ResonaTokens.Light.toDayScheme()

@Composable
fun ResonaTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) Night else Day,
        typography = ResonaTypography,
        content = content,
    )
}
