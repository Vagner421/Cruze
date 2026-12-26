package com.example.diagnostics

import android.content.Context

class CrashRecoveryManager(
    context: Context,
    private val logger: DiagnosticLogger
) {
    private val prefs = context.getSharedPreferences("cruze_recovery_prefs", Context.MODE_PRIVATE)

    fun markSessionStarted(): Boolean {
        val previousClean = prefs.getBoolean(KEY_CLEAN_SHUTDOWN, true)
        val recoveryCount = prefs.getInt(KEY_RECOVERY_COUNT, 0)
        if (!previousClean) {
            val nextCount = recoveryCount + 1
            prefs.edit()
                .putInt(KEY_RECOVERY_COUNT, nextCount)
                .putBoolean(KEY_CLEAN_SHUTDOWN, false)
                .apply()
            logger.warn("Recovery", "Sessão anterior encerrada de forma inesperada. Recuperação #$nextCount aplicada.")
            return true
        }
        prefs.edit().putBoolean(KEY_CLEAN_SHUTDOWN, false).apply()
        return false
    }

    fun markCleanShutdown() {
        prefs.edit().putBoolean(KEY_CLEAN_SHUTDOWN, true).apply()
    }

    fun getRecoveryCount(): Int = prefs.getInt(KEY_RECOVERY_COUNT, 0)

    companion object {
        private const val KEY_CLEAN_SHUTDOWN = "clean_shutdown"
        private const val KEY_RECOVERY_COUNT = "recovery_count"
    }
}
