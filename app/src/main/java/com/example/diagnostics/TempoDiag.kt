package com.example.diagnostics

import android.util.Log

/**
 * Temporary Phase 1 diagnostic loggers (`TempoDiag` and `TempoCoverDiag`).
 * Filter via: `adb logcat -s TempoDiag:V TempoCoverDiag:V`
 */
object TempoDiag {
    const val TAG = "TempoDiag"

    fun d(msg: String) {
        runCatching { Log.d(TAG, msg) }
    }

    fun w(msg: String) {
        runCatching { Log.w(TAG, msg) }
    }

    fun e(msg: String, tr: Throwable? = null) {
        runCatching {
            if (tr != null) Log.e(TAG, msg, tr) else Log.e(TAG, msg)
        }
    }
}

object TempoCoverDiag {
    const val TAG = "TempoCoverDiag"

    fun d(msg: String) {
        runCatching { Log.d(TAG, msg) }
    }

    fun w(msg: String) {
        runCatching { Log.w(TAG, msg) }
    }
}
