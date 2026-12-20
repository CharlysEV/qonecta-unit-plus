package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.InterfaceStyle

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import com.headqlink.unit.extended.emu.EmuConsole
import com.headqlink.unit.extended.emu.EmuConsoleView
import kotlin.math.roundToInt
import com.headqlink.unit.extended.PanelLook

/**
 * Sala de **Juegos** offline (solo en parado) de **Qonecta Unit+**:
 * - 🕹️ **NES** (Nestopia) · **Master System** (Gearsystem) · **Mega Drive** (ClownMDEmu) · **SNES** (bsnes), leyendo ROMs del usuario por USB SAF
 * - 🐠 **Acuario** · ⚡ **2048 EV** · 🧠 **Memoria C10** · ❌⭕ **Tres en Raya** · 🚗 **Coche Volador** · 🔋 **Autonomía EV**
 *
 * Todos los bucles de animación y núcleos emuladores se detienen/pausan automáticamente en [onHidden] / [destroy].
 */
class PlusGamesView(
    context: Context,
    settings: Settings,
    onPickEmuRomFolder: ((Uri?) -> Unit) -> Unit = { it(null) },
    private val onFullscreenChanged: (Boolean) -> Unit = {},
) : LinearLayout(context) {

    enum class GameKind { NES, SMS, MD, SNES, AQUARIUM, G2048, MEMORY, TTT, FLAPPY, RUNNER }

    private val sf = PanelScale.factor(context)
    private val pills = LinkedHashMap<GameKind, TextView>()
    private val actionBtn: TextView
    private val statusTv: TextView
    private val stage: FrameLayout
    private val movingGuard: LinearLayout

    private val emuView: EmuConsoleView
    private val aquarium: AquariumGameView
    private val g2048: Game2048View
    private val memory: MemoryC10View
    private val ttt: TicTacToeView
    private val flappy: FlappyC10View
    private val runner: EvRangeRunnerView

    private var currentGame = GameKind.AQUARIUM
    private var hostVisible = false
    private var passengerOverride = false

    init {
        orientation = VERTICAL
        setBackgroundColor(PanelFormat.BG)
        setPadding(u(16), u(12), u(16), u(14))
        isClickable = true

        // Cabecera con las 3 consolas + 6 minijuegos + botón acción
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val specs = listOf(
            GameKind.NES to "🕹️ NES",
            GameKind.SMS to "🕹️ Master System",
            GameKind.MD to "🕹️ Mega Drive",
            GameKind.SNES to "🕹️ SNES",
            GameKind.AQUARIUM to "🐠 ${context.getString(R.string.qu_plus_game_aquarium)}",
            GameKind.G2048 to "⚡ 2048 EV",
            GameKind.MEMORY to "🧠 ${context.getString(R.string.qu_plus_game_memory)}",
            GameKind.TTT to "✕◯ ${context.getString(R.string.qu_plus_game_ttt)}",
            GameKind.FLAPPY to "🚗 ${context.getString(R.string.qu_plus_game_flappy)}",
            GameKind.RUNNER to "🔋 ${context.getString(R.string.qu_plus_game_runner)}",
        )
        for ((kind, label) in specs) {
            val pill = TextView(context).apply {
                text = InterfaceStyle.label(label)
                setScaledTextSize(sf, 15.5f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setPadding(u(16), u(9), u(16), u(9))
                isClickable = true
                setOnClickListener { selectGame(kind) }
            }
            pills[kind] = pill
            row.addView(pill, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = u(8)
            })
        }
        scroll.addView(row)
        topBar.addView(scroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = u(10) })

        actionBtn = TextView(context).apply {
            text = context.getString(R.string.qy_add_fish)
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 15f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(16), u(9), u(16), u(9))
            isClickable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(18).toFloat())
                setColor(PanelFormat.SURFACE_HI)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.EDGE)
            }
            setOnClickListener { onActionButton() }
        }
        topBar.addView(actionBtn)
        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(8) })

        statusTv = TextView(context).apply {
            setTextColor(PanelFormat.ACCENT)
            setScaledTextSize(sf, 15f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            text = context.getString(R.string.qy_aq_hint)
        }
        addView(statusTv, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = u(8) })

        stage = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(18).toFloat())
                setColor(PanelFormat.SURFACE)
                setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
            }
            clipToOutline = true
        }

        val match = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        emuView = EmuConsoleView(
            context = context,
            settings = settings,
            onPickRomFolder = onPickEmuRomFolder,
            onFullscreenChanged = { enter ->
                topBar.visibility = if (enter) View.GONE else View.VISIBLE
                statusTv.visibility = if (enter) View.GONE else View.VISIBLE
                setPadding(if (enter) 0 else u(16), if (enter) 0 else u(12), if (enter) 0 else u(16), if (enter) 0 else u(14))
                onFullscreenChanged(enter)
            },
            onStatusText = { msg ->
                if (isEmuKind(currentGame)) statusTv.text = msg
            },
        )
        aquarium = AquariumGameView(context).apply { onStatusChanged = { if (currentGame == GameKind.AQUARIUM) statusTv.text = it } }
        g2048 = Game2048View(context, settings).apply { onStatusChanged = { if (currentGame == GameKind.G2048) statusTv.text = it } }
        memory = MemoryC10View(context).apply { onStatusChanged = { if (currentGame == GameKind.MEMORY) statusTv.text = it } }
        ttt = TicTacToeView(context).apply { onStatusChanged = { if (currentGame == GameKind.TTT) statusTv.text = it } }
        flappy = FlappyC10View(context, settings).apply { onStatusChanged = { if (currentGame == GameKind.FLAPPY) statusTv.text = it } }
        runner = EvRangeRunnerView(context, settings).apply { onStatusChanged = { if (currentGame == GameKind.RUNNER) statusTv.text = it } }

        stage.addView(emuView, match)
        stage.addView(aquarium, match)
        stage.addView(g2048, match)
        stage.addView(memory, match)
        stage.addView(ttt, match)
        stage.addView(flappy, match)
        stage.addView(runner, match)

        // Capa de seguridad si el vehículo está en movimiento (con botón "Soy copiloto")
        movingGuard = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(if (PanelFormat.isNight) 0xEE0A0E14.toInt() else 0xEEF2F6FA.toInt())
            visibility = View.GONE
            isClickable = true
        }
        movingGuard.addView(
            TextView(context).apply {
                text = "🅿️ ${context.getString(R.string.qu_plus_games_parked_title)}"
                setTextColor(PanelFormat.AMBER)
                setScaledTextSize(sf, 24f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
            },
        )
        movingGuard.addView(
            TextView(context).apply {
                text = context.getString(R.string.qu_plus_games_parked_desc)
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 16f)
                gravity = Gravity.CENTER
                setPadding(u(24), u(10), u(24), u(20))
            },
        )
        movingGuard.addView(
            TextView(context).apply {
                text = context.getString(R.string.qu_plus_passenger_ok)
                setTextColor(PanelFormat.TAB_ACTIVE_TEXT)
                setScaledTextSize(sf, 16f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
                setPadding(u(24), u(12), u(24), u(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = PanelLook.corner(u(22).toFloat())
                    setColor(PanelFormat.TAB_ACTIVE_BG)
                }
                isClickable = true
                setOnClickListener {
                    passengerOverride = true
                    movingGuard.visibility = View.GONE
                    syncLoops()
                }
            },
        )
        stage.addView(movingGuard, match)

        addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        applySelection()
    }

    fun bindTelemetry(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        val blocked = snap.isMoving && !snap.isDemo && !passengerOverride
        movingGuard.visibility = if (blocked) View.VISIBLE else View.GONE
        if (!snap.isMoving) passengerOverride = false
        syncLoops()
    }

    fun onShown() {
        hostVisible = true
        syncLoops()
    }

    fun onHidden() {
        hostVisible = false
        syncLoops()
    }

    fun destroy() {
        hostVisible = false
        emuView.destroy()
        syncLoops()
    }

    fun handleBack(): Boolean {
        if (isEmuKind(currentGame)) {
            return emuView.handleBack()
        }
        return false
    }

    fun selectGame(kind: GameKind) {
        currentGame = kind
        when (kind) {
            GameKind.NES -> emuView.selectConsole(EmuConsole.NES)
            GameKind.SMS -> emuView.selectConsole(EmuConsole.SMS)
            GameKind.MD -> emuView.selectConsole(EmuConsole.MD)
            GameKind.SNES -> emuView.selectConsole(EmuConsole.SNES)
            else -> emuView.setExternallyPaused(true)
        }
        applySelection()
        syncLoops()
        if (!isEmuKind(kind)) {
            statusTv.text = when (kind) {
                GameKind.AQUARIUM -> context.getString(R.string.qy_aq_hint)
                GameKind.G2048 -> context.getString(R.string.qy_g2048_hint)
                GameKind.MEMORY -> context.getString(R.string.qy_mem_hint)
                GameKind.TTT -> context.getString(R.string.qy_ttt_hint)
                GameKind.FLAPPY -> context.getString(R.string.qy_fly_hint)
                GameKind.RUNNER -> context.getString(R.string.qy_run_hint)
                else -> ""
            }
        }
    }

    private fun onActionButton() {
        when (currentGame) {
            GameKind.NES, GameKind.SMS, GameKind.MD, GameKind.SNES -> {
                if (emuView.isPlaying()) emuView.stopGame()
                else emuView.selectConsole(consoleFor(currentGame))
            }
            GameKind.AQUARIUM -> aquarium.addExtraFish()
            GameKind.G2048 -> g2048.resetGame()
            GameKind.MEMORY -> memory.resetGame()
            GameKind.TTT -> ttt.resetBoard()
            GameKind.FLAPPY -> flappy.resetGame()
            GameKind.RUNNER -> runner.resetGame()
        }
    }

    private fun applySelection() {
        for ((k, pill) in pills) {
            val active = k == currentGame
            pill.setTextColor(if (active) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.DIM)
            pill.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(20).toFloat())
                if (active) setColor(PanelFormat.TAB_ACTIVE_BG)
                else {
                    setColor(com.headqlink.unit.extended.PanelTheme.inactiveTabBg())
                    setStroke(u(1).coerceAtLeast(1), PanelFormat.OUTLINE)
                }
            }
        }
        val isEmu = isEmuKind(currentGame)
        emuView.visibility = if (isEmu) View.VISIBLE else View.GONE
        aquarium.visibility = if (currentGame == GameKind.AQUARIUM) View.VISIBLE else View.GONE
        g2048.visibility = if (currentGame == GameKind.G2048) View.VISIBLE else View.GONE
        memory.visibility = if (currentGame == GameKind.MEMORY) View.VISIBLE else View.GONE
        ttt.visibility = if (currentGame == GameKind.TTT) View.VISIBLE else View.GONE
        flappy.visibility = if (currentGame == GameKind.FLAPPY) View.VISIBLE else View.GONE
        runner.visibility = if (currentGame == GameKind.RUNNER) View.VISIBLE else View.GONE

        actionBtn.visibility = if (isEmu) View.GONE else View.VISIBLE
        actionBtn.text = if (currentGame == GameKind.AQUARIUM) {
            "＋ ${context.getString(R.string.qu_plus_game_add_fish)}"
        } else {
            "↻ ${context.getString(R.string.qu_plus_game_restart)}"
        }
    }

    private fun syncLoops() {
        val run = hostVisible && movingGuard.visibility != View.VISIBLE
        val onEmu = run && isEmuKind(currentGame)
        emuView.setExternallyPaused(!onEmu)
        aquarium.setActive(run && currentGame == GameKind.AQUARIUM)
        flappy.setActive(run && currentGame == GameKind.FLAPPY)
        runner.setActive(run && currentGame == GameKind.RUNNER)
    }

    private fun isEmuKind(kind: GameKind): Boolean =
        kind == GameKind.NES || kind == GameKind.SMS || kind == GameKind.MD || kind == GameKind.SNES

    private fun consoleFor(kind: GameKind): EmuConsole = when (kind) {
        GameKind.SMS -> EmuConsole.SMS
        GameKind.MD -> EmuConsole.MD
        GameKind.SNES -> EmuConsole.SNES
        else -> EmuConsole.NES
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()
}
