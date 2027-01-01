package com.headqlink.unit.update

import android.app.Activity
import android.content.Context
import com.andrerinas.openheadunit.R
import com.headqlink.unit.extended.SafeLeapBatteryProbe

/** What [NewVersionNotice] needs from Unit+: the link with qonecta.app, the car's speed and the other cards. */
internal object NoticeHost {
    fun edition(): String = UnitUpdateClient.edition()

    fun firefox(): Boolean = com.headqlink.unit.extended.plus.AltWebEngine.factory() != null

    fun isLinked(ctx: Context): Boolean = UnitUpdateClient.isLinked(ctx)

    fun linkedPending(ctx: Context): String? = UnitUpdateClient.pendingVersion(ctx)

    fun isMoving(@Suppress("UNUSED_PARAMETER") ctx: Context): Boolean = SafeLeapBatteryProbe.snapshot.value.speedKmh >= 1.0

    fun isBusy(activity: Activity): Boolean = MyAppsLaunch.isShown(activity) || CarMessages.isShown(activity)

    fun clearInvitations(activity: Activity) = LinkBanner.hide(activity)

    /** «Update» on a linked car, «Link» on the others; nothing for who has said they don't want to link. */
    fun action(activity: Activity): Pair<Int, () -> Unit>? = when {
        isLinked(activity) -> R.string.qnv_update to { UnitUpdateDialogs.showUpdate(activity); Unit }
        LinkBanner.isDeclined(activity) -> null
        else -> R.string.qnv_link to { UnitUpdateDialogs.showUpdate(activity); Unit }
    }
}
