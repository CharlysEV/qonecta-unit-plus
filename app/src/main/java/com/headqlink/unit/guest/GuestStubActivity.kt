package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast

/**
 * The screen Unit+ lends to a guest app. The system believes it is opening this class; [GuestRuntime] puts
 * the guest's screen in its place before it is created. If this code ever runs, that swap did not happen.
 */
open class GuestStubActivity : Activity() {
    /** The one thing this screen shows itself: a page the guest wanted in a browser. */
    private var web: GuestWeb? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra(GuestWeb.EXTRA_WEB)?.let { page ->
            web = runCatching { GuestWeb(this, Uri.parse(page), savedInstanceState) }
                .onFailure { Log.e(GuestStore.TAG, "guest page", it); finish() }.getOrNull()
            return
        }
        // Only asked to come to the front, and the guest is no longer there.
        if (intent.hasExtra(GuestLife.EXTRA_FRONT)) return finish()
        Log.e(GuestStore.TAG, "the guest screen was not put in place: $intent")
        Toast.makeText(this, qg(R.string.qg_guest_fail), Toast.LENGTH_LONG).show()
        finish()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (web?.back() != true) super.onBackPressed()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web?.save(outState)
    }

    override fun onDestroy() {
        web?.close()
        super.onDestroy()
    }

    /** The same for the other processes ([GuestSlots]): the system needs a class for each. */
    class S1 : GuestStubActivity()
    class S2 : GuestStubActivity()
}

/** [GuestStubActivity] for a guest shown in a place inside Unit+ ([GuestWindowView]); see the lab manifest. */
open class GuestWindowStubActivity : GuestStubActivity() {
    class S1 : GuestWindowStubActivity()
    class S2 : GuestWindowStubActivity()
}
