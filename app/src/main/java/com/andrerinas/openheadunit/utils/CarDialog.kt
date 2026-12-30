package com.andrerinas.openheadunit.utils

import android.content.Context
import android.content.DialogInterface
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R

/**
 * The exit dialogs of Android Auto and CarPlay at a size to read and press at arm's length in a car.
 *
 * Drawn for a screen 680 dp tall and scaled to the real one: the C10's 14.6" panel says it has 160 dpi, so fixed dp
 * that fill a small head unit come out tiny there.
 */
object CarDialog {
    private const val DESIGN_HEIGHT_DP = 680f

    /** From the pixels: the app sets a density of its own, and the configuration's screenHeightDp does not follow it. */
    private val Context.scale: Float
        get() = resources.displayMetrics.run { heightPixels / density / DESIGN_HEIGHT_DP }.coerceIn(0.55f, 1.5f)

    private fun Context.dp(value: Int) = (value * scale * resources.displayMetrics.density).toInt()

    fun title(context: Context, textResId: Int) = TextView(context).apply {
        setText(textResId)
        textSize = 30f * context.scale
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(ContextCompat.getColor(context, R.color.da_text))
        setPadding(context.dp(32), context.dp(22), context.dp(32), context.dp(10))
    }

    fun sizeRow(row: View) {
        val context = row.context
        row.minimumHeight = context.dp(84)
        row.setPaddingRelative(context.dp(32), 0, context.dp(32), 0)
        row.findViewById<TextView>(R.id.text)?.textSize = 27f * context.scale
        row.findViewById<ImageView>(R.id.icon)?.let { icon ->
            icon.layoutParams = (icon.layoutParams as ViewGroup.MarginLayoutParams).apply {
                width = context.dp(40)
                height = context.dp(40)
                marginEnd = context.dp(28)
            }
        }
    }

    /** After show(): the window and its button. The window counts the dialog's own margins. */
    fun enlarge(dialog: AlertDialog) {
        val context = dialog.context
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE)?.apply {
            textSize = 24f * context.scale
            minimumHeight = context.dp(68)
        }
        dialog.window?.setLayout(
            minOf(context.dp(800), context.resources.displayMetrics.widthPixels), WindowManager.LayoutParams.WRAP_CONTENT
        )
    }
}
