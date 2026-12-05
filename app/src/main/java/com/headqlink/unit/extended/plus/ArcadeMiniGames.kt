package com.headqlink.unit.extended.plus

import com.andrerinas.openheadunit.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random
import com.headqlink.unit.extended.PanelLook

/**
 * Minijuegos nativos 100% offline para **Qonecta Unit+ › Juegos** (con el coche aparcado):
 * - [Game2048View] (2048 EV táctil por deslizamiento + botones)
 * - [MemoryC10View] (Memoria 4×4 temática EV)
 * - [TicTacToeView] (Tres en Raya contra IA o 2 jugadores)
 * - [FlappyC10View] (Coche Volador Canvas a 60 fps)
 * - [EvRangeRunnerView] (Autonomía EV 3 carriles)
 */

// ------------------------------------------------------------------ 1. 2048 EV

class Game2048View(
    context: Context,
    private val settings: Settings,
) : View(context) {

    private val sf = PanelScale.factor(context)
    private val board = Array(4) { IntArray(4) }
    private var score = 0
    private var best = settings.game2048Best
    private var downX = 0f
    private var downY = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
    }
    private val rect = RectF()

    var onStatusChanged: ((String) -> Unit)? = null

    init {
        resetGame()
    }

    fun resetGame() {
        for (r in 0..3) for (c in 0..3) board[r][c] = 0
        score = 0
        spawnTile()
        spawnTile()
        publishStatus()
        invalidate()
    }

    private fun publishStatus() {
        onStatusChanged?.invoke(context.getString(R.string.qy_g2048_status, score.toString(), best.toString()))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (max(abs(dx), abs(dy)) > 36f) {
                    val moved = if (abs(dx) > abs(dy)) {
                        if (dx > 0) moveRight() else moveLeft()
                    } else {
                        if (dy > 0) moveDown() else moveUp()
                    }
                    if (moved) {
                        spawnTile()
                        if (score > best) {
                            best = score
                            settings.game2048Best = best
                        }
                        publishStatus()
                        invalidate()
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun slideLine(line: IntArray): Boolean {
        val compact = line.filter { it != 0 }.toMutableList()
        val out = IntArray(4)
        var outIdx = 0
        var i = 0
        while (i < compact.size) {
            if (i + 1 < compact.size && compact[i] == compact[i + 1]) {
                val merged = compact[i] * 2
                out[outIdx++] = merged
                score += merged
                i += 2
            } else {
                out[outIdx++] = compact[i]
                i++
            }
        }
        var changed = false
        for (k in 0..3) {
            if (line[k] != out[k]) {
                line[k] = out[k]
                changed = true
            }
        }
        return changed
    }

    private fun moveLeft(): Boolean {
        var moved = false
        for (r in 0..3) if (slideLine(board[r])) moved = true
        return moved
    }

    private fun moveRight(): Boolean {
        var moved = false
        for (r in 0..3) {
            val rev = IntArray(4) { board[r][3 - it] }
            if (slideLine(rev)) {
                for (c in 0..3) board[r][3 - c] = rev[c]
                moved = true
            }
        }
        return moved
    }

    private fun moveUp(): Boolean {
        var moved = false
        for (c in 0..3) {
            val col = IntArray(4) { board[it][c] }
            if (slideLine(col)) {
                for (r in 0..3) board[r][c] = col[r]
                moved = true
            }
        }
        return moved
    }

    private fun moveDown(): Boolean {
        var moved = false
        for (c in 0..3) {
            val col = IntArray(4) { board[3 - it][c] }
            if (slideLine(col)) {
                for (r in 0..3) board[3 - r][c] = col[r]
                moved = true
            }
        }
        return moved
    }

    private fun spawnTile() {
        val empty = ArrayList<Pair<Int, Int>>()
        for (r in 0..3) for (c in 0..3) if (board[r][c] == 0) empty.add(r to c)
        if (empty.isEmpty()) return
        val (r, c) = empty[Random.nextInt(empty.size)]
        board[r][c] = if (Random.nextFloat() < 0.9f) 2 else 4
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val side = min(w, h) * 0.88f
        val left = (w - side) * 0.5f
        val top = (h - side) * 0.5f
        val gap = side * 0.032f
        val cell = (side - gap * 5f) / 4f
        val radius = cell * 0.16f

        bgPaint.color = 0xFF151E2B.toInt()
        rect.set(left, top, left + side, top + side)
        canvas.drawRoundRect(rect, radius * 1.2f, radius * 1.2f, bgPaint)

        for (r in 0..3) {
            for (c in 0..3) {
                val x = left + gap + c * (cell + gap)
                val y = top + gap + r * (cell + gap)
                val v = board[r][c]
                bgPaint.color = tileColor(v)
                rect.set(x, y, x + cell, y + cell)
                canvas.drawRoundRect(rect, radius, radius, bgPaint)
                if (v > 0) {
                    textPaint.color = if (v <= 4) 0xFF071612.toInt() else 0xFFFFFFFF.toInt()
                    textPaint.textSize = when {
                        v >= 1024 -> cell * 0.30f
                        v >= 128 -> cell * 0.36f
                        else -> cell * 0.44f
                    }
                    val fm = textPaint.fontMetrics
                    canvas.drawText(v.toString(), rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) * 0.5f, textPaint)
                }
            }
        }
    }

    private fun tileColor(v: Int): Int = when (v) {
        0 -> 0xFF1F2B3A.toInt()
        2 -> 0xFF67E8F9.toInt()
        4 -> 0xFF20E89A.toInt()
        8 -> 0xFF0EA5E9.toInt()
        16 -> 0xFF2563EB.toInt()
        32 -> 0xFF7C3AED.toInt()
        64 -> 0xFFC026D3.toInt()
        128 -> 0xFFF59E0B.toInt()
        256 -> 0xFFEA580C.toInt()
        512 -> 0xFFEF4444.toInt()
        1024 -> 0xFFEC4899.toInt()
        else -> 0xFF00E5C7.toInt()
    }
}

// ------------------------------------------------------------------ 2. Memoria C10

class MemoryC10View(context: Context) : LinearLayout(context) {

    private val sf = PanelScale.factor(context)
    private val icons = listOf("⚡", "🔋", "🚗", "🌞", "🏔️", "🌊", "🔌", "🌿")
    private val cards = ArrayList<String>()
    private val revealed = BooleanArray(16)
    private val matched = BooleanArray(16)
    private val buttons = ArrayList<TextView>()
    private var firstPick = -1
    private var moves = 0
    private var locked = false

    var onStatusChanged: ((String) -> Unit)? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        val grid = GridLayout(context).apply {
            columnCount = 4
            rowCount = 4
        }
        val cardSize = (112 * sf).roundToInt().coerceIn(88, 172)
        for (i in 0 until 16) {
            val tv = TextView(context).apply {
                gravity = Gravity.CENTER
                setScaledTextSize(sf, 34f)
                isClickable = true
                setOnClickListener { onTapCard(i) }
            }
            buttons.add(tv)
            val lp = GridLayout.LayoutParams().apply {
                width = cardSize
                height = (cardSize * 0.85f).roundToInt()
                setMargins((8 * sf).roundToInt(), (8 * sf).roundToInt(), (8 * sf).roundToInt(), (8 * sf).roundToInt())
            }
            grid.addView(tv, lp)
        }
        addView(grid, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        resetGame()
    }

    fun resetGame() {
        cards.clear()
        cards.addAll(icons)
        cards.addAll(icons)
        cards.shuffle()
        revealed.fill(false)
        matched.fill(false)
        firstPick = -1
        moves = 0
        locked = false
        renderAll()
        onStatusChanged?.invoke(context.getString(R.string.qy_mem_start))
    }

    private fun onTapCard(i: Int) {
        if (locked || revealed[i] || matched[i]) return
        revealed[i] = true
        renderAll()
        if (firstPick == -1) {
            firstPick = i
            return
        }
        moves++
        val prev = firstPick
        firstPick = -1
        if (cards[prev] == cards[i]) {
            matched[prev] = true
            matched[i] = true
            renderAll()
            val pairs = matched.count { it } / 2
            val msg = if (pairs == 8) {
                context.getString(R.string.qy_mem_done, moves.toString())
            } else {
                context.getString(R.string.qy_mem_pairs, pairs.toString(), moves.toString())
            }
            onStatusChanged?.invoke(msg)
        } else {
            locked = true
            onStatusChanged?.invoke(context.getString(R.string.qy_mem_moves, moves.toString()))
            postDelayed({
                revealed[prev] = false
                revealed[i] = false
                locked = false
                renderAll()
            }, 650L)
        }
    }

    private fun renderAll() {
        for (i in 0 until 16) {
            val tv = buttons[i]
            val open = revealed[i] || matched[i]
            tv.text = if (open) cards[i] else "?"
            tv.setTextColor(if (open) 0xFFFFFFFF.toInt() else PanelFormat.ACCENT)
            tv.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(18f * sf)
                setColor(
                    when {
                        matched[i] -> 0xFF0E3D33.toInt()
                        revealed[i] -> PanelFormat.SURFACE_TOP
                        else -> PanelFormat.SURFACE
                    },
                )
                setStroke((2f * sf).roundToInt().coerceAtLeast(1), if (matched[i]) PanelFormat.TAB_ACTIVE_BG else PanelFormat.OUTLINE)
            }
        }
    }
}

