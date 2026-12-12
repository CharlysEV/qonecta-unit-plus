package com.headqlink.unit.extended

import android.content.Context
import android.view.ContextThemeWrapper
import com.andrerinas.openheadunit.R

/**
 * The context the Extended panel builds its views and dialogs with.
 *
 * The panel's dialogs (energy prices, Home Assistant, settings...) are Material dialogs, which need an AppCompat
 * theme. Android Auto's screen has one (AppTheme); CarPlay's runs with android:Theme.Material, so in CarPlay opening
 * one of them restarted the app (Telegram 12/12, Portugal: «Preço da energia › Editar»). The panel always gets
 * Android Auto's theme on top: nothing changes in Android Auto, and in CarPlay it behaves and looks the same.
 */
object PanelContext {
    fun themed(context: Context): Context = ContextThemeWrapper(context, R.style.AppTheme)
}
