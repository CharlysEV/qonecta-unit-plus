package com.headqlink.unit.extended.plus

import com.andrerinas.openheadunit.R
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.utils.AppLog
import java.io.File

/**
 * Lets the driver load a TV list (.json / .m3u / .m3u8) from a file, for example from the USB stick,
 * instead of typing a long URL on the car's keyboard. Invisible: it only opens the car's file
 * explorer, copies the chosen file into the app and points the TV panel at that copy.
 *
 * A separate activity because the TV panel is hosted by several screens (Extended, Android Auto,
 * CarPlay) and none of them should have to forward a file-picker result.
 */
class IptvListPickerActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        val fallback = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        val launched = runCatching { startActivityForResult(pick, REQ_PICK) }.isSuccess ||
            runCatching { startActivityForResult(fallback, REQ_PICK) }.isSuccess
        if (!launched) {
            Toast.makeText(this, getString(R.string.qy_no_file_explorer), Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQ_PICK && resultCode == RESULT_OK && uri != null) {
            val name = displayName(uri)
            val ok = runCatching { copyToLocal(this, uri) }.onFailure {
                AppLog.w("IptvListPicker: could not copy $name: ${it.message}")
            }.getOrDefault(false)
            if (ok) {
                App.provide(this).settings.customIptvUrl = LOCAL_PREFIX + name
                Toast.makeText(this, getString(R.string.qy_list_loaded, name), Toast.LENGTH_SHORT).show()
                onListPicked?.invoke()
            } else {
                Toast.makeText(this, getString(R.string.qy_file_unreadable), Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }

    private fun displayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "lista"

    companion object {
        private const val REQ_PICK = 4207

        /** `customIptvUrl` value for a list copied from a file: "local:<original name>". */
        const val LOCAL_PREFIX = "local:"
        private const val LOCAL_FILE = "iptv_custom_list"

        /** Called on the main thread after a list was picked, so an open TV panel reloads it. */
        @Volatile var onListPicked: (() -> Unit)? = null

        fun localFile(context: Context): File = File(context.filesDir, LOCAL_FILE)

        fun open(context: Context) {
            context.startActivity(
                Intent(context, IptvListPickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }

        private fun copyToLocal(context: Context, uri: Uri): Boolean {
            val max = PlusTvView.MAX_M3U_BYTES
            val tmp = File(context.filesDir, "$LOCAL_FILE.tmp")
            var total = 0L
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > max) {
                            tmp.delete()
                            return false
                        }
                        out.write(buf, 0, n)
                    }
                }
            } ?: return false
            if (total == 0L) {
                tmp.delete()
                return false
            }
            return tmp.renameTo(localFile(context)) || run {
                localFile(context).delete()
                tmp.renameTo(localFile(context))
            }
        }
    }
}
