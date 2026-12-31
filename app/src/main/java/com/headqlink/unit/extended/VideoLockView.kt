package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import com.headqlink.unit.look.QFonts

/** What covers the TV, or a web page that is not a map, while [VideoLock] is closed. */
internal class VideoLockView(context: Context, onWebHome: () -> Unit) : LinearLayout(context) {

    private val webHome: TextView
    private val sf = PanelScale.factor(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(PanelFormat.BG)
        // Swallows the touches: nothing behind it can be started.
        isClickable = true
        setPadding(u(32), u(24), u(32), u(24))
        addView(
            TextView(context).apply {
                text = "🅿️ ${context.getString(R.string.qu_plus_games_parked_title)}"
                setTextColor(PanelFormat.AMBER)
                setScaledTextSize(sf, 26f)
                typeface = QFonts.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
            },
        )
        addView(
            TextView(context).apply {
                text = context.getString(R.string.qz_video_lock_msg)
                setTextColor(PanelFormat.DIM)
                setScaledTextSize(sf, 17f)
                gravity = Gravity.CENTER
                setPadding(0, u(12), 0, u(22))
            },
        )
        webHome = TextView(context).apply {
            text = context.getString(R.string.qz_video_lock_web_home)
            setTextColor(PanelFormat.TAB_ACTIVE_TEXT)
            setScaledTextSize(sf, 17f)
            typeface = QFonts.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(u(26), u(14), u(26), u(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = PanelLook.corner(u(24).toFloat())
                setColor(PanelFormat.TAB_ACTIVE_BG)
            }
            setOnClickListener { onWebHome() }
        }
        addView(webHome, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /** On the Web tab there is a way back to its shortcuts, where the maps are. */
    fun setForWeb(web: Boolean) {
        webHome.visibility = if (web) VISIBLE else GONE
    }

    private fun u(v: Int): Int = (v * sf).toInt()
}
