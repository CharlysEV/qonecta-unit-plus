package com.headqlink.unit.companion

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import com.headqlink.unit.companion.CompanionI18n.tr
import kotlin.math.roundToInt

/**
 * Pantalla horizontal **"🎮 Mando"** de Qonecta Companion:
 * 1. **Puente Bluetooth / USB-C**: si emparejas un mando físico al teléfono (Xbox, PS4/PS5, 8BitDo,
 *    Switch Pro…) reenvía todas sus pulsaciones y cruceta/stick en tiempo real al emulador del coche
 *    (soporte hasta 2 jugadores: M1 / M2), saltando el bloqueo HID del coche.
 * 2. **Mando táctil inalámbrico**: cruceta multitáctil + L/R + Y/X/B/A + SELECT/START con vibración
 *    háptica para jugar sin cables desde el asiento.
 */
class CompanionGamepadActivity : Activity() {

    private companion object {
        val BG: Int get() = CompanionLook.c.bg
        val SURFACE: Int get() = CompanionLook.c.surface
        val SURFACE_HI: Int get() = CompanionLook.c.surfaceTop
        val OUTLINE: Int get() = CompanionLook.c.outline
        val ACCENT: Int get() = CompanionLook.c.accent
        val ON_ACCENT: Int get() = CompanionLook.c.onAccent
        val TEXT: Int get() = CompanionLook.c.text
        val DIM: Int get() = CompanionLook.c.dim
        val OK: Int get() = CompanionLook.c.ok
        val WARN: Int get() = CompanionLook.c.warn

        // Mismos índices ordinales exactos que RetroPad.Btn (0..15)
        const val BIT_UP = 1 shl 0
        const val BIT_DOWN = 1 shl 1
        const val BIT_LEFT = 1 shl 2
        const val BIT_RIGHT = 1 shl 3
        const val BIT_A = 1 shl 4
        const val BIT_B = 1 shl 5
        const val BIT_C = 1 shl 6
        const val BIT_X = 1 shl 7
        const val BIT_Y = 1 shl 8
        const val BIT_Z = 1 shl 9
        const val BIT_START = 1 shl 10
        const val BIT_SELECT = 1 shl 11
        const val BIT_L = 1 shl 12
        const val BIT_R = 1 shl 13
    }

    private lateinit var connStatusTv: TextView
    private lateinit var physicalBadgeTv: TextView
    private lateinit var playerToggleBtn: TextView

    private var touchPlayer = 0
    private var touchDpadMask = 0
    private var touchButtonsMask = 0
    private var lastTouchSentMask = 0

    // Hasta 2 mandos físicos emparejados al móvil (clave InputDevice.descriptor o id:<devId>)
    private val hwSlotOrder = ArrayList<String>(2)
    private val hwButtonMask = IntArray(2)
    private val hwAxisMask = IntArray(2)
    private val hwLastSentMask = IntArray(2)
    private val hwNames = arrayOf("", "")

    private val mainHandler = Handler(Looper.getMainLooper())
    private var inputManager: InputManager? = null

