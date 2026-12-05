package com.headqlink.unit.companion

/** Modo combinado de transporte del puente (usado en la pantalla Conexión y en el widget). */
enum class BridgePrefsMode(val useBluetooth: Boolean, val useWifi: Boolean) {
    BT_ONLY(true, false),
    BT_AND_WIFI(true, true),
    WIFI_ONLY(false, true);

    fun next(): BridgePrefsMode = when (this) {
        BT_AND_WIFI -> BT_ONLY
        BT_ONLY -> WIFI_ONLY
        WIFI_ONLY -> BT_AND_WIFI
    }

    companion object {
        fun from(bt: Boolean, wifi: Boolean): BridgePrefsMode = when {
            bt && wifi -> BT_AND_WIFI
            bt -> BT_ONLY
            wifi -> WIFI_ONLY
            else -> BT_AND_WIFI
        }
    }
}
