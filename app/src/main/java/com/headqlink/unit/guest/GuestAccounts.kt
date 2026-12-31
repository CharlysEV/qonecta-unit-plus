package com.headqlink.unit.guest

import android.accounts.Account
import android.accounts.AccountManager
import android.accounts.AuthenticatorDescription
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.IInterface
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.concurrent.thread

/**
 * The accounts a guest keeps "in the phone". The system only lets an app touch accounts of a kind it installed, and
 * a guest installed none: they are kept here, in the guest's own folder, and its own code gives the tokens.
 */
internal object GuestAccounts {
    private const val TAG = GuestStore.TAG
    private const val AUTHENTICATOR = "android.accounts.AccountAuthenticator"

    private class Kept(val account: Account, var password: String?, val dir: File) {
        val data = LinkedHashMap<String, String>()
        val tokens = LinkedHashMap<String, String>()
    }

    /** What a guest offers to make accounts of one kind. */
    class Maker(val type: String, val service: ComponentName, val label: Int, val icon: Int, val smallIcon: Int)

    private val main = Handler(Looper.getMainLooper())
    private val accounts = ArrayList<Kept>()
    private var from: List<File> = emptyList()

    /** The guest's folder and what it declares, read when first needed. */
    var folder: () -> File? = { null }
    /** The Google account is one for all the guests: it is microG's, and lives with it. */
    var googleFolder: () -> File? = { null }
    var makers: () -> List<Maker> = { emptyList() }
    var guestPackage: () -> String = { "" }

