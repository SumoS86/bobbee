package app.bobbee.music.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.bobbee.music.R

/**
 * Google Sans Flex (variable: weight, width, optical size, roundness).
 * Body text is slightly rounded; emphasised display and title styles are heavier, wider and fully rounded.
 *
 * The optical size follows the text's size as shown, so it's given in points worked out for [fontScale] (the system's
 * font size), not as sp: a typeface is kept for the whole process once it's made, and one made from sp kept the font
 * size it was first made at. After the font size was changed, text was drawn with the old optical size (wider, at a
 * larger font size) until the app was started again, so the search field's hint lost its last word.
 */
private fun gsf(weight: Int, width: Float, round: Float, opsz: Float) = Font(
    R.font.google_sans_flex,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(
        FontVariation.weight(weight),
        FontVariation.width(width),
        FontVariation.Setting("opsz", opsz),
        FontVariation.Setting("ROND", round),
    ),
)

/** The type scale for the system's font size [fontScale] (see [gsf]). */
fun bobbeeTypography(fontScale: Float): Typography {
    fun family(width: Float, round: Float, opsz: Float, vararg weights: Int) =
        FontFamily(weights.map { gsf(it, width, round, opsz * fontScale) })
    // Big rounded headings ("Settings", album titles).
    val display = family(114f, 100f, 45f, 500, 760)
    val headline = family(108f, 100f, 28f, 500, 720)
    val title = family(104f, 80f, 20f, 500, 640, 760)
    val body = family(100f, 30f, 14f, 400, 500, 600, 700)
    fun s(family: FontFamily, size: Int, line: Int, weight: Int, tracking: TextUnit = 0.sp) =
        TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight), letterSpacing = tracking)
    return Typography(
        displayLarge = s(display, 57, 64, 760, (-0.02).em),
        displayMedium = s(display, 45, 52, 760, (-0.015).em),
        displaySmall = s(display, 36, 44, 760, (-0.01).em),
        headlineLarge = s(headline, 32, 40, 720),
        headlineMedium = s(headline, 28, 36, 720),
        headlineSmall = s(headline, 24, 32, 720),
        titleLarge = s(title, 22, 28, 640),
        titleMedium = s(title, 16, 24, 640),
        titleSmall = s(title, 14, 20, 640),
        bodyLarge = s(body, 16, 24, 400),
        bodyMedium = s(body, 14, 20, 400),
        bodySmall = s(body, 12, 16, 400),
        labelLarge = s(body, 14, 20, 600),
        labelMedium = s(body, 12, 16, 600, 0.02.em),
        labelSmall = s(body, 11, 16, 600, 0.03.em),
    )
}
