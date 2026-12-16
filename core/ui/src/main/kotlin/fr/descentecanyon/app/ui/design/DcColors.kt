package fr.descentecanyon.app.ui.design

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class DcColors(
    val backgroundBase: Color,
    val backgroundElevated: Color,
    val surfaceBase: Color,
    val surfaceRaised: Color,
    val surfaceOverlay: Color,
    val surfacePhotoScrim: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val borderSubtle: Color,
    val borderStrong: Color,
    val primaryAction: Color,
    val primaryActionContent: Color,
    val secondaryAction: Color,
    val water: Color,
    val waterDeep: Color,
    val waterMist: Color,
    val rock: Color,
    val rockLight: Color,
    val forest: Color,
    val snow: Color,
    val topoLine: Color,
    val mapAccent: Color,
    val riskLow: Color,
    val riskMedium: Color,
    val riskHigh: Color,
    val riskExtreme: Color,
    val warning: Color,
    val offline: Color,
    val stale: Color,
    val flowDry: Color,
    val flowTrickle: Color,
    val flowGood: Color,
    val flowHigh: Color,
    val flowVeryHigh: Color,
    val flowFlood: Color,
    val flowUnknown: Color,
    /** The grade scale, by the verticality figure: v1-v2, v3, v4, v5, then v6-v7. */
    val gradeEasy: Color,
    val gradeModerate: Color,
    val gradeHard: Color,
    val gradeVeryHard: Color,
    val gradeExtreme: Color,
)

val DcDarkColors = DcColors(
    backgroundBase = Color(0xFF071118),
    backgroundElevated = Color(0xFF0D1B24),
    surfaceBase = Color(0xFF10212B),
    surfaceRaised = Color(0xFF172B36),
    surfaceOverlay = Color(0xE6111E27),
    surfacePhotoScrim = Color(0xD900080D),
    textPrimary = Color(0xFFF2F6F7),
    textSecondary = Color(0xFFC4D2D7),
    textMuted = Color(0xFF83969E),
    borderSubtle = Color(0x333CC7D9),
    borderStrong = Color(0xFF4FB5C5),
    primaryAction = Color(0xFF55D6EA),
    primaryActionContent = Color(0xFF001F28),
    secondaryAction = Color(0xFF5AC69D),
    water = Color(0xFF3CC7D9),
    waterDeep = Color(0xFF0B5D75),
    waterMist = Color(0xFFBDEDF3),
    rock = Color(0xFFE08A3D),
    rockLight = Color(0xFFFFC082),
    forest = Color(0xFF5AC69D),
    snow = Color(0xFFE7F3F5),
    topoLine = Color(0x334FB5C5),
    mapAccent = Color(0xFF7ED6B5),
    riskLow = Color(0xFF70D69D),
    riskMedium = Color(0xFFFFB84D),
    riskHigh = Color(0xFFFF7A45),
    riskExtreme = Color(0xFFFF4F5E),
    warning = Color(0xFFFFC857),
    offline = Color(0xFF9AA7AD),
    stale = Color(0xFFC48B57),
    // The flow levels are written in their colour on the cards (surfaceBase and surfaceRaised, under
    // a light tint of the same colour): each one keeps 4.5:1 there. The flood is a solid black pill.
    flowDry = Color(0xFFB8B0A3),
    flowTrickle = Color(0xFF64CF84),
    flowGood = Color(0xFF6EABFF),
    flowHigh = Color(0xFFFF8A35),
    flowVeryHigh = Color(0xFFFF7A7A),
    flowFlood = Color(0xFF0B0B0D),
    flowUnknown = Color(0xFFA0AAAF),
    // A heat scale, read in order: green, yellow, orange, red, dark red. It is a block next to the
    // grade, which stays written.
    gradeEasy = Color(0xFF66BB6A),
    gradeModerate = Color(0xFFFFD54F),
    gradeHard = Color(0xFFFF9800),
    gradeVeryHard = Color(0xFFF44336),
    gradeExtreme = Color(0xFFAD1F1F),
)