// ------------------------------------------------------------------ 3. Tres en Raya

class TicTacToeView(context: Context) : LinearLayout(context) {

    private val sf = PanelScale.factor(context)
    private val cells = IntArray(9) // 0=empty, 1=X, 2=O
    private val btns = ArrayList<TextView>()
    private var vsAi = true
    private var turn = 1
    private var over = false
    private var scoreX = 0
    private var scoreO = 0
    private val modeBtn: TextView

    var onStatusChanged: ((String) -> Unit)? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER

        modeBtn = TextView(context).apply {
            setScaledTextSize(sf, 15.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(PanelFormat.TAB_ACTIVE_TEXT)
            setPadding((18 * sf).roundToInt(), (8 * sf).roundToInt(), (18 * sf).roundToInt(), (8 * sf).roundToInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(20f * sf)
                setColor(PanelFormat.TAB_ACTIVE_BG)
            }
            isClickable = true
            setOnClickListener {
                vsAi = !vsAi
                updateModeLabel()
                resetBoard()
            }
        }
        updateModeLabel()
        addView(modeBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (14 * sf).roundToInt()
        })

        val grid = GridLayout(context).apply {
            columnCount = 3
            rowCount = 3
        }
        val sz = (128 * sf).roundToInt().coerceIn(96, 200)
        for (i in 0 until 9) {
            val tv = TextView(context).apply {
                gravity = Gravity.CENTER
                setScaledTextSize(sf, 44f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                isClickable = true
                setOnClickListener { tapCell(i) }
            }
            btns.add(tv)
            grid.addView(
                tv,
                GridLayout.LayoutParams().apply {
                    width = sz
                    height = sz
                    setMargins((7 * sf).roundToInt(), (7 * sf).roundToInt(), (7 * sf).roundToInt(), (7 * sf).roundToInt())
                },
            )
        }
        addView(grid, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        resetBoard()
    }

    private fun updateModeLabel() {
        modeBtn.text = if (vsAi) context.getString(R.string.qy_ttt_vs_ai) else context.getString(R.string.qy_ttt_two)
    }

    fun resetBoard() {
        cells.fill(0)
        turn = 1
        over = false
        render()
        onStatusChanged?.invoke(context.getString(R.string.qy_ttt_turn, scoreX.toString(), scoreO.toString(), "✕"))
    }

    private fun tapCell(i: Int) {
        if (over || cells[i] != 0) return
        cells[i] = turn
        if (checkEnd()) return
        turn = if (turn == 1) 2 else 1
        render()
        if (vsAi && turn == 2) {
            postDelayed({ aiMove() }, 280L)
        } else {
            onStatusChanged?.invoke(context.getString(R.string.qy_ttt_turn, scoreX.toString(), scoreO.toString(), if (turn == 1) "✕" else "◯"))
        }
    }

    private fun aiMove() {
        if (over) return
        val pick = findWinningMove(2)
            ?: findWinningMove(1)
            ?: if (cells[4] == 0) 4 else cells.indices.filter { cells[it] == 0 }.randomOrNull()
        if (pick != null) {
            cells[pick] = 2
            if (!checkEnd()) {
                turn = 1
                render()
                onStatusChanged?.invoke(context.getString(R.string.qy_ttt_your_turn, scoreX.toString(), scoreO.toString()))
            }
        }
    }

    private fun findWinningMove(player: Int): Int? {
        for (i in 0..8) {
            if (cells[i] == 0) {
                cells[i] = player
                val wins = winner() == player
                cells[i] = 0
                if (wins) return i
            }
        }
        return null
    }

    private fun checkEnd(): Boolean {
        val w = winner()
        if (w != 0) {
            over = true
            if (w == 1) scoreX++ else scoreO++
            render()
            onStatusChanged?.invoke(context.getString(R.string.qy_ttt_win, if (w == 1) "✕" else "◯", scoreX.toString(), scoreO.toString()))
            return true
        }
        if (cells.none { it == 0 }) {
            over = true
            render()
            onStatusChanged?.invoke(context.getString(R.string.qy_ttt_draw, scoreX.toString(), scoreO.toString()))
            return true
        }
        return false
    }

    private fun winner(): Int {
        val lines = arrayOf(
            intArrayOf(0, 1, 2), intArrayOf(3, 4, 5), intArrayOf(6, 7, 8),
            intArrayOf(0, 3, 6), intArrayOf(1, 4, 7), intArrayOf(2, 5, 8),
            intArrayOf(0, 4, 8), intArrayOf(2, 4, 6),
        )
        for (l in lines) {
            val a = cells[l[0]]
            if (a != 0 && a == cells[l[1]] && a == cells[l[2]]) return a
        }
        return 0
    }

    private fun render() {
        for (i in 0..8) {
            val tv = btns[i]
            tv.text = when (cells[i]) {
                1 -> "✕"
                2 -> "◯"
                else -> ""
            }
            tv.setTextColor(if (cells[i] == 1) PanelFormat.ACCENT else PanelFormat.AMBER)
            tv.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(18f * sf)
                setColor(PanelFormat.SURFACE)
                setStroke((2f * sf).roundToInt().coerceAtLeast(1), PanelFormat.OUTLINE)
            }
        }
    }
}

