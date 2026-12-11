package com.headqlink.unit.look

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import kotlin.math.roundToInt

/**
 * The home screen's frame. A cover has to show whole: when its content is taller than the room
 * there is (a small screen, the car's bars on, a bigger text size) it is drawn smaller, all of
 * it by the same amount, until it fits. Nothing is left under the edge and nothing scrolls.
 *
 * The content is laid out on a canvas 1/k times the size of the frame and drawn at k, so it keeps
 * the width of the screen. Only when it would have to shrink below [HomeFit.MIN] (a portrait
 * phone-like window) does it behave as the plain scrolling view it was.
 */
class FitScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ScrollView(context, attrs) {

    /** How much smaller the content is drawn, 1 when it fits as it is. */
    var fitScale: Float = 1f
        private set

    private val fitted: Boolean get() = fitScale < 1f

    private var lastW = 0
    private var lastH = 0
    private var mayGrow = true

    /**
     * Lets the cover take a bigger scale again. Without it the scale only ever goes down while the
     * frame keeps its size: the home and the theme write sizes of their own on every refresh, and a
     * scale that followed each of them up and down would make the whole screen shake.
     */
    fun refit() {
        mayGrow = true
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val child = getChildAt(0) ?: return
        val w = measuredWidth - paddingLeft - paddingRight
        val h = measuredHeight - paddingTop - paddingBottom
        if (w <= 0 || h <= 0 || MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            setFit(child, 1f)
            return
        }
        val heightAt = { scale: Float ->
            child.measure(
                MeasureSpec.makeMeasureSpec((w / scale).roundToInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            child.measuredHeight
        }
        val grow = mayGrow || w != lastW || h != lastH
        val k = HomeFit.settle(fitScale, HomeFit.scale(h, heightAt), grow) { heightAt(fitScale) * fitScale <= h + 0.5f }
        if (k != fitScale) com.andrerinas.openheadunit.utils.AppLog.i("HomeLook: cover scale ${"%.3f".format(fitScale)} -> ${"%.3f".format(k)} (room ${w}x$h)")
        lastW = w
        lastH = h
        mayGrow = false
        val cw = (w / k).roundToInt()
        val ch = (h / k).roundToInt()
        if (k < 1f) {
            // Exactly the canvas: the connection card takes what is left, as it does when it fits.
            child.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        } else {
            // As ScrollView leaves it: its own height, or the whole frame when it is shorter.
            child.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (child.measuredHeight < h) {
                child.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            }
        }
        setFit(child, k)
    }

    private fun setFit(child: View, k: Float) {
        fitScale = k
        child.pivotX = 0f
        child.pivotY = 0f
        if (child.scaleX != k) child.scaleX = k
        if (child.scaleY != k) child.scaleY = k
        if (k < 1f && scrollY != 0) super.scrollTo(0, 0)
    }

    // A cover that fits has nowhere to scroll to, although its canvas is taller than the frame.

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = if (fitted) false else super.onInterceptTouchEvent(ev)

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean = if (fitted) false else super.onTouchEvent(ev)

    override fun scrollTo(x: Int, y: Int) = if (fitted) super.scrollTo(0, 0) else super.scrollTo(x, y)

    override fun onOverScrolled(scrollX: Int, scrollY: Int, clampedX: Boolean, clampedY: Boolean) {
        if (fitted) super.onOverScrolled(0, 0, clampedX, clampedY) else super.onOverScrolled(scrollX, scrollY, clampedX, clampedY)
    }

    override fun computeVerticalScrollRange(): Int = if (fitted) height else super.computeVerticalScrollRange()

    override fun canScrollVertically(direction: Int): Boolean = if (fitted) false else super.canScrollVertically(direction)
}

/** The arithmetic of [FitScrollView], apart from any view so it can be tested. */
internal object HomeFit {

    /** Below this the cover would be too small to read or to touch: it scrolls instead. */
    const val MIN = 0.62f

    /**
     * The largest scale (at most 1) at which the content fits in [room] pixels of height.
     * [heightAt] gives the content's own height when laid out on the canvas of that scale (a
     * wider canvas can make it shorter, so it is asked again rather than assumed).
     */
    /**
     * The scale to use given the one in use: it follows the computed one down at once, and up only
     * when [mayGrow] (the frame changed size, or what the cover shows did). Otherwise it keeps the
     * one it has for as long as the content still fits at it.
     */
    fun settle(previous: Float, computed: Float, mayGrow: Boolean, fitsAtPrevious: () -> Boolean): Float =
        if (mayGrow || previous >= 1f || computed <= previous) computed
        else if (fitsAtPrevious()) previous else computed

    fun scale(room: Int, heightAt: (Float) -> Int): Float {
        if (room <= 0) return 1f
        val natural = heightAt(1f)
        if (natural <= room) return 1f
        fun fits(k: Float) = heightAt(k) * k <= room + 0.5f
        // Never taller on a wider canvas, so this one fits; then look for a bigger one that still does.
        var low = room / natural.toFloat()
        if (low < MIN) return 1f
        if (!fits(low)) {
            // Content that grows with the width (it should not): step down until it fits or give up.
            var k = low
            repeat(4) { k *= 0.94f; if (k >= MIN && fits(k)) return k }
            return 1f
        }
        var high = 1f
        repeat(4) {
            val mid = (low + high) / 2f
            if (fits(mid)) low = mid else high = mid
        }
        return low
    }
}
