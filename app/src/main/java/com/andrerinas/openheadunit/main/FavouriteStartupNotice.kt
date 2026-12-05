package com.andrerinas.openheadunit.main

import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.aap.BootStartPolicy
import com.andrerinas.openheadunit.utils.AppPermissions
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * After the driver pins ★ Android Auto or ★ CarPlay: Unit+ will now open by itself when the car
 * starts. From Android 10 an app may only bring itself to the front with "Display over other
 * apps", so ask for it here, where the driver understands why, instead of failing silently later.
 */
object FavouriteStartupNotice {

    /** @return true when it showed something (the caller can skip its own "saved" toast). */
    fun afterChosen(context: Context, chosen: String): Boolean {
        if (BootStartPolicy.pinnedProjection(chosen) == null) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || AppPermissions.isOverlayGranted(context)) {
            Toast.makeText(context, R.string.ql_startup_autostart_on, Toast.LENGTH_LONG).show()
            return true
        }
        MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
            .setTitle(R.string.ql_startup_autostart_title)
            .setMessage(R.string.ql_startup_autostart_overlay)
            .setPositiveButton(R.string.ql_startup_autostart_grant) { _, _ ->
                // Same places as the "Back to Qonecta" button: LeapOS may lack the dedicated screen.
                val opened = com.headqlink.unit.files.CarReturnPillOverlay.permissionIntents(context).any { intent ->
                    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                }
                if (!opened) {
                    Toast.makeText(context, R.string.qx_startup_no_overlay, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(R.string.ql_startup_autostart_later, null)
            .show()
            .also { com.headqlink.unit.look.HomeLookDialogs.tintButtons(it) }
        return true
    }
}
