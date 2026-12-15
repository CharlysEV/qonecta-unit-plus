package com.andrerinas.openheadunit.cluster

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View

/**
 * #161: the map on the instrument cluster showed as a hard-edged box over the cluster's black. This view sits over the
 * map (same size and position) and fades its four edges into black, so the map melts into the cluster.
 */
internal class ClusterEdgeFadeView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val f = fadePx(width, height).toFloat()
        val edges = visibleEdges()
        val black = 0xFF000000.toInt()
        val clear = 0x00000000
        // Left, right, top, bottom: black at the edge to clear inside. Only the edges that lie inside the screen:
        // an edge flush with the screen's border has nothing to blend into and showed as a dark strip there.
        if (edges.left) {
            paint.shader = LinearGradient(0f, 0f, f, 0f, black, clear, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, f, h, paint)
        }
        if (edges.right) {
            paint.shader = LinearGradient(w, 0f, w - f, 0f, black, clear, Shader.TileMode.CLAMP)
            canvas.drawRect(w - f, 0f, w, h, paint)
        }
        if (edges.top) {
            paint.shader = LinearGradient(0f, 0f, 0f, f, black, clear, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, f, paint)
        }
        if (edges.bottom) {
            paint.shader = LinearGradient(0f, h, 0f, h - f, black, clear, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, h - f, w, h, paint)
        }
    }

    private fun visibleEdges(): Edges {
        val parent = parent as? View ?: return Edges(true, true, true, true)
        return edgesInside(
            left = left + translationX,
            top = top + translationY,
            right = right + translationX,
            bottom = bottom + translationY,
            screenW = parent.width,
            screenH = parent.height,
        )
    }

    internal data class Edges(val left: Boolean, val right: Boolean, val top: Boolean, val bottom: Boolean)

    companion object {
        /** Pure: how wide the fade is: 12 % of the map's short side, between 24 and 120 px. */
        fun fadePx(w: Int, h: Int): Int = (minOf(w, h) * 0.12f).toInt().coerceIn(24, 120)

        /** Pure: which map edges sit inside the screen (and so get faded); an edge at or past the border does not. */
        internal fun edgesInside(left: Float, top: Float, right: Float, bottom: Float, screenW: Int, screenH: Int): Edges {
            if (screenW <= 0 || screenH <= 0) return Edges(true, true, true, true)
            return Edges(
                left = left > 0.5f,
                right = right < screenW - 0.5f,
                top = top > 0.5f,
                bottom = bottom < screenH - 0.5f,
            )
        }
    }
}
