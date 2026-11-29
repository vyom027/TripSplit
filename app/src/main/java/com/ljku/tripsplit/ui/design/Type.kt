package com.ljku.tripsplit.ui.design

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.ljku.tripsplit.R

private val GoogleFontsProvider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)

private val ManropeGoogleFont = GoogleFont("Manrope")

/** Manrope in the four allowed weights (400/500/600/700). No italics. */
val Manrope: FontFamily = FontFamily(
    Font(googleFont = ManropeGoogleFont, fontProvider = GoogleFontsProvider, weight = FontWeight.Normal),
    Font(googleFont = ManropeGoogleFont, fontProvider = GoogleFontsProvider, weight = FontWeight.Medium),
    Font(googleFont = ManropeGoogleFont, fontProvider = GoogleFontsProvider, weight = FontWeight.SemiBold),
    Font(googleFont = ManropeGoogleFont, fontProvider = GoogleFontsProvider, weight = FontWeight.Bold),
)

private const val TABULAR_FIGURES = "tnum"

private fun tsStyle(
    size: Int,
    lineHeight: Int,
    weight: FontWeight,
    letterSpacing: TextUnit = 0.sp,
    tabular: Boolean = false,
): TextStyle = TextStyle(
    fontFamily = Manrope,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = letterSpacing,
    fontFeatureSettings = if (tabular) TABULAR_FIGURES else null,
)

/**
 * App type scale (iOS naming). Sizes come only from 12/16, 14/20, 16/24, 18/28, 20/28, 24/32,
 * 30/36, 36/40, 48/52. Every amount style uses tabular figures so digits line up.
 */
@Immutable
data class TsTypography(
    val largeTitle: TextStyle = tsStyle(30, 36, FontWeight.Bold, (-0.5).sp),
    val title1: TextStyle = tsStyle(24, 32, FontWeight.Bold, (-0.3).sp),
    val title2: TextStyle = tsStyle(20, 28, FontWeight.SemiBold, (-0.2).sp),
    val title3: TextStyle = tsStyle(18, 28, FontWeight.SemiBold, (-0.1).sp),
    val headline: TextStyle = tsStyle(16, 24, FontWeight.SemiBold),
    val body: TextStyle = tsStyle(16, 24, FontWeight.Normal),
    val callout: TextStyle = tsStyle(14, 20, FontWeight.Medium),
    val subheadline: TextStyle = tsStyle(14, 20, FontWeight.Normal),
    val footnote: TextStyle = tsStyle(12, 16, FontWeight.Medium, 0.2.sp),
    val caption: TextStyle = tsStyle(12, 16, FontWeight.Normal, 0.2.sp),
    val amountHero: TextStyle = tsStyle(36, 40, FontWeight.Bold, (-0.7).sp, tabular = true),
    val amountLarge: TextStyle = tsStyle(24, 32, FontWeight.Bold, (-0.3).sp, tabular = true),
    val amount: TextStyle = tsStyle(16, 24, FontWeight.SemiBold, tabular = true),
)

/** Material 3 typography mapped onto the same scale so stock M3 widgets use Manrope too. */
fun tsMaterialTypography(): Typography = Typography(
    displayLarge = tsStyle(48, 52, FontWeight.Bold, (-1.0).sp),
    displayMedium = tsStyle(36, 40, FontWeight.Bold, (-0.7).sp),
    displaySmall = tsStyle(30, 36, FontWeight.Bold, (-0.5).sp),
    headlineLarge = tsStyle(30, 36, FontWeight.Bold, (-0.5).sp),
    headlineMedium = tsStyle(24, 32, FontWeight.Bold, (-0.3).sp),
    headlineSmall = tsStyle(20, 28, FontWeight.SemiBold, (-0.2).sp),
    titleLarge = tsStyle(20, 28, FontWeight.SemiBold, (-0.2).sp),
    titleMedium = tsStyle(16, 24, FontWeight.SemiBold),
    titleSmall = tsStyle(14, 20, FontWeight.SemiBold),
    bodyLarge = tsStyle(16, 24, FontWeight.Normal),
    bodyMedium = tsStyle(14, 20, FontWeight.Normal),
    bodySmall = tsStyle(12, 16, FontWeight.Normal, 0.2.sp),
    labelLarge = tsStyle(14, 20, FontWeight.SemiBold),
    labelMedium = tsStyle(12, 16, FontWeight.Medium, 0.2.sp),
    labelSmall = tsStyle(12, 16, FontWeight.Medium, 0.2.sp),
)
