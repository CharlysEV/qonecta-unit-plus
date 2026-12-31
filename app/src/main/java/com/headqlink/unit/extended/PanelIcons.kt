package com.headqlink.unit.extended

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Iconos vectoriales del panel lateral de Qonecta Unit+ (portados fielmente de Qonecta+ `PanelIcons.java`):
 * fichas redondeadas con degradado propio, brillo superior de cristal, bisel luminoso, sombra suave
 * e ilustraciones multicapa sin asignaciones en `draw()`.
 */
object PanelIcons {

    const val ID_AA = "aa"
    const val ID_CAR = "car"
    const val ID_RADIO = "radio"
    const val ID_TV = "tv"
    const val ID_WEB = "web"
    const val ID_GAMES = "games"
    const val ID_KARAOKE = "karaoke"
    const val ID_GUIDE = "guide"
    const val ID_HOME = "home"
    const val ID_SPLIT = "split"
    const val ID_SWAP = "swap"
    const val ID_SETTINGS = "settings"
    const val ID_EXPAND = "expand"
    /** Leave Android Auto and go back to the start screen (forum #187). */
    const val ID_EXIT = "exit"
    /** Split view share (#163): "share50" ... "share30", one per step of SplitShare, drawn with those proportions. */
    const val ID_SHARE_PREFIX = "share"
    const val ID_COLLAPSE = "collapse"
    /** «Mis apps». */
    const val ID_APPS = "apps"

    val ALL_IDS: List<String> = listOf(
        ID_AA, ID_CAR, ID_RADIO, ID_TV, ID_WEB, ID_GAMES, ID_KARAOKE, ID_GUIDE, ID_HOME,
        ID_SPLIT, ID_SWAP, ID_SETTINGS, ID_EXIT, ID_EXPAND, ID_COLLAPSE, ID_APPS,
    ) + SplitShare.STEPS.map(::shareId)

    /** Every split-share icon: one per step of [SplitShare.STEPS]. */
    val SHARE_IDS: Set<String> = SplitShare.STEPS.map { ID_SHARE_PREFIX + it }.toSet()

    fun shareId(aaPct: Int): String = ID_SHARE_PREFIX + SplitShare.valid(aaPct)

    /**
     * The Android Auto share drawn by a share icon, or null if [id] is not one. Every step of [SplitShare.STEPS]:
     * 0.6.117 only knew 50, 60 and 70, and 40:60 and 30:70 showed the settings gear (#163).
     */
    fun sharePct(id: String): Int? =
        id.removePrefix(ID_SHARE_PREFIX).takeIf { id.startsWith(ID_SHARE_PREFIX) }?.toIntOrNull()?.takeIf { it in SplitShare.STEPS }

    fun forNav(id: String): Tile = Tile(id)

