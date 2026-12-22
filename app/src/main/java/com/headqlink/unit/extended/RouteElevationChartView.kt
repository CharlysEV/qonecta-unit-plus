package com.headqlink.unit.extended

import com.andrerinas.openheadunit.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Perfil altimétrico + batería prevista + cargadores + barras de consumo por tramo calcado y mejorado
 * de Qonecta+ `RouteTab`:
 * - Relieve relleno con degradado vertical en 5 colores según pendiente (bajada verde, llano gris-azul, subida ámbar/rojo).
 * - Curva de % de batería prevista (escala 0–100 %) con salto vertical en la parada de carga recomendada y etiqueta de llegada.
 * - Marcadores de cargadores sobre el eje de km (anillo luminoso en la parada recomendada).
 * - Barra de consumo previsto por tramos (`kWh/100`) y leyenda limpia debajo.
 */
class RouteElevationChartView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)
    private var elevations: List<Double> = emptyList()
    private var distanceKm: Double = 0.0
    private var startSocPct: Double = Double.NaN
    private var arrivalSocPct: Double = Double.NaN
    private var avgKwh100: Double = 18.0
    private var nominalKwh: Double = 81.9
    private var chargers: List<EvRouteEngine.ChargerStop> = emptyList()
    private var recommendedStop: EvRouteEngine.ChargerStop? = null
    private var selectedStops: List<EvRouteEngine.ChargerStop> = emptyList()
    private var drivenKm: Double = 0.0
    private var currentPlan: EvRouteEngine.RoutePlan? = null
    private var simulation: EvRouteEngine.BatteryCurveSimulation? = null

    private val slopeColors = intArrayOf(
        0xFF3DDC84.toInt(), // bajada fuerte
        0xFF2FA86A.toInt(), // bajada
        0xFF5E7A96.toInt(), // llano
        PanelFormat.AMBER,  // subida
        PanelFormat.RED,    // subida fuerte
    )

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = (1f * sf).coerceAtLeast(1f)
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = (1.5f * sf).coerceAtLeast(1f)
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f * sf, 4f * sf), 0f)
    }
    private val progressLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.6f * sf
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokeBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (1.2f * sf).coerceAtLeast(1f)
    }
    private val ridgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 3.2f * sf
    }
    private val socPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 3.0f * sf
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11.5f * sf
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
    }
    private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.5f * sf
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
    }

    private val polyPath = Path()
    private val socPath = Path()
    private val tmpRect = RectF()

    fun setProfile(elevs: List<Double>, totalDistKm: Double) {
        elevations = elevs
        distanceKm = totalDistKm
        startSocPct = Double.NaN
        arrivalSocPct = Double.NaN
        chargers = emptyList()
        recommendedStop = null
        selectedStops = emptyList()
        drivenKm = 0.0
        currentPlan = null
        simulation = null
        invalidate()
    }

    fun setPlan(
        plan: EvRouteEngine.RoutePlan,
        currentSocPct: Double = plan.startSocPct,
        drivenKm: Double = 0.0,
    ) {
        currentPlan = plan
        elevations = plan.elevationsM
        distanceKm = plan.distanceKm
        startSocPct = currentSocPct
        this.drivenKm = drivenKm.coerceIn(0.0, max(0.1, plan.distanceKm))
        avgKwh100 = plan.avgKwhPer100.coerceIn(10.0, 42.0)
        nominalKwh = plan.nominalKwh.coerceIn(25.0, 150.0)
        chargers = plan.chargers
        selectedStops = plan.selectedStops.ifEmpty { listOfNotNull(plan.recommendedStop) }
        recommendedStop = selectedStops.firstOrNull() ?: plan.recommendedStop
        val sim = EvRouteEngine.simulateBatteryCurve(
            plan = plan,
            currentSocPct = currentSocPct,
            drivenKm = this.drivenKm,
        )
        simulation = sim
        arrivalSocPct = sim.finalArrivalSocPct
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val loc = Locale.getDefault()
        gridPaint.color = PanelFormat.OUTLINE
        labelPaint.color = PanelFormat.FAINT
        smallPaint.color = PanelFormat.FAINT

        val compact = h < 170f * sf
        val padL = 52f * sf
        val padR = 14f * sf
        val padT = 14f * sf
        val legendH = if (compact) 0f else 20f * sf
        val segBarH = if (compact) 0f else 48f * sf
        val axisH = 22f * sf
        val chartBottom = (h - legendH - segBarH - axisH).coerceAtLeast(padT + 20f * sf)
        val cw = max(1f, w - padL - padR)
        val ch = max(1f, chartBottom - padT)

        // Rejilla del perfil altimétrico
        for (k in 0..2) {
            val y = padT + ch * (k / 2f)
            canvas.drawLine(padL, y, padL + cw, y, gridPaint)
        }

        if (elevations.size < 2) {
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("—", padL + cw * 0.5f, padT + ch * 0.55f, labelPaint)
            return
        }

        val loRaw = elevations.minOrNull() ?: 0.0
        val hiRaw = elevations.maxOrNull() ?: 100.0
        val spanRaw = max(60.0, hiRaw - loRaw)
        val minE = if (loRaw > 0.0) max(0.0, loRaw - spanRaw * 0.08) else loRaw - spanRaw * 0.08
        val maxE = hiRaw + spanRaw * 0.14
        val span = max(1.0, maxE - minE)

        val n = elevations.size
        fun xAt(i: Int): Float = padL + (i.toFloat() / (n - 1)) * cw
        fun xKm(km: Double): Float = padL + ((km / max(0.1, distanceKm)).toFloat().coerceIn(0f, 1f)) * cw
        fun yElev(e: Double): Float = padT + ch - (((e - minE) / span).toFloat().coerceIn(0f, 1f) * ch)
        fun ySoc(pct: Double): Float = padT + ch - ((pct.coerceIn(0.0, 100.0) / 100.0).toFloat() * ch)

        // Etiquetas eje Y (m)
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("${maxE.roundToInt()} m", padL - 7f * sf, padT + 9f * sf, labelPaint)
        canvas.drawText("${minE.roundToInt()} m", padL - 7f * sf, chartBottom, labelPaint)

        // 1. Relieve coloreado por pendiente en 5 niveles (calcado de Qonecta+)
        val segKm = max(0.05, distanceKm / (n - 1))
        val buckets = IntArray(n)
        for (i in 1 until n) {
            val dz = elevations[i] - elevations[i - 1]
            val gradePct = (dz / (segKm * 1000.0)) * 100.0
            buckets[i] = when {
                gradePct <= -1.2 -> 0
                gradePct <= -0.3 -> 1
                gradePct < 0.35 -> 2
                gradePct < 1.3 -> 3
                else -> 4
            }
        }
        var runStart = 0
        var runBucket = buckets[1]
        for (i in 2..n) {
            val b = if (i < n) buckets[i] else -1
            if (b != runBucket) {
                val endIdx = i - 1
                polyPath.rewind()
                polyPath.moveTo(xAt(runStart), chartBottom)
                for (k in runStart..endIdx) polyPath.lineTo(xAt(k), yElev(elevations[k]))
                polyPath.lineTo(xAt(endIdx), chartBottom)
                polyPath.close()

                val baseCol = slopeColors[runBucket]
                val topAlpha = if (runBucket == 2) 0x62 else 0x8C
                fillPaint.shader = LinearGradient(
                    0f, padT, 0f, chartBottom,
                    (topAlpha shl 24) or (baseCol and 0x00FFFFFF),
                    (0x0A shl 24) or (baseCol and 0x00FFFFFF),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawPath(polyPath, fillPaint)
                fillPaint.shader = null

                ridgePaint.color = if (runBucket == 2) 0xFF9FB4C8.toInt() else baseCol
                for (k in runStart until endIdx) {
                    canvas.drawLine(xAt(k), yElev(elevations[k]), xAt(k + 1), yElev(elevations[k + 1]), ridgePaint)
                }
                if (i < n) {
                    runStart = endIdx
                    runBucket = b
                }
            }
        }

        // 2. Línea vertical de progreso en conducción (tramo recorrido sombreado + línea viva)
        if (drivenKm > 0.15 && distanceKm > 0.5) {
            val xDrv = xKm(drivenKm)
            if (xDrv > padL + 1f) {
                fillPaint.color = if (PanelFormat.isNight) 0x42081018 else 0x2000897B
                canvas.drawRect(padL, padT, xDrv, chartBottom, fillPaint)
            }
        }

        // 3. Cargadores a lo largo del eje inferior + paradas elegidas destacadas
        val selKeys = selectedStops.map { "${it.name}|${it.distanceAlongKm.roundToInt()}" }.toSet()
        for (c in chargers.take(18)) {
            if (c.distanceAlongKm <= 0.0 || c.distanceAlongKm > distanceKm) continue
            val cx = xKm(c.distanceAlongKm)
            val cy = chartBottom - 11f * sf
            val isRec = "${c.name}|${c.distanceAlongKm.roundToInt()}" in selKeys
            if (isRec) {
                fillPaint.color = 0x5500E5C7
                canvas.drawCircle(cx, cy, 13f * sf, fillPaint)
            }
            fillPaint.color = PanelFormat.SURFACE_TOP
            canvas.drawCircle(cx, cy, 8.5f * sf, fillPaint)
            fillPaint.color = if (isRec) PanelFormat.AMBER else if (c.powerKw >= 150.0) PanelFormat.TAB_ACTIVE_BG else PanelFormat.ACCENT
            canvas.drawCircle(cx, cy, 4.5f * sf, fillPaint)
        }

        // 4. Curva de batería prevista unificada (0–100 %) + etiquetas con nombre y potencia de cargadores
        val sim = simulation
        if (sim != null && sim.samples.size >= 2) {
            socPath.rewind()
            sim.samples.forEachIndexed { idx, s ->
                val x = xKm(s.km)
                val y = ySoc(s.socPct)
                if (idx == 0) socPath.moveTo(x, y) else socPath.lineTo(x, y)
            }
            socPaint.color = PanelFormat.ACCENT
            canvas.drawPath(socPath, socPaint)

            // Píldoras con nombre + kW + % de llegada/salida para cada parada elegida en la ruta
            val placedBoxes = ArrayList<RectF>(sim.stopLegs.size)
            for (leg in sim.stopLegs) {
                val xs = xKm(leg.charger.distanceAlongKm)
                val cy = chartBottom - 11f * sf
                guidePaint.color = PanelFormat.AMBER
                canvas.drawLine(xs, padT + 22f * sf, xs, cy - 8f * sf, guidePaint)

                val cleanName = leg.charger.name.ifBlank { leg.charger.operator.ifBlank { "Cargador" } }
                val shortName = if (cleanName.length > 15) cleanName.take(14) + "…" else cleanName
                val line1 = "⚡ $shortName · ${leg.charger.powerKw.roundToInt()} kW"
                val line2 = "${leg.arriveSocPct.roundToInt().coerceAtLeast(0)}%→${leg.departSocPct.roundToInt()}% · ~${leg.chargeMinutes}m"
                val w1 = smallPaint.measureText(line1)
                val w2 = smallPaint.measureText(line2)
                val pillW = max(w1, w2) + 14f * sf
                val pillH = 29f * sf
                val px = (xs - pillW * 0.5f).coerceIn(padL + 2f * sf, (padL + cw - pillW - 2f * sf).coerceAtLeast(padL + 2f * sf))
                var py = padT + 4f * sf
                // Evitar solape si hay dos paradas cercanas
                while (placedBoxes.any { kotlin.math.abs(it.centerX() - (px + pillW * 0.5f)) < pillW * 0.92f && kotlin.math.abs(it.top - py) < pillH + 3f * sf } &&
                    py + pillH + 32f * sf < chartBottom - 16f * sf
                ) {
                    py += pillH + 4f * sf
                }
                val boxRect = RectF(px, py, px + pillW, py + pillH)
                placedBoxes.add(boxRect)
                fillPaint.color = if (PanelFormat.isNight) 0xF2111A24.toInt() else 0xFAFFFFFF.toInt()
                canvas.drawRoundRect(boxRect, 7f * sf, 7f * sf, fillPaint)
                strokeBoxPaint.color = if (PanelFormat.isNight) 0xFFFFB547.toInt() else PanelFormat.AMBER
                strokeBoxPaint.strokeWidth = 1.6f * sf
                canvas.drawRoundRect(boxRect, 7f * sf, 7f * sf, strokeBoxPaint)
                smallPaint.textAlign = Paint.Align.CENTER
                smallPaint.color = if (PanelFormat.isNight) 0xFFF4F8FC.toInt() else PanelFormat.TEXT
                canvas.drawText(line1, boxRect.centerX(), boxRect.top + 12.5f * sf, smallPaint)
                smallPaint.color = if (PanelFormat.isNight) 0xFFFFB547.toInt() else PanelFormat.AMBER
                canvas.drawText(line2, boxRect.centerX(), boxRect.top + 24.5f * sf, smallPaint)
            }

            // Etiqueta píldora de % al llegar en el extremo derecho
            val endDisplaySoc = sim.finalArrivalSocPct
            val arrVal = max(0.0, endDisplaySoc).roundToInt()
            val arrTxt = "$arrVal %"
            val tw = labelPaint.measureText(arrTxt) + 14f * sf
            val th = 20f * sf
            val ly = (ySoc(endDisplaySoc) - th - 5f * sf).coerceInSafe(padT, chartBottom - th - 2f * sf)
            tmpRect.set(padL + cw - tw, ly, padL + cw, ly + th)
            fillPaint.color = PanelFormat.SURFACE_TOP
            canvas.drawRoundRect(tmpRect, 7f * sf, 7f * sf, fillPaint)
            labelPaint.textAlign = Paint.Align.CENTER
            labelPaint.color = PanelFormat.levelColor(endDisplaySoc)
            canvas.drawText(arrTxt, tmpRect.centerX(), tmpRect.bottom - 5.5f * sf, labelPaint)
            labelPaint.color = PanelFormat.FAINT
        }

        // Línea viva de posición del coche avanzando sobre el gráfico (al conducir)
        if (drivenKm > 0.15 && distanceKm > 0.5 && !startSocPct.isNaN()) {
            val xDrv = xKm(drivenKm)
            progressLinePaint.color = 0x4400E5C7
            progressLinePaint.strokeWidth = 7f * sf
            canvas.drawLine(xDrv, padT, xDrv, chartBottom, progressLinePaint)
            progressLinePaint.color = PanelFormat.ACCENT
            progressLinePaint.strokeWidth = 2.6f * sf
            canvas.drawLine(xDrv, padT, xDrv, chartBottom, progressLinePaint)

            val yNow = ySoc(startSocPct)
            fillPaint.color = 0x5500E5C7
            canvas.drawCircle(xDrv, yNow, 9.5f * sf, fillPaint)
            fillPaint.color = PanelFormat.ACCENT
            canvas.drawCircle(xDrv, yNow, 4.5f * sf, fillPaint)

            val drvTxt = "🚗 ${drivenKm.roundToInt()} km · ${startSocPct.roundToInt()}%"
            val dw = smallPaint.measureText(drvTxt) + 12f * sf
            val dh = 18f * sf
            val dx = (xDrv - dw * 0.5f).coerceIn(padL + 2f * sf, (padL + cw - dw - 2f * sf).coerceAtLeast(padL + 2f * sf))
            tmpRect.set(dx, chartBottom - dh - 20f * sf, dx + dw, chartBottom - 20f * sf)
            fillPaint.color = if (PanelFormat.isNight) 0xF20E1621.toInt() else 0xFAFFFFFF.toInt()
            canvas.drawRoundRect(tmpRect, 6f * sf, 6f * sf, fillPaint)
            strokeBoxPaint.color = PanelFormat.ACCENT
            canvas.drawRoundRect(tmpRect, 6f * sf, 6f * sf, strokeBoxPaint)
            smallPaint.textAlign = Paint.Align.CENTER
            smallPaint.color = PanelFormat.ACCENT
            canvas.drawText(drvTxt, tmpRect.centerX(), tmpRect.bottom - 5f * sf, smallPaint)
        }

        // Eje de km bajo el perfil
        val stepKm = when {
            distanceKm > 300.0 -> 100.0
            distanceKm > 120.0 -> 50.0
            distanceKm > 40.0 -> 10.0
            else -> 5.0
        }
        val axisY = (chartBottom + 14f * sf).coerceAtMost(h - legendH - segBarH - 4f * sf)
        val unitLeft = padL + cw - labelPaint.measureText("km") - 10f * sf
        var k = 0.0
        while (k <= distanceKm + 0.1) {
            val x = xKm(k)
            val txt = k.roundToInt().toString()
            if (k > 0.0 && x + labelPaint.measureText(txt) * 0.5f > unitLeft) break
            labelPaint.textAlign = if (k == 0.0) Paint.Align.LEFT else Paint.Align.CENTER
            canvas.drawText(txt, x, axisY, labelPaint)
            k += stepKm
        }
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("km", padL + cw, axisY, labelPaint)

        // 4. Barras de consumo por tramo (estilo Qonecta+ `segments()`)
        if (!compact) {
            val segCount = 10
            val barTop = chartBottom + axisH + 8f * sf
            val barBottom = h - legendH - 4f * sf
            val barAvailH = max(14f * sf, barBottom - barTop - 12f * sf)
            val segW = cw / segCount

            smallPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText("kWh/100", padL - 6f * sf, barBottom - 3f * sf, smallPaint)

            val segCons = DoubleArray(segCount)
            var maxC = max(28.0, avgKwh100 * 1.25)
            for (j in 0 until segCount) {
                val i0 = (j * (n - 1)) / segCount
                val i1 = (((j + 1) * (n - 1)) / segCount).coerceIn(i0 + 1, n - 1)
                val dz = elevations[i1] - elevations[i0]
                val sKm = max(0.5, distanceKm / segCount)
                val gradePct = (dz / (sKm * 1000.0)) * 100.0
                val cVal = (avgKwh100 + gradePct * 2.4).coerceIn(5.0, 44.0)
                segCons[j] = cVal
                if (cVal > maxC) maxC = cVal
            }
            for (j in 0 until segCount) {
                val bh = ((segCons[j] / maxC).toFloat() * barAvailH).coerceAtLeast(4f * sf)
                val bx0 = padL + j * segW + 3f * sf
                val bx1 = padL + (j + 1) * segW - 3f * sf
                val barCol = when {
                    segCons[j] < 15.0 -> PanelFormat.TAB_ACTIVE_BG
                    segCons[j] < 21.0 -> PanelFormat.ACCENT
                    segCons[j] < 27.0 -> PanelFormat.AMBER
                    else -> PanelFormat.RED
                }
                fillPaint.color = (0xD6 shl 24) or (barCol and 0x00FFFFFF)
                tmpRect.set(bx0, barBottom - bh, bx1, barBottom)
                canvas.drawRoundRect(tmpRect, 4f * sf, 4f * sf, fillPaint)
                if (segW >= 24f * sf) {
                    smallPaint.textAlign = Paint.Align.CENTER
                    smallPaint.color = PanelFormat.DIM
                    canvas.drawText(String.format(loc, "%.0f", segCons[j]), tmpRect.centerX(), tmpRect.top - 3f * sf, smallPaint)
                }
            }

            // 5. Leyenda limpia abajo (Subida · Bajada · Batería · Cargador)
            val ly = h - 3f * sf
            var lx = padL
            lx = drawSwatch(canvas, lx, ly, PanelFormat.RED, context.getString(R.string.qz_chart_climb))
            lx = drawSwatch(canvas, lx, ly, PanelFormat.TAB_ACTIVE_BG, context.getString(R.string.qz_chart_descent))
            lx = drawSwatch(canvas, lx, ly, PanelFormat.ACCENT, context.getString(R.string.qz_chart_battery))
            drawSwatch(canvas, lx, ly, PanelFormat.AMBER, context.getString(R.string.qz_chart_dc_stop))
        }
    }

    private fun drawSwatch(canvas: Canvas, x: Float, y: Float, color: Int, text: String): Float {
        fillPaint.color = color
        tmpRect.set(x, y - 9f * sf, x + 9f * sf, y)
        canvas.drawRoundRect(tmpRect, 2.5f * sf, 2.5f * sf, fillPaint)
        smallPaint.textAlign = Paint.Align.LEFT
        smallPaint.color = PanelFormat.FAINT
        canvas.drawText(text, x + 13f * sf, y, smallPaint)
        return x + 13f * sf + smallPaint.measureText(text) + 16f * sf
    }
}
