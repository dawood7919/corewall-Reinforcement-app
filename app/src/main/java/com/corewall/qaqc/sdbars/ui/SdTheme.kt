package com.corewall.qaqc.sdbars.ui

import androidx.compose.ui.graphics.Color

/**
 * ألوان SD Bars — ثابتة ومستقلة عن ثيم التطبيق عن قصد.
 *
 * دي مساحة رسم هندسي: لوحة فاتحة بشبكة هادية وأشرطة أدوات زرقا غامقة،
 * زي برامج الـCAD. لو اتبعت ثيم التطبيق الغامق، الأسياخ الزرقا هتختفي على
 * خلفية سودا وأرقام الأبعاد هتتقري بالعافية في الشمس.
 */
object SdColors {
    // لون أساسي واحد (أزرق) + رماديات هادية — كل الواجهة والرسم عليهم.
    val accent = Color(0xFF2563EB)
    val accentSoft = Color(0xFFE8EFFE)

    val toolbar = Color(0xFF1E293B)
    val toolbarHigh = Color(0xFF334155)
    val toolbarText = Color(0xFFF1F5F9)
    val toolbarMuted = Color(0xFF94A3B8)
    val toolActive = accent

    val page = Color(0xFFF4F6F9)
    val outline = Color(0xFFE2E8F0)

    val canvas = Color(0xFFFFFFFF)
    val gridMinor = Color(0xFFF3F5F8)
    val gridMajor = Color(0xFFE3E8EE)
    val axisX = Color(0xFFF1B5B5)
    val axisY = Color(0xFFB5DCC0)
    val ruler = Color(0xF01E293B)

    val object_ = Color(0xFF334155)
    val bar = Color(0xFF1E3A8A)
    val steelDark = Color(0xFF2B3440)
    val steelMid = Color(0xFF6B7785)
    val steelLight = Color(0xFFD5DCE3)
    val angle = Color(0xFF64748B)
    val barTag = Color(0xFF0F172A)
    val dim = Color(0xFF94A3B8)
    val dimText = Color(0xFF334155)
    val selected = accent
    val draft = accent
    val snap = Color(0xFFDB2777)

    val panel = page
    val panelLine = Color(0xFFDCE3EA)
    val text = Color(0xFF0F172A)
    val textMuted = Color(0xFF64748B)
    val ok = Color(0xFF16A34A)
    val warn = Color(0xFFD97706)
    val error = Color(0xFFDC2626)
    val rowSelected = accentSoft
    val concrete = Color(0xFFF1F3F5)

    /** ألوان الأقطار (زي ألوان Revit/ASD الشائعة) — اختيارية من الإعدادات. */
    fun forDiameter(d: Int): Color = when (d) {
        8 -> Color(0xFF9333EA)
        10 -> Color(0xFF0891B2)
        12 -> Color(0xFF16A34A)
        14 -> Color(0xFFCA8A04)
        16 -> Color(0xFFEA580C)
        20 -> Color(0xFFDC2626)
        25 -> Color(0xFF2563EB)
        32 -> Color(0xFFDB2777)
        else -> Color(0xFF475569)
    }
}

/**
 * ثيم فاتح ثابت لـ SD Bars: الحقول والنوافذ والقوايم بنفس ألوان اللوحة،
 * مهما كان ثيم التطبيق (الغامق كان بيخلّي الأرقام في الحقول باهتة ومش باينة).
 */
val SdColorScheme = androidx.compose.material3.lightColorScheme(
    primary = SdColors.accent,
    onPrimary = Color.White,
    primaryContainer = SdColors.accentSoft,
    onPrimaryContainer = SdColors.accent,
    secondary = SdColors.accent,
    onSecondary = Color.White,
    secondaryContainer = SdColors.accentSoft,
    onSecondaryContainer = SdColors.text,
    tertiary = SdColors.accent,
    background = SdColors.page,
    onBackground = SdColors.text,
    surface = Color.White,
    onSurface = SdColors.text,
    surfaceVariant = SdColors.page,
    onSurfaceVariant = SdColors.textMuted,
    surfaceTint = Color.White,
    outline = Color(0xFFCBD5E1),
    outlineVariant = SdColors.outline,
    error = SdColors.error,
    onError = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = SdColors.page,
)
