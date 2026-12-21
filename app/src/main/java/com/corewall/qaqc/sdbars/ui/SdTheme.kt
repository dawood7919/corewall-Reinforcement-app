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
    val toolbar = Color(0xFF0D2B4E)
    val toolbarHigh = Color(0xFF16406F)
    val toolbarText = Color(0xFFE8F0FA)
    val toolbarMuted = Color(0xFF9DB4CF)
    val toolActive = Color(0xFF2F7BE0)

    // واجهة فاتحة مودرن
    val page = Color(0xFFF5F7FA)
    val accent = Color(0xFF2563EB)
    val accentSoft = Color(0xFFE0EAFF)
    val outline = Color(0xFFE3E8EF)

    val canvas = Color(0xFFFCFDFE)
    val gridMinor = Color(0xFFF0F3F7)
    val gridMajor = Color(0xFFDFE6EE)
    val axisX = Color(0xFFE57373)
    val axisY = Color(0xFF81C784)
    val ruler = Color(0xF00D2B4E)

    val object_ = Color(0xFF263238)
    val bar = Color(0xFF0B3D91)
    val steelDark = Color(0xFF2B3640)
    val steelMid = Color(0xFF6F808F)
    val steelLight = Color(0xFFD3DCE4)
    val angle = Color(0xFF6A1B9A)
    val barTag = Color(0xFF0B3D91)
    val dim = Color(0xFF455A64)
    val dimText = Color(0xFF0D47A1)
    val selected = Color(0xFFF57C00)
    val draft = Color(0xFF2F7BE0)
    val snap = Color(0xFFD81B60)

    val panel = Color(0xFFF3F6FA)
    val panelLine = Color(0xFFD5DEE8)
    val text = Color(0xFF14212E)
    val textMuted = Color(0xFF5B6B7C)
    val ok = Color(0xFF2E7D32)
    val warn = Color(0xFFEF6C00)
    val error = Color(0xFFC62828)
    val rowSelected = Color(0xFFFFE0B2)
}
