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
 * Phones without a screen lock keep working as before, and so do phones where that prompt can't be shown
 * (the PIN is then saved like 0.2.38 did, #142, #146).
 */
object PinGate {

    /** How the confirmation ended. */
    enum class Result { CONFIRMED, CANCELLED, UNAVAILABLE }

    /** What saving the PIN may do next. */
    enum class SaveGate {
        /** No confirmation needed (no screen lock, or this phone already saves without fingerprint). */
        NOT_NEEDED,
        /** The user just confirmed: the fingerprint-bound key should open. */
        CONFIRMED,
        /** This phone can't show the confirmation: save without fingerprint. */
        UNAVAILABLE,
    }

    private val pending = ConcurrentHashMap<Int, (Result) -> Unit>()
    private val ids = AtomicInteger(1)

    /** Runs [block] once the PIN can be used; [onDenied] if the user cancels. Call on the main thread. */
    fun run(activity: Activity, onDenied: () -> Unit = {}, block: () -> Unit) {
        val ctx = activity.applicationContext
        if (!CompanionCloud.pinNeedsUser(ctx) || CompanionCloud.pinOpenNow(ctx)) {
            block()
            return
        }
        confirm(activity) { result ->
            // Opening it once here also moves a PIN saved by an older version to the new key.
            if (result == Result.CONFIRMED && CompanionCloud.pinOpenNow(ctx)) {
                block()
            } else {
                log(ctx, "PIN: order not sent (confirmation $result)")
                onDenied()
            }
        }
    }

    /** Before saving a new PIN (sealing it also needs the user); [block] gets how it was confirmed. */
    fun runForSave(activity: Activity, onDenied: () -> Unit = {}, block: (SaveGate) -> Unit) {
        if (!CompanionCloud.savingPinNeedsUser(activity.applicationContext)) {
            block(SaveGate.NOT_NEEDED)
            return
        }
        confirm(activity) { result ->
            when (result) {
                Result.CONFIRMED -> block(SaveGate.CONFIRMED)
                Result.UNAVAILABLE -> block(SaveGate.UNAVAILABLE)
                Result.CANCELLED -> onDenied()
            }
        }
    }

    private fun confirm(activity: Activity, done: (Result) -> Unit) {
        val id = ids.getAndIncrement()
        pending[id] = done
        try {
            activity.startActivity(
                Intent(activity, ConfirmUserActivity::class.java)
                    .putExtra(ConfirmUserActivity.EXTRA_ID, id)
                    .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        } catch (e: RuntimeException) {
            log(activity, "PIN: confirmation screen could not open (${e.javaClass.simpleName})")
            finish(id, Result.UNAVAILABLE)
        }
    }

    internal fun finish(id: Int, result: Result) {
        pending.remove(id)?.invoke(result)
    }

    /** One line in today's session log, which goes into the diagnostic report (Honor phones encrypt logcat). */
    internal fun log(ctx: Context, line: String) {
        CompanionLogStore.appendSessionEvent(ctx.applicationContext, line)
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

/**
 * Transparent screen that shows the system fingerprint / screen-lock prompt and reports back to [PinGate].
 * If the fingerprint prompt fails for a system reason it asks for the phone's code instead; if neither can be
 * shown it reports [PinGate.Result.UNAVAILABLE].
 */
class ConfirmUserActivity : Activity() {

    companion object {
        const val EXTRA_ID = "pin_gate_id"
        private const val REQ_KEYGUARD = 41
        private const val AUTHS = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        /** BiometricPrompt error codes that mean "the user said no". */
        private const val ERROR_USER_CANCELED = 10
        private const val ERROR_NEGATIVE_BUTTON = 13
    }

    private var id = 0
    private var reported = false
    private var keyguardTried = false
    private var cancel: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getIntExtra(EXTRA_ID, 0)
        if (savedInstanceState != null) return
        // Shown once the window is attached: some phones cancel a prompt asked for during onCreate.
        window.decorView.post { if (!isFinishing && !reported) start() }
    }

    private fun start() {
        if (Build.VERSION.SDK_INT >= 30) {
            val can = runCatching { getSystemService(BiometricManager::class.java)?.canAuthenticate(AUTHS) }.getOrNull()
            if (can == BiometricManager.BIOMETRIC_SUCCESS && showBiometricPrompt()) return
            PinGate.log(this, "PIN: fingerprint prompt not available here (canAuthenticate=$can), asking for the phone code")
        }
        showKeyguard()
    }

    private fun showBiometricPrompt(): Boolean = try {
        val signal = CancellationSignal().also { cancel = it }
        val prompt = BiometricPrompt.Builder(this)
            .setTitle(PinGate.title())
            .setSubtitle(PinGate.subtitle())
            .setAllowedAuthenticators(AUTHS)
            .build()
        prompt.authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) =
                report(PinGate.Result.CONFIRMED)

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                if (errorCode == ERROR_USER_CANCELED || errorCode == ERROR_NEGATIVE_BUTTON) {
                    report(PinGate.Result.CANCELLED)
                    return
                }
                PinGate.log(this@ConfirmUserActivity, "PIN: fingerprint prompt error $errorCode (${errString ?: ""}), asking for the phone code")
                if (!reported && !isFinishing) showKeyguard()
            }
        })
        true
    } catch (e: RuntimeException) {
        PinGate.log(this, "PIN: fingerprint prompt failed to open (${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)})")
        false
    }

    @Suppress("DEPRECATION")
    private fun showKeyguard() {
        if (keyguardTried) {
            report(PinGate.Result.UNAVAILABLE)
            return
        }
        keyguardTried = true
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val i = runCatching { km?.createConfirmDeviceCredentialIntent(PinGate.title(), PinGate.subtitle()) }.getOrNull()
        if (i == null) {
            PinGate.log(this, "PIN: the phone code screen is not available either")
            report(PinGate.Result.UNAVAILABLE)
            return
        }
        try {
            startActivityForResult(i, REQ_KEYGUARD)
        } catch (e: RuntimeException) {
            PinGate.log(this, "PIN: the phone code screen failed to open (${e.javaClass.simpleName})")
            report(PinGate.Result.UNAVAILABLE)
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_KEYGUARD) {
            report(if (resultCode == RESULT_OK) PinGate.Result.CONFIRMED else PinGate.Result.CANCELLED)
        }
    }

    private fun report(result: PinGate.Result) {
        if (reported) return
        reported = true
        PinGate.log(this, "PIN: confirmation $result")
        PinGate.finish(id, result)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        cancel?.cancel()
        if (!reported && isFinishing) {
            reported = true
            PinGate.finish(id, PinGate.Result.CANCELLED)
        }
        super.onDestroy()
    }
}
