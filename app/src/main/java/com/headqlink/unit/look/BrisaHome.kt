package com.headqlink.unit.look

import android.content.res.ColorStateList
import android.content.res.Configuration

import android.graphics.*
import android.graphics.drawable.*
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.google.android.material.button.MaterialButton

internal class BrisaHome(private val night: Boolean) {
    companion object {
        fun from(view: View) = BrisaHome(dark(view.resources.configuration.uiMode))
    fun dark(mode: Int) = mode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_NO
    }
    private fun color(day: Long, dusk: Long) = (if (night) dusk else day).toInt()

    val accent get() = color(0xFF005FCC,0xFF75B6FF)
    val material get() = color(0xDFFFFFFF,0xDD223042)
    fun device(selected: Boolean) = if (selected) color(0xFFDCEBFF,0xFF193A5B) else color(0xFFF2F4F7,0xFF223042)

    private inner class Horizon(val aa: Boolean, val dark: Boolean, val radius: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val waves = List(3) { Path() }
        private val clip = Path()
        private lateinit var sky: Shader
        override fun onBoundsChange(bounds: Rect) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            clip.reset()
            clip.addRoundRect(RectF(bounds), radius, radius, Path.Direction.CW)
            sky = LinearGradient(0f,0f,w,h,color(0xFFFFFFFF,0xFF18212C),
                if (aa) color(0xFFBDE4FF,0xFF153C58) else color(0xFFD4D4FF,0xFF302D58),Shader.TileMode.CLAMP)
            waves.forEachIndexed { i, path ->
                val y = h*(0.62f+i*.095f)
                path.reset()
                path.moveTo(0f,h)
                path.cubicTo(w*.44f,h,w*.66f,y-h*.28f,w,y)
                path.lineTo(w,h)
                path.close()
            }
        }
        override fun draw(canvas: Canvas) {
            canvas.save()
            canvas.clipPath(clip)
            paint.alpha = 255
            paint.shader = sky
            canvas.drawPaint(paint)
            paint.shader = null
            paint.color = if (dark) 0x23020A18 else 0x57FFFFFF
            waves.forEach { canvas.drawPath(it,paint) }
            canvas.restore()
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: ColorFilter?) {}
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    fun scene(hero: View, aa: Boolean) {
        val old = hero.background as? Horizon
        if (old?.aa != aa || old.dark != night) {
            hero.background = Horizon(aa, night, 26f*hero.resources.displayMetrics.density)
            if (old != null && old.dark == night && hero.isShown) {
                hero.alpha = .91f
                hero.animate().alpha(1f).setDuration(150L).start()
            }
        }
    }

    fun style(root: View, aa: Boolean) {
        val d = root.resources.displayMetrics.density
        val ink = color(0xFF101828,0xFFF5F7FA)
        val sub = color(0xFF405168,0xFFBFCCDC)
        val blue = accent
        val surface = color(0xFFFFFFFF,0xFF18212C)
        val glass = material
        val tint = color(0xFFDCEBFF,0xFF193A5B)
        fun panel(c: Int, r: Float) = GradientDrawable().apply { setColor(c); cornerRadius = r*d }
        root.findViewById<View>(R.id.brisa_logo)?.background = if (night) null else panel(0xFF132D42.toInt(),14f)
        if (root.background !is HomeBackgroundDrawable) {
            root.setBackgroundColor(color(0xFFF2F4F7,0xFF0B1017))
        } else {
            root.background.invalidateSelf()
            root.findViewById<View>(R.id.home_header_bar)?.background = panel(material,18f)
        }
        root.findViewById<HomeCarCardView>(R.id.home_car_card)?.applyLook()
        root.findViewById<View>(R.id.hero_connection_card)?.let { scene(it,aa) }
        root.findViewById<View>(R.id.home_paired_dock)?.background = panel(surface,22f)
        (root.findViewById<View>(R.id.proto_tab_aa)?.parent as? View)?.background = panel(tint,18f)
        fun visit(v: View) {
            when (v) {
                is MaterialButton -> {
                    val primary = v.id == R.id.wifi_button
                    val protocol = when(v.id) {
                        R.id.proto_tab_aa -> true
                        R.id.proto_tab_cp -> false
                        R.id.wifi_button -> aa
                        else -> null
                    }
                    val selected = if (protocol != null) protocol == aa else v.isSelected
                    val fg = when {
                        primary -> color(0xFFFFFFFF,0xFF081829)
                        selected -> blue
                        else -> ink
                    }
                    val bg = when {
                        primary -> blue
                        protocol != null -> if (selected) surface else Color.TRANSPARENT
                        selected -> tint
                        else -> glass
                    }
                    v.strokeWidth = 0
                    v.cornerRadius = (16*d).toInt()
                    v.backgroundTintList = ColorStateList.valueOf(bg)
                    v.setTextColor(fg)
                    if (protocol != null) v.setIconResource(if (protocol) R.drawable.brisa_arrow else R.drawable.brisa_display)
                    v.iconTint = ColorStateList.valueOf(fg)
                }
                is TextView -> when (v.id) {
                    R.id.hw_dot_bt, R.id.hw_dot_wifi, R.id.hw_dot_usb -> {
                        if (v.currentTextColor == 0xFF3AD29F.toInt()) v.setTextColor(color(0xFF006942,0xFF56DBAC))
                    }
                    R.id.wifi_conflict_text -> Unit
                    R.id.hero_status_pill, R.id.hero_transport_badge, R.id.home_version_badge -> {
                        v.background = panel(glass,12f)
                        v.setTextColor(blue)
                    }
                    R.id.connection_status, R.id.paired_section_header -> {
                        v.setTextColor(ink)
                        v.typeface = Typeface.create(Typeface.DEFAULT, 600, false)
                    }
                    else -> v.setTextColor(if (v.text.toString() == "+") blue else sub)
                }
                is ViewGroup -> for (i in 0 until v.childCount) visit(v.getChildAt(i))
            }
        }
        for (id in intArrayOf(R.id.home_header_bar, R.id.hero_connection_card, R.id.home_paired_dock)) {
            root.findViewById<View>(id)?.let { visit(it) }
        }
    }
}
