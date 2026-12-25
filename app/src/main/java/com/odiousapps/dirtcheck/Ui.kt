package com.odiousapps.dirtcheck

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale

/**
 * Puts [content] under our own toolbar and keeps everything clear of the status bar,
 * navigation bar and keyboard (apps are drawn edge-to-edge on Android 15 and later).
 */
fun AppCompatActivity.setContentWithToolbar(content: View) {
    val toolbar = MaterialToolbar(this).apply {
        setBackgroundColor(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary))
        val onPrimary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnPrimary)
        setTitleTextColor(onPrimary)
        // The getter returns Integer? but the setter takes int, so Kotlin has no writable property.
        @Suppress("UsePropertyAccessSyntax")
        setNavigationIconTint(onPrimary)
        overflowIcon?.setTint(onPrimary)
        popupTheme = androidx.appcompat.R.style.ThemeOverlay_AppCompat_DayNight
    }
    val root = vertical {
        addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }
    setContentView(root)
    setSupportActionBar(toolbar)
    val tp = toolbar.paddingTop
    val l = content.paddingLeft; val r = content.paddingRight; val b = content.paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        toolbar.updatePadding(top = tp + bars.top, left = bars.left, right = bars.right)
        content.updatePadding(left = l + bars.left, right = r + bars.right, bottom = b + bars.bottom)
        WindowInsetsCompat.CONSUMED
    }
}

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

/** Formats without pointless trailing zeros: 6.5, 120, 23.4. */
fun fmt(v: Double?, decimals: Int = 2): String {
    if (v == null) return ""
    val s = String.format(Locale.ROOT, "%.${decimals}f", v)
    return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
}

/**
 * Natural sort order: ignores case and compares runs of digits by value,
 * so "Bed 2" < "Bed 10" and "Tomato" < "Tomato (2)".
 */
fun naturalCompare(a: String, b: String): Int {
    var i = 0; var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]; val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            val si = i; val sj = j
            while (i < a.length && a[i].isDigit()) i++
            while (j < b.length && b[j].isDigit()) j++
            val na = a.substring(si, i).trimStart('0'); val nb = b.substring(sj, j).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++; j++
        }
    }
    val rest = (a.length - i) - (b.length - j)
    return if (rest != 0) rest else a.compareTo(b)
}

fun String.toNumberOrNull(): Double? = trim().replace(',', '.').toDoubleOrNull()

fun String.toRegisterOrNull(): Int? {
    val s = trim().lowercase()
    return (if (s.startsWith("0x")) s.drop(2).toIntOrNull(16) else s.toIntOrNull())?.takeIf { it in 0..0xFFFF }
}

fun Context.vertical(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    block()
}

fun Context.horizontal(block: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    block()
}

fun LinearLayout.heading(text: String, sizeSp: Float = 18f) = TextView(context).also {
    it.text = text
    it.textSize = sizeSp
    it.setTypeface(it.typeface, android.graphics.Typeface.BOLD)
    it.setPadding(0, context.dp(16), 0, context.dp(4))
    addView(it)
}

fun LinearLayout.note(text: String) = TextView(context).also {
    it.text = text
    it.alpha = 0.75f
    addView(it)
}

/** A Material outlined text field; returns the inner EditText. */
fun LinearLayout.field(
    hint: String,
    value: String,
    numeric: Boolean = false,
    weight: Float = 0f,
): EditText {
    val layout = TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedStyle)
    val edit = TextInputEditText(layout.context)
    edit.setText(value)
    edit.isSingleLine = true
    if (numeric) {
        edit.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
    }
    layout.hint = hint
    layout.addView(edit)
    val lp = if (weight > 0) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
    else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.setMargins(context.dp(2), context.dp(2), context.dp(2), context.dp(2))
    addView(layout, lp)
    return edit
}
