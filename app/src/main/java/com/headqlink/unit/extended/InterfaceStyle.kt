package com.headqlink.unit.extended

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.widget.TextView
import androidx.core.graphics.PathParser

/** Trazos en una cuadrícula de 24 unidades. El lienzo del coche y la barra comparten los símbolos. */
internal object InterfaceStyle {
    fun applyPalette(night: Boolean) = with(PanelFormat) {
        BG = if (night) 0xFF090F15.toInt() else 0xFFEBF2F5.toInt()
        RAIL_BG = if (night) 0xFF0D161F.toInt() else 0xFFF9FCFD.toInt()
        RAIL_DIVIDER = if (night) 0x22C0E5FF else 0x180C2434
        SURFACE = if (night) 0xFF121C25.toInt() else 0xFFFFFFFF.toInt()
        SURFACE_HI = if (night) 0xFF192633.toInt() else 0xFFF2F7FA.toInt()
        SURFACE_TOP = if (night) 0xFF213342.toInt() else 0xFFDFEBF1.toInt()
        OUTLINE = if (night) 0xFF243442.toInt() else 0xFFDCE6EC.toInt()
        EDGE = if (night) 0xFF395064.toInt() else 0xFFB7CBD5.toInt()
        TEXT = if (night) 0xFFF3F8FC.toInt() else 0xFF102635.toInt()
        DIM = if (night) 0xFFB1C2CF.toInt() else 0xFF395365.toInt()
        FAINT = if (night) 0xFF91A6B6.toInt() else 0xFF516979.toInt()
        MUTED = FAINT
        TAB_ACTIVE_BG = ACCENT
        TAB_ACTIVE_TEXT = PanelLook.onAccent
        if (night) {
            AMBER = 0xFFFFBD68.toInt()
            RED = 0xFFFF8190.toInt()
        }
    }

    private val paths by lazy {
        mapOf(
            "work" to "M3 7H21V20H3Z M9 7V4H15V7 M3 12H21 M12 11V14",
            "star" to "M12 2L15 9L22 9L17 14L18 21L12 17L6 21L7 14L2 9L9 9Z",
            "shield" to "M12 2L21 6V12Q20 18 12 22Q4 18 3 12V6Z M8 12L11 15L16 9",
            "stop" to "M5 5H19V19H5Z",
            "next" to "M5 5L16 12L5 19Z M19 5V19",
            "previous" to "M19 5L8 12L19 19Z M5 5V19",
            "play" to "M6 4L19 12L6 20Z",
            "pause" to "M8 5V19 M16 5V19",
            "screen" to "M2 4H22V18H2Z M12 18V21 M8 21H16",
            "aa" to "M12 2L21 21L12 16L3 21Z M12 9V12",
            "car" to "M3 11L5.5 5H18.5L21 11V19H18V17H6V19H3Z M3 11H21 M6 14H8 M16 14H18",
            "radio" to "M3 8L19 2 M3 8H21V21H3Z M15 11a3.5 3.5 0 1 0 .01 0 M6 12H9 M6 16H8",
            "tv" to "M2 5H22V18H2Z M8 21H16 M10 9L15 11.5L10 14Z",
            "web" to "M12 2a10 10 0 1 0 .01 0 M2 12H22 M12 2C6 7 6 17 12 22C18 17 18 7 12 2",
            "games" to "M7 6H17Q20 6 21 12L22 18Q21 22 16 16H8Q3 22 2 18L3 12Q4 6 7 6Z M6 11H10 M8 9V13 M15 12H15.2 M18 10H18.2",
            "karaoke" to "M8 6a4 4 0 0 1 8 0V11a4 4 0 0 1 -8 0Z M5 10V11a7 7 0 0 0 14 0V10 M12 18V22 M9 22H15",
            "guide" to "M12 2a10 10 0 1 0 .01 0 M16.5 7.5L14 14L7.5 16.5L10 10Z",
            "home" to "M2 11L12 3L22 11 M5 9V21H19V9 M10 21V14H14V21",
            "settings" to "M3 6H8 M12 6H21 M10 4a2 2 0 1 0 .01 0 M3 17H13 M17 17H21 M15 15a2 2 0 1 0 .01 0",
            "collapse" to "M11 6L5 12L11 18 M19 6L13 12L19 18",
            "expand" to "M5 6L11 12L5 18 M13 6L19 12L13 18",
            "split" to "M3 4H21V20H3Z M12 4V20",
            "apps" to "M4 4H10V10H4Z M14 4H20V10H14Z M4 14H10V20H4Z M14 14H20V20H14Z",
            "swap" to "M3 8H21L16 3 M21 16H3L8 21",
            "exit" to "M12 2V11 M6 5a9 9 0 1 0 12 0",
            "route" to "M6 3a3 3 0 1 0 .01 0 M18 15a3 3 0 1 0 .01 0 M9 6H17a3 3 0 0 1 0 6H7a3 3 0 0 0 0 6H15",
            "trips" to "M3 5L9 3L15 5L21 3V19L15 21L9 19L3 21Z M9 3V19 M15 5V21",
            "plug" to "M8 3V8 M16 3V8 M5 8H19V11a7 7 0 0 1 -14 0Z M12 18V22",
            "chart" to "M4 20V14 M10 20V10 M16 20V13 M22 20V5 M3 9L10 4L16 7L21 2",
            "pulse" to "M2 12H7L10 4L14 20L17 12H22",
            "light" to "M9 17C9 13 5 13 5 9a7 7 0 1 1 14 0C19 13 15 13 15 17Z M10 21H14",
            "lock" to "M5 10H19V21H5Z M8 10V6a4 4 0 0 1 8 0V10 M12 14V17",
            "climate" to "M10 15V5a3 3 0 0 1 6 0V15a5 5 0 1 1 -6 0Z M13 17V9",
            "cover" to "M2 8L12 3L22 8 M4 8V21 M20 8V21 M8 10H16 M8 14H16 M8 18H16",
            "scene" to "M11 3L13 10L20 12L13 14L11 21L9 14L2 12L9 10Z M19 2V7 M16.5 4.5H21.5",
            "search" to "M10 3a7 7 0 1 0 .01 0 M15 15L21 21",
            "play" to "M7 4L20 12L7 20Z",
            "pause" to "M8 5V19 M16 5V19",
            "back" to "M4 5V10H9 M4.6 10a8.5 8.5 0 1 1 -1 4",
            "forward" to "M20 5V10H15 M19.4 10a8.5 8.5 0 1 0 1 4",
            "bolt" to "M14 2L4 14H11L10 22L20 10H13Z"
        ).mapValues { requireNotNull(PathParser.createPathFromPathData(it.value)) }
    }

