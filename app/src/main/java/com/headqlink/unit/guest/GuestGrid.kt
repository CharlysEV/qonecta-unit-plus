package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.headqlink.unit.extended.PanelFormat
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Name and icon of each guest, read once from its APK (dozens of them, tens of milliseconds each). */
object GuestFaces {
    class Face(val label: String, val icon: Drawable?, val stamp: Long, val google: Boolean)

    private val faces = ConcurrentHashMap<String, Face>()
    private val reader = Executors.newSingleThreadExecutor { Thread(it, "guest-faces") }

    fun known(guest: GuestStore.Guest): Face? = faces[guest.pkg]?.takeIf { it.stamp == guest.apk.lastModified() }

    fun read(ctx: Context, guest: GuestStore.Guest): Face = known(guest) ?: kept(ctx, guest)?.also { faces[guest.pkg] = it } ?: run {
        val info = GuestStore.packageInfo(ctx, guest, 0)
        Face(info?.let { GuestStore.label(ctx, it) } ?: guest.pkg, info?.let { GuestStore.icon(ctx, it) }, guest.apk.lastModified(),
            GuestStore.wantsGoogleServices(ctx, guest))
            .also { faces[guest.pkg] = it; keep(ctx, guest, it) }
    }

    // On disk too, next to the APK: Qonecta starts with the car, and reading dozens of APKs again took many seconds.
    private fun note(guest: GuestStore.Guest) = File(guest.dir, "face.txt")
    private fun picture(guest: GuestStore.Guest) = File(guest.dir, "face.png")

    /** First line of the note: the APK and the language it was read in. */
    private fun mark(ctx: Context, guest: GuestStore.Guest) =
        "${guest.apk.lastModified()} ${ctx.resources.configuration.locales[0].toLanguageTag()}"

    private fun kept(ctx: Context, guest: GuestStore.Guest): Face? = runCatching {
        val lines = note(guest).takeIf { it.isFile }?.readLines() ?: return null
        if (lines.size < 3 || lines[0] != mark(ctx, guest)) return null
        val bitmap = BitmapFactory.decodeFile(picture(guest).path) ?: return null
        Face(lines[2], BitmapDrawable(ctx.resources, bitmap), guest.apk.lastModified(), lines[1] == "g")
    }.getOrNull()

    private fun keep(ctx: Context, guest: GuestStore.Guest, face: Face) {
        val icon = face.icon ?: return
        runCatching {
            val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
            // A copy of the drawable: the one on screen has its own size.
            (icon.constantState?.newDrawable(ctx.resources)?.mutate() ?: return).apply { setBounds(0, 0, 192, 192) }.draw(Canvas(bitmap))
            picture(guest).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            note(guest).writeText("${mark(ctx, guest)}\n${if (face.google) "g" else "-"}\n${face.label.replace('\n', ' ')}")
        }
    }

    /** [use] runs on [on]'s thread: at once when known, else when read. */
    fun load(on: View, guest: GuestStore.Guest, use: (Face) -> Unit) {
        known(guest)?.let { return use(it) }
        val ctx = on.context.applicationContext
        reader.execute { val face = read(ctx, guest); on.post { use(face) } }
    }
}

/** The guests as tiles: a tap opens one, and those already open say so and can be closed from here. */
@SuppressLint("ViewConstructor")
class GuestGrid(
    context: Context, private val onOpen: (GuestStore.Guest) -> Unit, private val onClose: (GuestStore.Guest) -> Unit,
) : ScrollView(context) {
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(16)) }
    private var perRow = 0
    var hidden: Set<String> = emptySet()

    init { addView(column) }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (fitting(w) != perRow) post { refresh() }
    }

    private fun fitting(w: Int) = ((w - dp(16)) / dp(168)).coerceIn(1, 12)

    fun refresh() {
        perRow = fitting(width)
        column.removeAllViews()
        val alive = GuestStore.list(context).filterNot { GuestGoogle.isPiece(it.pkg) || it.pkg in hidden }
            .map { it to (GuestSlots.alive(context, it.pkg) != null) }
        if (alive.isEmpty()) column.addView(TextView(context).apply {
            text = context.qg(R.string.qg_empty_grid)
            textSize = 19f
            setTextColor(PanelFormat.DIM)
            setPadding(dp(12), dp(24), dp(12), dp(24))
        })
        // The open ones first: they are what one comes back for.
        alive.sortedByDescending { it.second }.chunked(perRow).forEach { chunk ->
            val row = LinearLayout(context)
            for ((guest, open) in chunk) row.addView(tile(guest, open), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            repeat(perRow - chunk.size) { row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            column.addView(row)
        }
    }

    private fun tile(guest: GuestStore.Guest, open: Boolean): View {
        val icon = ImageView(context)
        val name = TextView(context).apply {
            textSize = 16f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(PanelFormat.TEXT)
            setPadding(0, dp(10), 0, 0)
        }
        GuestFaces.load(this, guest) { icon.setImageDrawable(it.icon); name.text = it.label }
        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(20), dp(8), dp(12))
            background = GradientDrawable().apply {
                setColor(PanelFormat.SURFACE)
                cornerRadius = dp(20).toFloat()
                if (open) setStroke(dp(2), PanelFormat.ACCENT)
            }
            addView(icon, LinearLayout.LayoutParams(dp(76), dp(76)))
            addView(name)
            addView(TextView(context).apply {
                text = if (open) context.qg(R.string.qg_is_open) else " "
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(PanelFormat.ACCENT)
            })
            setOnClickListener { onOpen(guest) }
        }
        return FrameLayout(context).apply {
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(tile)
            if (open) addView(TextView(context).apply {
                text = "✕"
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                contentDescription = context.qg(R.string.qg_close)
                background = GradientDrawable().apply { setColor(GuestDeskActivity.CLOSE); cornerRadius = dp(16).toFloat() }
                setOnClickListener { onClose(guest) }
            }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.TOP))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
