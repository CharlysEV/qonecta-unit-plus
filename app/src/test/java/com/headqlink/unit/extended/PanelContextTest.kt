package com.headqlink.unit.extended

import android.view.ContextThemeWrapper
import com.andrerinas.openheadunit.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Telegram 12/12: «Preço da energia › Editar» restarted Unit+ in CarPlay, whose screen has no AppCompat theme.
 * (Robolectric here does not load the app's own themes, so the fixed case is checked on the emulator.)
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = android.app.Application::class, sdk = [33])
class PanelContextTest {
    private val app = RuntimeEnvironment.getApplication()
    private val carPlay = ContextThemeWrapper(app, android.R.style.Theme_Material_NoActionBar)

    @Test(expected = IllegalArgumentException::class)
    fun onCarPlaysThemeThePanelDialogFails() {
        MaterialAlertDialogBuilder(carPlay, R.style.DarkAlertDialog).setTitle("x").create()
    }
}