    fun draw(canvas: Canvas, id: String, bounds: Rect, color: Int, alpha: Int, brush: Paint) {
        val scale = minOf(bounds.width(), bounds.height()) / 24f
        val save = canvas.save()
        canvas.translate(bounds.exactCenterX(), bounds.exactCenterY())
        canvas.scale(scale, scale)
        canvas.translate(-12f, -12f)
        brush.shader = null
        brush.pathEffect = null
        brush.color = color
        brush.alpha = alpha
        brush.style = Paint.Style.STROKE
        brush.strokeCap = Paint.Cap.ROUND
        brush.strokeJoin = Paint.Join.ROUND
        brush.strokeWidth = 1.8f
        canvas.drawPath(paths[id] ?: paths.getValue("pulse"), brush)
        canvas.restoreToCount(save)
    }

    fun icon(id: String, ink: Int) = object : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var opacityValue = 255
        override fun draw(canvas: Canvas) = InterfaceStyle.draw(canvas, id, bounds, ink, opacityValue, paint)
        override fun setAlpha(alpha: Int) { opacityValue = alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    fun symbol(view: TextView, id: String, size: Int, ink: Int, description: String) {
        view.contentDescription = description
        view.text = ""
        val glyph = icon(id, ink).apply { setBounds(0, 0, size, size) }
        view.setCompoundDrawablesRelative(glyph, null, null, null)
        view.compoundDrawablePadding = 0
    }

    fun leading(view: TextView, id: String, size: Int, ink: Int) {
        val glyph = icon(id, ink).apply { setBounds(0, 0, size, size) }
        view.setCompoundDrawablesRelative(glyph, null, null, null)
        view.compoundDrawablePadding = size * 2 / 5
    }

    fun label(value: String): String {
        if (!PanelLook.interfaceStyle) return value
        val plain = value.removePrefix("⚡ ").removePrefix("⭐ ").removePrefix("⏸ ").removePrefix("⏮ ")
            .removePrefix("🛡 ").removePrefix("✕◯ ")
        val cut = com.headqlink.unit.look.LookApplier.leadingEmoji(plain)
        return if (cut in 1 until plain.length) plain.drop(cut) else plain
    }
}
