package com.example.music

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat

/**
 * Monitora eventos de desligamento/religamento da tela da central multimídia
 * (parada do carro com abertura da porta / partida rápida / shutdown) usando receptor dinâmico.
 */
class ScreenPowerMonitor(
    private val context: Context,
    private val onScreenOff: () -> Unit,
    private val onScreenOn: () -> Unit
) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var isRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF,
                Intent.ACTION_SHUTDOWN -> onScreenOff()
                Intent.ACTION_SCREEN_ON -> onScreenOn()
            }
        }
    }

    fun register() {
        if (isRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SHUTDOWN)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(receiver, filter)
            }
            isRegistered = true
        }
    }

    fun unregister() {
        if (!isRegistered) return
        runCatching { context.unregisterReceiver(receiver) }
        isRegistered = false
    }

    fun isScreenInteractive(): Boolean {
        return powerManager?.isInteractive ?: true
    }
}

/**
 * Coordena de forma testável a regra de pausa ao apagar a tela e retomada exata ao religar.
 * Respeita pausas manuais e ações explícitas feitas pelo usuário.
 */
class ScreenPowerResumeCoordinator {
    data class ResumeTarget(
        val trackPath: String,
        val positionMs: Long
    )

    var pausedByScreenOff: Boolean = false
        private set
    private var savedTrackPath: String? = null
    private var savedPositionMs: Long = 0L

    fun onScreenOff(isCurrentlyPlaying: Boolean, trackPath: String?, positionMs: Long): Boolean {
        if (!isCurrentlyPlaying || trackPath.isNullOrBlank()) {
            return false
        }
        pausedByScreenOff = true
        savedTrackPath = trackPath
        savedPositionMs = positionMs.coerceAtLeast(0L)
        return true
    }

    fun consumeResumeTargetOnScreenOn(): ResumeTarget? {
        if (!pausedByScreenOff) return null
        val path = savedTrackPath
        pausedByScreenOff = false
        savedTrackPath = null
        val pos = savedPositionMs
        savedPositionMs = 0L
        return if (!path.isNullOrBlank()) ResumeTarget(path, pos) else null
    }

    fun clearPendingResume() {
        pausedByScreenOff = false
        savedTrackPath = null
        savedPositionMs = 0L
    }
}
