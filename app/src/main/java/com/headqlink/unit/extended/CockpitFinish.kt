package com.headqlink.unit.extended

import android.animation.ValueAnimator
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import kotlin.math.roundToInt

internal object CockpitPolicy {
    fun columns(width: Int, height: Int): Int = when {
        width < 610 -> 1
        width < 965 || height < 400 -> 2
        else -> 3
    }

    fun effects(parked: Boolean, enabled: Boolean, visible: Boolean) = parked && enabled && visible

    fun sweepOffset(progress: Float) = 3.2f * progress * (1f - progress)

    fun mapClearance(width: Int, displayWidth: Int) =
        if (width >= displayWidth * .66f && width > 600) 300 else 0

    fun parked(speed: Double, gear: String) = speed == 0.0 && gear == "P"
}

internal fun View.motionEnabled() = isShown && windowVisibility == View.VISIBLE &&
    if (android.os.Build.VERSION.SDK_INT >= 26) ValueAnimator.areAnimatorsEnabled()
    else android.provider.Settings.Global.getFloat(context.contentResolver, "animator_duration_scale", 1f) > 0f

/** Un único reloj por indicador. Los cambios de destino parten de la posición visible. */
internal class InstrumentMotion(private val view: View) {
    var position = 0f
        private set
    var progress = 1f
        private set
    private var target = 0f
    private var origin = 0f
    private var entry = false
    private var sweep = false
    private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
        interpolator = android.view.animation.DecelerateInterpolator()
        addUpdateListener {
            if (!view.isShown || view.windowVisibility != View.VISIBLE) {
                finish()
            } else {
                progress = it.animatedFraction
                position = origin + (target - origin) * progress +
                    if (sweep) CockpitPolicy.sweepOffset(progress) else 0f
                view.invalidate()
            }
        }
    }

    fun move(value: Float, enter: Boolean, parked: Boolean, enabled: Boolean, needle: Boolean = false) {
        if (!enabled || (entry && progress < 1f && !parked)) {
            target = value
            finish()
            return
        }
        if (!enter && value == target) return
        clock.cancel()
        origin = if (enter) 0f else position
        target = value
        entry = enter
        sweep = enter && needle && CockpitPolicy.effects(parked, enabled, view.isShown)
        if ((enter && !parked) || (!sweep && target == origin)) return finish()
        clock.duration = if (sweep) 920L else if (enter) 620L else 165L
        clock.start()
    }

    fun finish() {
        clock.cancel()
        entry = false
        sweep = false
        progress = 1f
        position = target
    }
}

internal fun LinearLayout.instrumentCard(sf: Float, raised: Boolean) {
    val radius = PanelLook.corner(18f * sf)
    fun layer(vararg stops: Int) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, stops).apply {
        cornerRadius = radius
    }
    val edge = layer(if (PanelFormat.isNight) 0x66ffffff else Color.WHITE, PanelFormat.OUTLINE, 0x44000000)
    val body = layer(PanelFormat.SURFACE_TOP, PanelFormat.SURFACE, PanelFormat.SURFACE)
    val glass = layer(if (raised) 0x16ffffff else 0x0affffff, Color.TRANSPARENT, 0x0d000000)
    val line = sf.roundToInt().coerceAtLeast(1)
    background = LayerDrawable(arrayOf(edge, body, glass)).apply {
        setLayerInset(1, line, line, line, line)
    }
    elevation = sf * if (raised) 6f else 3f
    outlineProvider = object : android.view.ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }
}