    fun activePill(dark: Boolean = true, panelRight: Boolean = false, customAccent: Int? = null): Drawable =
        if (PanelLook.interfaceStyle) android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = if (PanelLook.brisa) 32f else 24f
            setColor(PanelLook.withAlpha(customAccent ?: PanelFormat.ACCENT, if (dark) 39 else 32))
        } else ActivePill(dark, panelRight, customAccent)

    fun palette(id: String, alert: Boolean, darkSurface: Boolean): IntArray {
        if (id == ID_CAR && alert) return intArrayOf(0xFFFFB547.toInt(), 0xFFEA580C.toInt())
        if (sharePct(id) != null) return intArrayOf(0xFF14B8A6.toInt(), 0xFF0369A1.toInt())
        return when (id) {
            ID_AA -> intArrayOf(0xFF1FD1F9.toInt(), 0xFF1D4ED8.toInt())
            ID_CAR -> intArrayOf(0xFF00E5C7.toInt(), 0xFF059669.toInt())
            ID_RADIO -> intArrayOf(0xFFFF9F1C.toInt(), 0xFFDC2626.toInt())
            ID_TV -> intArrayOf(0xFFA855F7.toInt(), 0xFF5B21B6.toInt())
            ID_WEB -> intArrayOf(0xFF38BDF8.toInt(), 0xFF2563EB.toInt())
            ID_GAMES -> intArrayOf(0xFFF43F5E.toInt(), 0xFF7C3AED.toInt())
            ID_KARAOKE -> intArrayOf(0xFFEC4899.toInt(), 0xFF7E22CE.toInt())
            ID_GUIDE -> intArrayOf(0xFF34D399.toInt(), 0xFF047857.toInt())
            ID_HOME -> intArrayOf(0xFF29B6F6.toInt(), 0xFF0369A1.toInt())
            ID_SPLIT -> intArrayOf(0xFF14B8A6.toInt(), 0xFF0369A1.toInt())
            ID_APPS -> intArrayOf(0xFF8B5CF6.toInt(), 0xFF4338CA.toInt())
            ID_SWAP -> intArrayOf(0xFF38BDF8.toInt(), 0xFF1D4ED8.toInt())
            ID_EXIT -> intArrayOf(0xFFFB7185.toInt(), 0xFFBE123C.toInt())
            ID_EXPAND, ID_COLLAPSE -> if (darkSurface) {
                intArrayOf(0xFF3E4B5C.toInt(), 0xFF1E2631.toInt())
            } else {
                intArrayOf(0xFFFFFFFF.toInt(), 0xFFD5DDE7.toInt())
            }
            else -> intArrayOf(0xFF64748B.toInt(), 0xFF1E293B.toInt())
        }
    }

    class Tile(val id: String) : Drawable() {
        var selected: Boolean = false
            set(value) {
                if (field != value) {
                    field = value
                    shadersDirty = true
                    invalidateSelf()
                }
            }

        var alert: Boolean = false
            set(value) {
                if (field != value) {
                    field = value
                    shadersDirty = true
                    invalidateSelf()
                }
            }

        /** Indicador verde/turquesa en esquina superior derecha (ej. radio sonando en segundo plano). */
        var liveBadge: Boolean = false
            set(value) {
                if (field != value) {
                    field = value
                    invalidateSelf()
                }
            }

        var darkSurface: Boolean = true
            set(value) {
                if (field != value) {
                    field = value
                    shadersDirty = true
                    invalidateSelf()
                }
            }

        private var tileAlpha = 255
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        private val tmp = RectF()
        private val path = Path()
        private val path2 = Path()
        private val exitRing = RectF()
        private val clip = Path()

        private var cachedSize = -1f
        private var shadersDirty = true
        private var bgShader: Shader? = null
        private var bloomShader: Shader? = null
        private var sheenShader: Shader? = null
        private var rimShader: Shader? = null
        private var gearShader: Shader? = null
        private var cpe14: CornerPathEffect? = null
        private var cpe24: CornerPathEffect? = null

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            shadersDirty = true
        }

        private fun ensureShaders(s: Float) {
            if (!shadersDirty && abs(s - cachedSize) < 0.5f) return
            cachedSize = s
            shadersDirty = false
            val pal = palette(id, alert, darkSurface)
            val isNeutral = id == ID_EXPAND || id == ID_COLLAPSE
            bgShader = LinearGradient(
                box.left, box.top, box.right, box.bottom,
                pal[0], pal[1], Shader.TileMode.CLAMP,
            )
            bloomShader = RadialGradient(
                box.left + box.width() * 0.24f,
                box.top + box.height() * 0.16f,
                max(1f, box.width() * 0.85f),
                if (isNeutral && !darkSurface) 0x60FFFFFF else 0x42FFFFFF,
                0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
            sheenShader = LinearGradient(
                box.left, box.top, box.left, box.top + box.height() * 0.52f,
                if (isNeutral && !darkSurface) 0x55FFFFFF else 0x2AFFFFFF,
                0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
            val rimTop = when {
                selected -> 0xCCFFFFFF.toInt()
                isNeutral && !darkSurface -> 0xFFFFFFFF.toInt()
                else -> 0x66FFFFFF
            }
            val rimBot = if (selected) 0x8000E5C7.toInt() else 0x33000000
            rimShader = LinearGradient(
                box.left, box.top, box.left, box.bottom,
                rimTop, rimBot, Shader.TileMode.CLAMP,
            )
            val u = box.width() / 100f
            val rOut = 29.5f * u
            gearShader = LinearGradient(
                0f, -rOut, 0f, rOut,
                0xFFFFFFFF.toInt(), 0xFFCBD5E1.toInt(), Shader.TileMode.CLAMP,
            )
            cpe14 = CornerPathEffect(max(0.5f, 1.4f * u))
            cpe24 = CornerPathEffect(max(0.5f, 2.4f * u))
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width()
            val h = b.height()
            if (w <= 0 || h <= 0) return
            val s = min(w, h).toFloat()
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            if (PanelLook.interfaceStyle && sharePct(id) == null) {
                val ink = when {
                    alert && id == ID_CAR -> PanelFormat.AMBER
                    selected && darkSurface == PanelFormat.isNight -> PanelFormat.ACCENT
                    PanelLook.brisa && darkSurface == PanelFormat.isNight -> PanelFormat.DIM
                    darkSurface -> 0xFFE0EDF5.toInt()
                    else -> 0xFF243E4A.toInt()
                }
                InterfaceStyle.draw(canvas, id, b, ink, tileAlpha, glyphPaint)
                if (liveBadge || (alert && id == ID_CAR)) {
                    paint.shader = null
                    paint.style = Paint.Style.FILL
                    paint.color = if (alert) PanelFormat.RED else PanelFormat.ACCENT
                    canvas.drawCircle(cx + .36f * s, cy - .36f * s, s * .108f, paint)
                }
                return
            }
            val half = s * 0.45f
            box.set(cx - half, cy - half, cx + half, cy + half)
            val bw = box.width()
            val cr = bw * 0.28f
            ensureShaders(s)

            val saved = canvas.save()
            if (tileAlpha < 255) {
                @Suppress("DEPRECATION")
                canvas.saveLayerAlpha(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), tileAlpha)
            }

            // 1. Sombra suave inferior
            paint.reset()
            paint.isAntiAlias = true
            paint.style = Paint.Style.FILL
            paint.color = if (darkSurface) 0x48000000 else 0x26000000
            tmp.set(box.left, box.top + s * 0.032f, box.right, box.bottom + s * 0.038f)
            canvas.drawRoundRect(tmp, cr, cr, paint)

            // 2. Halo cuando está activa
            if (selected) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = max(1.5f, s * 0.042f)
                paint.color = if (darkSurface) 0x6600E5C7 else 0x5500897B
                tmp.set(box.left - s * 0.02f, box.top - s * 0.02f, box.right + s * 0.02f, box.bottom + s * 0.02f)
                canvas.drawRoundRect(tmp, cr + s * 0.02f, cr + s * 0.02f, paint)
            }

            // 3. Cuerpo con degradado
            paint.color = 0xFFFFFFFF.toInt()
            paint.alpha = 255
            paint.style = Paint.Style.FILL
            paint.shader = bgShader
            canvas.drawRoundRect(box, cr, cr, paint)

            // 4. Bloom radial y brillo superior de cristal
            canvas.save()
            clip.rewind()
            clip.addRoundRect(box, cr, cr, Path.Direction.CW)
            canvas.clipPath(clip)
            paint.alpha = 255
            paint.shader = bloomShader
            canvas.drawRect(box, paint)
            paint.shader = sheenShader
            tmp.set(box.left - bw * 0.15f, box.top - bw * 0.42f, box.right + bw * 0.15f, box.top + bw * 0.46f)
            canvas.drawOval(tmp, paint)
            canvas.restore()

            // 5. Bisel interior
            val rimW = max(1f, bw * 0.026f)
            paint.shader = rimShader
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = rimW
            tmp.set(box.left + rimW * 0.5f, box.top + rimW * 0.5f, box.right - rimW * 0.5f, box.bottom - rimW * 0.5f)
            canvas.drawRoundRect(tmp, cr - rimW * 0.5f, cr - rimW * 0.5f, paint)
            paint.shader = null

            // 6. Ilustración vectorial en coordenadas [-50, +50]
            val u = bw / 100f
            canvas.save()
            canvas.translate(cx, cy)
            drawGlyph(canvas, u, shadow = true)
            drawGlyph(canvas, u, shadow = false)
            canvas.restore()

            // 7. Punto de alerta rojo o indicador activo (ej. radio sonando)
            if ((id == ID_CAR && alert) || liveBadge) {
                val dotR = bw * 0.145f
                val dotX = box.right - dotR * 0.68f
                val dotY = box.top + dotR * 0.68f
                paint.style = Paint.Style.FILL
                paint.color = 0xFFFFFFFF.toInt()
                canvas.drawCircle(dotX, dotY, dotR + bw * 0.03f, paint)
                paint.color = if (id == ID_CAR && alert) 0xFFEF4444.toInt() else 0xFF20E89A.toInt()
                canvas.drawCircle(dotX, dotY, dotR, paint)
            }

            canvas.restoreToCount(saved)
        }

        private fun drawGlyph(cv: Canvas, u: Float, shadow: Boolean) {
            if (shadow) {
                cv.save()
                cv.translate(0.5f * u, 2.2f * u)
            }
            when (id) {
                ID_AA -> drawAa(cv, u, shadow)
                ID_CAR -> drawCar(cv, u, shadow)
                ID_RADIO -> drawRadio(cv, u, shadow)
                ID_TV -> drawTv(cv, u, shadow)
                ID_WEB -> drawWeb(cv, u, shadow)
                ID_GAMES -> drawGames(cv, u, shadow)
                ID_KARAOKE -> drawKaraoke(cv, u, shadow)
                ID_GUIDE -> drawGuide(cv, u, shadow)
                ID_HOME -> drawHome(cv, u, shadow)
                ID_SPLIT -> drawSplit(cv, u, shadow)
                ID_APPS -> drawApps(cv, u, shadow)
                ID_SWAP -> drawSwap(cv, u, shadow)
                in SHARE_IDS -> drawShare(cv, u, shadow, sharePct(id) ?: SplitShare.EVEN)
                ID_EXIT -> drawExit(cv, u, shadow)
                ID_EXPAND -> drawChevron(cv, u, shadow, flip = false)
                ID_COLLAPSE -> drawChevron(cv, u, shadow, flip = true)
                else -> drawSettings(cv, u, shadow)
            }
            if (shadow) cv.restore()
        }

        private fun fill(color: Int, shadow: Boolean) {
            glyphPaint.reset()
            glyphPaint.isAntiAlias = true
            glyphPaint.style = Paint.Style.FILL
            glyphPaint.color = if (shadow) SHADOW_COLOR else color
        }

        private fun stroke(color: Int, width: Float, shadow: Boolean) {
            glyphPaint.reset()
            glyphPaint.isAntiAlias = true
            glyphPaint.style = Paint.Style.STROKE
            glyphPaint.strokeCap = Paint.Cap.ROUND
            glyphPaint.strokeJoin = Paint.Join.ROUND
            glyphPaint.strokeWidth = width
            glyphPaint.color = if (shadow) SHADOW_COLOR else color
        }

        private fun drawAa(cv: Canvas, u: Float, shadow: Boolean) {
            path.rewind()
            path.moveTo(0f, -31f * u)
            path.lineTo(-27f * u, 23f * u)
            path.lineTo(-16.5f * u, 28f * u)
            path.lineTo(0f, 12.5f * u)
            path.close()
            fill(0xFFFFFFFF.toInt(), shadow)
            glyphPaint.pathEffect = cpe24
            cv.drawPath(path, glyphPaint)

            path2.rewind()
            path2.moveTo(0f, -31f * u)
            path2.lineTo(27f * u, 23f * u)
            path2.lineTo(16.5f * u, 28f * u)
            path2.lineTo(0f, 12.5f * u)
            path2.close()
            fill(0xFFC9EEFF.toInt(), shadow)
            glyphPaint.pathEffect = cpe24
            cv.drawPath(path2, glyphPaint)

            if (!shadow) {
                stroke(0x99FFFFFF.toInt(), 1.8f * u, false)
                cv.drawLine(0f, -28f * u, 0f, 11f * u, glyphPaint)
            }
        }

        private fun drawCar(cv: Canvas, u: Float, shadow: Boolean) {
            val cy = 4f * u
            val r = 29f * u
            tmp.set(-r, cy - r, r, cy + r)

            if (!shadow) {
                stroke(0x4AFFFFFF, 6.2f * u, false)
                cv.drawArc(tmp, 145f, 250f, false, glyphPaint)
            }
            stroke(0xFFFFFFFF.toInt(), 6.2f * u, shadow)
            cv.drawArc(tmp, 145f, 178f, false, glyphPaint)
            if (!shadow) {
                stroke(0xB8FFF1B8.toInt(), 6.2f * u, false)
                cv.drawArc(tmp, 336f, 59f, false, glyphPaint)
            }

            path.rewind()
            path.moveTo(-3.2f * u, cy - 1.5f * u)
            path.lineTo(19.5f * u, cy - 17.5f * u)
            path.lineTo(2.4f * u, cy + 3.2f * u)
            path.close()
            fill(0xFFFFFFFF.toInt(), shadow)
            glyphPaint.pathEffect = cpe14
            cv.drawPath(path, glyphPaint)

            fill(0xFFFFFFFF.toInt(), shadow)
            cv.drawCircle(0f, cy, 6.2f * u, glyphPaint)
            if (!shadow) {
                fill(if (alert) 0xFFEA580C.toInt() else 0xFF047857.toInt(), false)
                cv.drawCircle(0f, cy, 2.6f * u, glyphPaint)
            }

            path2.rewind()
            path2.moveTo(2.4f * u, 16f * u)
            path2.lineTo(-5.2f * u, 25.5f * u)
            path2.lineTo(0.4f * u, 25.5f * u)
            path2.lineTo(-2.4f * u, 34.5f * u)
            path2.lineTo(5.2f * u, 24.5f * u)
            path2.lineTo(-0.4f * u, 24.5f * u)
            path2.close()
            fill(0xFFD6FFF6.toInt(), shadow)
            cv.drawPath(path2, glyphPaint)
        }

        private fun drawRadio(cv: Canvas, u: Float, shadow: Boolean) {
            val cy = -5f * u
            if (!shadow) {
                fill(0x3CFFFFFF, false)
                cv.drawCircle(0f, cy, 10.5f * u, glyphPaint)
            }
            fill(0xFFFFFFFF.toInt(), shadow)
            cv.drawCircle(0f, cy, 6.0f * u, glyphPaint)

            stroke(0xF0FFFFFF.toInt(), 4.6f * u, shadow)
            cv.drawLine(0f, cy + 6f * u, 0f, 27f * u, glyphPaint)
            cv.drawLine(-10f * u, 27f * u, 10f * u, 27f * u, glyphPaint)

            stroke(0xFFFFFFFF.toInt(), 4.4f * u, shadow)
            val r1 = 16.5f * u
            tmp.set(-r1, cy - r1, r1, cy + r1)
            cv.drawArc(tmp, 142f, 76f, false, glyphPaint)
            cv.drawArc(tmp, -38f, 76f, false, glyphPaint)

            stroke(0xA6FFFFFF.toInt(), 4.2f * u, shadow)
            val r2 = 27.5f * u
            tmp.set(-r2, cy - r2, r2, cy + r2)
            cv.drawArc(tmp, 136f, 88f, false, glyphPaint)
            cv.drawArc(tmp, -44f, 88f, false, glyphPaint)
        }

        private fun drawTv(cv: Canvas, u: Float, shadow: Boolean) {
            tmp.set(-30f * u, -24f * u, 30f * u, 15f * u)
            if (!shadow) {
                fill(0x521E0A3C, false)
                cv.drawRoundRect(tmp, 8f * u, 8f * u, glyphPaint)
                cv.save()
                path.rewind()
                path.addRoundRect(tmp, 8f * u, 8f * u, Path.Direction.CW)
                cv.clipPath(path)
                path2.rewind()
                path2.moveTo(-30f * u, -24f * u)
                path2.lineTo(4f * u, -24f * u)
                path2.lineTo(-14f * u, 15f * u)
                path2.lineTo(-30f * u, 15f * u)
                path2.close()
                fill(0x22FFFFFF, false)
                cv.drawPath(path2, glyphPaint)
                cv.restore()
            }
            stroke(0xFFFFFFFF.toInt(), 4.6f * u, shadow)
            cv.drawRoundRect(tmp, 8f * u, 8f * u, glyphPaint)

            path.rewind()
            path.moveTo(-5.5f * u, -12.5f * u)
            path.lineTo(10.5f * u, -4.5f * u)
            path.lineTo(-5.5f * u, 3.5f * u)
            path.close()
            fill(0xFFFFFFFF.toInt(), shadow)
            glyphPaint.pathEffect = cpe24
            cv.drawPath(path, glyphPaint)

            stroke(0xE6FFFFFF.toInt(), 4.4f * u, shadow)
            cv.drawLine(0f, 16f * u, 0f, 24.5f * u, glyphPaint)
            cv.drawLine(-14f * u, 25f * u, 14f * u, 25f * u, glyphPaint)
        }

        private fun drawWeb(cv: Canvas, u: Float, shadow: Boolean) {
            val r = 28.5f * u
            if (!shadow) {
                fill(0x20FFFFFF, false)
                cv.drawCircle(0f, 0f, r, glyphPaint)
            }
            stroke(0xFFFFFFFF.toInt(), 4.4f * u, shadow)
            cv.drawCircle(0f, 0f, r, glyphPaint)

            stroke(0xE8FFFFFF.toInt(), 3.6f * u, shadow)
            tmp.set(-13.5f * u, -r, 13.5f * u, r)
            cv.drawOval(tmp, glyphPaint)
            cv.drawLine(-r + 1.5f * u, 0f, r - 1.5f * u, 0f, glyphPaint)

            if (!shadow) {
                stroke(0xAAFFFFFF.toInt(), 3.0f * u, false)
                path.rewind()
                path.moveTo(-22.5f * u, -14.5f * u)
                path.quadTo(0f, -9.5f * u, 22.5f * u, -14.5f * u)
                cv.drawPath(path, glyphPaint)

                path2.rewind()
                path2.moveTo(-22.5f * u, 14.5f * u)
                path2.quadTo(0f, 9.5f * u, 22.5f * u, 14.5f * u)
                cv.drawPath(path2, glyphPaint)
            }
        }

        private fun drawGames(cv: Canvas, u: Float, shadow: Boolean) {
            path.rewind()
            path.moveTo(-16f * u, -17f * u)
            path.lineTo(16f * u, -17f * u)
            path.cubicTo(27f * u, -17f * u, 33f * u, -6f * u, 32f * u, 12f * u)
            path.cubicTo(31.5f * u, 23f * u, 23f * u, 26f * u, 17f * u, 19f * u)
            path.lineTo(10.5f * u, 11.5f * u)
            path.lineTo(-10.5f * u, 11.5f * u)
            path.lineTo(-17f * u, 19f * u)
            path.cubicTo(-23f * u, 26f * u, -31.5f * u, 23f * u, -32f * u, 12f * u)
            path.cubicTo(-33f * u, -6f * u, -27f * u, -17f * u, -16f * u, -17f * u)
            path.close()
            fill(0xFFFFFFFF.toInt(), shadow)
            cv.drawPath(path, glyphPaint)

            if (shadow) return
            stroke(0xCC6D28D9.toInt(), 4.4f * u, false)
            cv.drawLine(-15.5f * u, -9.5f * u, -15.5f * u, 3.5f * u, glyphPaint)
            cv.drawLine(-22f * u, -3f * u, -9f * u, -3f * u, glyphPaint)

            val bx = 15.5f * u
            val by = -3f * u
            val bd = 6.2f * u
            val br = 2.9f * u
            fill(0xFFF59E0B.toInt(), false); cv.drawCircle(bx, by - bd, br, glyphPaint)
            fill(0xFFEC4899.toInt(), false); cv.drawCircle(bx + bd, by, br, glyphPaint)
            fill(0xFF06B6D4.toInt(), false); cv.drawCircle(bx, by + bd, br, glyphPaint)
            fill(0xFF10B981.toInt(), false); cv.drawCircle(bx - bd, by, br, glyphPaint)
        }

        private fun drawKaraoke(cv: Canvas, u: Float, shadow: Boolean) {
            cv.save()
            cv.translate(-5f * u, 4f * u)
            cv.rotate(35f)

            path.rewind()
            path.moveTo(-4.8f * u, 3f * u)
            path.lineTo(4.8f * u, 3f * u)
            path.lineTo(3.2f * u, 27f * u)
            path.lineTo(-3.2f * u, 27f * u)
            path.close()
            fill(0xE8F3E8FF.toInt(), shadow)
            glyphPaint.pathEffect = cpe24
            cv.drawPath(path, glyphPaint)

            fill(0xFFFFFFFF.toInt(), shadow)
            cv.drawCircle(0f, -9f * u, 11.5f * u, glyphPaint)
            if (!shadow) {
                stroke(0xCC9333EA.toInt(), 2.4f * u, false)
                cv.drawLine(-10.5f * u, -9f * u, 10.5f * u, -9f * u, glyphPaint)
                stroke(0x457E22CE, 1.8f * u, false)
                cv.drawLine(-8f * u, -14.5f * u, 8f * u, -14.5f * u, glyphPaint)
            }
            cv.restore()

            fill(0xFFFFE4F6.toInt(), shadow)
            cv.drawCircle(16f * u, -9f * u, 4.6f * u, glyphPaint)
            stroke(0xFFFFFFFF.toInt(), 3.4f * u, shadow)
            cv.drawLine(19.5f * u, -9.5f * u, 19.5f * u, -25.5f * u, glyphPaint)
            cv.drawLine(19.5f * u, -25.5f * u, 27f * u, -21.5f * u, glyphPaint)
        }

        private fun drawGuide(cv: Canvas, u: Float, shadow: Boolean) {
            val r = 28.5f * u
            if (!shadow) {
                fill(0x24FFFFFF, false)
                cv.drawCircle(0f, 0f, r, glyphPaint)
            }
            stroke(0xFFFFFFFF.toInt(), 4.4f * u, shadow)
            cv.drawCircle(0f, 0f, r, glyphPaint)

            if (!shadow) {
                stroke(0x88FFFFFF.toInt(), 2.6f * u, false)
                cv.drawLine(0f, -23.5f * u, 0f, -19f * u, glyphPaint)
                cv.drawLine(0f, 19f * u, 0f, 23.5f * u, glyphPaint)
                cv.drawLine(-23.5f * u, 0f, -19f * u, 0f, glyphPaint)
                cv.drawLine(19f * u, 0f, 23.5f * u, 0f, glyphPaint)
            }

            path.rewind()
            path.moveTo(16.5f * u, -16.5f * u)
            path.lineTo(-5.5f * u, -5.5f * u)
            path.lineTo(5.5f * u, 5.5f * u)
            path.close()
            fill(0xFFFF5252.toInt(), shadow)
            glyphPaint.pathEffect = cpe14
            cv.drawPath(path, glyphPaint)

            path2.rewind()
            path2.moveTo(-16.5f * u, 16.5f * u)
            path2.lineTo(-5.5f * u, -5.5f * u)
            path2.lineTo(5.5f * u, 5.5f * u)
            path2.close()
            fill(0xFFFFFFFF.toInt(), shadow)
            glyphPaint.pathEffect = cpe14
            cv.drawPath(path2, glyphPaint)

            if (!shadow) {
                fill(0xFF064E3B.toInt(), false)
                cv.drawCircle(0f, 0f, 3.2f * u, glyphPaint)
                fill(0xFFFFFFFF.toInt(), false)
                cv.drawCircle(0f, 0f, 1.4f * u, glyphPaint)
            }
        }

        private fun drawHome(cv: Canvas, u: Float, shadow: Boolean) {
            path.rewind()
            path.moveTo(0f, -29f * u)
            path.lineTo(12f * u, -18f * u)
            path.lineTo(12f * u, -24f * u)
            path.lineTo(19.5f * u, -24f * u)
            path.lineTo(19.5f * u, -11.5f * u)
            path.lineTo(29f * u, -2.5f * u)
            path.lineTo(22f * u, -2.5f * u)
            path.lineTo(22f * u, 25f * u)
            path.lineTo(-22f * u, 25f * u)
            path.lineTo(-22f * u, -2.5f * u)
            path.lineTo(-29f * u, -2.5f * u)
            path.close()
            fill(0xFFFFFFFF.toInt(), shadow)
            glyphPaint.pathEffect = cpe24
            cv.drawPath(path, glyphPaint)

            if (shadow) return
            val wire = 0xFF0369A1.toInt()
            stroke(wire, 3.6f * u, false)
            cv.drawLine(0f, 25f * u, 0f, -8f * u, glyphPaint)
            cv.drawLine(0f, 14f * u, -11f * u, 4f * u, glyphPaint)
            cv.drawLine(0f, 14f * u, 11f * u, 4f * u, glyphPaint)
            drawHaNode(cv, 0f, -9f * u, u, wire)
            drawHaNode(cv, -11.5f * u, 3.5f * u, u, wire)
            drawHaNode(cv, 11.5f * u, 3.5f * u, u, wire)
        }

        private fun drawHaNode(cv: Canvas, x: Float, y: Float, u: Float, wire: Int) {
            fill(wire, false)
            cv.drawCircle(x, y, 4.4f * u, glyphPaint)
            fill(0xFFFFFFFF.toInt(), false)
            cv.drawCircle(x, y, 1.8f * u, glyphPaint)
        }

        /** Four tiles, the last one still to come. */
        private fun drawApps(cv: Canvas, u: Float, shadow: Boolean) {
            for (i in 0 until 4) {
                val x = if (i % 2 == 0) -26f else 4f
                val y = if (i < 2) -26f else 4f
                tmp.set(x * u, y * u, (x + 22f) * u, (y + 22f) * u)
                if (i == 3) stroke(0xF0FFFFFF.toInt(), 3.8f * u, shadow) else fill(0xFFFFFFFF.toInt(), shadow)
                cv.drawRoundRect(tmp, 6f * u, 6f * u, glyphPaint)
            }
        }

        private fun drawSplit(cv: Canvas, u: Float, shadow: Boolean) {
            tmp.set(-29f * u, -22f * u, -3.5f * u, 22f * u)
            fill(0xFFFFFFFF.toInt(), shadow)
            cv.drawRoundRect(tmp, 6.5f * u, 6.5f * u, glyphPaint)
            if (!shadow) {
                fill(0x300369A1, false)
                tmp.set(-24.5f * u, -14f * u, -8f * u, -8f * u)
                cv.drawRoundRect(tmp, 2.5f * u, 2.5f * u, glyphPaint)
            }
            tmp.set(3.5f * u, -22f * u, 29f * u, 22f * u)
            if (!shadow) {
                fill(0x42FFFFFF, false)
                cv.drawRoundRect(tmp, 6.5f * u, 6.5f * u, glyphPaint)
            }
            stroke(0xF0FFFFFF.toInt(), 3.8f * u, shadow)
            cv.drawRoundRect(tmp, 6.5f * u, 6.5f * u, glyphPaint)
        }

        /** Android Auto's part filled, the panel's part outlined, as wide as each really is. */
        private fun drawShare(cv: Canvas, u: Float, shadow: Boolean, aaPct: Int) {
            val left = -29f
            val right = 29f
            val gap = 5f
            val split = left + (right - left - gap) * aaPct / 100f
            tmp.set(left * u, -16f * u, split * u, 16f * u)
            fill(0xFFFFFFFF.toInt(), shadow)
            cv.drawRoundRect(tmp, 5f * u, 5f * u, glyphPaint)
            tmp.set((split + gap) * u, -16f * u, right * u, 16f * u)
            stroke(0xF0FFFFFF.toInt(), 3.6f * u, shadow)
            cv.drawRoundRect(tmp, 5f * u, 5f * u, glyphPaint)
        }

        private fun drawSwap(cv: Canvas, u: Float, shadow: Boolean) {
            stroke(0xFFFFFFFF.toInt(), 5.4f * u, shadow)
            cv.drawLine(-24f * u, -10.5f * u, 21f * u, -10.5f * u, glyphPaint)
            path.rewind()
            path.moveTo(11.5f * u, -20f * u)
            path.lineTo(22.5f * u, -10.5f * u)
            path.lineTo(11.5f * u, -1f * u)
            cv.drawPath(path, glyphPaint)

            stroke(0xC8ECFEFF.toInt(), 5.4f * u, shadow)
            cv.drawLine(24f * u, 10.5f * u, -21f * u, 10.5f * u, glyphPaint)
            path2.rewind()
            path2.moveTo(-11.5f * u, 1f * u)
            path2.lineTo(-22.5f * u, 10.5f * u)
            path2.lineTo(-11.5f * u, 20f * u)
            cv.drawPath(path2, glyphPaint)
        }

        private fun drawSettings(cv: Canvas, u: Float, shadow: Boolean) {
            val teeth = 8
            val rOut = 29.5f * u
            val rIn = 21.5f * u
            path.rewind()
            for (i in 0 until teeth) {
                val base = i * (2.0 * Math.PI / teeth)
                val a1 = base - 0.24
                val a2 = base - 0.14
                val a3 = base + 0.14
                val a4 = base + 0.24
                val x1 = (cos(a1) * rIn).toFloat()
                val y1 = (sin(a1) * rIn).toFloat()
                val x2 = (cos(a2) * rOut).toFloat()
                val y2 = (sin(a2) * rOut).toFloat()
                val x3 = (cos(a3) * rOut).toFloat()
                val y3 = (sin(a3) * rOut).toFloat()
                val x4 = (cos(a4) * rIn).toFloat()
                val y4 = (sin(a4) * rIn).toFloat()
                if (i == 0) path.moveTo(x1, y1) else path.lineTo(x1, y1)
                path.lineTo(x2, y2)
                path.lineTo(x3, y3)
                path.lineTo(x4, y4)
            }
            path.close()

            fill(0xFFFFFFFF.toInt(), shadow)
            if (!shadow && gearShader != null) {
                glyphPaint.shader = gearShader
            }
            glyphPaint.pathEffect = cpe24
            cv.drawPath(path, glyphPaint)
            glyphPaint.shader = null

            if (shadow) return
            fill(0xFF334155.toInt(), false)
            cv.drawCircle(0f, 0f, 9.8f * u, glyphPaint)
            stroke(0x70FFFFFF, 1.8f * u, false)
            cv.drawCircle(0f, 0f, 9.8f * u, glyphPaint)
        }

        /** The power sign: a ring open at the top with a bar through the gap. */
        private fun drawExit(cv: Canvas, u: Float, shadow: Boolean) {
            stroke(0xFFFFFFFF.toInt(), 6f * u, shadow)
            val radius = 19f * u
            exitRing.set(-radius, -radius + 3f * u, radius, radius + 3f * u)
            cv.drawArc(exitRing, -55f, 290f, false, glyphPaint)
            cv.drawLine(0f, -23f * u, 0f, -1f * u, glyphPaint)
        }

        private fun drawChevron(cv: Canvas, u: Float, shadow: Boolean, flip: Boolean) {
            val dir = if (flip) -1f else 1f
            val fg = if (darkSurface) 0xFFFFFFFF.toInt() else 0xFF1E293B.toInt()
            val dim = if (darkSurface) 0x80FFFFFF.toInt() else 0x661E293B
            stroke(dim, 6.2f * u, shadow)
            path.rewind()
            path.moveTo(-14f * u * dir, -15f * u)
            path.lineTo(-1f * u * dir, 0f)
            path.lineTo(-14f * u * dir, 15f * u)
            cv.drawPath(path, glyphPaint)

            stroke(fg, 6.2f * u, shadow)
            path2.rewind()
            path2.moveTo(2f * u * dir, -15f * u)
            path2.lineTo(15f * u * dir, 0f)
            path2.lineTo(2f * u * dir, 15f * u)
            cv.drawPath(path2, glyphPaint)
        }

        override fun setAlpha(alpha: Int) {
            tileAlpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        companion object {
            private const val SHADOW_COLOR = 0x38000000
        }
    }

    /** Píldora activa translúcida con borde turquesa y barra indicadora vertical en el borde exterior. */
    private class ActivePill(
        private val dark: Boolean,
        private val panelRight: Boolean,
        private val customAccent: Int? = null,
    ) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        private val bar = RectF()
        private var bgShader: Shader? = null
        private var barShader: Shader? = null

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            bgShader = null
            barShader = null
        }

        private fun withAlpha(color: Int, alpha: Int): Int =
            (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width()
            val h = b.height()
            if (w <= 0 || h <= 0) return
            val cr = min(22f, min(w, h) * 0.32f)
            val strokeW = 1.6f
            r.set(b.left + strokeW * 0.5f, b.top + strokeW * 0.5f, b.right - strokeW * 0.5f, b.bottom - strokeW * 0.5f)
            val accent = customAccent

            if (bgShader == null) {
                bgShader = when {
                    accent != null && dark -> LinearGradient(
                        b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
                        withAlpha(accent, 0x48), withAlpha(accent, 0x1A), Shader.TileMode.CLAMP,
                    )
                    accent != null -> LinearGradient(
                        b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
                        0xF2FFFFFF.toInt(), withAlpha(accent, 0x30), Shader.TileMode.CLAMP,
                    )
                    dark -> LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), 0x3D00E5C7, 0x1A4CFF9F, Shader.TileMode.CLAMP)
                    else -> LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), 0xF2FFFFFF.toInt(), 0xE6DDF4F0.toInt(), Shader.TileMode.CLAMP)
                }
                barShader = when {
                    accent != null -> LinearGradient(
                        0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                        withAlpha(accent, 0xFF), withAlpha(accent, 0xCC), Shader.TileMode.CLAMP,
                    )
                    dark -> LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), 0xFF00E5C7.toInt(), 0xFF4CFF9F.toInt(), Shader.TileMode.CLAMP)
                    else -> LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), 0xFF00897B.toInt(), 0xFF15A05A.toInt(), Shader.TileMode.CLAMP)
                }
            }

            p.style = Paint.Style.FILL
            if (dark) {
                p.shader = null
                p.color = 0x16FFFFFF
                canvas.drawRoundRect(r, cr, cr, p)
            }
            p.color = 0xFFFFFFFF.toInt()
            p.alpha = 255
            p.shader = bgShader
            canvas.drawRoundRect(r, cr, cr, p)

            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = strokeW
            p.color = when {
                accent != null -> withAlpha(accent, 0xC8)
                dark -> 0xB300E5C7.toInt()
                else -> 0xB300897B.toInt()
            }
            canvas.drawRoundRect(r, cr, cr, p)

            if (w > 110) {
                val bw = 4.2f
                val bh = h * 0.46f
                val by = b.exactCenterY() - bh * 0.5f
                val bx = if (panelRight) b.right - bw - 6f else b.left + 6f
                bar.set(bx, by, bx + bw, by + bh)
                p.color = 0xFFFFFFFF.toInt()
                p.alpha = 255
                p.style = Paint.Style.FILL
                p.shader = barShader
                canvas.drawRoundRect(bar, bw * 0.5f, bw * 0.5f, p)
                p.shader = null
            }
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
