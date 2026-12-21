package com.corewall.qaqc.sdbars.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corewall.qaqc.sdbars.engine.SdCutting

/**
 * حقل رقمي بيكتب القيمة لما المستخدم يخلّص (Enter أو يسيب الحقل) — مش مع
 * كل حرف، عشان "1" في نص كتابة "1200" مايعملش سيخ طوله 1 مم في الجدول.
 * القيمة اللي بتيجي من برّه بتحدّث الحقل لو اتغيّرت (Undo مثلاً).
 */
@Composable
fun SdNumberField(
    label: String,
    value: Double?,
    onCommit: (Double?) -> Unit,
    modifier: Modifier = Modifier,
    suffix: String = "mm",
    allowEmpty: Boolean = false,
    allowNegative: Boolean = false,
    decimals: Boolean = true
) {
    val external = value?.let { SdCutting.fmt(it) } ?: ""
    var text by remember(external) { mutableStateOf(external) }
    fun commit() {
        val t = text.trim()
        if (t.isEmpty()) {
            if (allowEmpty) onCommit(null) else text = external
            return
        }
        val v = t.replace(',', '.').toDoubleOrNull()
        if (v == null || (!allowNegative && v < 0)) { text = external; return }
        if (v.toString() != value?.toString()) onCommit(v)
    }
    OutlinedTextField(
        value = text,
        onValueChange = { s ->
            if (s.all { it.isDigit() || it == '.' || it == ',' || (allowNegative && it == '-') }) text = s
        },
        label = { Text(label, fontSize = 11.sp) },
        suffix = { if (suffix.isNotEmpty()) Text(suffix, fontSize = 11.sp) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimals) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = androidx.compose.ui.text.input.ImeAction.Done
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { commit() }),
        modifier = modifier.onFocusLost { commit() },
        textStyle = MaterialTheme.typography.bodyMedium
    )
}

/** نص حر بيتكتب لما الحقل يفقد التركيز أو Enter. */
@Composable
fun SdTextField(
    label: String,
    value: String,
    onCommit: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true
) {
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label, fontSize = 11.sp) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (text != value) onCommit(text) }),
        modifier = modifier.onFocusLost { if (text != value) onCommit(text) },
        textStyle = MaterialTheme.typography.bodyMedium
    )
}

private fun Modifier.onFocusLost(action: () -> Unit): Modifier = composed {
    var had by remember { mutableStateOf(false) }
    this.then(
        Modifier.onFocusChanged { st ->
            if (had && !st.isFocused) action()
            had = st.isFocused
        }
    )
}

@Composable
fun SdSectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = SdColors.textMuted,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
    )
}

/** شريحة اختيار صغيرة (قطر، ورق…) — هدف لمس 40dp على الأقل. */
@Composable
fun SdChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .heightIn(min = 40.dp)
            .clip8()
            .background(if (selected) SdColors.toolActive else Color.White)
            .border(1.dp, if (selected) SdColors.toolActive else SdColors.panelLine, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, color = if (selected) Color.White else SdColors.text,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontSize = 13.sp
        )
    }
}

private fun Modifier.clip8() = this.then(Modifier.clip(RoundedCornerShape(8.dp)))

/** أرقام بنقطة عشرية إنجليزي دايماً — لغة الجهاز عربي بتطلّع "٠,٠٠". */
fun fx(v: Double, decimals: Int): String = String.format(java.util.Locale.US, "%.${decimals}f", v)
