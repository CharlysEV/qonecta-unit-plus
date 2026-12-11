package com.headqlink.unit.extended.plus

import android.content.Context
import android.content.res.ColorStateList
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The energy prices (€/kWh at home and at fast chargers, and which one counts) edited in the car (Telegram 11-12):
 * they could only be set in the Companion, which is Android-only, so CarPlay drivers with an iPhone had no way to put
 * their own price (Portugal). They sync with the Companion by date (Settings.tariffUpdatedAtMs): the latest edit wins.
 */
object EnergyPriceDialog {

    private const val TEXT = 0xFFEAF2F7.toInt()
    private const val HINT = 0x80EAF2F7.toInt()
    private const val ACCENT = 0xFF00E5C7.toInt()

    const val HOME_MIN = 0.01
    const val HOME_MAX = 2.50
    const val FAST_MIN = 0.05
    const val FAST_MAX = 3.50

    /** Pure: «0,1543», «0.16», « 0.2 € » → the price, or null if it is not a price in [min, max]. */
    fun parse(text: String, min: Double, max: Double): Double? {
        val clean = text.trim().replace("€", "").replace(",", ".").trim()
        val v = clean.toDoubleOrNull() ?: return null
        return if (v.isNaN() || v < min || v > max) null else v
    }

    /** Pure: the price as typed back: up to 4 decimals, no trailing zeros (0.16, 0.1543). */
    fun format(v: Double): String {
        val s = String.format(Locale.ROOT, "%.4f", v).trimEnd('0')
        return if (s.endsWith(".")) s + "0" else s
    }

    /** The card's line: «Casa 0.16 · Rápida 0.42 €/kWh». */
    fun summary(context: Context, settings: Settings): String = context.getString(
        R.string.qy_price_sub,
        format(settings.tariffHomeElecEur.toDouble()),
        format(settings.tariffDcFastEur.toDouble()),
    )

    fun show(context: Context, settings: Settings, onSaved: () -> Unit) {
        val sf = PanelScale.factor(context)
        fun u(v: Int) = (v * sf).roundToInt()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(22), u(10), u(22), u(4))
        }
        fun label(t: String) = TextView(context).apply {
            text = t
            setTextColor(HINT)
            setScaledTextSize(sf, 14f)
            setPadding(0, u(10), 0, 0)
        }
        fun field(v: Float) = EditText(context).apply {
            setText(format(v.toDouble()))
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setTextColor(TEXT)
            setHintTextColor(HINT)
            setScaledTextSize(sf, 18f)
        }
        box.addView(TextView(context).apply {
            text = context.getString(R.string.qy_price_help)
            setTextColor(HINT)
            setScaledTextSize(sf, 14f)
        })
        box.addView(label(context.getString(R.string.qy_price_home)))
        val homeEd = field(settings.tariffHomeElecEur)
        box.addView(homeEd)
        box.addView(label(context.getString(R.string.qy_price_fast)))
        val fastEd = field(settings.tariffDcFastEur)
        box.addView(fastEd)
        box.addView(label(context.getString(R.string.qy_price_mode)))
        val tint = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(ACCENT, HINT))
        val modes = RadioGroup(context).apply { orientation = RadioGroup.VERTICAL }
        val labels = listOf(R.string.qy_price_mode_home, R.string.qy_price_mode_fast, R.string.qy_price_mode_mixed)
        val ids = labels.mapIndexed { i, res ->
            val rb = RadioButton(context).apply {
                id = android.view.View.generateViewId()
                text = context.getString(res)
                setTextColor(TEXT)
                setScaledTextSize(sf, 16f)
                buttonTintList = tint
            }
            modes.addView(rb)
            if (i == settings.tariffMode.coerceIn(0, 2)) rb.isChecked = true
            rb.id
        }
        box.addView(modes)
        MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(context.getString(R.string.qy_price_title))
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val home = parse(homeEd.text.toString(), HOME_MIN, HOME_MAX)
                val fast = parse(fastEd.text.toString(), FAST_MIN, FAST_MAX)
                if (home == null || fast == null) {
                    Toast.makeText(context, context.getString(R.string.qy_price_invalid), Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                settings.tariffHomeElecEur = home.toFloat()
                settings.tariffDcFastEur = fast.toFloat()
                settings.tariffMode = ids.indexOf(modes.checkedRadioButtonId).coerceAtLeast(0)
                settings.tariffUpdatedAtMs = System.currentTimeMillis()
                CompanionBridgeHost.notifyLocalConfigChanged()
                com.andrerinas.openheadunit.utils.AppLog.i("[Prices] edited in the car: home=$home fast=$fast mode=${settings.tariffMode}")
                onSaved()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
