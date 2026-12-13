package com.chomu.player

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

internal val ink = Color.rgb(9, 9, 9)
internal val panel = 0x22FFFFFF
internal val muted = Color.rgb(180, 180, 180)
internal val accent = Color.WHITE
internal fun Context.dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
internal fun Context.text(s: String, sp: Int, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
    text = s; textSize = sp.toFloat(); setTextColor(color)
    if (bold) setTypeface(typeface, Typeface.BOLD)
}
internal fun Context.backdrop() = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF272727.toInt(), 0xFF101010.toInt(), 0xFF050505.toInt()))
internal fun Context.round(color: Int = panel, radius: Int = 18) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(color, (color and 0x00FFFFFF) or ((Color.alpha(color) * .55f).toInt() shl 24))).apply {
    cornerRadius = dp(radius).toFloat(); setStroke(dp(1), 0x35FFFFFF)
}
internal fun Context.glass(heavy: Boolean = false, radius: Int = 18) = round(if (heavy) 0xDD292929.toInt() else 0x28FFFFFF, radius)
internal fun Context.glassButton(s: String, action: () -> Unit) = Button(this).apply {
    text = s; isAllCaps = false; textSize = 13f; setTextColor(Color.WHITE); minWidth = 0; minimumWidth = 0
    background = RippleDrawable(ColorStateList.valueOf(0x35FFFFFF), glass(), null)
    backgroundTintList = null; stateListAnimator = null
    setPadding(dp(12), dp(8), dp(12), dp(8)); setOnClickListener { action() }
}
internal fun Activity.safeInsets(view: View) {
    view.setOnApplyWindowInsetsListener { v, i ->
        if (Build.VERSION.SDK_INT >= 30) {
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
        } else v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
        i
    }
    view.requestApplyInsets()
}
internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal fun Context.options() = getSharedPreferences("chomu_options", Context.MODE_PRIVATE)
internal fun duration(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
