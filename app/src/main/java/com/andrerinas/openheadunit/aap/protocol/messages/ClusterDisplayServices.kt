package com.andrerinas.openheadunit.aap.protocol.messages

import android.content.Context
import com.andrerinas.openheadunit.aap.protocol.Channel
import com.andrerinas.openheadunit.aap.protocol.proto.Control
import com.andrerinas.openheadunit.aap.protocol.proto.Media
import com.andrerinas.openheadunit.cluster.ClusterGeometry
import com.andrerinas.openheadunit.cluster.ClusterMapController
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings

/**
 * Builds the Android Auto instrument-cluster video (`Channel.ID_CLUSTER_VID = 14`) and input
 * (`Channel.ID_CLUSTER_INP = 15`) services for `ServiceDiscoveryResponse` when a secondary
 * cluster display (`Display 2` on the Leapmotor C10) is present AND explicitly enabled by the user
 * (`settings.clusterMapEnabled == true`, off by default in Core).
 */
object ClusterDisplayServices {

    private const val CLUSTER_PROTOCOL_DISPLAY_ID = 1

    const val UI_THEME_AUTOMATIC = 0
    const val UI_THEME_LIGHT = 1
    const val UI_THEME_DARK = 2

    fun resolveUiTheme(isNight: Boolean): Int =
        if (isNight) UI_THEME_DARK else UI_THEME_LIGHT

    fun buildUiConfig720(settings: Settings, isNight: Boolean = false, shortCluster: Boolean = false): Media.UiConfig =
        uiConfig(ClusterGeometry.insets720(settings.clusterMarkerX, settings.clusterMarkerY, shortCluster))

    private fun uiConfig(i: ClusterGeometry.Insets): Media.UiConfig {
        val zeroMargins = Media.Insets.newBuilder()
            .setTop(0)
            .setBottom(0)
            .setLeft(0)
            .setRight(0)
            .build()
        val contentInsets = Media.Insets.newBuilder()
            .setTop(i.top)
            .setBottom(i.bottom)
            .setLeft(i.left)
            .setRight(i.right)
            .build()
        return Media.UiConfig.newBuilder()
            .setMargins(zeroMargins)
            .setContentInsets(contentInsets)
            .setStableContentInsets(contentInsets)
            .build()
    }

    fun buildUiConfig480(settings: Settings, isNight: Boolean = false, shortCluster: Boolean = false): Media.UiConfig =
        uiConfig(ClusterGeometry.insets480(settings.clusterMarkerX, settings.clusterMarkerY, shortCluster))

    internal fun buildVideoConfigs(
        settings: Settings,
        isWireless: Boolean,
        isNight: Boolean = false,
        shortCluster: Boolean = false,
        fullOverWireless: Boolean = true,
    ): List<Control.Service.MediaSinkService.VideoConfiguration> {
        val uiConfig720 = buildUiConfig720(settings, isNight, shortCluster)

        val video720p = Control.Service.MediaSinkService.VideoConfiguration.newBuilder()
            .setCodecResolution(Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._1280x720)
            .setFrameRate(Control.Service.MediaSinkService.VideoConfiguration.VideoFrameRateType._30)
            .setMarginWidth(0)
            .setMarginHeight(0)
            .setDensity(160)
            .setRealDensity(160)
            .setViewingDistance(750)
            .setPixelAspectRatioE4(10000)
            .setVideoCodecType(Media.MediaCodecType.MEDIA_CODEC_VIDEO_H264_BP)
            .setUiConfig(uiConfig720)
            .build()

        val uiConfig480 = buildUiConfig480(settings, isNight, shortCluster)

        val video480p = Control.Service.MediaSinkService.VideoConfiguration.newBuilder()
            .setCodecResolution(Control.Service.MediaSinkService.VideoConfiguration.VideoCodecResolutionType._800x480)
            .setFrameRate(Control.Service.MediaSinkService.VideoConfiguration.VideoFrameRateType._30)
            .setMarginWidth(0)
            .setMarginHeight(0)
            .setDensity(160)
            .setRealDensity(160)
            .setViewingDistance(750)
            .setPixelAspectRatioE4(10000)
            .setVideoCodecType(Media.MediaCodecType.MEDIA_CODEC_VIDEO_H264_BP)
            .setUiConfig(uiConfig480)
            .build()

        // Wireless also asks for 1280x720 first, the C10 cluster window's real size; 800x480 stays as the phone's
        // fallback. Driven on a C10 on 23/12: 97 minutes with no cluster frame dropped and no stall.
        if (isWireless && !fullOverWireless) return listOf(video480p)
        return listOf(video720p, video480p)
    }

    fun build(
        context: Context,
        settings: Settings,
        isWireless: Boolean = false,
        isNight: Boolean = false,
    ): List<Control.Service> {
        if (!settings.clusterMapEnabled) {
            return emptyList()
        }
        val clusterDisplay = ClusterMapController.findClusterDisplay(context) ?: return emptyList()

        AppLog.i(
            "[ServiceDiscovery] Announcing Android Auto DISPLAY_TYPE_CLUSTER on channels " +
                "${Channel.ID_CLUSTER_VID}/${Channel.ID_CLUSTER_INP} for physical displayId=${clusterDisplay.displayId} " +
                "(wirelessLight=$isWireless, uiTheme=${if (isNight) "DARK" else "LIGHT"}, " +
                "short=${(com.andrerinas.openheadunit.BuildConfig.CAR_LAB && ClusterGeometry.isShortCluster(ClusterMapController.shortSidePx(clusterDisplay)))}, " +
                "marker=${settings.clusterMarkerX},${settings.clusterMarkerY}, insets720=" +
                "${ClusterGeometry.insets720(settings.clusterMarkerX, settings.clusterMarkerY, (com.andrerinas.openheadunit.BuildConfig.CAR_LAB && ClusterGeometry.isShortCluster(ClusterMapController.shortSidePx(clusterDisplay))))})"
        )

        val shortCluster = (com.andrerinas.openheadunit.BuildConfig.CAR_LAB && ClusterGeometry.isShortCluster(ClusterMapController.shortSidePx(clusterDisplay)))
        val videoConfigs = buildVideoConfigs(settings, isWireless, isNight, shortCluster)
        AppLog.i("[ServiceDiscovery] Cluster video offered: " + videoConfigs.joinToString { it.codecResolution.name })

        val clusterVideoService = Control.Service.newBuilder()
            .setId(Channel.ID_CLUSTER_VID)
            .setMediaSinkService(
                Control.Service.MediaSinkService.newBuilder()
                    .setAvailableType(Media.MediaCodecType.MEDIA_CODEC_VIDEO_H264_BP)
                    .setAudioType(Media.AudioStreamType.NONE)
                    .setAvailableWhileInCall(true)
                    .setDisplayId(CLUSTER_PROTOCOL_DISPLAY_ID)
                    .setDisplayType(Control.Service.MediaSinkService.DisplayType.DISPLAY_TYPE_CLUSTER)
                    .addAllVideoConfigs(videoConfigs)
                    .build()
            )
            .build()

        val clusterInputService = Control.Service.newBuilder()
            .setId(Channel.ID_CLUSTER_INP)
            .setInputSourceService(
                Control.Service.InputSourceService.newBuilder()
                    .setDisplayId(CLUSTER_PROTOCOL_DISPLAY_ID)
                    .build()
            )
            .build()

        return listOf(clusterVideoService, clusterInputService)
    }
}
