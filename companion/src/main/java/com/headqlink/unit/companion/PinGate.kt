package com.headqlink.unit.companion

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.cloud.CompanionCloud
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The saved vehicle PIN only opens if the user unlocked the phone in the last 30 s (Keystore key bound to the user).
 * Before an order that uses it, [run] checks that and, if needed, asks for the fingerprint, face or screen-lock code.
 * Phones without a screen lock keep working as before.
 */
object PinGate {

    private val pending = ConcurrentHashMap<Int, (Boolean) -> Unit>()
    private val ids = AtomicInteger(1)

    /** Runs [block] once the PIN can be used; [onDenied] if the user cancels. Call on the main thread. */
    fun run(activity: Activity, onDenied: () -> Unit = {}, block: () -> Unit) {
        val ctx = activity.applicationContext
        if (!CompanionCloud.pinNeedsUser(ctx) || CompanionCloud.pinOpenNow(ctx)) {
            block()
            return
        }
        confirm(activity) { ok ->
            // Opening it once here also moves a PIN saved by an older version to the new key.
            if (ok && CompanionCloud.pinOpenNow(ctx)) block() else onDenied()
        }
    }

    /** Same, before saving a new PIN (sealing it also needs the user). */
    fun runForSave(activity: Activity, onDenied: () -> Unit = {}, block: () -> Unit) {
        if (!CompanionCloud.savingPinNeedsUser(activity.applicationContext)) {
            block()
            return
        }
        confirm(activity) { ok -> if (ok) block() else onDenied() }
    }

    private fun confirm(activity: Activity, done: (Boolean) -> Unit) {
        val id = ids.getAndIncrement()
        pending[id] = done
        activity.startActivity(
            Intent(activity, ConfirmUserActivity::class.java)
                .putExtra(ConfirmUserActivity.EXTRA_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION),
        )
    }

    internal fun finish(id: Int, ok: Boolean) {
        pending.remove(id)?.invoke(ok)
    }

    internal fun title(): String = tr(
        "Confirma que eres tú",
        "Confirm it's you",
        "Bestätige, dass du es bist",
        "Conferma che sei tu",
        "Confirma que és tu",
        "请确认是你本人",
    )

    internal fun subtitle(): String = tr(
        "Para usar el PIN del coche guardado en este móvil",
        "To use the vehicle PIN saved on this phone",
        "Um die auf diesem Handy gespeicherte Fahrzeug-PIN zu nutzen",
        "Per usare il PIN del veicolo salvato su questo telefono",
        "Para usar o PIN do carro guardado neste telemóvel",
        "以使用保存在此手机上的车辆 PIN",
    )
}

/** Transparent screen that shows the system fingerprint / screen-lock prompt and reports back to [PinGate]. */
class ConfirmUserActivity : Activity() {

    companion object {
        const val EXTRA_ID = "pin_gate_id"
        private const val REQ_KEYGUARD = 41
    }

    private var id = 0
    private var reported = false
    private var cancel: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getIntExtra(EXTRA_ID, 0)
        if (savedInstanceState != null) return
        if (Build.VERSION.SDK_INT >= 30) {
            showBiometricPrompt()
        } else {
            showKeyguard()
        }
    }

    private fun showBiometricPrompt() {
        val signal = CancellationSignal().also { cancel = it }
        val prompt = BiometricPrompt.Builder(this)
            .setTitle(PinGate.title())
            .setSubtitle(PinGate.subtitle())
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
            .build()
        prompt.authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = report(true)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = report(false)
        })
    }

    @Suppress("DEPRECATION")
    private fun showKeyguard() {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val i = km?.createConfirmDeviceCredentialIntent(PinGate.title(), PinGate.subtitle())
        if (i == null) {
            report(false)
            return
        }
        startActivityForResult(i, REQ_KEYGUARD)
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_KEYGUARD) report(resultCode == RESULT_OK)
    }

    private fun report(ok: Boolean) {
        if (reported) return
        reported = true
        PinGate.finish(id, ok)
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        cancel?.cancel()
        if (!reported && isFinishing) {
            reported = true
            PinGate.finish(id, false)
        }
        super.onDestroy()
    }
}
