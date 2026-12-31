package com.headqlink.unit.look

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.headqlink.unit.extended.PanelLook
import kotlin.math.roundToInt

/** The Theme and Background pickers, used from the home editor and from both settings screens. */
object HomeLookDialogs {

    private fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).roundToInt()

    private fun chipBackground(c: Context, selected: Boolean, radiusDp: Int = 16): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(c, radiusDp).toFloat()
            setColor(if (selected) LookApplier.accentBg(c) else LookApplier.tone(0xFF182230.toInt()))
            setStroke(dp(c, if (selected) 2 else 1), if (selected) LookApplier.accent(c) else LookApplier.tone(0xFF2E4256.toInt()))
        }

    private fun sectionTitle(c: Context, res: Int): TextView = TextView(c).apply {
        setText(res)
        setTextColor(LookApplier.tone(ContextCompat.getColor(c, R.color.hql_text_dim)))
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setPadding(0, dp(c, 18), 0, dp(c, 8))
    }

    private fun row(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun chip(c: Context, text: String, selected: Boolean, face: Typeface? = null, onClick: () -> Unit): TextView =
        TextView(c).apply {
            this.text = text
            textSize = 16f
            gravity = Gravity.CENTER
            minHeight = dp(c, 52)
            minWidth = dp(c, 52)
            setPadding(dp(c, 18), 0, dp(c, 18), 0)
            setTextColor(if (selected) LookApplier.accent(c) else LookApplier.tone(ContextCompat.getColor(c, R.color.hql_text)))
            typeface = face ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = chipBackground(c, selected)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun LinearLayout.addSpaced(c: Context, v: View, weight: Float = 0f) {
        addView(v, LinearLayout.LayoutParams(if (weight > 0f) 0 else ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, weight).apply {
            marginEnd = dp(c, 10)
            bottomMargin = dp(c, 10)
        })
    }

    // ------------------------------------------------------------------ theme

    /** [onChanged] runs once, when the dialog closes, if anything changed. */
    fun showThemePicker(context: Context, onChanged: () -> Unit) {
        HomeLook.ensureLoaded(context)
        val startRevision = HomeLook.revision
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 24), dp(context, 12), dp(context, 24), dp(context, 8))
        }
        val scroll = ScrollView(context).apply { addView(content) }

        fun render() {
            themeDialog?.takeIf { it.isShowing }?.let { tintButtons(it) }
            content.removeAllViews()
            // Whole themes: rows of three cards, each name written in its own lettering.
            val themes = QonectaThemes.HOME
            for (start in themes.indices step 3) {
                val r = row(context)
                for (t in themes.subList(start, minOf(start + 3, themes.size))) {
                    r.addSpaced(context, themeCard(context, t, HomeLook.themeId == t.id) {
                        QonectaThemes.applyToHome(context, t)
                        render()
                    }, 1f)
                }
                // A short last row keeps the same card width as the rows above.
                repeat(start + 3 - minOf(start + 3, themes.size)) { r.addSpaced(context, View(context), 1f) }
                content.addView(r)
            }

            content.addView(sectionTitle(context, R.string.ql_theme_section_single))

            content.addView(sectionTitle(context, R.string.ql_opt_font).apply { setPadding(0, dp(context, 4), 0, dp(context, 6)) })
            val fonts = row(context)
            for (f in QFonts.ALL) {
                fonts.addSpaced(context, chip(context, context.getString(f.labelRes), HomeLook.fontId == f.id, QFonts.preview(context, f)) {
                    HomeLook.setFontId(context, f.id); QonectaThemes.markHomeCustom(context); render()
                })
            }
            content.addView(wrapScroll(context, fonts))

            content.addView(sectionTitle(context, R.string.ql_opt_icons).apply { setPadding(0, dp(context, 4), 0, dp(context, 6)) })
            val icons = row(context)
            for ((style, res) in listOf(PanelLook.ICONS_EMOJI to R.string.ql_icons_emoji, PanelLook.ICONS_LINE to R.string.ql_icons_line, PanelLook.ICONS_TEXT to R.string.ql_icons_text)) {
                icons.addSpaced(context, chip(context, context.getString(res), HomeLook.iconStyle == style) {
                    HomeLook.setIconStyle(context, style); QonectaThemes.markHomeCustom(context); render()
                })
            }
            content.addView(icons)

            content.addView(sectionTitle(context, R.string.ql_opt_corners).apply { setPadding(0, dp(context, 4), 0, dp(context, 6)) })
            val corners = row(context)
            for ((style, res) in listOf(PanelLook.CORNER_ROUNDED to R.string.ql_corner_rounded, PanelLook.CORNER_SPORT to R.string.ql_corner_sport, PanelLook.CORNER_CAPSULE to R.string.ql_corner_capsule)) {
                val radius = when (style) { PanelLook.CORNER_SPORT -> 5; PanelLook.CORNER_CAPSULE -> 26; else -> 14 }
                corners.addSpaced(context, chip(context, context.getString(res), HomeLook.cornerStyle == style) {
                    HomeLook.setCornerStyle(context, style); QonectaThemes.markHomeCustom(context); render()
                }.apply { background = chipBackground(context, HomeLook.cornerStyle == style, radius) })
            }
            content.addView(corners)

            content.addView(sectionTitle(context, R.string.ql_opt_accent).apply { setPadding(0, dp(context, 4), 0, dp(context, 6)) })
            val swatches = row(context)
            for (p in PanelLook.PRESETS) {
                val selected = HomeLook.presetId == p.id
                swatches.addSpaced(context, FrameLayout(context).apply {
                    contentDescription = PanelLook.presetLabel(context, p)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(p.accentNight)
                        setStroke(dp(context, if (selected) 4 else 1), if (selected) 0xFFFFFFFF.toInt() else 0x66FFFFFF)
                    }
                    isClickable = true
                    setOnClickListener { HomeLook.selectPreset(context, p.id); QonectaThemes.markHomeCustom(context); render() }
                    layoutParams = LinearLayout.LayoutParams(dp(context, 52), dp(context, 52))
                }.also { it.minimumWidth = dp(context, 52); it.minimumHeight = dp(context, 52) })
            }
            content.addView(wrapScroll(context, swatches))

            content.addView(sectionTitle(context, R.string.ql_opt_size).apply { setPadding(0, dp(context, 4), 0, dp(context, 6)) })
            val sizes = row(context)
            for (pct in intArrayOf(92, 100, 110, 115, 120)) {
                sizes.addSpaced(context, chip(context, "$pct %", HomeLook.uiScalePct == pct) {
                    HomeLook.setUiScalePct(context, pct); QonectaThemes.markHomeCustom(context); render()
                })
            }
            content.addView(sizes)
        }
        render()

        themeDialog = MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(R.string.ql_theme_title)
            .setView(scroll)
            .setPositiveButton(R.string.ql_edit_done, null)
            .setOnDismissListener { themeDialog = null; if (HomeLook.revision != startRevision) onChanged() }
            .show()
            .also { tintButtons(it) }
    }

    private var themeDialog: androidx.appcompat.app.AlertDialog? = null

    /** Dialog buttons in the theme accent instead of the style's fixed turquoise. */
    fun tintButtons(d: androidx.appcompat.app.AlertDialog) {
        val accent = LookApplier.accent(d.context)
        for (which in intArrayOf(android.content.DialogInterface.BUTTON_POSITIVE, android.content.DialogInterface.BUTTON_NEGATIVE, android.content.DialogInterface.BUTTON_NEUTRAL)) {
            d.getButton(which)?.setTextColor(accent)
        }
        LookApplier.toneWindow(d.window)
        d.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.let { it.setTextColor(LookApplier.tone(it.currentTextColor)) }
        d.findViewById<TextView>(android.R.id.message)?.let { it.setTextColor(LookApplier.tone(it.currentTextColor)) }
    }

    private fun wrapScroll(c: Context, inner: View): View =
        android.widget.HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            addView(inner)
        }

    private fun themeCard(c: Context, t: QonectaThemes.Theme, selected: Boolean, onClick: () -> Unit): View {
        val preset = PanelLook.PRESETS.firstOrNull { it.id == t.accentPresetId } ?: PanelLook.PRESETS[0]
        val previewAccent = if (t.id == QonectaThemes.BRISA) 0xFF75B6FF.toInt() else preset.accentNight
        val radius = when (t.cornerStyle) { PanelLook.CORNER_SPORT -> 6; PanelLook.CORNER_CAPSULE -> 30; else -> 18 }
        val font = QFonts.byId(t.fontId)
        // Each card shows its own theme, whichever one is on: the sober one is grey even from a blue home.
        fun own(color: Int) = if (t.neutralHome) LookApplier.grey(color) else color
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 16))
            minimumHeight = dp(c, 132)
            background = GradientDrawable().apply {
                cornerRadius = dp(c, radius).toFloat()
                setColor(if (t.oledBlack) 0xFF000000.toInt() else own(0xFF121821.toInt()))
                val edge = when (t.borderStyle) {
                    PanelLook.BORDER_NEON -> previewAccent
                    PanelLook.BORDER_NONE -> 0x22FFFFFF
                    else -> own(0xFF2E4256.toInt())
                }
                setStroke(dp(c, if (selected) 3 else 1), if (selected) previewAccent else edge)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        // The accent as a short bar of light, the way a dashboard shows its colour.
        card.addView(View(c).apply {
            background = GradientDrawable().apply { cornerRadius = dp(c, 3).toFloat(); setColor(previewAccent) }
        }, LinearLayout.LayoutParams(dp(c, 36), dp(c, 5)).apply { bottomMargin = dp(c, 12) })
        card.addView(TextView(c).apply {
            setText(t.labelRes)
            setTextColor(if (selected) previewAccent else own(ContextCompat.getColor(c, R.color.hql_text)))
            textSize = 22f * t.uiScalePct / 100f
            typeface = QFonts.preview(c, font)
        })
        card.addView(TextView(c).apply {
            setText(t.descRes)
            setTextColor(own(ContextCompat.getColor(c, R.color.hql_text_dim)))
            textSize = 13.5f
            setPadding(0, dp(c, 6), 0, 0)
        })
        return card
    }

    // ------------------------------------------------------------------ background

    fun showBackgroundPicker(context: Context, onPickImage: () -> Unit, onChanged: () -> Unit) {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 24), dp(context, 12), dp(context, 24), dp(context, 8))
        }
        val scroll = ScrollView(context).apply { addView(content) }
        var dialog: androidx.appcompat.app.AlertDialog? = null

        fun render() {
            content.removeAllViews()
            val current = HomeLayout.background(context)
            val tiles = row(context)
            val modes = buildList {
                add(HomeLayout.BG_NONE to R.string.ql_bg_none)
                add(HomeLayout.BG_AURORA to R.string.ql_bg_aurora)
                add(HomeLayout.BG_ROAD to R.string.ql_bg_road)
                add(HomeLayout.BG_CONTOUR to R.string.ql_bg_contour)
                if (HomeLayout.imageFile(context).exists()) add(HomeLayout.BG_IMAGE to R.string.ql_bg_image)
            }
            for ((mode, label) in modes) {
                tiles.addSpaced(context, backgroundTile(context, mode, label, current == mode) {
                    HomeLayout.setBackground(context, mode)
                    onChanged()
                    render()
                })
            }
            content.addView(wrapScroll(context, tiles))

            content.addView(chip(context, context.getString(R.string.ql_bg_pick), false) {
                dialog?.dismiss()
                onPickImage()
            }.apply {
                setCompoundDrawablesRelativeWithIntrinsicBounds(ContextCompat.getDrawable(context, R.drawable.ql_image)?.mutate()?.also { it.setTint(LookApplier.accent(context)) }, null, null, null)
                compoundDrawablePadding = dp(context, 10)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(context, 8) })
            content.addView(TextView(context).apply {
                setText(R.string.ql_bg_pick_hint)
                setTextColor(LookApplier.tone(ContextCompat.getColor(context, R.color.hql_text_faint)))
                textSize = 13f
                setPadding(0, dp(context, 6), 0, 0)
            })

            // Only where Leapmotor's wallpaper app is: removes a picture set from the car's gallery (#224).
            if (hasCarWallpaper(context)) {
                content.addView(chip(context, context.getString(R.string.ql_bg_car_reset), false) {
                    confirmFactoryWallpaper(context)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(context, 16) })
            }

            // Brisa writes on a plate of its own: there the picture cannot hide the lettering.
            if (current != HomeLayout.BG_NONE && !HomeLook.brisa) {
                content.addView(sectionTitle(context, R.string.ql_bg_ink))
                val inks = row(context)
                val labels = mapOf(HomeInk.AUTO to R.string.ql_bg_ink_auto, HomeInk.WHITE to R.string.ql_bg_ink_white, HomeInk.BLACK to R.string.ql_bg_ink_black)
                for (mode in HomeInk.MODES) inks.addSpaced(context, chip(context, context.getString(labels.getValue(mode)), HomeLayout.ink(context) == mode) {
                    HomeLayout.setInk(context, mode)
                    onChanged()
                    render()
                })
                content.addView(wrapScroll(context, inks))
                content.addView(TextView(context).apply {
                    setText(R.string.ql_bg_ink_hint)
                    setTextColor(LookApplier.tone(ContextCompat.getColor(context, R.color.hql_text_faint)))
                    textSize = 13f
                })
            }

            if (current != HomeLayout.BG_NONE) {
                val label = sectionTitle(context, R.string.ql_bg_title).apply {
                    text = context.getString(R.string.ql_bg_dim, HomeLayout.dimPct(context))
                }
                content.addView(label)
                content.addView(SeekBar(context).apply {
                    max = 85
                    progress = HomeLayout.dimPct(context)
                    minimumHeight = dp(context, 48)
                    progressTintList = ColorStateList.valueOf(LookApplier.accent(context))
                    thumbTintList = ColorStateList.valueOf(LookApplier.accent(context))
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                            label.text = context.getString(R.string.ql_bg_dim, p)
                        }
                        override fun onStartTrackingTouch(sb: SeekBar?) {}
                        override fun onStopTrackingTouch(sb: SeekBar?) {
                            HomeLayout.setDimPct(context, sb?.progress ?: 45)
                            onChanged()
                        }
                    })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 48)))
            }
        }
        render()

        dialog = MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(R.string.ql_bg_title)
            .setView(scroll)
            .setPositiveButton(R.string.ql_edit_done, null)
            .show()
            .also { tintButtons(it) }
    }

    /**
     * A picture set from the car's gallery replaces whatever drew the home wallpaper, and Leapmotor's app
     * may then no longer be able to bring its own back (#224). This asks Android for the factory one.
     */
    private fun confirmFactoryWallpaper(context: Context) {
        MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(R.string.ql_bg_car_reset_title)
            .setMessage(R.string.ql_bg_car_reset_msg)
            .setNegativeButton(R.string.ql_bg_car_reset_no, null)
            .setPositiveButton(R.string.ql_bg_car_reset_yes) { _, _ ->
                val app = context.applicationContext
                val before = CarWallpaper.describe(app)
                val ok = runCatching { android.app.WallpaperManager.getInstance(app).clearWallpaper() }
                com.andrerinas.openheadunit.utils.AppLog.i("CarWallpaper: factory asked, before=$before, after=${CarWallpaper.describe(app)}, error=${ok.exceptionOrNull()}")
                android.widget.Toast.makeText(app, if (ok.isSuccess) R.string.ql_bg_car_reset_done else R.string.ql_bg_car_reset_failed, android.widget.Toast.LENGTH_LONG).show()
            }
            .show()
            .also { tintButtons(it) }
    }

    /** Whether the unit has Leapmotor's own wallpaper app (seen on the C10). */
    private fun hasCarWallpaper(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo("com.leapmotor.wallpaper", 0)
    }.isSuccess

    private fun backgroundTile(c: Context, mode: String, labelRes: Int, selected: Boolean, onClick: () -> Unit): View {
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val preview = object : View(c) {
            private val clip = android.graphics.Path()
            override fun onDraw(canvas: android.graphics.Canvas) {
                clip.reset()
                val r = dp(c, 12).toFloat()
                clip.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, android.graphics.Path.Direction.CW)
                canvas.save()
                canvas.clipPath(clip)
                super.onDraw(canvas)
                canvas.restore()
            }
        }.apply {
            val img = if (mode == HomeLayout.BG_IMAGE) runCatching {
                android.graphics.BitmapFactory.decodeFile(HomeLayout.imageFile(c).absolutePath, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 })
            }.getOrNull() else null
            background = if (mode == HomeLayout.BG_NONE) GradientDrawable().apply { setColor(LookApplier.tone(ContextCompat.getColor(c, R.color.hql_bg))) }
            else HomeBackgroundDrawable(mode, img, HomeLayout.dimPct(c) / 2, LookApplier.accent(c), LookApplier.tone(ContextCompat.getColor(c, R.color.hql_bg)), c.resources.displayMetrics.density / 3f, c.resources)
            foreground = GradientDrawable().apply {
                cornerRadius = dp(c, 12).toFloat()
                setStroke(dp(c, if (selected) 3 else 1), if (selected) LookApplier.accent(c) else LookApplier.tone(0xFF2E4256.toInt()))
            }
        }
        col.addView(preview, LinearLayout.LayoutParams(dp(c, 168), dp(c, 96)))
        col.addView(TextView(c).apply {
            setText(labelRes)
            setTextColor(if (selected) LookApplier.accent(c) else LookApplier.tone(ContextCompat.getColor(c, R.color.hql_text)))
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
            setPadding(0, dp(c, 8), 0, 0)
        })
        return col
    }

    fun confirmReset(context: Context, onConfirm: () -> Unit) {
        MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(R.string.ql_edit_reset_title)
            .setMessage(R.string.ql_edit_reset_msg)
            .setPositiveButton(R.string.ql_edit_reset) { _, _ -> onConfirm() }
            .setNegativeButton(R.string.cancel, null)
            .show()
            .also { tintButtons(it) }
    }
}