// ------------------------------------------------------------------ 4. Coche Volador (Flappy C10)

class FlappyC10View(
    context: Context,
    private val settings: Settings,
) : View(context) {

    private data class Pipe(var x: Float, val gapY: Float, var passed: Boolean = false)

    private val sf = PanelScale.factor(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
    }

    private var active = false
    private var running = false
    private var dead = false
    private var carY = 0f
    private var carVy = 0f
    private var score = 0
    private var best = settings.gameFlappyBest
    private val pipes = ArrayList<Pipe>()
    private var lastMs = 0L

    var onStatusChanged: ((String) -> Unit)? = null

    fun setActive(on: Boolean) {
        active = on
        if (on) {
            lastMs = System.currentTimeMillis()
            postInvalidateOnAnimation()
        }
    }

    fun resetGame() {
        running = false
        dead = false
        score = 0
        pipes.clear()
        carY = height * 0.48f
        carVy = 0f
        onStatusChanged?.invoke(context.getString(R.string.qy_fly_start, best.toString()))
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (carY == 0f) carY = h * 0.48f
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            if (dead) {
                resetGame()
            }
            running = true
            carVy = -height * 0.52f
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = System.currentTimeMillis()
        val dt = if (lastMs > 0L) ((now - lastMs) / 1000f).coerceIn(0.004f, 0.045f) else 0.016f
        lastMs = now

        val carX = w * 0.25f
        val carR = min(w, h) * 0.042f
        val gapH = h * 0.34f
        val pipeW = w * 0.075f

        if (active && running && !dead) {
            carVy += h * 1.45f * dt
            carY += carVy * dt

            if (pipes.isEmpty() || w - pipes.last().x > w * 0.36f) {
                val gy = h * (0.26f + Random.nextFloat() * 0.46f)
                pipes.add(Pipe(w + pipeW, gy))
            }
            val it = pipes.iterator()
            while (it.hasNext()) {
                val p = it.next()
                p.x -= w * 0.28f * dt
                if (!p.passed && p.x + pipeW < carX) {
                    p.passed = true
                    score++
                    if (score > best) {
                        best = score
                        settings.gameFlappyBest = best
                    }
                    onStatusChanged?.invoke(context.getString(R.string.qy_fly_points, score.toString(), best.toString()))
                }
                if (carX + carR > p.x && carX - carR < p.x + pipeW) {
                    if (carY - carR < p.gapY - gapH * 0.5f || carY + carR > p.gapY + gapH * 0.5f) {
                        dead = true
                        onStatusChanged?.invoke(context.getString(R.string.qy_fly_crash, score.toString(), best.toString()))
                    }
                }
                if (p.x + pipeW < -20f) it.remove()
            }
            if (carY - carR < 0f || carY + carR > h) {
                dead = true
                onStatusChanged?.invoke(context.getString(R.string.qy_fly_end, score.toString()))
            }
        }

        // Fondo cielo nocturno
        paint.color = 0xFF0A1422.toInt()
        canvas.drawRect(0f, 0f, w, h, paint)

        // Postes de carga
        paint.color = 0xFF14B8A6.toInt()
        for (p in pipes) {
            val topEnd = p.gapY - gapH * 0.5f
            val botStart = p.gapY + gapH * 0.5f
            canvas.drawRoundRect(p.x, -12f, p.x + pipeW, topEnd, 14f, 14f, paint)
            canvas.drawRoundRect(p.x, botStart, p.x + pipeW, h + 12f, 14f, 14f, paint)
        }

        // C10 Verde Jade estilizado
        paint.color = PanelFormat.TAB_ACTIVE_BG
        canvas.drawRoundRect(carX - carR * 1.4f, carY - carR * 0.8f, carX + carR * 1.4f, carY + carR * 0.8f, carR * 0.5f, carR * 0.5f, paint)
        paint.color = 0xFF0B1F1B.toInt()
        canvas.drawRoundRect(carX - carR * 0.6f, carY - carR * 0.55f, carX + carR * 0.8f, carY + carR * 0.05f, carR * 0.25f, carR * 0.25f, paint)
        paint.color = 0xFFFFF1B8.toInt()
        canvas.drawCircle(carX + carR * 1.25f, carY + carR * 0.1f, carR * 0.22f, paint)

        if (!running || dead) {
            textPaint.textSize = 24f * sf
            canvas.drawText(
                if (dead) context.getString(R.string.qy_fly_again, score.toString()) else context.getString(R.string.qy_fly_tap),
                w * 0.5f,
                h * 0.20f,
                textPaint,
            )
        }

        if (active) postInvalidateOnAnimation()
    }
}

