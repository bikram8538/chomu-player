package com.chomu.player

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.widget.Button

/** Original monochrome line drawings. No images are extracted from another app. */
internal object ControlIcons {
    private val supported = setOf("Back", "Play", "Pause", "Prev", "Next", "Audio", "Subs", "Speed", "Fit", "Rotate", "Lock", "Unlock", "More", "List", "Player", "Decoder", "Subtitle", "General", "About")
    fun drawable(label: String): Drawable? {
        val kind = when {
            label.startsWith("−") || label.startsWith("-") -> "Rewind"
            label.startsWith("+") -> "Forward"
            else -> label
        }
        if (kind !in supported && kind != "Rewind" && kind != "Forward") return null
        return LineIcon(kind, label.filter { it.isDigit() })
    }
    fun decorate(button: Button, label: String) {
        if (button.contentDescription == label && button.compoundDrawables.any { it != null }) return
        button.contentDescription = label
        button.tooltipText = label
        val icon = drawable(label)
        if (icon == null) { button.text = label; button.setCompoundDrawables(null, null, null, null); return }
        val size = button.context.dp(26)
        icon.setBounds(0, 0, size, size)
        button.text = ""
        button.setCompoundDrawables(null, icon, null, null)
        button.gravity = Gravity.CENTER
        button.minimumHeight = button.context.dp(48)
    }
    private class LineIcon(private val kind: String, private val badge: String) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 1.7f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        private fun Canvas.line(vararg points: Float) {
            val p = Path().apply { moveTo(points[0], points[1]); var i = 2; while (i + 1 < points.size) { lineTo(points[i], points[i + 1]); i += 2 } }
            drawPath(p, paint)
        }
        override fun draw(canvas: Canvas) {
            val save = canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
            when (kind) {
                "Back" -> { canvas.line(10f, 5f, 3f, 12f, 10f, 19f); canvas.line(3f, 12f, 21f, 12f) }
                "Play", "Player" -> canvas.line(7f, 4f, 20f, 12f, 7f, 20f, 7f, 4f)
                "Pause" -> { canvas.drawRoundRect(6f, 4f, 9f, 20f, .7f, .7f, paint); canvas.drawRoundRect(15f, 4f, 18f, 20f, .7f, .7f, paint) }
                "Prev", "Next" -> {
                    if (kind == "Prev") { canvas.translate(24f, 0f); canvas.scale(-1f, 1f) }
                    canvas.line(5f, 5f, 16f, 12f, 5f, 19f, 5f, 5f); canvas.line(19f, 5f, 19f, 19f)
                }
                "Forward", "Rewind" -> {
                    if (kind == "Rewind") { canvas.drawArc(4f, 5f, 20f, 21f, -110f, 280f, false, paint); canvas.line(8f, 3f, 4f, 7f, 9f, 8f) }
                    else { canvas.drawArc(4f, 5f, 20f, 21f, -70f, -280f, false, paint); canvas.line(16f, 3f, 20f, 7f, 15f, 8f) }
                    paint.style = Paint.Style.FILL; paint.textSize = 7f; paint.textAlign = Paint.Align.CENTER
                    canvas.drawText(badge.ifBlank { "10" }, 12f, 16f, paint); paint.style = Paint.Style.STROKE
                }
                "Audio" -> { canvas.line(5f, 10f, 9f, 10f, 14f, 5f, 14f, 19f, 9f, 14f, 5f, 14f, 5f, 10f); canvas.drawArc(13f, 5f, 22f, 19f, -65f, 130f, false, paint) }
                "Subs", "Subtitle" -> { canvas.drawRoundRect(3f, 5f, 21f, 19f, 2f, 2f, paint); canvas.line(6f, 10f, 10f, 10f); canvas.line(13f, 10f, 18f, 10f); canvas.line(6f, 14f, 18f, 14f) }
                "Speed" -> { canvas.drawArc(3f, 4f, 21f, 22f, 140f, 260f, false, paint); canvas.line(12f, 13f, 17f, 7f); canvas.drawCircle(12f, 13f, 1.5f, paint) }
                "Fit" -> { canvas.line(9f, 4f, 4f, 4f, 4f, 9f); canvas.line(15f, 4f, 20f, 4f, 20f, 9f); canvas.line(4f, 15f, 4f, 20f, 9f, 20f); canvas.line(15f, 20f, 20f, 20f, 20f, 15f) }
                "Rotate" -> { canvas.drawRoundRect(8f, 4f, 16f, 20f, 1f, 1f, paint); canvas.drawArc(1f, 4f, 23f, 20f, 165f, 130f, false, paint); canvas.line(17f, 2f, 18f, 7f, 13f, 6f) }
                "Lock", "Unlock" -> { canvas.drawRoundRect(5f, 10f, 19f, 21f, 2f, 2f, paint); canvas.drawArc(8f, 2f, 16f, 14f, 180f, if (kind == "Unlock") 145f else 180f, false, paint); canvas.line(12f, 14f, 12f, 17f) }
                "More" -> { for (y in listOf(5f, 12f, 19f)) canvas.drawCircle(12f, y, 1.2f, paint) }
                "List" -> { for (y in listOf(6f, 12f, 18f)) { canvas.drawCircle(4f, y, .6f, paint); canvas.line(8f, y, 21f, y) } }
                "Decoder" -> { canvas.drawRoundRect(6f, 6f, 18f, 18f, 2f, 2f, paint); for (n in listOf(8f, 12f, 16f)) { canvas.line(n, 3f, n, 6f); canvas.line(n, 18f, n, 21f); canvas.line(3f, n, 6f, n); canvas.line(18f, n, 21f, n) } }
                "General" -> { canvas.line(4f, 6f, 20f, 6f); canvas.line(4f, 12f, 20f, 12f); canvas.line(4f, 18f, 20f, 18f); canvas.drawCircle(8f, 6f, 2f, paint); canvas.drawCircle(16f, 12f, 2f, paint); canvas.drawCircle(10f, 18f, 2f, paint) }
                else -> { canvas.drawCircle(12f, 12f, 9f, paint); canvas.line(12f, 11f, 12f, 17f); canvas.drawCircle(12f, 7f, .5f, paint) }
            }
            canvas.restoreToCount(save)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