val DcLightColors = DcColors(
    backgroundBase = Color(0xFFE9EEEB),
    backgroundElevated = Color(0xFFF1F1EC),
    surfaceBase = Color(0xFFFCF8F1),
    surfaceRaised = Color(0xFFF1EAE0),
    surfaceOverlay = Color(0xFFF0E7DB),
    surfacePhotoScrim = Color(0xB8001018),
    textPrimary = Color(0xFF122029),
    textSecondary = Color(0xFF39515A),
    textMuted = Color(0xFF627278),
    borderSubtle = Color(0xFFC7D6D7),
    borderStrong = Color(0xFF317E8C),
    primaryAction = Color(0xFF087E93),
    primaryActionContent = Color.White,
    secondaryAction = Color(0xFF287D55),
    water = Color(0xFF087E93),
    waterDeep = Color(0xFF065469),
    waterMist = Color(0xFFCFE6EA),
    rock = Color(0xFFB76022),
    rockLight = Color(0xFFD9B083),
    forest = Color(0xFF287D55),
    snow = Color(0xFFFFFFFF),
    topoLine = Color(0x55317E8C),
    mapAccent = Color(0xFF287D55),
    riskLow = Color(0xFF287D55),
    riskMedium = Color(0xFF9F6B00),
    riskHigh = Color(0xFFC14C12),
    riskExtreme = Color(0xFFB42131),
    warning = Color(0xFF9F6B00),
    offline = Color(0xFF687A81),
    stale = Color(0xFF8A5D2E),
    // 4.5:1 on the cards, as in the dark theme.
    flowDry = Color(0xFF5D5953),
    flowTrickle = Color(0xFF11672D),
    flowGood = Color(0xFF0053B7),
    flowHigh = Color(0xFF954000),
    flowVeryHigh = Color(0xFFB00016),
    flowFlood = Color(0xFF111111),
    flowUnknown = Color(0xFF555B5E),
    gradeEasy = Color(0xFF2E9E3F),
    gradeModerate = Color(0xFFF2C200),
    gradeHard = Color(0xFFF57C00),
    gradeVeryHard = Color(0xFFD32F2F),
    gradeExtreme = Color(0xFF7F0F0F),
)

/** The colour of a "v3a3III" grade on the heat scale, null when it gives no verticality. */
fun DcColors.gradeColor(cotation: String): Color? = when (cotation.trim().lowercase().removePrefix("v").firstOrNull()) {
    '1', '2' -> gradeEasy

    '3' -> gradeModerate

    '4' -> gradeHard

    '5' -> gradeVeryHard

    // v7 exists (Trou de Fer, Cap Blanc): the hardest colour, not the one of an unknown grade.
    '6', '7' -> gradeExtreme

    else -> null
}

/**
 * Every role is mapped: the ones left out keep Material's purple-grey defaults, which showed in
 * the dialogs, menus, date pickers and sheets (surfaceContainer*), and in snackbar actions.
 */
fun DcColors.toMaterialColorScheme(darkTheme: Boolean): ColorScheme = if (darkTheme) {
    darkColorScheme(
        primary = primaryAction,
        onPrimary = primaryActionContent,
        primaryContainer = waterDeep,
        onPrimaryContainer = waterMist,
        secondary = secondaryAction,
        onSecondary = Color(0xFF002115),
        secondaryContainer = forest.copy(alpha = 0.24f),
        onSecondaryContainer = Color(0xFFD2F8E7),
        tertiary = rock,
        onTertiary = Color(0xFF2F1600),
        tertiaryContainer = rock.copy(alpha = 0.24f),
        onTertiaryContainer = rockLight,
        background = backgroundBase,
        onBackground = textPrimary,
        surface = surfaceBase,
        onSurface = textPrimary,
        surfaceVariant = surfaceRaised,
        onSurfaceVariant = textSecondary,
        surfaceTint = primaryAction,
        inverseSurface = snow,
        inverseOnSurface = Color(0xFF122029),
        inversePrimary = Color(0xFF087E93),
        outline = borderStrong,
        outlineVariant = borderSubtle,
        error = riskExtreme,
        onError = Color.White,
        errorContainer = riskExtreme.copy(alpha = 0.24f),
        onErrorContainer = Color(0xFFFFDADB),
        surfaceBright = surfaceRaised,
        surfaceDim = backgroundBase,
        surfaceContainerLowest = backgroundBase,
        surfaceContainerLow = backgroundElevated,
        surfaceContainer = surfaceBase,
        surfaceContainerHigh = backgroundElevated,
        surfaceContainerHighest = surfaceRaised,
    )
} else {
    lightColorScheme(
        primary = primaryAction,
        onPrimary = primaryActionContent,
        primaryContainer = waterMist,
        onPrimaryContainer = Color(0xFF07333B),
        secondary = secondaryAction,
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFD9F0E2),
        onSecondaryContainer = Color(0xFF06351F),
        tertiary = rock,
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFF3DCC8),
        onTertiaryContainer = Color(0xFF3B1E05),
        background = backgroundBase,
        onBackground = textPrimary,
        surface = surfaceBase,
        onSurface = textPrimary,
        surfaceVariant = surfaceRaised,
        onSurfaceVariant = textSecondary,
        surfaceTint = primaryAction,
        inverseSurface = textPrimary,
        inverseOnSurface = snow,
        inversePrimary = Color(0xFF55D6EA),
        outline = borderStrong,
        outlineVariant = borderSubtle,
        error = riskExtreme,
        onError = Color.White,
        errorContainer = Color(0xFFF9DADC),
        onErrorContainer = Color(0xFF410009),
        surfaceBright = surfaceBase,
        surfaceDim = backgroundBase,
        surfaceContainerLowest = surfaceBase,
        surfaceContainerLow = backgroundElevated,
        surfaceContainer = surfaceBase,
        surfaceContainerHigh = backgroundElevated,
        surfaceContainerHighest = surfaceRaised,
    )
}

val LocalDcColors = staticCompositionLocalOf { DcDarkColors }
