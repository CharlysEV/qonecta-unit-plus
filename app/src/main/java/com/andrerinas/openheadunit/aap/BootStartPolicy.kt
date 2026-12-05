package com.andrerinas.openheadunit.aap

/**
 * Whether Unit+ opens by itself when the car starts.
 *
 * Only when the driver has pinned a projection as favourite on the home screen (★ Android Auto or
 * ★ CarPlay), or turned on the old "start on boot" switch. With "Last used" or "Car" as favourite
 * the app stays closed, as it has since Core 0.2.0: a driver who never pinned anything is not
 * surprised by the app popping up during the car's own start.
 *
 * Pure so it can be tested without Android; the receiver and the wake detector in [AapService]
 * use it.
 */
object BootStartPolicy {
    fun pinnedProjection(homeStartupScreen: String): String? = when (homeStartupScreen) {
        AutoSearchPolicy.ANDROID_AUTO -> AutoSearchPolicy.ANDROID_AUTO
        AutoSearchPolicy.CARPLAY -> AutoSearchPolicy.CARPLAY
        else -> null
    }

    fun shouldOpenOnCarStart(homeStartupScreen: String, autoStartOnBoot: Boolean): Boolean =
        autoStartOnBoot || pinnedProjection(homeStartupScreen) != null
}
