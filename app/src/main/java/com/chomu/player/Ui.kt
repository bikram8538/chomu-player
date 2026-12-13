package com.chomu.player

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView

internal val ink = Color.rgb(16, 23, 34)
internal val panel = Color.rgb(28, 39, 55)
internal val muted = Color.rgb(160, 177, 195)
internal val accent = Color.rgb(69, 185, 255)
internal fun Context.dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
internal fun Context.text(s: String, sp: Int, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
    text = s; textSize = sp.toFloat(); setTextColor(color)
    if (bold) setTypeface(typeface, Typeface.BOLD)
}
internal fun Context.round(color: Int, radius: Int = 12) = GradientDrawable().apply {
    setColor(color); cornerRadius = dp(radius).toFloat()
}
internal fun Activity.safeInsets(view: View) {
    view.setOnApplyWindowInsetsListener { v, i ->
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
        } else {
            v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
        }
        i
    }
    view.requestApplyInsets()
}
internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal fun duration(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
