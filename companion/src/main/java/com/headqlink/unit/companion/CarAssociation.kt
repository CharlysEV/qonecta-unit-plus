package com.headqlink.unit.companion

import android.app.Activity
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.util.Log

/**
 * Associates the user's car with the Companion through Android's CompanionDeviceManager.
 *
 * Without it, Android 12+ refuses to start the bridge's foreground service from a Bluetooth broadcast
 * while the app is in the background, so the Companion only connected once it was opened by hand.
 * An association does two things: it exempts the app from that restriction, and with presence
 * observation Android starts [CarPresenceService] by itself whenever the car's Bluetooth appears,
 * even with the app closed. The user confirms it once, in a system dialog, for this one car.
 */
object CarAssociation {
    private const val TAG = "CarAssociation"
    const val REQ_ASSOCIATE = 4120

    /** Presence observation, which is what wakes the closed app, exists from Android 12. */
    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= 31

    private fun cdm(ctx: Context): CompanionDeviceManager? =
        runCatching { ctx.getSystemService(CompanionDeviceManager::class.java) }.getOrNull()

    @Suppress("DEPRECATION")
    fun isAssociated(ctx: Context, address: String): Boolean = runCatching {
        val m = cdm(ctx) ?: return false
        if (Build.VERSION.SDK_INT >= 33) {
            m.myAssociations.any { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }
        } else {
            m.associations.any { it.equals(address, ignoreCase = true) }
        }
    }.getOrDefault(false)

    /** Idempotent: safe to call on every app start so an association made earlier keeps waking the app. */
    @Suppress("DEPRECATION")
    fun ensureObserving(ctx: Context, address: String) {
        if (!isSupported() || !isAssociated(ctx, address)) return
        runCatching { cdm(ctx)?.startObservingDevicePresence(address) }
            .onFailure { Log.w(TAG, "startObservingDevicePresence failed: ${it.message}") }
    }

    /**
     * Asks Android to associate the car with this address. The system shows a single confirmation
     * dialog; [onDone] gets true once the association exists and presence is being observed.
     */
    @Suppress("DEPRECATION")
    fun request(activity: Activity, address: String, onDone: (Boolean) -> Unit) {
        val m = cdm(activity)
        if (!isSupported() || m == null) {
            onDone(false)
            return
        }
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
            .setSingleDevice(true)
            .build()
        val callback = object : CompanionDeviceManager.Callback() {
            // API 31-32 name of onAssociationPending; still delivered there.
            @Deprecated("Deprecated in Java")
            override fun onDeviceFound(intentSender: IntentSender) = launch(intentSender)

            override fun onAssociationPending(intentSender: IntentSender) = launch(intentSender)

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                ensureObserving(activity, address)
                onDone(true)
            }

            override fun onFailure(error: CharSequence?) {
                Log.w(TAG, "association failed: $error")
                onDone(false)
            }

            private fun launch(sender: IntentSender) {
                runCatching {
                    activity.startIntentSenderForResult(sender, REQ_ASSOCIATE, null, 0, 0, 0)
                }.onFailure {
                    Log.w(TAG, "cannot show association dialog: ${it.message}")
                    onDone(false)
                }
            }
        }
        runCatching { m.associate(request, callback, null) }
            .onFailure {
                Log.w(TAG, "associate() failed: ${it.message}")
                onDone(false)
            }
    }

    /** Result of the system dialog on Android 12 (13+ reports through onAssociationCreated). */
    fun onActivityResult(ctx: Context, address: String, resultCode: Int): Boolean {
        val ok = resultCode == Activity.RESULT_OK
        if (ok) ensureObserving(ctx, address)
        return ok
    }
}