    @Synchronized
    fun handle(method: Method, args: Array<Any?>?): GuestSystem.Answer {
        read()
        val a = args ?: emptyArray()
        val account = a.firstOrNull { it is Account } as? Account
        val kept = account?.let { asked -> accounts.firstOrNull { it.account == asked } }
        val text = a.filterIsInstance<String>()
        fun yes(value: Any?) = GuestSystem.Answer(value)
        return when (method.name) {
            "getAccounts", "getAccountsForPackage", "getAccountsAsUser", "getAccountsByTypeForPackage", "getSharedAccountsAsUser" -> {
                // The first argument is the kind of account, except in getAccountsForPackage (any kind).
                val type = if (method.name == "getAccountsForPackage") null else a.firstOrNull() as? String
                yes(ofType(type).toTypedArray())
            }
            "getAccountsAndVisibilityForPackage" -> yes(ofType(a.lastOrNull { it is String && it != guestPackage() } as? String).associateWith { 1 })
            "getPackagesAndVisibilityForAccount" -> yes(emptyMap<String, Int>())
            "getAccountVisibility" -> yes(if (kept != null) 1 else 3)
            "setAccountVisibility", "accountAuthenticated" -> yes(kept != null)
            "someUserHasAccount" -> yes(kept != null)
            "addAccountExplicitly", "addAccountExplicitlyWithVisibility" -> {
                if (account == null || kept != null) return yes(false)
                val dir = googleFolder()?.takeIf { account.type.startsWith("com.google") } ?: folder() ?: return yes(false)
                accounts += Kept(account, a.getOrNull(1) as? String, dir).also { k ->
                    (a.firstOrNull { it is Bundle } as? Bundle)?.let { b -> b.keySet().forEach { key -> b.getString(key)?.let { k.data[key] = it } } }
                }
                write()
                yes(true)
            }
            "removeAccountExplicitly" -> yes(remove(account))
            "removeAccount", "removeAccountAsUser" -> {
                val done = remove(account)
                yes(null).also { tell(a, Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, done) }) }
            }
            "renameAccount" -> {
                val name = text.firstOrNull()
                if (kept != null && name != null) {
                    accounts.remove(kept)
                    accounts += Kept(Account(name, kept.account.type), kept.password, kept.dir).also { it.data += kept.data; it.tokens += kept.tokens }
                    write()
                    tell(a, Bundle().apply { putString(AccountManager.KEY_ACCOUNT_NAME, name); putString(AccountManager.KEY_ACCOUNT_TYPE, kept.account.type) })
                }
                yes(null)
            }
            "getPassword" -> yes(kept?.password)
            "setPassword" -> { kept?.password = text.firstOrNull(); write(); yes(null) }
            "clearPassword" -> { kept?.password = null; write(); yes(null) }
            "getUserData" -> yes(kept?.data?.get(text.firstOrNull()))
            "setUserData" -> {
                val key = a.getOrNull(1) as? String
                if (kept != null && key != null) { (a.getOrNull(2) as? String)?.let { kept.data[key] = it } ?: kept.data.remove(key); write() }
                yes(null)
            }
            "peekAuthToken" -> yes(kept?.tokens?.get(text.firstOrNull()))
            "setAuthToken" -> {
                val kind = a.getOrNull(1) as? String
                if (kept != null && kind != null) { (a.getOrNull(2) as? String)?.let { kept.tokens[kind] = it } ?: kept.tokens.remove(kind); write() }
                yes(null)
            }
            "invalidateAuthToken" -> { accounts.forEach { k -> k.tokens.values.removeAll { it in text } }; write(); yes(null) }
            "getAuthenticatorTypes" -> yes(makers().map { AuthenticatorDescription(it.type, it.service.packageName, it.label, it.icon, it.smallIcon, 0) }.toTypedArray())
            "hasFeatures" -> { tell(a, Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, kept != null) }); yes(null) }
            "getAccountsByFeatures" -> {
                tell(a, Bundle().apply { putParcelableArray(AccountManager.KEY_ACCOUNTS, ofType(text.firstOrNull()).toTypedArray()) })
                yes(null)
            }
            "getAccountByTypeAndFeatures" -> {
                val one = ofType(text.firstOrNull()).firstOrNull()
                tell(a, Bundle().apply {
                    putString(AccountManager.KEY_ACCOUNT_NAME, one?.name); putString(AccountManager.KEY_ACCOUNT_TYPE, one?.type)
                })
                yes(null)
            }
            "getAuthToken" -> { token(a, account, kept, text.firstOrNull(), a.lastOrNull { it is Bundle } as? Bundle); yes(null) }
            "addAccount", "addAccountAsUser" -> {
                val options = a.lastOrNull { it is Bundle } as? Bundle ?: Bundle()
                @Suppress("UNCHECKED_CAST")
                val features = a.firstOrNull { it is Array<*> && it.isArrayOf<String>() } as? Array<String>
                ask(a, a.getOrNull(1) as? String) { maker, answer ->
                    call(maker, "addAccount", answer, a.getOrNull(1), a.getOrNull(2), features, options)
                }
                yes(null)
            }
            "updateCredentials" -> {
                ask(a, account?.type) { maker, answer -> call(maker, "updateCredentials", answer, account, text.firstOrNull(), a.lastOrNull { it is Bundle } ?: Bundle()) }
                yes(null)
            }
            "confirmCredentials", "confirmCredentialsAsUser" -> {
                ask(a, account?.type) { maker, answer -> call(maker, "confirmCredentials", answer, account, a.firstOrNull { it is Bundle } ?: Bundle()) }
                yes(null)
            }
            else -> yes(GuestSystem.defaultFor(method))
        }
    }

    private fun ofType(type: String?): List<Account> = accounts.map { it.account }.filter { type == null || it.type == type }

    private fun remove(account: Account?): Boolean = accounts.removeAll { it.account == account }.also { if (it) write() }

    private fun token(a: Array<Any?>, account: Account?, kept: Kept?, kind: String?, options: Bundle?) {
        val ready = kept?.tokens?.get(kind)
        if (account != null && ready != null) {
            tell(a, Bundle().apply {
                putString(AccountManager.KEY_ACCOUNT_NAME, account.name)
                putString(AccountManager.KEY_ACCOUNT_TYPE, account.type)
                putString(AccountManager.KEY_AUTHTOKEN, ready)
            })
            return
        }
        ask(a, account?.type) { maker, answer -> call(maker, "getAuthToken", answer, account, kind, options ?: Bundle()) }
    }

    // ------------------------------------------------------------------ the guest's own authenticator

    /** Runs [work] with the guest's own code for that kind of account; whatever it answers goes to who asked. */
    private fun ask(a: Array<Any?>, type: String?, work: (Any, Any) -> Unit) {
        val asked = a.firstOrNull { responseClass.isInstance(it) }
        val maker = makers().firstOrNull { it.type == type }
        if (maker == null) { fail(asked, "no authenticator for $type"); return }
        main.post {
            val service: Service? = GuestServices.jobService(maker.service, Intent(AUTHENTICATOR).setComponent(maker.service))
            val binder = GuestServices.lastBinder(maker.service)
            if (service == null || binder == null) { fail(asked, "authenticator not running"); return@post }
            val made = Class.forName("android.accounts.IAccountAuthenticator\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
            thread(name = "guest-account") {
                runCatching { work(made, answerTo(asked)) }.onFailure { Log.w(TAG, "guest account", it); fail(asked, it.message ?: "$it") }
            }
        }
    }

    private fun call(maker: Any, name: String, vararg args: Any?) {
        Class.forName("android.accounts.IAccountAuthenticator").methods.first { it.name == name }.invoke(maker, *args)
    }

    private val responseClass: Class<*> by lazy { Class.forName("android.accounts.IAccountManagerResponse") }

    private fun answerTo(asked: Any?): Any {
        val iface = Class.forName("android.accounts.IAccountAuthenticatorResponse")
        val binder = android.os.Binder()
        val answer = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, m, args ->
            when (m.name) {
                "asBinder" -> binder
                "onResult" -> { (args?.firstOrNull() as? Bundle)?.let { keepToken(it); give(asked, it) }; null }
                "onError" -> { fail(asked, args?.getOrNull(1) as? String ?: "error", args?.getOrNull(0) as? Int ?: 1); null }
                else -> GuestSystem.defaultFor(m)
            }
        }
        binder.attachInterface(answer as IInterface, iface.name)
        return answer
    }

    @Synchronized
    private fun keepToken(result: Bundle) { result.getString(AccountManager.KEY_AUTHTOKEN) ?: return; write() }

    private fun tell(a: Array<Any?>, result: Bundle) = give(a.firstOrNull { responseClass.isInstance(it) }, result)

    private fun give(asked: Any?, result: Bundle) {
        asked ?: return
        main.post { runCatching { responseClass.getMethod("onResult", Bundle::class.java).invoke(asked, result) }.onFailure { Log.w(TAG, "guest account answer: $it") } }
    }

    private fun fail(asked: Any?, why: String, code: Int = AccountManager.ERROR_CODE_BAD_ARGUMENTS) {
        asked ?: return
        main.post { runCatching { responseClass.getMethod("onError", Int::class.javaPrimitiveType, String::class.java).invoke(asked, code, why) } }
    }

    // ------------------------------------------------------------------ on disk

    private fun read() {
        val dirs = listOfNotNull(folder(), googleFolder()).distinct()
        if (from == dirs) return
        from = dirs
        accounts.clear()
        for (dir in dirs) runCatching {
            val list = JSONArray(File(dir, "accounts.json").takeIf { it.isFile }?.readText() ?: "[]")
            for (i in 0 until list.length()) {
                val o = list.getJSONObject(i)
                val k = Kept(Account(o.getString("name"), o.getString("type")), o.optString("password").takeIf { o.has("password") }, dir)
                for ((into, key) in listOf(k.data to "data", k.tokens to "tokens")) {
                    val values = o.optJSONObject(key) ?: continue
                    for (name in values.keys()) into[name] = values.getString(name)
                }
                accounts += k
            }
        }.onFailure { Log.w(TAG, "guest accounts not read: $it") }
    }

    private fun write() {
        from.forEach(::write)
    }

    private fun write(dir: File) {
        val list = JSONArray()
        for (k in accounts) if (k.dir == dir) list.put(
            JSONObject().put("name", k.account.name).put("type", k.account.type).putOpt("password", k.password)
                .put("data", JSONObject(k.data as Map<*, *>)).put("tokens", JSONObject(k.tokens as Map<*, *>))
        )
        runCatching {
            val next = File(dir, "accounts.new")
            next.writeText(list.toString())
            next.renameTo(File(dir, "accounts.json"))
        }.onFailure { Log.w(TAG, "guest accounts not saved: $it") }
    }
}
