package app.evafiles.android

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

internal val Ubuntu = FontFamily(
    Font(R.font.ubuntu_regular, FontWeight.Normal),
    Font(R.font.ubuntu_medium, FontWeight.Medium),
    Font(R.font.ubuntu_bold, FontWeight.Bold),
    Font(R.font.ubuntu_italic, FontWeight.Normal, FontStyle.Italic)
)
internal val UbuntuMono = FontFamily(Font(R.font.ubuntu_mono))
private val baseline = Typography()
internal val UbuntuTypography = Typography(
    displayLarge = baseline.displayLarge.copy(fontFamily = Ubuntu),
    displayMedium = baseline.displayMedium.copy(fontFamily = Ubuntu),
    displaySmall = baseline.displaySmall.copy(fontFamily = Ubuntu),
    headlineLarge = baseline.headlineLarge.copy(fontFamily = Ubuntu),
    headlineMedium = baseline.headlineMedium.copy(fontFamily = Ubuntu),
    headlineSmall = baseline.headlineSmall.copy(fontFamily = Ubuntu),
    titleLarge = baseline.titleLarge.copy(fontFamily = Ubuntu),
    titleMedium = baseline.titleMedium.copy(fontFamily = Ubuntu),
    titleSmall = baseline.titleSmall.copy(fontFamily = Ubuntu),
    bodyLarge = baseline.bodyLarge.copy(fontFamily = Ubuntu),
    bodyMedium = baseline.bodyMedium.copy(fontFamily = Ubuntu),
    bodySmall = baseline.bodySmall.copy(fontFamily = Ubuntu),
    labelLarge = baseline.labelLarge.copy(fontFamily = Ubuntu),
    labelMedium = baseline.labelMedium.copy(fontFamily = Ubuntu),
    labelSmall = baseline.labelSmall.copy(fontFamily = Ubuntu)
)
