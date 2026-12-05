package com.headqlink.unit.probe

import com.andrerinas.openheadunit.R
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Abre las apps de cámara del propio coche, igual que tocar su icono. Lista cerrada: nunca las
 * herramientas de fábrica (CamDebug, FCT, EMC, logs), que pueden tocar centralitas, ni FaceVideo
 * (grabación facial): el coche la oculta y puede ser por privacidad.
 * Pantallas sacadas de la sonda en un Leapmotor C10 (03/12/2026).
 */
object CarCameraApps {

    data class Entry(val labelRes: Int, val pkg: String, val activity: String)

    val ALLOWED = listOf(
        Entry(com.andrerinas.openheadunit.R.string.qy_cam_app_360, "com.leapmotor.cameraaround", "com.leapmotor.cameraaround.AroundActivity"),
        Entry(com.andrerinas.openheadunit.R.string.qy_cam_app_rec, "com.leapmotor.driverecord", "com.leapmotor.driverecord.ui.DriveRecordActivity"),
    )

    /** Solo las que existen en este coche y se pueden abrir. */
    fun available(context: Context): List<Entry> = ALLOWED.filter { e ->
        runCatching { context.packageManager.getActivityInfo(ComponentName(e.pkg, e.activity), 0).exported }.getOrDefault(false)
    }

    /** Devuelve null si se abrió, o el motivo para enseñarlo al conductor. */
    fun launch(context: Context, e: Entry): String? {
        if (e !in ALLOWED) return context.getString(com.andrerinas.openheadunit.R.string.qy_not_allowed)
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .setComponent(ComponentName(e.pkg, e.activity))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            AppLog.i("[CarApps] Abierta ${e.pkg}/${e.activity}")
            null
        }.getOrElse {
            AppLog.w("[CarApps] No se pudo abrir ${e.activity}: ${it.javaClass.simpleName}: ${it.message}")
            context.getString(com.andrerinas.openheadunit.R.string.qy_could_not_open, it.javaClass.simpleName)
        }
    }
}
