package com.headqlink.unit.cloud;

import android.util.Log;

final class L {
    private static final String TAG = "UnitCloud";

    static void d(String msg) {
        Log.d(TAG, msg);
    }

    static void w(String msg) {
        Log.w(TAG, msg);
    }

    static void e(String msg, Throwable t) {
        Log.e(TAG, msg, t);
    }
}
