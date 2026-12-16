package com.headqlink.unit.companion

import android.app.Activity
import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.headqlink.unit.bridge.BridgeMessage
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * «🔬 Laboratorio del coche»: run the car probe, list the cameras and take a parked snapshot on
 * Qonecta Unit from the phone. Results the driver produces on the car's screen show up here live.
 * The car keeps every guard (parked only, never a camera the car is using, 4 s at most).
 */
class CarLabDialog(private val activity: Activity) {

    private companion object {
        val BG: Int get() = CompanionLook.c.bg
        val SURFACE_TOP: Int get() = CompanionLook.c.surfaceTop
        val OUTLINE: Int get() = CompanionLook.c.outline
        val TEXT: Int get() = CompanionLook.c.text
        val DIM: Int get() = CompanionLook.c.dim
        val ACCENT: Int get() = CompanionLook.c.accent
        val OK: Int get() = CompanionLook.c.ok
        val WARN: Int get() = CompanionLook.c.warn
    }

    private lateinit var statusTv: TextView
    private lateinit var camerasBox: LinearLayout
    private lateinit var photoIv: ImageView
    private lateinit var resultTv: TextView
    private var busy = false
    private var lastText = ""

    private val listener: (CarLab.Entry) -> Unit = { e ->
        show(e, header = "📡 Llegó del coche (lo lanzaste en la pantalla del coche)")
    }

    fun show() {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(6))
        }
        root.addView(text(
            "Pruebas en el coche desde el móvil. La cámara solo se abre con el coche aparcado, nunca si el coche la usa, y como mucho 4 s.",
            12f, DIM,
        ))
        statusTv = text(
            if (BridgeService.isCarConnected) "● Coche conectado" else "⚠️ El coche no está conectado: conecta primero arriba.",
            12.5f, if (BridgeService.isCarConnected) OK else WARN, bold = true,
        ).apply { setPadding(0, dp(8), 0, dp(8)) }
        root.addView(statusTv)

        val buttons = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(pill("🔍 Sonda del coche", primary = true) { runProbe() }, weighted(rightMargin = dp(8)))
        buttons.addView(pill("📷 Cámaras", primary = true) { loadCameras() }, weighted())
        root.addView(buttons)

        camerasBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, 0)
        }
        root.addView(camerasBox)

        photoIv = ImageView(activity).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }
        root.addView(photoIv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        resultTv = text("", 11f, TEXT).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, dp(10), 0, 0)
        }
        root.addView(resultTv)

        CarLab.last?.let { show(it, header = "Último resultado") }

        val dlg = AlertDialog.Builder(activity)
            .setTitle("🔬 Laboratorio del coche")
            .setView(ScrollView(activity).apply { addView(root) })
            .setPositiveButton("📋 Copiar", null)
            .setNegativeButton("Cerrar", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (lastText.isBlank()) return@setOnClickListener
                val cm = activity.getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("qonecta_car_lab", lastText))
                toast("Copiado")
            }
        }
        dlg.setOnDismissListener { CarLab.removeListener(listener) }
        CarLab.addListener(listener)
        dlg.show()
    }

    private fun runProbe() {
        if (!start("⏳ Escaneando el coche… (puede tardar unos segundos)")) return
        CarLab.run(activity, BridgeMessage.LabCommand.PROBE) { e -> finish(e) }
    }

    private fun loadCameras() {
        if (!start("⏳ Preguntando al coche por sus cámaras…")) return
        CarLab.run(activity, BridgeMessage.LabCommand.CAMERAS) { e ->
            finish(e)
            camerasBox.removeAllViews()
            val arr = runCatching { JSONArray(e?.result?.data.orEmpty()) }.getOrNull() ?: return@run
            if (arr.length() == 0) return@run
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = o.optString("id")
                val state = o.optString("state")
                val label = "📸 Cámara $id · ${o.optString("facing")} · ${o.optString("size")} · " + when (state) {
                    "free" -> "libre"
                    "busy" -> "EN USO por el coche"
                    else -> "estado ?"
                }
                camerasBox.addView(
                    pill(label, primary = state != "busy") {
                        if (state == "busy") toast("El coche está usando esa cámara: no la abrimos.") else confirmSnapshot(id)
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(6) },
                )
            }
        }
    }

    private fun confirmSnapshot(id: String) {
        AlertDialog.Builder(activity)
            .setTitle("📸 Cámara $id")
            .setMessage(
                "¿El coche está aparcado (en P)?\n\nSe abrirá la cámara $id como máximo 4 segundos, se sacará una foto y se cerrará. " +
                    "Si el coche la reclama, se suelta al momento. El coche lo comprueba otra vez antes de abrirla.",
            )
            .setPositiveButton("Sacar foto") { _, _ ->
                if (!start("⏳ Sacando la foto de la cámara $id…")) return@setPositiveButton
                CarLab.run(activity, BridgeMessage.LabCommand.SNAPSHOT, id) { e -> finish(e) }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun start(msg: String): Boolean {
        if (busy) {
            toast("Espera a que termine la prueba anterior.")
            return false
        }
        if (!BridgeService.isCarConnected) {
            statusTv.text = "⚠️ El coche no está conectado: conecta primero arriba."
            statusTv.setTextColor(WARN)
            return false
        }
        busy = true
        statusTv.text = msg
        statusTv.setTextColor(ACCENT)
        return true
    }

    private fun finish(e: CarLab.Entry?) {
        busy = false
        if (e == null) {
            statusTv.text = "⚠️ El coche no respondió. ¿Tiene Qonecta Unit+ 0.6.54 o posterior?"
            statusTv.setTextColor(WARN)
            return
        }
        if (e.result.text == "unsupported") {
            statusTv.text = "⚠️ La versión de Qonecta Unit+ del coche aún no trae el laboratorio."
            statusTv.setTextColor(WARN)
            return
        }
        show(e, header = null)
    }

    private fun show(e: CarLab.Entry, header: String?) {
        val r = e.result
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(e.atMs))
        val what = when (r.cmd) {
            BridgeMessage.LabCommand.PROBE -> "Sonda"
            BridgeMessage.LabCommand.CAMERAS -> "Cámaras"
            BridgeMessage.LabCommand.SNAPSHOT -> "Foto"
            else -> r.cmd
        }
        statusTv.text = (header?.let { "$it\n" } ?: "") + "${if (r.ok) "✓" else "⚠️"} $what · $time"
        statusTv.setTextColor(if (r.ok) OK else WARN)
        val bmp = e.photo?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }
        if (bmp != null) {
            photoIv.setImageBitmap(bmp)
            photoIv.visibility = View.VISIBLE
        } else if (r.cmd == BridgeMessage.LabCommand.SNAPSHOT || r.cmd == BridgeMessage.LabCommand.PROBE) {
            photoIv.visibility = View.GONE
        }
        lastText = r.text
        resultTv.text = r.text
    }

    // ------------------------------------------------------------------ helpers

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun weighted(rightMargin: Int = 0) =
        LinearLayout.LayoutParams(0, dp(46), 1f).apply { this.rightMargin = rightMargin }

    private fun rounded(fill: Int, radius: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
    }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    private fun pill(label: String, primary: Boolean, onClick: () -> Unit) = TextView(activity).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setTextColor(if (primary) BG else DIM)
        background = if (primary) rounded(ACCENT, dp(12)) else rounded(SURFACE_TOP, dp(12), OUTLINE)
        setPadding(dp(10), 0, dp(10), 0)
        maxLines = 1
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun toast(msg: String) = Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
}
