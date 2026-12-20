package com.headqlink.unit.look

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt

/** Cabecera de la portada Companion. La zona de lectura permanece oscura incluso sobre la aurora. */
internal class CompanionScene(context: Context) : Drawable() {
    private val landscape = requireNotNull(context.getDrawable(R.drawable.qc_aurora))
    private val radius = 30f * context.resources.displayMetrics.density
    private val clip = Path()
    private val shade = Paint()
    private var opacityValue = 255

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) return
        val rect = RectF(bounds)
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        landscape.setBounds(bounds.left + (bounds.width() * .37f).toInt(), bounds.top, bounds.right, bounds.bottom)
        shade.shader = LinearGradient(rect.left, 0f, rect.right, 0f,
            intArrayOf(0xFF101D28.toInt(), 0xFF0D1A27.toInt(), 0xCC0D1A27.toInt(), 0x180D1A27),
            floatArrayOf(0f, .4f, .6f, .85f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val checkpoint = canvas.save()
        canvas.clipPath(clip)
        // Mezclar la escena ya compuesta evita una costura cuando la portada tiene fondo propio.
        if (opacityValue < 255) canvas.saveLayerAlpha(
            bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), opacityValue
        )
        landscape.draw(canvas)
        canvas.drawRect(bounds, shade)
        canvas.restoreToCount(checkpoint)
    }

    override fun setAlpha(alpha: Int) {
        if (opacityValue == alpha) return
        opacityValue = alpha
        invalidateSelf()
    }
    override fun getAlpha() = opacityValue
    override fun setColorFilter(filter: ColorFilter?) { landscape.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private val soft = 0xFF192A38.toInt()
        private val muted = 0xFFADC2D1.toInt()
        private val buttons = intArrayOf(
            R.id.car_status_button, R.id.extended_toggle_button, R.id.companion_pair_button,
            R.id.car_bar_toggle_button, R.id.cluster_toggle_button, R.id.home_files_button,
            R.id.home_coffee_button, R.id.settings_button, R.id.exit_button, R.id.proto_tab_aa,
            R.id.proto_tab_cp, R.id.home_startup_pin_btn, R.id.wifi_button, R.id.usb_button,
            R.id.mode_btn_wifi_direct, R.id.mode_btn_hotspot, R.id.mode_btn_usb,
        )

        fun style(root: View) {
            val density = root.resources.displayMetrics.density
            root.findViewById<View>(R.id.home_paired_dock)?.background = null
            for (id in buttons) {
                val b = root.findViewById<View>(id) as? MaterialButton ?: continue
                b.strokeWidth = 0
                b.cornerRadius = ((if (id == R.id.wifi_button) 24 else 17) * density).roundToInt()
                if (id == R.id.car_status_button) {
                    b.backgroundTintList = ColorStateList.valueOf(soft)
                    b.setTextColor(LookApplier.accentNow())
                    b.iconTint = ColorStateList.valueOf(b.currentTextColor)
                }
                if (id == R.id.mode_btn_wifi_direct || id == R.id.mode_btn_hotspot || id == R.id.mode_btn_usb) {
                    if (!b.isSelected) b.backgroundTintList = ColorStateList.valueOf(soft)
                }
            }
            for (id in intArrayOf(R.id.home_transport_label, R.id.paired_section_header)) {
                root.findViewById<TextView>(id)?.setTextColor(muted)
            }
            for (id in intArrayOf(R.id.hero_status_pill, R.id.hero_transport_badge, R.id.home_version_badge)) {
                val label = root.findViewById<TextView>(id) ?: continue
                val skip = LookApplier.leadingEmoji(label.text)
                if (skip in 1 until label.text.length) label.text = label.text.drop(skip)
                label.background = GradientDrawable().apply {
                    cornerRadius = density * 24f
                    setColor(0x661A3042)
                }
            }
        }
    }
}