// ------------------------------------------------------------------ 5. Autonomía EV Runner (3 carriles)

class EvRangeRunnerView(
    context: Context,
    private val settings: Settings,
) : View(context) {

    private data class RoadItem(val lane: Int, var y: Float, val isBolt: Boolean)

    private val sf = PanelScale.factor(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
    }

    private var active = false
    private var lane = 1 // 0, 1, 2
    private var km = 0f
    private var batteryPct = 100f
    private var bestKm = settings.gameRangeBest
    private var dead = false
    private val items = ArrayList<RoadItem>()
    private var spawnTimer = 0f
    private var roadOffset = 0f
    private var lastMs = 0L

    var onStatusChanged: ((String) -> Unit)? = null

    fun setActive(on: Boolean) {
        active = on
        if (on) {
            lastMs = System.currentTimeMillis()
            postInvalidateOnAnimation()
        }
    }

    fun resetGame() {
        lane = 1
        km = 0f
        batteryPct = 100f
        dead = false
        items.clear()
        onStatusChanged?.invoke(context.getString(R.string.qy_run_start, bestKm.toString()))
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            if (dead) {
                resetGame()
                return true
            }
            val third = width / 3f
            lane = when {
                event.x < third -> 0
                event.x < third * 2f -> 1
                else -> 2
            }
            invalidate()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val now = System.currentTimeMillis()
        val dt = if (lastMs > 0L) ((now - lastMs) / 1000f).coerceIn(0.004f, 0.045f) else 0.016f
        lastMs = now

        val roadW = min(w * 0.56f, h * 0.95f)
        val roadL = (w - roadW) * 0.5f
        val laneW = roadW / 3f
        val carY = h * 0.78f
        val speed = h * (0.48f + min(0.35f, km * 0.002f))

        if (active && !dead) {
            roadOffset = (roadOffset + speed * dt) % 72f
            km += dt * 11f
            batteryPct -= dt * 3.8f
            spawnTimer += dt
            if (spawnTimer > 0.65f) {
                spawnTimer = 0f
                items.add(RoadItem(Random.nextInt(3), -40f, Random.nextFloat() < 0.45f))
            }
            val it = items.iterator()
            while (it.hasNext()) {
                val obj = it.next()
                obj.y += speed * dt
                if (obj.lane == lane && abs(obj.y - carY) < h * 0.085f) {
                    if (obj.isBolt) {
                        batteryPct = min(100f, batteryPct + 16f)
                    } else {
                        dead = true
                    }
                    it.remove()
                } else if (obj.y > h + 50f) {
                    it.remove()
                }
            }
            if (batteryPct <= 0f) dead = true
            val kmInt = km.roundToInt()
            if (kmInt > bestKm) {
                bestKm = kmInt
                settings.gameRangeBest = bestKm
            }
            onStatusChanged?.invoke(
                if (dead) context.getString(R.string.qy_run_end, kmInt.toString(), bestKm.toString())
                else context.getString(R.string.qy_run_live, batteryPct.roundToInt().toString(), kmInt.toString(), bestKm.toString()),
            )
        }

        // Asfalto
        paint.color = 0xFF0A0E14.toInt()
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.color = 0xFF1A222E.toInt()
        canvas.drawRect(roadL, 0f, roadL + roadW, h, paint)

        // Líneas de carril
        paint.color = 0x55FFFFFF
        paint.strokeWidth = 4f
        for (sep in 1..2) {
            val sx = roadL + laneW * sep
            var y = -72f + roadOffset
            while (y < h) {
                canvas.drawLine(sx, y, sx, y + 36f, paint)
                y += 72f
            }
        }

        // Rayos ⚡ y conos 🚧
        textPaint.textSize = 30f * sf
        for (obj in items) {
            val cx = roadL + laneW * (obj.lane + 0.5f)
            canvas.drawText(if (obj.isBolt) "⚡" else "🚧", cx, obj.y, textPaint)
        }

        // Coche C10
        val carX = roadL + laneW * (lane + 0.5f)
        val cw = laneW * 0.42f
        val ch = h * 0.13f
        paint.color = PanelFormat.TAB_ACTIVE_BG
        canvas.drawRoundRect(carX - cw * 0.5f, carY - ch * 0.5f, carX + cw * 0.5f, carY + ch * 0.5f, 18f, 18f, paint)
        paint.color = 0xFF06211A.toInt()
        canvas.drawRoundRect(carX - cw * 0.34f, carY - ch * 0.24f, carX + cw * 0.34f, carY + ch * 0.16f, 10f, 10f, paint)

        if (active) postInvalidateOnAnimation()
    }
}