/** Las medidas mínimas dejan que ScrollView absorba el contenido y las traducciones largas. */
internal fun arrangeInstruments(host: LinearLayout, pair: LinearLayout, details: LinearLayout,
                                columns: Int, sf: Float, status: Boolean) {
    fun u(n: Int) = (sf * n).roundToInt()
    val full = LayoutParams.MATCH_PARENT
    val wrap = LayoutParams.WRAP_CONTENT
    val gap = u(12)
    val wide = columns == 3
    val single = columns == 1
    host.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
    host.clipChildren = false
    pair.clipChildren = false
    pair.orientation = if (single) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
    pair.layoutParams = if (wide) LayoutParams(0, full, 2.25f).apply { marginEnd = gap }
        else LayoutParams(full, wrap).apply { bottomMargin = gap }
    details.layoutParams = if (wide) LayoutParams(0, full, 1f) else LayoutParams(full, wrap)
    for (i in 0..1) {
        val card = pair.getChildAt(i)
        card.minimumHeight = u(if (status) 432 else if (single) 356 else 388)
        card.layoutParams = if (single) LayoutParams(full, wrap).apply { if (i == 0) bottomMargin = gap }
            else LayoutParams(0, full, if (status && i == 1) 1.12f else 1f).apply { if (i == 0) marginEnd = gap }
        if (status) {
            details.orientation = if (columns == 2) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            details.getChildAt(i).layoutParams = if (columns == 2)
                LayoutParams(0, full, 1f).apply { if (i == 0) marginEnd = gap }
            else LayoutParams(full, wrap).apply { if (i == 0) bottomMargin = gap }
        }
    }
}

/** Sombreadores en coordenadas del instrumento, reutilizados hasta el siguiente cambio de tamaño. */
internal class DialFinish {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var radius = 0f
    private var metal: Shader? = null
    private var well: Shader? = null
    private var glass: Shader? = null

    fun base(canvas: Canvas, x: Float, y: Float, r: Float) {
        if (radius != r) {
            radius = r
            val clamp = Shader.TileMode.CLAMP
            metal = LinearGradient(0f, -r, 0f, r, intArrayOf(PanelFormat.TEXT, PanelFormat.EDGE,
                PanelFormat.SURFACE, PanelFormat.OUTLINE, PanelFormat.DIM), null, clamp)
            well = RadialGradient(0f, r * .12f, r * 1.12f, intArrayOf(PanelFormat.SURFACE_HI,
                PanelFormat.SURFACE, PanelFormat.BG, PanelFormat.EDGE), floatArrayOf(0f,.65f,.92f,1f), clamp)
            glass = LinearGradient(-r * .24f, -r, 0f, r * .18f,
                intArrayOf(0x33ffffff,0x0effffff,0x03ffffff,0x00ffffff), floatArrayOf(0f,.48f,.49f,1f), clamp)
        }
        canvas.save()
        canvas.translate(x,y)
        paint.color = 0x32000000
        canvas.drawCircle(0f,r*.028f,r,paint)
        paint.color = Color.WHITE
        paint.shader = metal
        canvas.drawCircle(0f,0f,r,paint)
        paint.shader = well
        canvas.drawCircle(0f,0f,r*.964f,paint)
        paint.shader = null
        canvas.restore()
    }

    fun reflect(canvas: Canvas, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x,y)
        paint.shader = glass
        canvas.drawCircle(0f,0f,radius*.96f,paint)
        paint.shader = null
        canvas.restore()
    }
}

internal fun Paint.fit(text: String, space: Float) {
    val measured = measureText(text)
    if (measured > space && space > 0f) textSize *= space / measured
}

internal fun View.cockpitSurface(sf: Float, color: Int = PanelFormat.SURFACE, radius: Int = 16) {
    val light = android.graphics.Color.WHITE
    val gradient = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(
        androidx.core.graphics.ColorUtils.blendARGB(color, light, if (PanelFormat.isNight) .075f else .32f),
        color, androidx.core.graphics.ColorUtils.blendARGB(color, Color.BLACK, .045f)
    ))
    gradient.cornerRadius = PanelLook.corner(sf * radius)
    gradient.setStroke(sf.roundToInt().coerceAtLeast(1), PanelFormat.OUTLINE)
    background = gradient
    elevation = 3f * sf
}
