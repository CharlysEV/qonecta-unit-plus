package com.headqlink.unit.companion

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.cloud.CarCloudStore
import com.headqlink.unit.companion.cloud.CompanionCloud
import com.headqlink.unit.companion.widget.WidgetActionActivity
import kotlin.math.roundToInt

/**
 * Tile de Ajustes Rápidos de Android: muestra % SoC y autonomía en el subtítulo y abre con 1 toque
 * el control rápido de climatización de Qonecta Companion mientras refresca la nube.
 */
class CompanionQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        CompanionI18n.init(this)
        CompanionCloud.init(this)
        val tile = qsTile ?: return
        val prefs = CompanionPrefs(this)
        val cloudStore = runCatching { CarCloudStore(this) }.getOrNull()
        val spec = LeapmotorVehicleCatalog.resolveEffective(prefs.vehicleProfileId, cloudStore?.carType(), cloudStore?.profile())
        val cd = CompanionCloud.current.data

        tile.label = "Qonecta ${spec.family}"
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (cd != null && !cd.socPct.isNaN()) {
                val rng = if (!cd.rangeKm.isNaN()) " · ${CompanionUnits.distText(cd.rangeKm)}" else ""
                val badge = if (cd.charging) "⚡ " else ""
                "$badge${cd.socPct.roundToInt()} %$rng"
            } else {
                tr("Pre-climatizar", "Pre-climate", "Vorklima", "Pre-clima", "Pré-clima")
            }
        }
        tile.state = when {
            cd == null -> Tile.STATE_INACTIVE
            cd.charging || cd.climateActive == true -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        runCatching { tile.updateTile() }
        if (CompanionCloud.canPollStatus(this) && !CompanionCloud.unitIsMaster) {
            CompanionCloud.readNow { }
        }
    }

    override fun onClick() {
        super.onClick()
        CompanionI18n.init(this)
        CompanionCloud.init(this)
        val intent = Intent(this, WidgetActionActivity::class.java).apply {
            action = WidgetActionActivity.ACTION_CAR_ORDER
            putExtra(WidgetActionActivity.EXTRA_WHAT, "climate")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(
                this,
                4190,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