    private val stateListener: (BridgeState.Snapshot) -> Unit = {
        mainHandler.post { updateHeaderBadges() }
    }

    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            mainHandler.post { updateHeaderBadges() }
        }

        override fun onInputDeviceRemoved(deviceId: Int) {
            mainHandler.post {
                val prefix = "id:$deviceId"
                for (idx in hwSlotOrder.indices) {
                    if (hwSlotOrder[idx] == prefix) {
                        hwButtonMask[idx] = 0
                        hwAxisMask[idx] = 0
                        flushHardwarePlayer(idx, force = true)
                    }
                }
                updateHeaderBadges()
            }
        }

        override fun onInputDeviceChanged(deviceId: Int) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CompanionLook.applyTheme(this)
        super.onCreate(savedInstanceState)
        CompanionLook.applyBars(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val dp = resources.displayMetrics.density
        fun u(v: Int): Int = (v * dp).roundToInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(u(14), u(10), u(14), u(12))
        }

        // Barra superior: conexión + mando Bluetooth físico + selector J1/J2 + Cerrar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        connStatusTv = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(u(10), u(5), u(10), u(5))
        }
        topBar.addView(connStatusTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(8)
        })

        physicalBadgeTv = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(DIM)
            setPadding(u(10), u(5), u(10), u(5))
            background = roundBg(SURFACE_HI, u(14), OUTLINE)
        }
        topBar.addView(physicalBadgeTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = u(8)
        })

        playerToggleBtn = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(u(12), u(6), u(12), u(6))
            isClickable = true
            setOnClickListener {
                // Liberar jugador anterior antes de cambiar
                sendCombinedPlayer(touchPlayer, 0, active = true)
                touchPlayer = if (touchPlayer == 0) 1 else 0
                refreshPlayerButton()
                sendCombinedPlayer(touchPlayer, currentTouchMask(), active = true)
            }
        }
        refreshPlayerButton()
        topBar.addView(playerToggleBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(8)
        })

        val closeBtn = TextView(this).apply {
            text = "✕"
            gravity = Gravity.CENTER
            setTextColor(TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(u(12), u(5), u(12), u(5))
            background = roundBg(SURFACE_HI, u(14), OUTLINE)
            isClickable = true
            setOnClickListener { finish() }
        }
        topBar.addView(closeBtn)
        root.addView(topBar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(8)
        })

        // Zona central de mando: D-Pad (izq) | SELECT / START (centro) | L / R + Y / X / B / A (der)
        val deck = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dpadCol = FrameLayout(this)
        val dpadView = TouchDpadView(this) { newDpadMask ->
            if (newDpadMask != touchDpadMask) {
                touchDpadMask = newDpadMask
                sendCombinedPlayer(touchPlayer, currentTouchMask(), active = true)
            }
        }
        dpadCol.addView(dpadView, FrameLayout.LayoutParams(u(210), u(210), Gravity.CENTER))
        deck.addView(dpadCol, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.15f))

        val midCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        midCol.addView(
            touchButton("SELECT", BIT_SELECT, wide = true),
            LinearLayout.LayoutParams(u(108), u(42)).apply { bottomMargin = u(12) },
        )
        midCol.addView(
            touchButton("START", BIT_START, wide = true),
            LinearLayout.LayoutParams(u(108), u(42)).apply { bottomMargin = u(12) },
        )
        val hintTv = TextView(this).apply {
            text = tr(
                "Conecta un mando Xbox/PS\nal móvil por BT para usarlo aquí",
                "Pair an Xbox/PS controller\nto your phone via BT",
                "Xbox/PS-Controller per BT\nmit dem Handy koppeln",
                "Emparelha comando Xbox/PS\npor BT ao telemóvel",
            )
            gravity = Gravity.CENTER
            setTextColor(DIM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        }
        midCol.addView(hintTv)
        deck.addView(midCol, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 0.8f))

        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val lrRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        lrRow.addView(
            touchButton("L", BIT_L, wide = true),
            LinearLayout.LayoutParams(u(94), u(38)).apply { marginEnd = u(14) },
        )
        lrRow.addView(
            touchButton("R", BIT_R, wide = true),
            LinearLayout.LayoutParams(u(94), u(38)),
        )
        rightCol.addView(lrRow, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(12)
        })

        // Cruceta de acción Y (arriba), X (izq) + B (der), A (abajo)
        val rowTop = LinearLayout(this).apply { gravity = Gravity.CENTER }
        rowTop.addView(touchButton("Y", BIT_Y), LinearLayout.LayoutParams(u(66), u(58)))
        rightCol.addView(rowTop, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(4)
        })

        val rowMid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rowMid.addView(touchButton("X", BIT_X), LinearLayout.LayoutParams(u(66), u(58)).apply { marginEnd = u(54) })
        rowMid.addView(touchButton("B", BIT_B, accent = true), LinearLayout.LayoutParams(u(66), u(58)))
        rightCol.addView(rowMid, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(4)
        })

        val rowBot = LinearLayout(this).apply { gravity = Gravity.CENTER }
        rowBot.addView(touchButton("A", BIT_A, accent = true), LinearLayout.LayoutParams(u(66), u(58)))
        rightCol.addView(rowBot)

        deck.addView(rightCol, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1.25f))
        root.addView(deck, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        updateHeaderBadges()
    }

    override fun onResume() {
        super.onResume()
        BridgeState.addListener(stateListener)
        val im = getSystemService(Context.INPUT_SERVICE) as? InputManager
        inputManager = im
        im?.registerInputDeviceListener(inputListener, mainHandler)
        updateHeaderBadges()
        // Anuncia presencia activa al coche para que oculte táctil si hay mando BT conectado
        sendCombinedPlayer(0, hwButtonMask[0] or hwAxisMask[0] or (if (touchPlayer == 0) currentTouchMask() else 0), active = true)
    }

    override fun onPause() {
        BridgeState.removeListener(stateListener)
        inputManager?.unregisterInputDeviceListener(inputListener)
        inputManager = null
        releaseAllAndNotifyCar()
        super.onPause()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val dev = event.device
        val src = dev?.sources ?: 0
        val isGamepad = (src and (InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK)) != 0
        if (!isGamepad) return super.dispatchKeyEvent(event)
        val bit = mapKeyCodeToBit(event.keyCode)
        if (bit == 0) {
            return if (event.keyCode == KeyEvent.KEYCODE_BACK) true else super.dispatchKeyEvent(event)
        }
        val slot = slotForDevice(dev)
        if (slot < 0) return true
        val down = event.action == KeyEvent.ACTION_DOWN
        val up = event.action == KeyEvent.ACTION_UP
        if (down) hwButtonMask[slot] = hwButtonMask[slot] or bit
        else if (up) hwButtonMask[slot] = hwButtonMask[slot] and bit.inv()
        flushHardwarePlayer(slot, force = false)
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if ((event.source and (InputDevice.SOURCE_JOYSTICK or InputDevice.SOURCE_DPAD)) == 0) {
            return super.dispatchGenericMotionEvent(event)
        }
        val dev = event.device
        val isGamepad = dev != null && (dev.sources and (InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK)) != 0
        if (!isGamepad) return super.dispatchGenericMotionEvent(event)
        val slot = slotForDevice(dev)
        if (slot < 0) return true

        var x = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        var y = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        if (kotlin.math.abs(x) < 0.45f && kotlin.math.abs(y) < 0.45f) {
            x = event.getAxisValue(MotionEvent.AXIS_X)
            y = event.getAxisValue(MotionEvent.AXIS_Y)
        }
        var ax = 0
        if (x < -0.45f) ax = ax or BIT_LEFT else if (x > 0.45f) ax = ax or BIT_RIGHT
        if (y < -0.45f) ax = ax or BIT_UP else if (y > 0.45f) ax = ax or BIT_DOWN

        // Gatillos analógicos L2 / R2 si los hay (para L/R alternativos si se usan)
        hwAxisMask[slot] = ax
        flushHardwarePlayer(slot, force = false)
        return true
    }

    private fun slotForDevice(dev: InputDevice?): Int {
        if (dev == null) return 0
        val key = dev.descriptor?.takeIf { it.isNotBlank() } ?: "id:${dev.id}"
        val idx = hwSlotOrder.indexOf(key)
        if (idx in 0..1) {
            if (hwNames[idx].isBlank()) {
                hwNames[idx] = dev.name ?: "Mando BT"
                updateHeaderBadges()
            }
            return idx
        }
        if (hwSlotOrder.size >= 2) return -1
        hwSlotOrder.add(key)
        val newSlot = hwSlotOrder.size - 1
        hwNames[newSlot] = dev.name ?: "Mando BT"
        updateHeaderBadges()
        return newSlot
    }

    private fun flushHardwarePlayer(slot: Int, force: Boolean) {
        val touchAdd = if (slot == touchPlayer) currentTouchMask() else 0
        val mask = hwButtonMask[slot] or hwAxisMask[slot] or touchAdd
        if (!force && mask == hwLastSentMask[slot]) return
        hwLastSentMask[slot] = mask
        val devName = hwNames[slot].ifBlank { detectedFirstGamepadName() }
        BridgeService.sendEmuPad(slot, mask, active = true, deviceName = devName)
    }

    private fun sendCombinedPlayer(player: Int, touchMask: Int, active: Boolean) {
        val hwMask = if (player in 0..1) hwButtonMask[player] or hwAxisMask[player] else 0
        val combined = touchMask or hwMask
        lastTouchSentMask = touchMask
        val devName = if (player in 0..1) hwNames[player].ifBlank { detectedFirstGamepadName() } else ""
        BridgeService.sendEmuPad(player, combined, active = active, deviceName = devName)
    }

    private fun currentTouchMask(): Int = touchDpadMask or touchButtonsMask

    private fun releaseAllAndNotifyCar() {
        touchDpadMask = 0
        touchButtonsMask = 0
        hwButtonMask[0] = 0
        hwAxisMask[0] = 0
        hwButtonMask[1] = 0
        hwAxisMask[1] = 0
        BridgeService.sendEmuPad(0, 0, active = false, deviceName = "")
        BridgeService.sendEmuPad(1, 0, active = false, deviceName = "")
    }

    private fun mapKeyCodeToBit(code: Int): Int = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> BIT_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> BIT_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> BIT_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> BIT_RIGHT
        KeyEvent.KEYCODE_BUTTON_A -> BIT_A
        KeyEvent.KEYCODE_BUTTON_B -> BIT_B
        KeyEvent.KEYCODE_BUTTON_C -> BIT_C
        KeyEvent.KEYCODE_BUTTON_X -> BIT_X
        KeyEvent.KEYCODE_BUTTON_Y -> BIT_Y
        KeyEvent.KEYCODE_BUTTON_Z -> BIT_Z
        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> BIT_START
        KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BACK -> BIT_SELECT
        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_L2 -> BIT_L
        KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_R2 -> BIT_R
        else -> 0
    }

    private fun detectedFirstGamepadName(): String {
        val im = inputManager ?: (getSystemService(Context.INPUT_SERVICE) as? InputManager) ?: return ""
        for (id in im.getInputDeviceIds()) {
            val d = im.getInputDevice(id) ?: continue
            if ((d.sources and (InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK)) != 0) {
                return d.name?.take(32).orEmpty()
            }
        }
        return ""
    }

    private fun updateHeaderBadges() {
        val s = BridgeState.current
        val connected = s.phase == BridgeState.Phase.CONNECTED
        connStatusTv.text = if (connected) {
            "🟢 ${s.carName.ifBlank { "C10" }} · ${s.transport.ifBlank { "Wi-Fi/BT" }}"
        } else {
            tr("🟠 Sin enlace con el coche", "🟠 Not connected to car", "🟠 Nicht verbunden", "🟠 Non connesso all'auto", "🟠 Sem ligação ao carro")
        }
        connStatusTv.setTextColor(if (connected) OK else WARN)
        connStatusTv.background = roundBg(SURFACE_HI, (14 * resources.displayMetrics.density).roundToInt(), if (connected) OK else WARN)

        val padName = hwNames.firstOrNull { it.isNotBlank() }.orEmpty().ifBlank { detectedFirstGamepadName() }
        physicalBadgeTv.text = if (padName.isNotBlank()) {
            "🎮 $padName"
        } else {
            tr("👆 Mando táctil (conecta Xbox/PS por BT al móvil)", "👆 Touch pad (pair Xbox/PS to phone)", "👆 Touchpad (Xbox/PS per BT koppeln)", "👆 Touchpad (associa Xbox/PS al telefono)", "👆 Comando tátil (liga Xbox/PS ao telemóvel)")
        }
        physicalBadgeTv.setTextColor(if (padName.isNotBlank()) ACCENT else DIM)
    }

    private fun refreshPlayerButton() {
        playerToggleBtn.text = if (touchPlayer == 0) "J1" else "J2"
        playerToggleBtn.setTextColor(ON_ACCENT)
        playerToggleBtn.background = roundBg(ACCENT, (14 * resources.displayMetrics.density).roundToInt(), 0)
    }

    private fun touchButton(label: String, bit: Int, wide: Boolean = false, accent: Boolean = false): TextView {
        val dp = resources.displayMetrics.density
        val r = (if (wide) 14 else 30) * dp
        val normalFill = if (accent) CompanionLook.c.accentSoft else SURFACE_HI
        val stroke = if (accent) ACCENT else OUTLINE
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (wide) 12.5f else 17f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = roundBg(normalFill, r.roundToInt(), stroke)
            isClickable = true
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                        if ((touchButtonsMask and bit) == 0) {
                            touchButtonsMask = touchButtonsMask or bit
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            v.background = roundBg(ACCENT, r.roundToInt(), 0)
                            (v as TextView).setTextColor(ON_ACCENT)
                            sendCombinedPlayer(touchPlayer, currentTouchMask(), active = true)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP -> {
                        if ((touchButtonsMask and bit) != 0) {
                            touchButtonsMask = touchButtonsMask and bit.inv()
                            v.background = roundBg(normalFill, r.roundToInt(), stroke)
                            (v as TextView).setTextColor(TEXT)
                            sendCombinedPlayer(touchPlayer, currentTouchMask(), active = true)
                        }
                        true
                    }
                    else -> true
                }
            }
        }
    }

    private fun roundBg(fill: Int, radiusPx: Int, strokeColor: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx.toFloat()
        setColor(fill)
        if (strokeColor != 0) setStroke((resources.displayMetrics.density).roundToInt().coerceAtLeast(1), strokeColor)
    }

    private class TouchDpadView(
        context: Context,
        private val onMaskChanged: (Int) -> Unit,
    ) : View(context) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = OUTLINE
            style = Paint.Style.STROKE
            strokeWidth = context.resources.displayMetrics.density * 2f
        }
        private val dirPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val box = RectF()
        private var currentMask = 0

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = (kotlin.math.min(w, h) / 2f) - strokePaint.strokeWidth
            canvas.drawCircle(cx, cy, r, bgPaint)
            canvas.drawCircle(cx, cy, r, strokePaint)

            val arm = r * 0.32f
            fun drawArm(active: Boolean, l: Float, t: Float, ri: Float, b: Float) {
                dirPaint.color = if (active) ACCENT else SURFACE_HI
                box.set(l, t, ri, b)
                canvas.drawRoundRect(box, arm * 0.35f, arm * 0.35f, dirPaint)
            }
            drawArm((currentMask and BIT_UP) != 0, cx - arm * 0.6f, cy - r * 0.85f, cx + arm * 0.6f, cy - arm * 0.3f)
            drawArm((currentMask and BIT_DOWN) != 0, cx - arm * 0.6f, cy + arm * 0.3f, cx + arm * 0.6f, cy + r * 0.85f)
            drawArm((currentMask and BIT_LEFT) != 0, cx - r * 0.85f, cy - arm * 0.6f, cx - arm * 0.3f, cy + arm * 0.6f)
            drawArm((currentMask and BIT_RIGHT) != 0, cx + arm * 0.3f, cy - arm * 0.6f, cx + r * 0.85f, cy + arm * 0.6f)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val nx = (event.x - width / 2f) / (width / 2f)
                    val ny = (event.y - height / 2f) / (height / 2f)
                    var next = 0
                    if (nx < -0.26f) next = next or BIT_LEFT else if (nx > 0.26f) next = next or BIT_RIGHT
                    if (ny < -0.26f) next = next or BIT_UP else if (ny > 0.26f) next = next or BIT_DOWN
                    if (next != currentMask) {
                        if (next != 0) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        currentMask = next
                        invalidate()
                        onMaskChanged(next)
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (currentMask != 0) {
                        currentMask = 0
                        invalidate()
                        onMaskChanged(0)
                    }
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
