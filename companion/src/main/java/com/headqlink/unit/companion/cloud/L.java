package com.headqlink.unit.companion.cloud;

import android.content.Context;
import android.util.Log;

/** Registro de la nube de Leapmotor en Companion (logcat). Sin secretos: lo que llega aquí ya viene limpio. */
final class L {
    private static final String TAG = "QonectaCloud";

    private L() {
    }

    static void init(Context ignored) {
        // En Companion basta con logcat.
    }

    static void i(String msg) {
        try {
            Log.i(TAG, msg);
        } catch (RuntimeException ignored) {
            // Pruebas en la JVM: sin logcat.
        }
    }

    static void w(String msg) {
        try {
            Log.w(TAG, msg);
        } catch (RuntimeException ignored) {
            // Pruebas en la JVM: sin logcat.
        }
    }
}
