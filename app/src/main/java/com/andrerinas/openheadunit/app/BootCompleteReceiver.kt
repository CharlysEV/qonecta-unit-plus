package com.andrerinas.openheadunit.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserManager
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.aap.BootLoopPolicy
import com.andrerinas.openheadunit.aap.BootStartPolicy
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings

/**
 * Opens Unit+ when the car starts, but only if the driver pinned ★ Android Auto or ★ CarPlay as
 * favourite on the home screen (or turned on the old "start on boot" switch). Otherwise it does
 * nothing, as in Core: the app never wakes on its own for drivers who did not ask for it.
 *
 * Each boot start takes a strike from [BootLoopPolicy]; the service clears it once the run has
 * lasted long enough, so a head unit that dies on connect stops trying wireless after three tries.
 */
class BootCompleteReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in BOOT_ACTIONS) return

        val locked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            context.getSystemService(UserManager::class.java)?.isUserUnlocked == false
        if (locked) {
            // The favourite lives in ordinary preferences, which are not readable yet.
            AppLog.i("Boot start: $action while locked, waiting for BOOT_COMPLETED")
            return
        }

        val settings = try {
            Settings(context)
        } catch (e: Exception) {
            AppLog.w("Boot start: settings unavailable (${e.message}), staying closed")
            return
        }
        val favourite = settings.homeStartupScreen
        if (!BootStartPolicy.shouldOpenOnCarStart(favourite, settings.autoStartOnBoot)) {
            AppLog.i("Boot start: no favourite pinned (favourite=$favourite), staying closed")
            return
        }

        // Some units send BOOT_COMPLETED and QUICKBOOT_POWERON for the same start: act once.
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastBootStartAt != 0L && now - lastBootStartAt < DUPLICATE_WINDOW_MS) {
            AppLog.i("Boot start: $action arrived ${now - lastBootStartAt} ms after the previous one, ignoring the duplicate")
            return
        }
        lastBootStartAt = now

        val previousStrikes = Settings.getBootLoopStrikes(context)
        val strikes = BootLoopPolicy.nextStrikes(previousStrikes)
        Settings.setBootLoopStrikes(context, strikes)
        AppLog.i("Boot start: opening Unit+ (trigger=$action, favourite=$favourite, boot start #$strikes since the last healthy run)")
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AapService::class.java).putExtra(EXTRA_BOOT_START, true),
            )
        } catch (e: Exception) {
            // Nothing ran, so this try must not count towards pausing wireless.
            Settings.setBootLoopStrikes(context, previousStrikes)
            lastBootStartAt = 0L
            AppLog.e("Boot start: could not start the service: ${e.message}", e)
        }
    }

    companion object {
        const val EXTRA_BOOT_START = "com.andrerinas.openheadunit.EXTRA_BOOT_START"

        private const val DUPLICATE_WINDOW_MS = 60_000L

        /** Process-wide: both boot broadcasts of one start land in the same process. */
        @Volatile
        private var lastBootStartAt = 0L

        private val BOOT_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
        )
    }
}
