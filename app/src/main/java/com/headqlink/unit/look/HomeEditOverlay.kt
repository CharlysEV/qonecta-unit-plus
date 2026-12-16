package com.headqlink.unit.look

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import com.google.android.material.button.MaterialButton
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The "Edit home screen" layer laid over the home: a frame around each item, an eye to show or
 * hide it, a handle on the ones that move, and a toolbar (Theme, Background, Reset, Done).
 *
 * It catches every touch so nothing on the home fires while editing. Dragging an item moves it
 * between the fixed slots of its own row; dragging anywhere else scrolls the home.
 */
@SuppressLint("ViewConstructor")
class HomeEditOverlay(
    context: Context,
    private val customizer: HomeCustomizer,
    private val scroll: ScrollView?,
    /**
     * The activity's root, which carries the padding for the car's own bars (the dock at the
     * bottom of the C10). The overlay sits above it, outside that padding, so without copying it the
     * toolbar ends up under the dock (seen in the car on 16/12/2026).
     */
    private val insetSource: View? = null,
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private fun dpi(v: Int) = (v * density).roundToInt()

    private val accent = LookApplier.accent(context)
    private val textColor = LookApplier.tone(ContextCompat.getColor(context, R.color.hql_text))

    private val scrim = Paint().apply { color = 0x40000000 }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = accent
    }
    private val frameHidden = Paint(frame).apply {
        color = 0x99FFFFFF.toInt()
        pathEffect = DashPathEffect(floatArrayOf(dp(8f), dp(6f)), 0f)
    }
    private val chipFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LookApplier.tone(0xF0101820.toInt()) }
    private val chipEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.6f); color = accent }
    private val slotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; strokeCap = Paint.Cap.ROUND; strokeWidth = dp(5f) }
    private val selectedFrame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = accent; strokeWidth = dp(4f) }
    private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = 230 }
    private val ghostShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    /** Darkens the strip behind the bottom bar so the home text does not show through around it. */
    private val bottomFade = Paint()

    private val eye = ContextCompat.getDrawable(context, R.drawable.ql_eye)!!.mutate()
    private val eyeOff = ContextCompat.getDrawable(context, R.drawable.ql_eye_off)!!.mutate()
    private val moveIcon = ContextCompat.getDrawable(context, R.drawable.ql_move)!!.mutate()

    private val chipR = dp(22f)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private class Placed(val item: HomeCustomizer.Item, val rect: RectF)

    private var placed: List<Placed> = emptyList()
    private val loc = IntArray(2)
    private val myLoc = IntArray(2)

    // Touch state
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var chipTarget: Placed? = null
    private var dragCandidates: List<Placed> = emptyList()
    private var dragging: Placed? = null
    private var ghost: Bitmap? = null
    private var ghostX = 0f
    private var ghostY = 0f
    private var targetSlot: Int = -1
    private var scrolling = false

    /** The item touched last: the one the size buttons of the toolbar act on. */
    private var selectedKey: String? = null
    private var sizeBox: LinearLayout? = null
    private var sizeLabel: TextView? = null

    private val toolbar: LinearLayout

    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        syncInsets()
        invalidate()
    }

    /** Keeps the toolbar inside the part of the screen the car's bars leave free. */
    private fun syncInsets() {
        val src = insetSource ?: return
        val l = src.paddingLeft
        val t = src.paddingTop
        val r = src.paddingRight
        val b = src.paddingBottom
        if (l != paddingLeft || t != paddingTop || r != paddingRight || b != paddingBottom) {
            setPadding(l, t, r, b)
            updateFade(width, height)
        }
    }
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { invalidate() }

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
        eye.setTint(textColor)
        eyeOff.setTint(0xFFFFB547.toInt())
        moveIcon.setTint(textColor)
        syncInsets()
        toolbar = buildToolbar()
        LookApplier.skip(toolbar)
        addView(toolbar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dpi(20)
        })
        // Fade in: the one moment that tells the driver the screen changed mode.
        alpha = 0f
        animate().alpha(1f).setDuration(180).start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
        viewTreeObserver.addOnScrollChangedListener(scrollListener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        ghost?.recycle()
        ghost = null
        super.onDetachedFromWindow()
    }

    private fun buildToolbar(): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(18), dpi(10), dpi(10), dpi(10))
            elevation = dp(12f)
            background = GradientDrawable().apply {
                cornerRadius = dp(32f)
                setColor(LookApplier.tone(0xF20B1219.toInt()))
                setStroke(dpi(1), (accent and 0x00FFFFFF) or 0x99000000.toInt())
            }
            isClickable = true
        }
        val title = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        title.addView(TextView(context).apply {
            setText(R.string.ql_edit_title)
            setTextColor(textColor)
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        title.addView(TextView(context).apply {
            setText(R.string.ql_edit_hint)
            setTextColor(LookApplier.tone(ContextCompat.getColor(context, R.color.hql_text_dim)))
            textSize = 13f
        })
        bar.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dpi(18)
        })
        bar.addView(buildSizeBox())
        bar.addView(toolButton(R.string.ql_edit_theme, R.drawable.ql_palette, filled = false) { customizer.openThemePicker() })
        bar.addView(toolButton(R.string.ql_edit_background, R.drawable.ql_image, filled = false) { customizer.openBackgroundPicker() })
        bar.addView(toolButton(R.string.ql_edit_reset, R.drawable.ql_reset, filled = false) { customizer.confirmReset() })
        bar.addView(toolButton(R.string.ql_edit_done, R.drawable.ql_done, filled = true) { customizer.exitEdit() })
        return bar
    }

    /** "− 100 % +" for the item touched last; hidden until one is. */
    private fun buildSizeBox(): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(28f)
                setColor(LookApplier.tone(0xFF182230.toInt()))
                setStroke(dpi(2), accent)
            }
        }
        fun step(sign: String, up: Boolean) = TextView(context).apply {
            text = sign
            gravity = Gravity.CENTER
            setTextColor(accent)
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            isClickable = true
            contentDescription = context.getString(if (up) R.string.ql_edit_bigger else R.string.ql_edit_smaller)
            setOnClickListener {
                val key = selectedKey ?: return@setOnClickListener
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                customizer.resize(key, up)
                showSize()
            }
        }
        val label = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(textColor)
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        box.addView(step("\u2212", up = false), LinearLayout.LayoutParams(dpi(60), dpi(56)))
        box.addView(label, LinearLayout.LayoutParams(dpi(76), dpi(56)))
        box.addView(step("+", up = true), LinearLayout.LayoutParams(dpi(60), dpi(56)))
        sizeBox = box
        sizeLabel = label
        return box.also {
            it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun showSize() {
        val key = selectedKey
        sizeBox?.visibility = if (key == null) View.GONE else View.VISIBLE
        if (key != null) sizeLabel?.text = "${customizer.sizePct(key)} %"
        invalidate()
    }

    private fun toolButton(textRes: Int, iconRes: Int, filled: Boolean, action: () -> Unit): View {
        val onAccent = LookApplier.onAccent(context)
        val b = MaterialButton(context).apply {
            setText(textRes)
            isAllCaps = false
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            icon = ContextCompat.getDrawable(context, iconRes)
            iconSize = dpi(20)
            iconPadding = dpi(8)
            minHeight = dpi(56)
            minimumHeight = dpi(56)
            insetTop = 0
            insetBottom = 0
            cornerRadius = dpi(28)
            setPadding(dpi(18), 0, dpi(20), 0)
            if (filled) {
                backgroundTintList = ColorStateList.valueOf(accent)
                setTextColor(onAccent)
                iconTint = ColorStateList.valueOf(onAccent)
            } else {
                backgroundTintList = ColorStateList.valueOf(LookApplier.tone(0xFF182230.toInt()))
                setTextColor(textColor)
                iconTint = ColorStateList.valueOf(textColor)
                strokeColor = ColorStateList.valueOf(LookApplier.tone(0xFF2E4256.toInt()))
                strokeWidth = dpi(1)
            }
            setOnClickListener { action() }
        }
        return b.also {
            it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dpi(8)
            }
        }
    }

    // ------------------------------------------------------------------ geometry

    private fun measureItems() {
        getLocationInWindow(myLoc)
        // The cover may be drawn smaller to fit: a view's own size is the canvas's, not the screen's.
        val k = fitScale()
        val out = ArrayList<Placed>()
        for (item in customizer.items()) {
            var rect: RectF? = null
            for (v in item.views) {
                if (v.visibility != View.VISIBLE || !v.isShown || v.width == 0 || v.height == 0) continue
                v.getLocationInWindow(loc)
                val r = RectF(
                    (loc[0] - myLoc[0]).toFloat(), (loc[1] - myLoc[1]).toFloat(),
                    loc[0] - myLoc[0] + v.width * k, loc[1] - myLoc[1] + v.height * k,
                )
                if (rect == null) rect = r else rect.union(r)
            }
            if (rect != null) out += Placed(item, rect)
        }
        placed = out
    }

    private fun fitScale(): Float = (scroll as? FitScrollView)?.fitScale ?: 1f

    private fun isMovable(p: Placed): Boolean {
        val g = p.item.group ?: return false
        return placed.count { it.item.group == g } > 1
    }

    /**
     * The move chip is only a hint (any part of an item can be dragged), so draw it on the big
     * blocks only. On the header buttons it collided with the eye of the button next to it.
     */
    private fun showsMoveChip(p: Placed): Boolean = isMovable(p) && p.rect.width() >= dp(220f)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateFade(w, h)
    }

    private fun updateFade(w: Int, h: Int) {
        val bottom = (h - paddingBottom).toFloat()
        bottomFade.shader = LinearGradient(
            0f, bottom - dp(150f), 0f, bottom,
            0x00000000, LookApplier.tone(0xE6060A0F.toInt()), Shader.TileMode.CLAMP,
        )
    }

    private fun eyeCenter(r: RectF): Pair<Float, Float> {
        val cx = min(width - chipR - dp(4f), r.right - dp(2f))
        val cy = max(chipR + dp(4f), r.top + dp(2f))
        return cx to cy
    }

    private fun moveCenter(r: RectF): Pair<Float, Float> {
        val cx = max(chipR + dp(4f), r.left + dp(2f))
        val cy = max(chipR + dp(4f), r.top + dp(2f))
        return cx to cy
    }

    /** The blocks inside the card carry their handle half way down, clear of the card's own at the corner. */
    private fun moveCenter(p: Placed): Pair<Float, Float> {
        if (p.item.group != HomeLayout.GROUP_COLUMN) return moveCenter(p.rect)
        return max(chipR + dp(4f), p.rect.left - dp(6f)) to p.rect.centerY()
    }

    // ------------------------------------------------------------------ drawing

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        measureItems()
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrim)
        val freeBottom = (height - paddingBottom).toFloat()
        canvas.drawRect(0f, freeBottom - dp(150f), width.toFloat(), freeBottom, bottomFade)
        val pad = dp(4f)
        val radius = dp(16f)
        for (p in placed) {
            if (p.item.key == dragging?.item?.key) continue
            val hidden = customizer.isHidden(p.item.key)
            val r = RectF(p.rect.left - pad, p.rect.top - pad, p.rect.right + pad, p.rect.bottom + pad)
            canvas.drawRoundRect(r, radius, radius, if (hidden) frameHidden else frame)
            if (p.item.key == selectedKey) canvas.drawRoundRect(r, radius, radius, selectedFrame)
        }
        for (p in placed) {
            if (p.item.key == dragging?.item?.key) continue
            if (p.item.hideable) {
                val (cx, cy) = eyeCenter(p.rect)
                drawChip(canvas, cx, cy, if (customizer.isHidden(p.item.key)) eyeOff else eye)
            }
            if (showsMoveChip(p)) {
                val (cx, cy) = moveCenter(p)
                drawChip(canvas, cx, cy, moveIcon)
            }
        }
        dragging?.let { d ->
            drawSlotMarker(canvas, d)
            ghost?.let { g ->
                val left = ghostX - g.width / 2f
                val top = ghostY - g.height / 2f
                canvas.drawRoundRect(left + dp(6f), top + dp(10f), left + g.width + dp(6f), top + g.height + dp(10f), radius, radius, ghostShadow)
                canvas.drawBitmap(g, left, top, ghostPaint)
            }
        }
    }

    private fun drawChip(canvas: Canvas, cx: Float, cy: Float, icon: android.graphics.drawable.Drawable) {
        canvas.drawCircle(cx, cy, chipR, chipFill)
        canvas.drawCircle(cx, cy, chipR, chipEdge)
        val s = dp(13f)
        icon.setBounds((cx - s).roundToInt(), (cy - s).roundToInt(), (cx + s).roundToInt(), (cy + s).roundToInt())
        icon.draw(canvas)
    }

    private fun horizontal(p: Placed): Boolean = p.item.group?.let { customizer.groupIsHorizontal(it) } ?: false

    /** The rest of the item's group, in the order they are on screen. The items are measured again on every draw, so by key. */
    private fun others(d: Placed): List<Placed> {
        val g = d.item.group
        val h = horizontal(d)
        return placed.filter { it.item.group == g && it.item.key != d.item.key }.sortedBy { if (h) it.rect.left else it.rect.top }
    }

    private fun box(p: Placed, h: Boolean) = HomeDrag.Box(p.item.key, if (h) p.rect.left else p.rect.top, if (h) p.rect.right else p.rect.bottom)

    private fun computeSlot(d: Placed, x: Float, y: Float): Int {
        if (d.item.group == null) return -1
        val h = horizontal(d)
        val now = placed.firstOrNull { it.item.key == d.item.key } ?: d
        return HomeDrag.slot(box(now, h), others(d).map { box(it, h) }, if (h) x else y, dp(56f))
    }

    private fun drawSlotMarker(canvas: Canvas, d: Placed) {
        val list = others(d)
        if (list.isEmpty() || targetSlot < 0) return
        val horizontal = customizer.groupIsHorizontal(d.item.group ?: return)
        if (horizontal) {
            val x = when {
                targetSlot <= 0 -> list.first().rect.left - dp(8f)
                targetSlot >= list.size -> list.last().rect.right + dp(8f)
                else -> (list[targetSlot - 1].rect.right + list[targetSlot].rect.left) / 2f
            }
            val top = list.minOf { it.rect.top }
            val bottom = list.maxOf { it.rect.bottom }
            canvas.drawLine(x, top, x, bottom, slotPaint)
        } else {
            val y = when {
                targetSlot <= 0 -> list.first().rect.top - dp(10f)
                targetSlot >= list.size -> list.last().rect.bottom + dp(10f)
                else -> (list[targetSlot - 1].rect.bottom + list[targetSlot].rect.top) / 2f
            }
            val left = list.minOf { it.rect.left }
            val right = list.maxOf { it.rect.right }
            canvas.drawLine(left, y, right, y, slotPaint)
        }
    }

    // ------------------------------------------------------------------ touch

    private fun hitChip(x: Float, y: Float): Placed? = placed.lastOrNull { p ->
        p.item.hideable && eyeCenter(p.rect).let { (cx, cy) -> hypot(x - cx, y - cy) <= chipR * 1.35f }
    }

    /** The handle of a block takes that block, whatever else lies under the finger. */
    private fun hitMoveChip(x: Float, y: Float): Placed? = placed
        .filter { showsMoveChip(it) }
        .minByOrNull { p -> moveCenter(p).let { (cx, cy) -> hypot(x - cx, y - cy) } }
        ?.takeIf { p -> moveCenter(p).let { (cx, cy) -> hypot(x - cx, y - cy) <= chipR * 1.35f } }

    private fun hitMovable(x: Float, y: Float): List<Placed> =
        hitMoveChip(x, y)?.let { listOf(it) } ?: placed.filter { isMovable(it) && it.rect.contains(x, y) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                measureItems()
                downX = e.x
                downY = e.y
                lastY = e.y
                scrolling = false
                chipTarget = hitChip(e.x, e.y)
                dragCandidates = if (chipTarget == null) hitMovable(e.x, e.y) else emptyList()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val moved = hypot(e.x - downX, e.y - downY) > slop
                val d = dragging
                when {
                    d != null -> {
                        ghostX = e.x
                        ghostY = e.y
                        val slot = computeSlot(d, e.x, e.y)
                        if (slot != targetSlot) {
                            targetSlot = slot
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                        autoScroll(e.y)
                        invalidate()
                    }
                    moved && dragCandidates.isNotEmpty() -> {
                        val pick = HomeDrag.pick(dragCandidates, { it.rect.width() * it.rect.height() }, ::horizontal, e.x - downX, e.y - downY)
                        if (pick != null) startDrag(pick, e.x, e.y)
                    }
                    moved && chipTarget == null -> {
                        scrolling = true
                        scroll?.scrollBy(0, (lastY - e.y).roundToInt())
                        invalidate()
                    }
                }
                lastY = e.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                val d = dragging
                if (d != null) {
                    finishDrag(d)
                } else if (!scrolling && hypot(e.x - downX, e.y - downY) <= slop) {
                    val chip = chipTarget ?: hitChip(e.x, e.y)
                    if (chip != null) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        customizer.toggleHidden(chip.item.key)
                    } else {
                        // A touch on an item picks it for the size buttons; on nothing, lets go of it.
                        selectedKey = placed.filter { it.item.resizable && it.rect.contains(e.x, e.y) }
                            .minByOrNull { it.rect.width() * it.rect.height() }?.item?.key
                        showSize()
                    }
                }
                reset()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging?.let { d ->
                    val hidden = customizer.isHidden(d.item.key)
                    d.item.views.forEach { it.alpha = if (hidden) HomeCustomizer.HIDDEN_ALPHA else 1f }
                }
                reset()
                return true
            }
        }
        return true
    }

    private fun autoScroll(y: Float) {
        val s = scroll ?: return
        val edge = dp(72f)
        when {
            y < edge -> s.scrollBy(0, -dpi(14))
            y > height - paddingBottom - edge -> s.scrollBy(0, dpi(14))
        }
    }

    private fun startDrag(p: Placed, x: Float, y: Float) {
        dragging = p
        targetSlot = computeSlot(p, x, y)
        ghostX = x
        ghostY = y
        val v = p.item.views.first()
        ghost = runCatching {
            val bmp = Bitmap.createBitmap(max(1, v.width), max(1, v.height), Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val a = v.alpha
            v.alpha = 1f
            v.draw(c)
            v.alpha = a
            // Slightly bigger while held, like a lifted card.
            val lift = 1.04f * fitScale()
            Bitmap.createScaledBitmap(bmp, max(1, (bmp.width * lift).roundToInt()), max(1, (bmp.height * lift).roundToInt()), true).also {
                if (it !== bmp) bmp.recycle()
            }
        }.getOrNull()
        p.item.views.forEach { it.alpha = 0.22f }
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    private fun finishDrag(d: Placed) {
        val group = d.item.group
        val hidden = customizer.isHidden(d.item.key)
        d.item.views.forEach { it.alpha = if (hidden) HomeCustomizer.HIDDEN_ALPHA else 1f }
        if (group != null && targetSlot >= 0) {
            val full = customizer.groupOrder(group)
            val visibleOthers = others(d).map { it.item.key }
            val without = full.filter { it != d.item.key }.toMutableList()
            val insertAt = when {
                visibleOthers.isEmpty() -> without.size
                targetSlot < visibleOthers.size -> without.indexOf(visibleOthers[targetSlot]).coerceAtLeast(0)
                else -> without.indexOf(visibleOthers.last()) + 1
            }
            without.add(insertAt.coerceIn(0, without.size), d.item.key)
            if (without != full) customizer.moveItem(group, d.item.key, without)
        }
    }

    private fun reset() {
        dragging = null
        dragCandidates = emptyList()
        chipTarget = null
        targetSlot = -1
        scrolling = false
        ghost?.recycle()
        ghost = null
        invalidate()
    }
}
