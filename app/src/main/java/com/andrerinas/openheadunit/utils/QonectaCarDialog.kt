package com.andrerinas.openheadunit.utils

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.headqlink.unit.extended.PanelScale
import kotlin.math.roundToInt

/**
 * Diálogo modal estilo Qonecta escalado automáticamente con [PanelScale] para pantallas 2.5K
 * de baja densidad lógica (como Leapmotor C10 2560×1600 @ 160 dpi), donde los AlertDialog
 * estándar de Android salen diminutos y poco legibles.
 */
object QonectaCarDialog {

    private const val BG_TOP = 0xFF122234.toInt()
    private const val BG_BOTTOM = 0xFF0A121C.toInt()
    private const val BTN_SEC_BG = 0xFF1A2838.toInt()
    private const val BTN_SEC_STROKE = 0xFF34506E.toInt()
    private const val ACCENT = 0xFF00E5C7.toInt()
    private const val ON_ACCENT = 0xFF031A16.toInt()
    private const val TEXT_MAIN = 0xFFF2F7FC.toInt()
    private const val TEXT_BODY = 0xFFC5D5E4.toInt()

    fun show(
        context: Context,
        title: String,
        message: String,
        positiveLabel: String,
        onPositive: () -> Unit,
        negativeLabel: String? = null,
        onNegative: (() -> Unit)? = null,
        onCancel: (() -> Unit)? = null,
        accentColor: Int = ACCENT,
    ): Dialog {
        val sf = PanelScale.factor(context)
        fun u(v: Float): Int = (v * sf).roundToInt()

        val d = Dialog(context)

        val cardBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(BG_TOP, BG_BOTTOM),
        ).apply {
            cornerRadius = u(24f).toFloat()
            setStroke(u(2f).coerceAtLeast(2), accentColor)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(u(28f), u(26f), u(28f), u(24f))
        }

        val titleTv = TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 22.5f * sf)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(TEXT_MAIN)
            setLineSpacing(0f, 1.15f)
        }
        root.addView(titleTv)

        val msgTv = TextView(context).apply {
            text = message
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 16.5f * sf)
            setTextColor(TEXT_BODY)
            setLineSpacing(0f, 1.28f)
            setPadding(0, u(12f), 0, u(22f))
        }
        root.addView(msgTv)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }

        if (!negativeLabel.isNullOrBlank()) {
            val negBtn = TextView(context).apply {
                text = negativeLabel
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 16f * sf)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(TEXT_MAIN)
                background = GradientDrawable().apply {
                    setColor(BTN_SEC_BG)
                    cornerRadius = u(16f).toFloat()
                    setStroke(u(1.5f).coerceAtLeast(2), BTN_SEC_STROKE)
                }
                minHeight = u(54f)
                setPadding(u(22f), u(12f), u(22f), u(12f))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    d.setOnCancelListener(null)
                    d.dismiss()
                    onNegative?.invoke()
                }
            }
            btnRow.addView(
                negBtn,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = u(12f) },
            )
        }

        val posBtn = TextView(context).apply {
            text = positiveLabel
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 16.5f * sf)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(ON_ACCENT)
            background = GradientDrawable().apply {
                setColor(accentColor)
                cornerRadius = u(16f).toFloat()
            }
            minHeight = u(54f)
            setPadding(u(26f), u(12f), u(26f), u(12f))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                d.setOnCancelListener(null)
                d.dismiss()
                onPositive()
            }
        }
        btnRow.addView(posBtn)
        root.addView(btnRow)

        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.setCancelable(true)
        d.setCanceledOnTouchOutside(true)
        if (onCancel != null) {
            d.setOnCancelListener { onCancel() }
        }
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = context.resources.displayMetrics
            val maxW = (dm.widthPixels * if (dm.widthPixels > dm.heightPixels) 0.64f else 0.90f).roundToInt()
            setLayout(maxW.coerceAtMost(u(760f)), WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.76f)
        }
        d.show()
        return d
    }

    data class ModeOption(
        val label: String,
        val desc: String,
        val selected: Boolean,
        val onSelect: () -> Unit,
    )

    fun showModePicker(
        context: Context,
        title: String,
        options: List<ModeOption>,
        cancelLabel: String,
    ): Dialog {
        val sf = PanelScale.factor(context)
        fun u(v: Float): Int = (v * sf).roundToInt()

        val d = Dialog(context)
        val cardBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(BG_TOP, BG_BOTTOM),
        ).apply {
            cornerRadius = u(24f).toFloat()
            setStroke(u(2f).coerceAtLeast(2), ACCENT)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(u(28f), u(24f), u(28f), u(22f))
        }

        root.addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 22f * sf)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(TEXT_MAIN)
            setPadding(0, 0, 0, u(16f))
        })

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        options.forEach { opt ->
            val optCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(if (opt.selected) 0xFF0E2C30.toInt() else BTN_SEC_BG)
                    cornerRadius = u(16f).toFloat()
                    setStroke(u(1.5f).coerceAtLeast(2), if (opt.selected) ACCENT else BTN_SEC_STROKE)
                }
                setPadding(u(18f), u(14f), u(18f), u(14f))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    d.dismiss()
                    opt.onSelect()
                }
            }
            optCard.addView(TextView(context).apply {
                text = (if (opt.selected) "✓ " else "") + opt.label
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 17f * sf)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(if (opt.selected) ACCENT else TEXT_MAIN)
            })
            optCard.addView(TextView(context).apply {
                text = opt.desc
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * sf)
                setTextColor(TEXT_BODY)
                setLineSpacing(0f, 1.2f)
                setPadding(0, u(4f), 0, 0)
            })
            listContainer.addView(
                optCard,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = u(10f) },
            )
        }

        if (options.size > 4) {
            val dm = context.resources.displayMetrics
            val maxListH = (dm.heightPixels * 0.56f).roundToInt().coerceAtLeast(u(260f))
            val sv = android.widget.ScrollView(context).apply {
                overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
                addView(listContainer)
            }
            root.addView(
                sv,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    maxListH,
                ),
            )
        } else {
            root.addView(listContainer)
        }

        val cancelRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, u(6f), 0, 0)
        }
        cancelRow.addView(TextView(context).apply {
            text = cancelLabel
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 15.5f * sf)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(TEXT_MAIN)
            background = GradientDrawable().apply {
                setColor(BTN_SEC_BG)
                cornerRadius = u(16f).toFloat()
                setStroke(u(1.5f).coerceAtLeast(2), BTN_SEC_STROKE)
            }
            minHeight = u(48f)
            setPadding(u(22f), u(10f), u(22f), u(10f))
            isClickable = true
            isFocusable = true
            setOnClickListener { d.dismiss() }
        })
        root.addView(cancelRow)

        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(root)
        d.setCancelable(true)
        d.setCanceledOnTouchOutside(true)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = context.resources.displayMetrics
            val maxW = (dm.widthPixels * if (dm.widthPixels > dm.heightPixels) 0.68f else 0.92f).roundToInt()
            setLayout(maxW.coerceAtMost(u(820f)), WindowManager.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.76f)
        }
        d.show()
        return d
    }
}
