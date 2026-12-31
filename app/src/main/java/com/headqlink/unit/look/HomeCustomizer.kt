package com.headqlink.unit.look

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.google.android.material.button.MaterialButton
import com.headqlink.unit.extended.PanelLook
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Applies the driver's home-screen choices (HomeLayout + the shared theme) to the inflated home
 * and runs the "Edit home screen" mode.
 *
 * The home code keeps doing what it always did (texts, colours, which buttons make sense right
 * now); this runs after each refresh and only hides, reorders and re-skins on top of it.
 */
class HomeCustomizer(
    private val root: View,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        /** Re-runs the home screen's own refresh (texts, colours, code-driven visibility). */
        fun refreshHome()
        /** Opens the system picker for the background picture. */
        fun pickBackgroundImage(): Boolean
        /** Builds the home view again from scratch (after a theme change). */
        fun rebuildHome()
    }

    data class Item(
        val key: String,
        val group: String?,
        val views: List<View>,
        val hideable: Boolean,
    ) {
        val resizable: Boolean get() = key !in HomeLayout.NOT_RESIZABLE
    }

    private val ctx get() = root.context
    private val originalRootBackground: Drawable? = root.background
    private val hiddenByUs = HashSet<View>()
    private var overlay: HomeEditOverlay? = null
    private var appliedBgKey: String? = null
    val lookRevision: Int = HomeLook.revision

    var editing = false
        private set

    // ------------------------------------------------------------------ views

    private fun v(id: Int): View? = root.findViewById(id)

    private val headerBar: ViewGroup? get() = v(R.id.home_header_bar) as? ViewGroup
    private val heroCard: ViewGroup? get() = v(R.id.hero_connection_card) as? ViewGroup
    private val pairedDock: View? get() = v(R.id.home_paired_dock)

    private fun headerView(key: String): View? = when (key) {
        "car" -> v(R.id.car_status_button)
        "extended" -> v(R.id.extended_toggle_button)
        "companion" -> v(R.id.companion_pair_button)
        "carbar" -> v(R.id.car_bar_toggle_button)
        "cluster" -> v(R.id.cluster_toggle_button)
        "files" -> v(R.id.home_files_button)
        "coffee" -> v(R.id.home_coffee_button)
        "settings" -> v(R.id.settings_button)
        "exit" -> v(R.id.exit_button)
        else -> null
    }

    /** The ring and whatever frame holds only it. */
    private fun ringBox(): View? {
        val ring = v(R.id.connection_ring_view) ?: return null
        val parent = ring.parent as? ViewGroup
        return if (parent != null && parent.childCount == 1 && parent !== heroCard) parent else ring
    }

    /** The left half of the connection card (everything but the ring), when the card is split in two. */
    private fun heroMain(): View? {
        val card = heroCard ?: return null
        var cur: View? = v(R.id.wifi_button) ?: return null
        while (cur != null && cur.parent !== card) cur = cur.parent as? View
        return cur
    }

    private fun heroSplit(): Boolean {
        val card = heroCard ?: return false
        val main = heroMain() ?: return false
        val ring = ringBox() ?: return false
        return main.parent === card && ring.parent === card && card.childCount == 2
    }

    /** The direct child of the card's left half that holds the view [id]. */
    private fun columnChild(id: Int): View? {
        val main = heroMain() as? ViewGroup ?: return null
        var cur: View? = v(id) ?: return null
        while (cur != null && cur.parent !== main) cur = cur.parent as? View
        return cur
    }

    /** The blocks of the left half that really are its direct children here (the layout may differ in portrait). */
    private fun columnBlocks(): Map<String, List<View>> {
        val main = heroMain() as? ViewGroup ?: return emptyMap()
        val out = LinkedHashMap<String, List<View>>()
        for (k in HomeLayout.COLUMN_KEYS) {
            val views = viewsFor(k).filter { it.parent === main }
            if (views.isNotEmpty()) out[k] = views
        }
        // A view in two blocks would be moved twice: then nothing moves.
        val all = out.values.flatten()
        return if (all.size == all.toSet().size) out else emptyMap()
    }

    /** The logo and the name with what hangs under it: one block of the header. */
    private fun brandViews(): List<View> {
        val bar = headerBar ?: return emptyList()
        var name: View? = v(R.id.home_version_badge) ?: return emptyList()
        while (name != null && name.parent !== bar) name = name.parent as? View
        val logo = (0 until bar.childCount).map { bar.getChildAt(it) }.firstOrNull { it is android.widget.ImageView }
        return listOfNotNull(logo, name)
    }

    /** The title's side of the row it shares with the car card. */
    private fun headline(): View? {
        val row = v(R.id.hero_top_row) as? ViewGroup ?: return null
        var cur: View? = v(R.id.connection_status) ?: return null
        while (cur != null && cur.parent !== row) cur = cur.parent as? View
        return cur
    }

    /** The title and the car card, when both are there side by side to change places. */
    private fun statusPair(): Map<String, View> {
        val row = v(R.id.hero_top_row) as? ViewGroup ?: return emptyMap()
        val title = headline() ?: return emptyMap()
        val card = viewsFor("carcard").firstOrNull()?.takeIf { it.parent === row } ?: return emptyMap()
        return mapOf("headline" to title, "carcard" to card)
    }

    fun viewsFor(key: String): List<View> = when (key) {
        "brand" -> brandViews()
        "headline" -> listOfNotNull(headline())
        in HomeLayout.HEADER_KEYS -> listOfNotNull(headerView(key))
        "version" -> listOfNotNull(v(R.id.home_version_badge))
        "hwdots" -> listOfNotNull(v(R.id.hw_dot_bt)?.parent as? View)
        "pin" -> listOfNotNull(v(R.id.home_startup_pin_btn))
        "subtitle" -> listOfNotNull(v(R.id.hero_subtitle_text))
        "carcard" -> listOfNotNull((v(R.id.home_car_card) as? HomeCarCardView)?.takeIf { it.fitsScreen })
        "transport" -> listOfNotNull(
            v(R.id.home_transport_label),
            v(R.id.mode_btn_wifi_direct)?.parent as? View,
            v(R.id.mode_active_explanation),
        )
        "tabs" -> listOfNotNull(columnChild(R.id.proto_tab_aa))
        "status" -> listOfNotNull(columnChild(R.id.connection_status))
        "connect" -> listOfNotNull(columnChild(R.id.wifi_button))
        "ring" -> listOfNotNull(ringBox())
        "heroMain" -> listOfNotNull(heroMain())
        "hero" -> listOfNotNull(heroCard)
        "paired" -> listOfNotNull(pairedDock)
        else -> emptyList()
    }

    /** What the editor shows: every hideable or movable thing that exists in this layout. */
    fun items(): List<Item> {
        val out = ArrayList<Item>()
        for (k in HomeLayout.headerOrder(ctx)) {
            val views = viewsFor(k)
            if (views.isNotEmpty()) out += Item(k, HomeLayout.GROUP_HEADER, views, k in HomeLayout.HIDEABLE_KEYS)
        }
        val pair = statusPair()
        for (k in listOf("version", "hwdots", "pin", "subtitle", "carcard")) {
            if (k == "carcard" && pair.isNotEmpty()) continue
            val views = viewsFor(k)
            if (views.isNotEmpty()) out += Item(k, null, views, true)
        }
        if (pair.isNotEmpty()) {
            out += Item("headline", HomeLayout.GROUP_STATUS, listOf(pair.getValue("headline")), false)
            out += Item("carcard", HomeLayout.GROUP_STATUS, listOf(pair.getValue("carcard")), true)
        }
        // The blocks of the left half of the card, which change places among themselves.
        val column = columnBlocks()
        if (column.size > 1) {
            for (k in HomeLayout.columnOrder(ctx)) column[k]?.let { out += Item(k, HomeLayout.GROUP_COLUMN, it, true) }
        } else {
            viewsFor("transport").takeIf { it.isNotEmpty() }?.let { out += Item("transport", null, it, true) }
        }
        if (heroSplit()) {
            out += Item("ring", HomeLayout.GROUP_HERO, viewsFor("ring"), true)
            out += Item("heroMain", HomeLayout.GROUP_HERO, viewsFor("heroMain"), false)
        } else {
            viewsFor("ring").takeIf { it.isNotEmpty() }?.let { out += Item("ring", null, it, true) }
        }
        out += Item("hero", HomeLayout.GROUP_SECTIONS, viewsFor("hero"), false)
        viewsFor("paired").takeIf { it.isNotEmpty() }?.let { out += Item("paired", HomeLayout.GROUP_SECTIONS, it, true) }
        return out
    }

    fun groupOrder(group: String): List<String> = when (group) {
        HomeLayout.GROUP_HEADER -> HomeLayout.headerOrder(ctx)
        HomeLayout.GROUP_SECTIONS -> HomeLayout.sectionOrder(ctx)
        HomeLayout.GROUP_HERO -> HomeLayout.heroOrder(ctx)
        HomeLayout.GROUP_COLUMN -> HomeLayout.columnOrder(ctx)
        HomeLayout.GROUP_STATUS -> HomeLayout.statusOrder(ctx)
        else -> emptyList()
    }

    fun groupIsHorizontal(group: String): Boolean = when (group) {
        HomeLayout.GROUP_HEADER, HomeLayout.GROUP_STATUS -> true
        HomeLayout.GROUP_HERO -> (heroCard as? android.widget.LinearLayout)?.orientation != android.widget.LinearLayout.VERTICAL
        else -> false
    }

    // ------------------------------------------------------------------ lifecycle

    /** Call once the home view is built. */
    fun attach() {
        applyOrder()
        installLongPress()
        // The picture behind the lettering is another one once it moves (first layout, split screen, edited order).
        v(R.id.home_app_name)?.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (l != ol || t != ot || r != or || b != ob) root.post { applyInk() }
        }
        applyBackground()
        afterRefresh()
        if (resumeEditing) {
            resumeEditing = false
            root.post { enterEdit() }
        }
    }

    fun detach() {
        exitEdit(save = false)
    }

    /** Call at the end of every home refresh. */
    fun afterRefresh() {
        applyHidden()
        applyIcons()
        applyCardTranslucency()
        LookApplier.apply(root, scaleText = true)
        if (HomeLook.companionStyle) CompanionScene.style(root)
        applySizes()
        refitIfChanged()
        applyInk()
        overlay?.invalidate()
    }

    // ------------------------------------------------------------------ order

    fun applyOrder() {
        reorderBlocks(headerBar, HomeLayout.headerOrder(ctx).map { viewsFor(it) }.filter { b -> b.isNotEmpty() && b.all { it.parent === headerBar } })
        statusPair().takeIf { it.isNotEmpty() }?.let { pair ->
            reorder(v(R.id.hero_top_row) as? ViewGroup, HomeLayout.statusOrder(ctx).mapNotNull { k -> pair[k]?.let { k to it } })
        }
        val sectionParent = heroCard?.parent as? ViewGroup
        reorder(sectionParent, HomeLayout.sectionOrder(ctx).mapNotNull { k -> viewsFor(k).firstOrNull()?.let { k to it } })
        if (heroSplit()) {
            reorder(heroCard, HomeLayout.heroOrder(ctx).mapNotNull { k -> viewsFor(k).firstOrNull()?.let { k to it } })
        }
        val column = columnBlocks()
        if (column.size > 1) reorderBlocks(heroMain() as? ViewGroup, HomeLayout.columnOrder(ctx).mapNotNull { column[it] })
    }

    /** As [reorder], for blocks of several views that stay together. */
    private fun reorderBlocks(parent: ViewGroup?, blocks: List<List<View>>) {
        if (parent == null || blocks.size < 2) return
        val views = blocks.flatten()
        if (views.any { it.parent !== parent }) return
        val slots = views.map { parent.indexOfChild(it) }.sorted()
        if (slots.map { parent.getChildAt(it) } == views) return
        for (s in slots.sortedDescending()) parent.removeViewAt(s)
        for ((i, s) in slots.withIndex()) parent.addView(views[i], s)
    }

    // ------------------------------------------------------------------ fit

    private var fitSignature = ""

    /** What decides how much room the cover needs: what shows, and how long its two big texts are. */
    private fun contentSignature(): String = buildString {
        fun walk(view: View, depth: Int) {
            append(if (view.visibility == View.VISIBLE) '1' else '0')
            if (view is ViewGroup && depth < 4 && view.visibility == View.VISIBLE) for (i in 0 until view.childCount) walk(view.getChildAt(i), depth + 1)
        }
        (root as? ViewGroup)?.getChildAt(0)?.let { walk(it, 0) }
        append('|').append((v(R.id.connection_status) as? android.widget.TextView)?.text?.length ?: 0)
        append('|').append((v(R.id.hero_subtitle_text) as? android.widget.TextView)?.text?.length ?: 0)
        append('|').append(HomeLayout.sizes(ctx)).append('|').append(editing)
    }

    /** The cover may grow back only when what it shows changed, not on every refresh (see [FitScrollView.refit]). */
    private fun refitIfChanged() {
        val sig = contentSignature()
        if (sig == fitSignature) return
        fitSignature = sig
        (root as? FitScrollView)?.refit()
    }

    // ------------------------------------------------------------------ sizes

    fun sizePct(key: String): Int = HomeLayout.sizePct(ctx, key)

    /** One step bigger or smaller. The cover still fits: the rest gives way (see [FitScrollView]). */
    fun resize(key: String, up: Boolean): Int {
        val next = HomeLayout.stepSize(sizePct(key), up)
        HomeLayout.setSizePct(ctx, key, next)
        applySizes()
        (root as? FitScrollView)?.refit()
        AppLog.i("HomeLook: size of $key -> $next %")
        return next
    }

    private fun applySizes() {
        val sizes = HomeLayout.sizes(ctx)
        val factors = HashMap<View, Float>()
        for ((key, pct) in sizes) for (view in viewsFor(key)) factors[view] = (factors[view] ?: 1f) * pct / 100f
        HomeZoom.apply(root, factors)
    }

    /** Puts [items] into the slots they already occupy in [parent], in the given order. */
    private fun reorder(parent: ViewGroup?, items: List<Pair<String, View>>) {
        if (parent == null || items.size < 2) return
        val views = items.map { it.second }.filter { it.parent === parent }
        if (views.size < 2) return
        val slots = views.map { parent.indexOfChild(it) }.sorted()
        val current = slots.map { parent.getChildAt(it) }
        if (current == views) return
        for (s in slots.sortedDescending()) parent.removeViewAt(s)
        for ((i, s) in slots.withIndex()) parent.addView(views[i], s)
    }

    fun moveItem(group: String, key: String, newOrder: List<String>) {
        HomeLayout.setOrder(ctx, group, newOrder)
        applyOrder()
        (root as? FitScrollView)?.refit()
        AppLog.i("HomeLook: moved $key in $group -> ${newOrder.joinToString(",")}")
    }

    // ------------------------------------------------------------------ visibility

    fun isHidden(key: String) = key in HomeLayout.hidden(ctx)

    fun toggleHidden(key: String) {
        val hide = !isHidden(key)
        HomeLayout.setHidden(ctx, key, hide)
        if (!hide) {
            // Let the home code decide again whether the item makes sense right now.
            for (view in viewsFor(key)) {
                view.alpha = 1f
                if (hiddenByUs.remove(view)) view.visibility = View.VISIBLE
            }
            callbacks.refreshHome()
        } else {
            applyHidden()
        }
        (root as? FitScrollView)?.refit()
        overlay?.invalidate()
    }

    private fun applyHidden() {
        val hidden = HomeLayout.hidden(ctx)
        for (key in HomeLayout.HIDEABLE_KEYS) {
            val views = viewsFor(key)
            if (key in hidden) {
                for (view in views) {
                    if (editing) {
                        if (view.visibility == View.GONE && view in hiddenByUs) view.visibility = View.VISIBLE
                        view.alpha = HIDDEN_ALPHA
                    } else {
                        if (view.visibility != View.GONE) {
                            view.visibility = View.GONE
                            hiddenByUs += view
                        }
                    }
                }
            } else {
                for (view in views) {
                    if (view in hiddenByUs) {
                        hiddenByUs.remove(view)
                        view.visibility = View.VISIBLE
                    }
                    if (view.alpha == HIDDEN_ALPHA) view.alpha = 1f
                }
            }
        }
    }

    // ------------------------------------------------------------------ icons

    private fun lineIcon(key: String): Int = when (key) {
        "car" -> R.drawable.ql_car
        "extended" -> R.drawable.ql_panel
        "companion" -> R.drawable.ql_phone
        "carbar" -> R.drawable.ql_bar
        "cluster" -> R.drawable.ql_cluster
        "files" -> R.drawable.ql_folder
        "settings" -> R.drawable.ql_tune
        "exit" -> R.drawable.ql_power
        else -> 0
    }

    private fun textOnlyLabel(key: String): Int = when (key) {
        "files" -> R.string.ql_btn_files
        else -> 0
    }

    /** The support button is pink as decoration, not to say anything: the sober theme takes it away (it still beats). */
    private fun soberCoffee() {
        if (!HomeLook.neutral) return
        val b = v(R.id.home_coffee_button) as? MaterialButton ?: return
        b.setTextColor(LookApplier.grey(b.currentTextColor))
        b.backgroundTintList = b.backgroundTintList?.let { ColorStateList.valueOf(LookApplier.grey(it.defaultColor)) }
        if (b.icon is BeatingHeart) b.icon = BeatingHeart(b.currentTextColor, b.iconSize)
        b.strokeColor = b.strokeColor?.let { ColorStateList.valueOf(LookApplier.grey(it.defaultColor)) }
    }

    private fun applyIcons() {
        soberCoffee()
        val style = HomeLook.iconStyle
        if (style == PanelLook.ICONS_EMOJI) return
        val density = ctx.resources.displayMetrics.density
        for (key in HomeLayout.HEADER_KEYS) {
            val b = headerView(key) as? MaterialButton ?: continue
            val stripped = stripLeadingSymbols(b.text?.toString().orEmpty())
            val label = stripped.ifBlank {
                if (style == PanelLook.ICONS_TEXT) textOnlyLabel(key).takeIf { it != 0 }?.let { ctx.getString(it) }.orEmpty() else ""
            }
            if (b.text?.toString() != label) b.text = label
            if (key == "coffee" && style != PanelLook.ICONS_TEXT) continue // the heart is the same in every style
            when (style) {
                PanelLook.ICONS_LINE -> {
                    val res = lineIcon(key)
                    if (res != 0 && b.getTag(R.id.ql_tag_base_label) != res) {
                        b.icon = ContextCompat.getDrawable(ctx, res)
                        b.setTag(R.id.ql_tag_base_label, res)
                    }
                    b.iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                    b.iconSize = (max(20f, b.textSize / density * 1.25f) * density).roundToInt()
                    b.iconPadding = if (label.isEmpty()) 0 else (8 * density).roundToInt()
                    b.iconTint = ColorStateList.valueOf(b.currentTextColor)
                }
                PanelLook.ICONS_TEXT -> {
                    if (b.icon != null) b.icon = null
                    if (stripped.isBlank()) fitTextOnly(b)
                }
            }
        }
    }

    /**
     * Files and coffee are 50 dp squares made for one symbol. With words instead of icons they
     * grow to fit the word and take the lettering of the other header buttons.
     */
    private fun fitTextOnly(b: MaterialButton) {
        val ref = v(R.id.settings_button) as? MaterialButton ?: return
        val density = ctx.resources.displayMetrics.density
        val lp = b.layoutParams ?: return
        if (lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
            b.layoutParams = lp
        }
        val pad = (16 * density).roundToInt()
        b.setPaddingRelative(pad, b.paddingTop, pad, b.paddingBottom)
        b.minWidth = (50 * density).roundToInt()
        b.minimumWidth = b.minWidth
        b.isSingleLine = true
        val px = (ref.getTag(R.id.ql_tag_base_text_px) as? Float) ?: ref.textSize
        b.setTag(R.id.ql_tag_base_text_px, px)
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px)
        val tf = (ref.getTag(R.id.ql_tag_base_typeface) as? android.graphics.Typeface) ?: ref.typeface
        if (tf != null) {
            b.setTag(R.id.ql_tag_base_typeface, tf)
            b.typeface = tf
        }
    }

    // ------------------------------------------------------------------ background

    fun applyBackground() {
        val mode = HomeLayout.background(ctx)
        val dim = HomeLayout.dimPct(ctx)
        val file = HomeLayout.imageFile(ctx)
        val key = "$mode|$dim|${if (mode == HomeLayout.BG_IMAGE) file.lastModified() else 0}|${LookApplier.accent(ctx)}|${HomeLook.neutral}"
        if (key == appliedBgKey) return
        appliedBgKey = key
        if (mode == HomeLayout.BG_NONE || (mode == HomeLayout.BG_IMAGE && !file.exists())) {
            root.background = originalRootBackground
        } else {
            val bmp = if (mode == HomeLayout.BG_IMAGE) loadImage(file) else null
            val tinted = (originalRootBackground as? ColorDrawable)?.color ?: ContextCompat.getColor(ctx, R.color.hql_bg)
            val base = if (HomeLook.neutral) LookApplier.grey(tinted) else tinted
            root.background = HomeBackgroundDrawable(mode, bmp, dim, LookApplier.accent(ctx), base, ctx.resources.displayMetrics.density, root.resources)
        }
        applyCardTranslucency()
        applyInk()
    }

    /** White or black for the name, BT · Wi-Fi · USB and the version. Brisa puts a plate behind them, so there it is not needed. */
    private fun applyInk() = HomeInk.apply(root, (root.background as? HomeBackgroundDrawable)?.takeIf { !HomeLook.brisa }, HomeLayout.ink(ctx))

    /** With a background, the cards let some of it through (no blur: it would cost frames on the car). */
    private fun applyCardTranslucency() {
        val on = HomeLayout.background(ctx) != HomeLayout.BG_NONE
        for (card in listOfNotNull(heroCard, pairedDock, v(R.id.wifi_conflict_banner))) {
            val bg = card.background ?: continue
            val want = if (on) CARD_ALPHA else 255
            if (bg.alpha != want) bg.mutate().alpha = want
        }
    }

    fun onImagePicked(uri: Uri) {
        val appCtx = ctx.applicationContext
        Thread {
            val ok = runCatching { copyScaled(appCtx, uri, HomeLayout.imageFile(appCtx)) }.getOrElse {
                AppLog.w("HomeLook: background picture failed: ${it.message}")
                false
            }
            if (!ok) AppLog.w("HomeLook: background picture not usable (it did not open or is not a picture)")
            root.post {
                if (ok) {
                    imageCache = null
                    HomeLayout.setBackground(ctx, HomeLayout.BG_IMAGE)
                    appliedBgKey = null
                    applyBackground()
                } else {
                    Toast.makeText(ctx, R.string.ql_bg_failed, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    // ------------------------------------------------------------------ edit mode

    private fun installLongPress() {
        val enter = View.OnLongClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            enterEdit()
            true
        }
        val targets = ArrayList<View>()
        targets += listOfNotNull(headerBar, heroCard, pairedDock, heroCard?.parent as? View)
        headerBar?.getChildAt(0)?.let { targets += it }
        for (k in HomeLayout.HEADER_KEYS) headerView(k)?.let { targets += it }
        for (t in targets) t.setOnLongClickListener(enter)
    }

    fun enterEdit() {
        if (editing) return
        val content = (root.rootView.findViewById<View>(android.R.id.content) as? FrameLayout) ?: return
        editing = true
        editorOpen = true
        applyHidden()
        (root as? FitScrollView)?.refit()
        val appRoot = root.rootView.findViewById<View>(R.id.root)?.takeIf { it !== root }
        val o = HomeEditOverlay(ctx, this, root as? ScrollView, appRoot)
        content.addView(o, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        overlay = o
        AppLog.i("HomeLook: edit mode on")
    }

    fun exitEdit(save: Boolean = true) {
        if (!editing) return
        editing = false
        editorOpen = false
        overlay?.let { (it.parent as? ViewGroup)?.removeView(it) }
        overlay = null
        for (item in items()) for (view in item.views) if (view.alpha == HIDDEN_ALPHA) view.alpha = 1f
        if (save) {
            callbacks.refreshHome()
            AppLog.i("HomeLook: edit mode off (hidden=${HomeLayout.hidden(ctx).joinToString(",")})")
        }
        (root as? FitScrollView)?.refit()
    }

    fun openThemePicker() {
        HomeLookDialogs.showThemePicker(ctx) {
            resumeEditing = editing
            exitEdit(save = false)
            callbacks.rebuildHome()
        }
    }

    fun openBackgroundPicker() {
        HomeLookDialogs.showBackgroundPicker(
            ctx,
            onPickImage = {
                if (!callbacks.pickBackgroundImage()) {
                    Toast.makeText(ctx, R.string.ql_bg_no_picker, Toast.LENGTH_LONG).show()
                }
            },
            onChanged = {
                appliedBgKey = null
                applyBackground()
            },
        )
    }

    fun confirmReset() {
        HomeLookDialogs.confirmReset(ctx) {
            HomeLayout.reset(ctx)
            imageCache = null
            resumeEditing = editing
            exitEdit(save = false)
            callbacks.rebuildHome()
        }
    }

    companion object {
        const val HIDDEN_ALPHA = 0.32f
        private const val CARD_ALPHA = 200

        /** Set before rebuilding the home so the new view opens straight in edit mode. */
        @Volatile var resumeEditing = false

        /** Set from Settings: the home opens the editor next time it shows. */
        @Volatile var pendingEdit = false

        @Volatile private var editorOpen = false

        /**
         * The driver is editing the home screen (or on the way to it, or back from picking a photo): with a phone
         * connected the projection must not come back in front and hide the editor.
         */
        val keepsHomeInFront: Boolean get() = pendingEdit || resumeEditing || editorOpen

        private var imageCache: Pair<Long, Bitmap>? = null

        private fun loadImage(file: File): Bitmap? {
            val stamp = file.lastModified()
            imageCache?.let { if (it.first == stamp) return it.second }
            val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return null
            imageCache = stamp to bmp
            return bmp
        }

        /** Copies the picked picture, at most 2560 px on its longest side, as JPEG. */
        private fun copyScaled(context: android.content.Context, uri: Uri, out: File): Boolean {
            val cr = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            // Reading only the size returns no bitmap, so the stream is what tells whether it opened.
            val opened = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds); true } ?: false
            if (!opened) return false
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2560) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return false
            val longest = max(bmp.width, bmp.height)
            val scaled = if (longest > 2560) {
                val k = 2560f / longest
                Bitmap.createScaledBitmap(bmp, (bmp.width * k).roundToInt(), (bmp.height * k).roundToInt(), true)
            } else bmp
            val tmp = File(out.parentFile, out.name + ".tmp")
            FileOutputStream(tmp).use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (scaled !== bmp) scaled.recycle()
            bmp.recycle()
            return tmp.renameTo(out) || run { tmp.copyTo(out, overwrite = true); tmp.delete(); true }
        }

        /** "🚗 Car" → "Car", "📱 Companion (2)" → "Companion (2)". */
        fun stripLeadingSymbols(text: String): String {
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                if (Character.isLetterOrDigit(cp)) break
                i += Character.charCount(cp)
            }
            return text.substring(i).trim()
        }
    }
}
