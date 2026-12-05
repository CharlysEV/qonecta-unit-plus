package com.headqlink.unit.extended.emu

import com.andrerinas.openheadunit.R
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt
import com.headqlink.unit.extended.PanelLook

/**
 * Pantalla completa de consolas retro en **Qonecta Unit+ Extended** (NES · Mega Drive · Super Nintendo):
 * - Navegador SAF de la carpeta de ROMs en pendrive USB (incluye `.zip`), cero almacenamiento permanente en el coche.
 * - Mandos táctiles multi-toque adaptados a cada consola + soporte automático para 1 o 2 mandos Bluetooth.
 * - Guardar / Cargar estado, Reinicio, Pausa automática en movimiento/oculto y Pantalla completa.
 */
class EmuConsoleView(
    context: Context,
    private val settings: Settings,
    private val onPickRomFolder: ((Uri?) -> Unit) -> Unit = { it(null) },
    private val onFullscreenChanged: (Boolean) -> Unit = {},
    private val onStatusText: (String) -> Unit = {},
) : FrameLayout(context) {

    private companion object {
        const val TAG = "QonectaEmu"
        const val PLAY_CARD = 0xFF1A2636.toInt()
        const val PLAY_TEXT = 0xFFEAF2F7.toInt()
        const val PLAY_OUTLINE = 0xFF223040.toInt()
    }

    private val sf = PanelScale.factor(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "qonecta-emu-io").apply { isDaemon = true } }

    private var console = EmuConsole.NES
    private val dirStack = ArrayList<String>()
    private val dirNames = ArrayList<String>()
    private var loading = false

    // ---------------- Vista navegador
    private val browserRoot: LinearLayout
    private val breadcrumbTv: TextView
    private val upBtn: TextView
    private val pickFolderBtn: TextView
    private val fullOpenToggleBtn: TextView
    private val listContainer: LinearLayout

    // ---------------- Vista juego activo
    private val playRoot: FrameLayout
    private val topControls: LinearLayout
    private val backToListBtn: TextView
    private val gameTitleTv: TextView
    private val padsBadgeTv: TextView
    private val touchToggleBtn: TextView
    private val saveStateBtn: TextView
    private val loadStateBtn: TextView
    private val resetBtn: TextView
    private val fullscreenBtn: TextView
    private val frameView: EmuFrameView
    private val touchPadView: EmuTouchPadOverlay
    private val exitFullBtn: TextView

    // ---------------- Estado motor activo
    private var activeCore: EmuCore? = null
    private var activeTreeUri: Uri? = null
    private var activeConsole: EmuConsole? = null
    private var activeSaveBase: String = ""
    private var activeGameTitle: String = ""
    private var touchEnabled = true
    private var inFullscreen = false
    private var externallyPaused = false
    private var listGeneration = 0

    private val padsListener = EmuInput.PadsListener { notice ->
        mainHandler.post {
            if (!notice.isNullOrBlank()) {
                Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
            }
            if (EmuInput.hasRemotePad() || EmuInput.hasGamepadConnected(context)) {
                if (touchEnabled) {
                    touchEnabled = false
                    syncTouchPadVisibility()
                }
            }
            updatePadsBadge()
        }
    }

    init {
        setBackgroundColor(PanelFormat.SURFACE)
        val match = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        // ================= BROWSER =================
        browserRoot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(14), u(10), u(14), u(10))
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        upBtn = pillButton(context.getString(R.string.qy_emu_up)) {
            if (dirStack.size > 1) {
                dirStack.removeAt(dirStack.size - 1)
                dirNames.removeAt(dirNames.size - 1)
                refreshBrowser()
            }
        }
        header.addView(upBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(8)
        })

        breadcrumbTv = TextView(context).apply {
            setTextColor(PanelFormat.TEXT)
            setScaledTextSize(sf, 17f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(breadcrumbTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = u(8)
        })

        pickFolderBtn = pillButton(context.getString(R.string.qy_emu_usb), accent = true) {
            onPickRomFolder { uri ->
                mainHandler.post { onFolderPicked(uri) }
            }
        }
        header.addView(pickFolderBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(8)
        })

        fullOpenToggleBtn = pillButton(context.getString(R.string.qy_fullscreen)) {
            settings.emuFullscreen = !settings.emuFullscreen
            settings.commit()
            paintFullOpenToggle()
        }
        paintFullOpenToggle()
        header.addView(fullOpenToggleBtn)

        browserRoot.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = u(10)
        })

        listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val sv = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            addView(listContainer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        browserRoot.addView(sv, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(browserRoot, match)

        // ================= PLAY =================
        playRoot = FrameLayout(context).apply {
            setBackgroundColor(0xFF000000.toInt())
            visibility = View.GONE
        }

        frameView = EmuFrameView(context)
        playRoot.addView(frameView, match)

        touchPadView = EmuTouchPadOverlay(context)
        playRoot.addView(touchPadView, match)

        topControls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xD80B1018.toInt())
            setPadding(u(10), u(8), u(10), u(8))
        }
        backToListBtn = playPillButton(context.getString(R.string.qy_emu_list)) {
            stopGame()
        }
        topControls.addView(backToListBtn, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(8)
        })

        gameTitleTv = TextView(context).apply {
            setTextColor(PLAY_TEXT)
            setScaledTextSize(sf, 15.5f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        topControls.addView(gameTitleTv, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = u(6)
        })

        padsBadgeTv = TextView(context).apply {
            setTextColor(0xFF00E5C7.toInt())
            setScaledTextSize(sf, 13f)
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
            setPadding(u(8), u(4), u(8), u(4))
            background = roundBg(0xFF152436.toInt(), u(12), PLAY_OUTLINE)
        }
        topControls.addView(padsBadgeTv, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = u(6)
        })

        saveStateBtn = playPillButton("💾") { saveQuickState() }
        loadStateBtn = playPillButton("📂") { loadQuickState() }
        resetBtn = playPillButton("↻") { activeCore?.reset() }
        touchToggleBtn = playPillButton(context.getString(R.string.qy_emu_touch), accent = true) {
            touchEnabled = !touchEnabled
            syncTouchPadVisibility()
        }
        fullscreenBtn = playPillButton("⛶") {
            setFullscreen(true)
        }
        val gap = {
            LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = u(6) }
        }
        topControls.addView(saveStateBtn, gap())
        topControls.addView(loadStateBtn, gap())
        topControls.addView(resetBtn, gap())
        topControls.addView(touchToggleBtn, gap())
        topControls.addView(fullscreenBtn)

        playRoot.addView(topControls, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP))

        exitFullBtn = playPillButton(context.getString(R.string.qy_exit)) {
            setFullscreen(false)
        }.apply {
            alpha = 0.72f
            visibility = View.GONE
        }
        playRoot.addView(
            exitFullBtn,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                leftMargin = u(12)
                topMargin = u(12)
            },
        )

        addView(playRoot, match)
        EmuInput.addPadsListener(padsListener)
        refreshBrowser()
    }

    fun isPlaying(): Boolean = activeCore != null

    fun selectConsole(c: EmuConsole) {
        if (console != c) {
            if (isPlaying()) stopGame()
            console = c
            dirStack.clear()
            dirNames.clear()
            refreshBrowser()
        } else if (!isPlaying()) {
            refreshBrowser()
        }
    }

    fun onFolderPicked(uri: Uri?) {
        if (uri == null) return
        settings.emuRomTreeUri = uri.toString()
        settings.commit()
        dirStack.clear()
        dirNames.clear()
        refreshBrowser()
    }

    fun setExternallyPaused(paused: Boolean) {
        externallyPaused = paused
        activeCore?.setPaused(paused)
        if (paused && inFullscreen) {
            setFullscreen(false)
        }
    }

    fun handleBack(): Boolean {
        if (inFullscreen) {
            setFullscreen(false)
            return true
        }
        if (isPlaying()) {
            stopGame()
            return true
        }
        if (dirStack.size > 1) {
            dirStack.removeAt(dirStack.size - 1)
            dirNames.removeAt(dirNames.size - 1)
            refreshBrowser()
            return true
        }
        return false
    }

    fun stopGame() {
        val core = activeCore
        activeCore = null
        EmuInput.endGame()
        if (inFullscreen) setFullscreen(false)
        core?.stop()
        frameView.setFrame(null)
        touchPadView.setPad(null, console)
        playRoot.visibility = View.GONE
        browserRoot.visibility = View.VISIBLE
        onStatusText(context.getString(R.string.qy_emu_pick_game, console.title, console.coreName))
    }

    fun destroy() {
        EmuInput.removePadsListener(padsListener)
        stopGame()
        EmuUsbStorage.cleanupTempDir(context)
    }

    private fun refreshBrowser() {
        setBackgroundColor(PanelFormat.SURFACE)
        breadcrumbTv.setTextColor(PanelFormat.TEXT)
        upBtn.setTextColor(PanelFormat.TEXT)
        upBtn.background = roundBg(com.headqlink.unit.extended.PanelTheme.inactiveTabBg(), u(16), PanelFormat.OUTLINE)
        paintFullOpenToggle()
        val c = console
        val gen = ++listGeneration
        val where = if (dirNames.isEmpty()) {
            "${c.title} (${c.coreName})"
        } else {
            "${c.title} › ${dirNames.joinToString(" › ")}"
        }
        breadcrumbTv.text = where
        upBtn.visibility = if (dirStack.size > 1) View.VISIBLE else View.GONE
        onStatusText(context.getString(R.string.qy_emu_pick_rom, c.title, c.coreName))

        val treeStr = settings.emuRomTreeUri
        if (treeStr.isBlank()) {
            showEmptyMessage(
                context.getString(R.string.qy_emu_choose_folder, extensionsLabel(c)),
            )
            return
        }

        val treeUri = runCatching { Uri.parse(treeStr) }.getOrNull()
        if (treeUri == null) {
            showEmptyMessage(context.getString(R.string.qy_emu_bad_path))
            return
        }
        if (dirStack.isEmpty()) {
            val rootId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            if (rootId == null) {
                showEmptyMessage(context.getString(R.string.qy_emu_no_access))
                return
            }
            dirStack.add(rootId)
        }

        val currentDocId = dirStack.last()
        showEmptyMessage(context.getString(R.string.qy_emu_reading))
        io.execute {
            val entries = EmuUsbStorage.listEntries(context, treeUri, currentDocId, c)
            mainHandler.post {
                if (gen != listGeneration) return@post
                renderEntries(treeUri, c, entries)
            }
        }
    }

    private fun renderEntries(treeUri: Uri, c: EmuConsole, entries: List<EmuUsbStorage.Entry>?) {
        listContainer.removeAllViews()
        if (entries == null) {
            showEmptyMessage(context.getString(R.string.qy_emu_read_failed))
            return
        }
        if (entries.isEmpty()) {
            showEmptyMessage(context.getString(R.string.qy_emu_empty, c.title, extensionsLabel(c)))
            return
        }
        for (e in entries) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(16), u(14), u(16), u(14))
                background = roundBg(PanelFormat.SURFACE_HI, u(14), PanelFormat.OUTLINE)
                isClickable = true
                setOnClickListener {
                    if (loading) return@setOnClickListener
                    if (e.isDir) {
                        dirStack.add(e.docId)
                        dirNames.add(e.name)
                        refreshBrowser()
                    } else {
                        launchEntry(treeUri, c, e)
                    }
                }
            }
            val label = TextView(context).apply {
                text = (if (e.isDir) "▸  " else "🎮  ") + (if (e.isDir) e.name else EmuConsole.title(e.name))
                setTextColor(PanelFormat.TEXT)
                setScaledTextSize(sf, 17f)
                typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(label, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            if (!e.isDir && e.sizeBytes > 0L) {
                val kb = (e.sizeBytes / 1024L).coerceAtLeast(1L)
                val sizeLabel = if (kb >= 1024L) String.format("%.1f MB", kb / 1024f) else "$kb KB"
                row.addView(
                    TextView(context).apply {
                        text = sizeLabel
                        setTextColor(PanelFormat.FAINT)
                        setScaledTextSize(sf, 13.5f)
                    },
                )
            }
            listContainer.addView(
                row,
                LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = u(8)
                },
            )
        }
    }

    private fun launchEntry(treeUri: Uri, c: EmuConsole, e: EmuUsbStorage.Entry) {
        loading = true
        onStatusText(context.getString(R.string.qy_emu_loading, EmuConsole.title(e.name)))
        io.execute {
            var loadedCore: EmuCore? = null
            var errorMsg: String? = null
            var title = EmuConsole.title(e.name)
            var saveBase = EmuUsbStorage.saveKeyBase(e.name)

            try {
                val loadedRom = EmuUsbStorage.readRomBytes(context, treeUri, e, c)
                title = EmuConsole.title(loadedRom.romName)
                saveBase = EmuUsbStorage.saveKeyBase(loadedRom.romName)
                val core = EmuCore.create(context, c)
                if (core is SmsEngine) core.setRomHint(loadedRom.romName)

                val err = if (core.loadsByPath()) {
                    val tempRom = EmuUsbStorage.prepareTempRomFile(context, loadedRom)
                    val tempSaveDir = EmuUsbStorage.prepareTempSaveDir(context)
                    val srmName = tempRom.nameWithoutExtension + ".srm"
                    val srmTempFile = File(tempSaveDir, srmName)
                    val usbSrmBytes = EmuUsbStorage.readSaveBytes(context, treeUri, c, "$saveBase.srm")
                    if (usbSrmBytes != null && usbSrmBytes.isNotEmpty()) {
                        srmTempFile.writeBytes(usbSrmBytes)
                    }
                    core.loadFromTempPath(tempRom, tempSaveDir) {
                        if (srmTempFile.isFile) {
                            runCatching {
                                EmuUsbStorage.writeSaveBytes(context, treeUri, c, "$saveBase.srm", srmTempFile.readBytes())
                            }
                        }
                        EmuUsbStorage.cleanupTempDir(context)
                    }
                } else {
                    val savBytes = EmuUsbStorage.readSaveBytes(context, treeUri, c, "$saveBase.sav")
                    core.loadFromMemory(loadedRom.bytes, savBytes) { outSav ->
                        if (outSav != null && outSav.isNotEmpty()) {
                            EmuUsbStorage.writeSaveBytes(context, treeUri, c, "$saveBase.sav", outSav)
                        }
                    }
                }
                if (err != null) {
                    errorMsg = err
                    runCatching { core.stop() }
                } else {
                    loadedCore = core
                }
            } catch (t: Throwable) {
                errorMsg = t.message ?: t.javaClass.simpleName
                EmuUsbStorage.cleanupTempDir(context)
                Log.w(TAG, "Error abriendo ROM ${e.name}", t)
            }

            mainHandler.post {
                loading = false
                if (loadedCore == null) {
                    Toast.makeText(context, context.getString(R.string.qy_emu_open_failed, e.name, errorMsg ?: "error"), Toast.LENGTH_LONG).show()
                    onStatusText(context.getString(R.string.qy_emu_load_error, EmuConsole.title(e.name)))
                    return@post
                }
                startCore(loadedCore, treeUri, c, title, saveBase)
            }
        }
    }

    private fun startCore(
        core: EmuCore,
        treeUri: Uri,
        c: EmuConsole,
        title: String,
        saveBase: String,
    ) {
        stopGame()
        activeCore = core
        activeTreeUri = treeUri
        activeConsole = c
        activeSaveBase = saveBase
        activeGameTitle = title

        touchEnabled = !(EmuInput.hasGamepadConnected(context) || EmuInput.hasRemotePad())
        val info = core.romInfo().takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
        gameTitleTv.text = "$title$info"
        onStatusText("🎮 $title (${c.title}$info)")

        core.pad().setOnSelectStart {
            mainHandler.post {
                if (inFullscreen) setFullscreen(false)
            }
        }
        core.setListener(object : EmuCore.Listener {
            override fun onFrame(frame: Bitmap) {
                frameView.postFrame(frame)
            }

            override fun onMessage(text: String) {
                mainHandler.post { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
            }
        })

        EmuInput.watch(context)
        EmuInput.newGame(core.pad(), core.pad2(), c)
        touchPadView.setPad(core.pad(), c)
        updatePadsBadge()
        syncTouchPadVisibility()

        browserRoot.visibility = View.GONE
        playRoot.visibility = View.VISIBLE

        core.setPaused(externallyPaused)
        core.start()
        if (settings.emuFullscreen && !externallyPaused) {
            setFullscreen(true)
        }
    }

    private fun saveQuickState() {
        val core = activeCore ?: return
        val treeUri = activeTreeUri ?: return
        val c = activeConsole ?: return
        val base = activeSaveBase.ifBlank { return }
        core.saveStateBytes { bytes ->
            if (bytes == null || bytes.isEmpty()) {
                mainHandler.post { Toast.makeText(context, context.getString(R.string.qy_emu_no_save), Toast.LENGTH_SHORT).show() }
                return@saveStateBytes
            }
            val ok = EmuUsbStorage.writeSaveBytes(context, treeUri, c, "$base.state", bytes)
            mainHandler.post {
                Toast.makeText(
                    context,
                    if (ok) context.getString(R.string.qy_emu_saved, (bytes.size / 1024).toString()) else context.getString(R.string.qy_emu_save_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun loadQuickState() {
        val core = activeCore ?: return
        val treeUri = activeTreeUri ?: return
        val c = activeConsole ?: return
        val base = activeSaveBase.ifBlank { return }
        io.execute {
            val state = EmuUsbStorage.readSaveBytes(context, treeUri, c, "$base.state")
            if (state == null || state.isEmpty()) {
                mainHandler.post { Toast.makeText(context, context.getString(R.string.qy_emu_no_state), Toast.LENGTH_SHORT).show() }
                return@execute
            }
            core.loadStateBytes(state) { ok ->
                mainHandler.post {
                    Toast.makeText(
                        context,
                        if (ok) context.getString(R.string.qy_emu_loaded) else context.getString(R.string.qy_emu_bad_state),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    private fun setFullscreen(enter: Boolean) {
        if (inFullscreen == enter) return
        inFullscreen = enter
        topControls.visibility = if (enter) View.GONE else View.VISIBLE
        exitFullBtn.visibility = if (enter) View.VISIBLE else View.GONE
        touchPadView.alpha = if (enter) 0.62f else 0.9f
        onFullscreenChanged(enter)
    }

    private fun syncTouchPadVisibility() {
        touchPadView.visibility = if (touchEnabled) View.VISIBLE else View.GONE
        touchToggleBtn.setTextColor(if (touchEnabled) PanelFormat.TAB_ACTIVE_TEXT else PLAY_TEXT)
        touchToggleBtn.background = if (touchEnabled) {
            roundBg(PanelFormat.TAB_ACTIVE_BG, u(16), 0)
        } else {
            roundBg(PLAY_CARD, u(16), PLAY_OUTLINE)
        }
    }

    private fun updatePadsBadge() {
        val localCount = EmuInput.slots.count()
        val remoteCount = EmuInput.remoteCount()
        val total = maxOf(localCount, remoteCount)
        padsBadgeTv.text = when {
            total >= 2 || (localCount >= 1 && remoteCount >= 1) -> "🎮 M1 · M2"
            EmuInput.hasRemotePad() -> "🎮 ${EmuInput.remotePadLabel()}"
            localCount == 1 || EmuInput.hasGamepadConnected(context) -> context.getString(R.string.qy_emu_bt_pad)
            else -> context.getString(R.string.qy_emu_touch2)
        }
    }

    private fun paintFullOpenToggle() {
        val on = settings.emuFullscreen
        fullOpenToggleBtn.setTextColor(if (on) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
        fullOpenToggleBtn.background = if (on) {
            roundBg(PanelFormat.TAB_ACTIVE_BG, u(16), 0)
        } else {
            roundBg(com.headqlink.unit.extended.PanelTheme.inactiveTabBg(), u(16), PanelFormat.OUTLINE)
        }
    }

    private fun showEmptyMessage(msg: String) {
        listContainer.removeAllViews()
        listContainer.addView(
            TextView(context).apply {
                text = msg
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 16f)
                setPadding(u(22), u(22), u(22), u(22))
                background = roundBg(PanelFormat.SURFACE_HI, u(16), PanelFormat.OUTLINE)
            },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
        )
    }

    private fun extensionsLabel(c: EmuConsole): String = when (c) {
        EmuConsole.NES -> ".nes"
        EmuConsole.SMS -> ".sms, .gg, .sg"
        EmuConsole.MD -> ".md, .gen, .bin, .smd"
        EmuConsole.SNES -> ".sfc, .smc"
    }

    private fun pillButton(label: String, accent: Boolean = false, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextColor(if (accent) PanelFormat.TAB_ACTIVE_TEXT else PanelFormat.TEXT)
        setScaledTextSize(sf, 14f)
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        setPadding(u(14), u(8), u(14), u(8))
        background = if (accent) {
            roundBg(PanelFormat.TAB_ACTIVE_BG, u(16), 0)
        } else {
            roundBg(com.headqlink.unit.extended.PanelTheme.inactiveTabBg(), u(16), PanelFormat.OUTLINE)
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun playPillButton(label: String, accent: Boolean = false, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextColor(if (accent) PanelFormat.TAB_ACTIVE_TEXT else PLAY_TEXT)
        setScaledTextSize(sf, 14f)
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        setPadding(u(14), u(8), u(14), u(8))
        background = if (accent) {
            roundBg(PanelFormat.TAB_ACTIVE_BG, u(16), 0)
        } else {
            roundBg(PLAY_CARD, u(16), PLAY_OUTLINE)
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun roundBg(fill: Int, radiusPx: Int, strokeColor: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = PanelLook.corner(radiusPx.toFloat())
        setColor(fill)
        if (strokeColor != 0) setStroke(u(1).coerceAtLeast(1), strokeColor)
    }

    private fun u(v: Int): Int = (v * sf).roundToInt()

    // =========================================================================
    // Lienzo de fotogramas pixel-art (4:3 centrado, nítido sin borrosidad)
    // =========================================================================
    private class EmuFrameView(context: Context) : View(context) {
        private val paint = Paint().apply { isFilterBitmap = false }
        private val dst = RectF()
        @Volatile
        private var currentBitmap: Bitmap? = null

        fun postFrame(bmp: Bitmap) {
            currentBitmap = bmp
            postInvalidateOnAnimation()
        }

        fun setFrame(bmp: Bitmap?) {
            currentBitmap = bmp
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(0xFF000000.toInt())
            val b = currentBitmap ?: return
            if (b.isRecycled || width <= 0 || height <= 0) return
            val targetAspect = 4f / 3f
            var dw = width.toFloat()
            var dh = dw / targetAspect
            if (dh > height) {
                dh = height.toFloat()
                dw = dh * targetAspect
            }
            val left = (width - dw) / 2f
            val top = (height - dh) / 2f
            dst.set(left, top, left + dw, top + dh)
            canvas.drawBitmap(b, null, dst, paint)
        }
    }

    // =========================================================================
    // Mando táctil multi-toque adaptado a NES / Mega Drive / Super Nintendo
    // =========================================================================
    private class EmuTouchPadOverlay(context: Context) : View(context) {

        private data class Zone(
            val btn: RetroPad.Btn,
            val label: String,
            val rect: RectF = RectF(),
            val round: Boolean = true,
        )

        private var pad: RetroPad? = null
        private var console = EmuConsole.NES
        private val zones = ArrayList<Zone>()
        private val pointerMap = HashMap<Int, RetroPad.Btn>()
        private var pressedMask = 0

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textAlign = Paint.Align.CENTER
            typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        }

        fun setPad(p: RetroPad?, c: EmuConsole) {
            pad?.releaseAll()
            pointerMap.clear()
            pressedMask = 0
            pad = p
            console = c
            rebuildZones(width, height)
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            rebuildZones(w, h)
        }

        private fun rebuildZones(w: Int, h: Int) {
            zones.clear()
            if (w <= 0 || h <= 0) return
            val unit = min(w, h).toFloat()
            val padMargin = unit * 0.06f
            val dStep = unit * 0.135f
            val cx = padMargin + dStep * 1.6f
            val cy = h - padMargin - dStep * 1.55f

            // Cruceta izquierda
            zones += Zone(RetroPad.Btn.UP, "▲", RectF(cx - dStep * 0.5f, cy - dStep * 1.5f, cx + dStep * 0.5f, cy - dStep * 0.45f), round = false)
            zones += Zone(RetroPad.Btn.DOWN, "▼", RectF(cx - dStep * 0.5f, cy + dStep * 0.45f, cx + dStep * 0.5f, cy + dStep * 1.5f), round = false)
            zones += Zone(RetroPad.Btn.LEFT, "◀", RectF(cx - dStep * 1.5f, cy - dStep * 0.5f, cx - dStep * 0.45f, cy + dStep * 0.5f), round = false)
            zones += Zone(RetroPad.Btn.RIGHT, "▶", RectF(cx + dStep * 0.45f, cy - dStep * 0.5f, cx + dStep * 1.5f, cy + dStep * 0.5f), round = false)

            // Select / Start en centro inferior
            val pillW = unit * 0.16f
            val pillH = unit * 0.072f
            val py = h - padMargin - pillH
            val mid = w / 2f
            val startLabel = when (console) {
                EmuConsole.MD -> "MODE"
                else -> "SELECT"
            }
            val rightPill = if (console == EmuConsole.SMS) "PAUSE" else "START"
            zones += Zone(RetroPad.Btn.SELECT, startLabel, RectF(mid - pillW - 10f, py, mid - 10f, py + pillH), round = false)
            zones += Zone(RetroPad.Btn.START, rightPill, RectF(mid + 10f, py, mid + pillW + 10f, py + pillH), round = false)

            // Botonera derecha según consola
            val rX = w - padMargin
            val rY = h - padMargin
            val bR = unit * 0.088f
            when (console) {
                EmuConsole.NES, EmuConsole.SMS -> {
                    val aCx = rX - bR * 1.15f
                    val aCy = rY - bR * 1.7f
                    val bCx = aCx - bR * 2.4f
                    val bCy = rY - bR * 1.25f
                    val labelLeft = if (console == EmuConsole.SMS) "1" else "B"
                    val labelRight = if (console == EmuConsole.SMS) "2" else "A"
                    zones += Zone(RetroPad.Btn.B, labelLeft, RectF(bCx - bR, bCy - bR, bCx + bR, bCy + bR))
                    zones += Zone(RetroPad.Btn.A, labelRight, RectF(aCx - bR, aCy - bR, aCx + bR, aCy + bR))
                }
                EmuConsole.MD -> {
                    val sR = bR * 0.85f
                    val cCx = rX - sR * 1.1f
                    val bCx = cCx - sR * 2.35f
                    val aCx = bCx - sR * 2.35f
                    val botY = rY - sR * 1.2f
                    val topY = botY - sR * 2.25f
                    zones += Zone(RetroPad.Btn.A, "A", RectF(aCx - sR, botY - sR, aCx + sR, botY + sR))
                    zones += Zone(RetroPad.Btn.B, "B", RectF(bCx - sR, botY - sR, bCx + sR, botY + sR))
                    zones += Zone(RetroPad.Btn.C, "C", RectF(cCx - sR, botY - sR, cCx + sR, botY + sR))
                    zones += Zone(RetroPad.Btn.X, "X", RectF(aCx - sR, topY - sR, aCx + sR, topY + sR))
                    zones += Zone(RetroPad.Btn.Y, "Y", RectF(bCx - sR, topY - sR, bCx + sR, topY + sR))
                    zones += Zone(RetroPad.Btn.Z, "Z", RectF(cCx - sR, topY - sR, cCx + sR, topY + sR))
                }
                EmuConsole.SNES -> {
                    val sR = bR * 0.85f
                    val d = sR * 1.65f
                    val dx = rX - d * 1.8f
                    val dy = rY - d * 1.7f
                    zones += Zone(RetroPad.Btn.A, "A", RectF(dx + d - sR, dy - sR, dx + d + sR, dy + sR))
                    zones += Zone(RetroPad.Btn.B, "B", RectF(dx - sR, dy + d - sR, dx + sR, dy + d + sR))
                    zones += Zone(RetroPad.Btn.X, "X", RectF(dx - sR, dy - d - sR, dx + sR, dy - d + sR))
                    zones += Zone(RetroPad.Btn.Y, "Y", RectF(dx - d - sR, dy - sR, dx - d + sR, dy + sR))
                    // L y R arriba de los laterales
                    val shW = unit * 0.16f
                    val shH = unit * 0.08f
                    val shY = padMargin * 2.4f
                    zones += Zone(RetroPad.Btn.L, "L", RectF(padMargin, shY, padMargin + shW, shY + shH), round = false)
                    zones += Zone(RetroPad.Btn.R, "R", RectF(w - padMargin - shW, shY, w - padMargin, shY + shH), round = false)
                }
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val p = pad ?: return false
            val action = event.actionMasked
            val idx = event.actionIndex

            when (action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val pid = event.getPointerId(idx)
                    val z = hitZone(event.getX(idx), event.getY(idx))
                    if (z != null) {
                        pointerMap[pid] = z.btn
                        syncPressed(p)
                        return true
                    }
                    return action == MotionEvent.ACTION_DOWN
                }
                MotionEvent.ACTION_MOVE -> {
                    for (i in 0 until event.pointerCount) {
                        val pid = event.getPointerId(i)
                        val z = hitZone(event.getX(i), event.getY(i))
                        if (z != null) pointerMap[pid] = z.btn else pointerMap.remove(pid)
                    }
                    syncPressed(p)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                    pointerMap.remove(event.getPointerId(idx))
                    syncPressed(p)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pointerMap.clear()
                    syncPressed(p)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        private fun hitZone(x: Float, y: Float): Zone? {
            for (z in zones) {
                val padPx = if (z.round) 10f else 6f
                if (x >= z.rect.left - padPx && x <= z.rect.right + padPx && y >= z.rect.top - padPx && y <= z.rect.bottom + padPx) {
                    return z
                }
            }
            return null
        }

        private fun syncPressed(p: RetroPad) {
            var newMask = 0
            for (btn in pointerMap.values) newMask = newMask or RetroPad.mask(btn)
            if (newMask == pressedMask) return
            for (btn in RetroPad.Btn.values()) {
                val bit = RetroPad.mask(btn)
                val was = (pressedMask and bit) != 0
                val now = (newMask and bit) != 0
                if (now && !was) p.press(btn)
                else if (!now && was) p.release(btn)
            }
            pressedMask = newMask
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (pad == null) return
            for (z in zones) {
                val pressed = (pressedMask and RetroPad.mask(z.btn)) != 0
                fillPaint.color = if (pressed) 0xAA00E5C7.toInt() else 0x55182230.toInt()
                strokePaint.color = if (pressed) 0xFF00E5C7.toInt() else 0x88FFFFFF.toInt()
                if (z.round) {
                    val cx = z.rect.centerX()
                    val cy = z.rect.centerY()
                    val r = min(z.rect.width(), z.rect.height()) / 2f
                    canvas.drawCircle(cx, cy, r, fillPaint)
                    canvas.drawCircle(cx, cy, r, strokePaint)
                } else {
                    val cr = min(z.rect.width(), z.rect.height()) * 0.28f
                    canvas.drawRoundRect(z.rect, cr, cr, fillPaint)
                    canvas.drawRoundRect(z.rect, cr, cr, strokePaint)
                }
                textPaint.textSize = min(z.rect.height(), z.rect.width()) * 0.42f
                val baseline = z.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(z.label, z.rect.centerX(), baseline, textPaint)
            }
        }
    }
}
