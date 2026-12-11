package com.headqlink.unit.extended.plus

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import kotlin.math.roundToInt

/**
 * Home Assistant's address and token, asked from the Home tab and from the panel's settings.
 * Dark like the rest of the panel's dialogs (it was the system's white one, #162), and it says
 * that any address the car can reach is fine: Home Assistant Cloud, the home network or Tailscale.
 */
object HaConfigDialog {

    private const val TEXT = 0xFFEAF2F7.toInt()
    private const val HINT = 0x80EAF2F7.toInt()

    fun show(context: Context, settings: Settings, onSaved: () -> Unit, onDemo: (() -> Unit)? = null) {
        val sf = PanelScale.factor(context)
        fun u(v: Int) = (v * sf).roundToInt()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(22), u(10), u(22), u(4))
        }
        val help = TextView(context).apply {
            text = context.getString(R.string.qy_ha_url_help)
            setTextColor(HINT)
            setScaledTextSize(sf, 14f)
            setPadding(0, 0, 0, u(8))
        }
        val urlEd = EditText(context).apply {
            hint = "https://tu-casa.ui.nabu.casa"
            setText(settings.haUrl)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(TEXT)
            setHintTextColor(HINT)
        }
        val tokenEd = EditText(context).apply {
            hint = context.getString(R.string.qy_ha_token_hint)
            setText(settings.haToken)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(TEXT)
            setHintTextColor(HINT)
        }
        box.addView(help)
        box.addView(urlEd)
        box.addView(tokenEd)
        val b = MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle("Home Assistant")
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                settings.haUrl = urlEd.text.toString().trim().trimEnd('/')
                settings.haToken = tokenEd.text.toString().trim()
                onSaved()
            }
            .setNegativeButton(android.R.string.cancel, null)
        if (onDemo != null) b.setNeutralButton("Demo") { _, _ -> onDemo() }
        b.show()
    }
}
