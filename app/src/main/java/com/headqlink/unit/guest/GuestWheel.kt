package com.headqlink.unit.guest

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * The car's steering wheel as the wheel of a game, only with the car in P: Unit+ reads the angle the car already gives and the game
 * receives it as a gamepad of its own ([GuestPad], in the game's process). Nothing is ever sent to the car.
 */
internal class GuestWheel(context: Context, private val steer: (Float) -> Unit, private val say: (State) -> Unit) {
    enum class State { READY, NOT_PARKED, NO_ANGLE }

    private val app = context.applicationContext
    private val thread = HandlerThread("qu-wheel").apply { start() }
    private val handler = Handler(thread.looper)
    private var told: State? = null
    private var smooth = 0f
    private var missing = 0
    private var gone = false

    private val read = object : Runnable {
        override fun run() {
            if (gone) return
            val wheel = SafeLeapBatteryProbe.wheelNow(app)
            val state = when {
                wheel == null || wheel.first.isNaN() -> if (++missing < 80) null else State.NO_ANGLE
                wheel.second != 0 -> State.NOT_PARKED
                else -> { missing = 0; State.READY }
            }
            if (state != null && state != told) {
                told = state
                Log.i(GuestStore.TAG, "wheel: $state ${wheel?.first} gear ${wheel?.second}")
                handler.post { say(state) }
            }
            smooth = if (state == State.READY) smooth + (axis(wheel!!.first.toFloat()) - smooth) * 0.6f else 0f
            steer(if (abs(smooth) < 0.004f) 0f else smooth)
            handler.postDelayed(this, EVERY_MS)
        }
    }

    init {
        SafeLeapBatteryProbe.acquire(app)
        handler.post(read)
    }

    fun stop() {
        handler.post {
            gone = true
            steer(0f)
            SafeLeapBatteryProbe.release()
            thread.quitSafely()
        }
    }

    companion object {
        private const val EVERY_MS = 25L
        /** Degrees of the wheel for a full turn in the game: a quarter of a turn, comfortable while parked. */
        private const val FULL = 100f
        private const val DEAD = 2.5f

        /** Pure: from degrees of the wheel to -1..1, with a little play in the middle and a softer start. */
        fun axis(degrees: Float): Float {
            if (degrees.isNaN()) return 0f
            val a = ((abs(degrees) - DEAD) / (FULL - DEAD)).coerceIn(0f, 1f)
            return (if (degrees < 0) -1f else 1f) * (0.75f * a + 0.25f * a * a)
        }
    }
}

/** In the game's process: a gamepad that only has a wheel, through the door SDL itself leaves for Android's. */
internal object GuestPad {
    private const val ID = 0x5157
    private const val SDL = "org.libsdl.app.SDLControllerManager"
    private var joy: java.lang.reflect.Method? = null
    private var tried = false
    private var last = 0f
    private var side = 0

    fun steer(value: Float) {
        if (!plugged()) return
        if (value == last) return
        last = value
        val now = if (abs(value) < 0.13f) 0 else if (value < 0) -1 else 1
        // The game listens to the last thing used, touch or gamepad, near the centre: a push of a lever nobody uses says it is this one.
        if (now != side) { side = now; send(3, 1f); send(3, 0f) }
        send(0, value)
        // The hands are on the wheel: it also steps on it. Said again now and then, as a race that has just begun did not hear it, and only
        // when the wheel moves: in the menus, where nobody turns it, nothing wanders.
        val t = android.os.SystemClock.uptimeMillis()
        if (abs(value - pressedAt) > 0.03f && t - pressed > 400) {
            pressed = t; pressedAt = value; gas = !gas
            send(1, if (gas) -1f else -0.985f)
        }
    }
    private var pressed = 0L
    private var pressedAt = 0f
    private var gas = false

    private fun send(axis: Int, value: Float) = runCatching { joy?.invoke(null, ID, axis, value) }.onFailure { Log.w(GuestStore.TAG, "wheel: $it") }

    private fun plugged(): Boolean {
        if (joy != null) return true
        val screen = GuestInput.top() ?: return false
        if (tried) return false
        tried = true
        return runCatching {
            val sdl = Class.forName(SDL, true, screen.javaClass.classLoader)
            val add = sdl.methods.first { it.name == "nativeAddJoystick" }
            // (id, name, description, vendor, product, is accelerometer, buttons, axes, hats, balls), with what each version of SDL adds or takes away.
            var whole = 0; var words = 0
            val args = add.parameterTypes.map { t ->
                when (t) {
                    String::class.java -> if (words++ == 0) "Qonecta wheel" else "qonecta-wheel"
                    java.lang.Boolean.TYPE -> false
                    else -> when (whole++) { 0 -> ID; 4 -> 4; else -> 0 }
                }
            }
            val got = add.invoke(null, *args.toTypedArray())
            joy = sdl.methods.first { it.name == "onNativeJoy" && it.parameterTypes.size == 3 }
            Log.i(GuestStore.TAG, "wheel: plugged into ${screen.packageName}: $got")
            true
        }.onFailure { Log.w(GuestStore.TAG, "wheel: this game takes no gamepad: $it") }.getOrDefault(false)
    }

    /** Games made with SDL that are driven with a wheel. */
    val GAMES = setOf("org.supertuxkart.stk")
}
