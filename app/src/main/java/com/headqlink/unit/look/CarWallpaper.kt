package com.headqlink.unit.look

import android.app.WallpaperManager
import android.content.Context

/** What draws the car's home wallpaper: a live wallpaper of some app, or a still picture. No image is read. */
object CarWallpaper {
    fun describe(context: Context): String = runCatching {
        val wm = WallpaperManager.getInstance(context)
        val live = wm.wallpaperInfo?.component?.flattenToShortString()
        (live?.let { "live $it" } ?: "still picture") +
            " · id=${wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)}" +
            " · supported=${wm.isWallpaperSupported} · allowed=${wm.isSetWallpaperAllowed}"
    }.getOrElse { "unknown (${it.javaClass.simpleName})" }
}
