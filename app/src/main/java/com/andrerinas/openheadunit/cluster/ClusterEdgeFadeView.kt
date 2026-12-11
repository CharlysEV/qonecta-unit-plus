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
        val black = 0xFF000000.toInt()
        val clear = 0x00000000
        // Left, right, top, bottom: black at the edge to clear inside.
        paint.shader = LinearGradient(0f, 0f, f, 0f, black, clear, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, f, h, paint)
        paint.shader = LinearGradient(w, 0f, w - f, 0f, black, clear, Shader.TileMode.CLAMP)
        canvas.drawRect(w - f, 0f, w, h, paint)
        paint.shader = LinearGradient(0f, 0f, 0f, f, black, clear, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, f, paint)
        paint.shader = LinearGradient(0f, h, 0f, h - f, black, clear, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, h - f, w, h, paint)
    }

    companion object {
        /** Pure: how wide the fade is: 12 % of the map's short side, between 24 and 120 px. */
        fun fadePx(w: Int, h: Int): Int = (minOf(w, h) * 0.12f).toInt().coerceIn(24, 120)
    }
}
