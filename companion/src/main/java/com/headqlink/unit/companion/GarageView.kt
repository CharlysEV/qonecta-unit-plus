package com.headqlink.unit.companion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.TransitionDrawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.headqlink.unit.companion.CompanionI18n.tr
import java.util.Locale
import kotlin.math.roundToInt

/** Cabecera de Coche. Las cifras de catálogo nunca se presentan como telemetría. */
internal class GarageView(ctx: Context, header: LinearLayout) : LinearLayout(ctx) {
    private val palette = CompanionLook.c
    private val brisa = CompanionLook.isBrisa
    private val ink = if (brisa) palette.text else Color.WHITE
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private fun inset() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
        marginStart = dp(20)
        marginEnd = dp(16)
    }
    // El paisaje se adapta al contenido incluso en pantallas con poca densidad.
    override fun getSuggestedMinimumHeight() = 0
    override fun getSuggestedMinimumWidth() = 0

    private val scrim = Paint()
    private var framed = false
    private val settings = ctx.getSharedPreferences("companion_look", Context.MODE_PRIVATE)
    private var northernLights = settings.getBoolean("garage_aurora", false)
    private fun scenery() = if (northernLights) R.drawable.qc_aurora else R.drawable.qc_valle
    private fun backdrop() = if (brisa) BrisaHorizon(palette, 0f, northernLights) else context.getDrawable(scenery())!!
    private var landscape = backdrop()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (brisa || h <= 0) return
        scrim.shader = if (framed) LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(0x22081120, 0x99081120.toInt(), CompanionLook.c.bg, CompanionLook.c.bg),
            floatArrayOf(0f, .43f, .72f, 1f), Shader.TileMode.CLAMP)
        else LinearGradient(0f,0f,0f,h.toFloat(),
            intArrayOf(0x00081120,0x25081120,0x89081120.toInt(),0x00081120,0x00081120,CompanionLook.c.bg),
            floatArrayOf(0f,.26f,.436f,.525f,.88f,1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!brisa) canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),scrim)
    }

    init {
        orientation = VERTICAL
        background = landscape
        setWillNotDraw(false)
        val change = android.widget.ImageView(ctx).apply {
            setImageDrawable(NavIcon(NavIcon.Kind.LANDSCAPE,ink,dp(22)))
            scaleType = android.widget.ImageView.ScaleType.CENTER
            contentDescription = tr("Cambiar paisaje","Change landscape","Landschaft wechseln","Cambia paesaggio","Mudar paisagem","切换风景")
            setOnClickListener {
                northernLights = !northernLights
                settings.edit().putBoolean("garage_aurora",northernLights).apply()
                val next = backdrop()
                val transition = TransitionDrawable(arrayOf(landscape,next))
                this@GarageView.background = transition
                landscape = next
                transition.startTransition(460)
            }
        }
        header.addView(change,1,LayoutParams(dp(42),dp(48)))
        setPadding(0, dp(8), 0, 0)
        addView(header, inset())
    }

    private fun label(value: String, size: Float, color: Int = ink) = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        includeFontPadding = false
        if (!brisa) setShadowLayer(dp(4).toFloat(),0f,1f,0x66041320)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    fun readings(range: Double?, soc: Double?, spec: LeapmotorVehicleCatalog.VehicleSpec,
                 source: String, live: Boolean, onConnect: (() -> Unit)?, onSupport: (() -> Unit)?) {
        val catalog = range == null && soc == null
        val link = label(source + if (onConnect != null) "   ›" else "", 12f, if (brisa) palette.dim else 0xFFE0EAF5.toInt()).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(36)
            compoundDrawablePadding = dp(7)
            val dot = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (brisa) { if (live) palette.ok else palette.dim } else if (live) 0xFF76F1BE.toInt() else 0xFFB8C6D9.toInt())
                setBounds(0,0,dp(7),dp(7))
            }
            setCompoundDrawablesRelative(dot,null,null,null)
            if (onConnect != null) setOnClickListener { onConnect() }
        }
        val status = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        status.addView(link, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (onSupport != null) {
            val support = label(tr("Apoyar", "Support", "Unterstützen", "Sostieni", "Apoiar", "支持"), 12f).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(44)
                compoundDrawablePadding = dp(6)
                setPadding(dp(8), 0, dp(4), 0)
                setCompoundDrawablesWithIntrinsicBounds(
                    NavIcon(NavIcon.Kind.HEART, if (brisa) palette.accent else 0xFFFFA0B2.toInt(), dp(18)), null, null, null)
                applyActionFeedback()
                setOnClickListener { onSupport() }
            }
            status.addView(support)
        }
        addView(status, inset())
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val trip = if (catalog) spec.wltpRangeKm.toDouble() else range
        val distance = trip?.let { CompanionUnits.distInt(it).toString() } ?: "—"
        val unit = CompanionUnits.distUnit
        val main = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(label(if (catalog) "WLTP" else tr("Autonomía", "Range", "Reichweite", "Autonomia", "Autonomia", "续航"), 12f))
            addView(label("", 54f).apply {
                typeface = Typeface.create(if (brisa) "sans-serif" else "sans-serif-light", Typeface.NORMAL)
                letterSpacing = -0.035f
                text = SpannableString("$distance $unit").apply {
                    setSpan(RelativeSizeSpan(.40f), distance.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(22,54,1,TypedValue.COMPLEX_UNIT_SP)
            }, LayoutParams(LayoutParams.MATCH_PARENT,dp(65)))
        }
        row.addView(main, LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
        row.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.END
            val pct = if (catalog) String.format(Locale.getDefault(),"%.1f kWh",spec.nominalKwh)
                else soc?.let { String.format(Locale.getDefault(), if (it % 1.0 == 0.0) "%.0f %%" else "%.1f %%",it) } ?: "— %"
            addView(label(tr("Batería", "Battery", "Batterie", "Batteria", "Bateria", "电池"), 12f))
            addView(label(pct, if (brisa) 28f else 21f, if (brisa) palette.accent else ink).apply { setPadding(0,dp(4),0,dp(6)) })
            if (soc != null) addView(ChargeStrip(context, soc), LayoutParams(dp(96), dp(10)))
        })
        addView(row, inset().apply { topMargin=dp(2); marginEnd=dp(22) })
    }

    fun mount(stage: View) {
        val width = resources.configuration.screenWidthDp
        val height = dp((width*.52f).roundToInt().coerceIn(165,280))
        // La foto personal conserva su proporción y los créditos de las imágenes de serie.
        framed = stage.background != null
        val inset = if (framed) dp(16) else 0
        addView(stage, if (brisa) 2 else -1, LayoutParams(LayoutParams.MATCH_PARENT,height).apply {
            topMargin = dp(if (framed) 10 else 18)
            bottomMargin = 0
            marginStart = inset
            marginEnd = inset
        })
    }

    private class ChargeStrip(ctx: Context, soc: Double) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val level = (soc / 100).coerceIn(0.0,1.0).toFloat()
        private val color = if (CompanionLook.isBrisa) with(CompanionLook.c) { if (soc < 20) warn else accent }
            else if(soc < 20) 0xFFFFBD68.toInt() else 0xFF7CFFDA.toInt()
        override fun onDraw(canvas: Canvas) {
            val step = width/22f
            for (i in 0 until 22) {
                val x = step*i
                paint.color = if (CompanionLook.isBrisa) CompanionLook.c.outline else 0x50FFFFFF
                canvas.drawRoundRect(x,0f,x+step*.7f,height.toFloat(),2f,2f,paint)
                paint.color = color
                val fill = (level*22-i).coerceIn(0f,1f)
                if (fill>0f) canvas.drawRoundRect(x,0f,x+step*.7f*fill,height.toFloat(),2f,2f,paint)
            }
        }
    }
}
