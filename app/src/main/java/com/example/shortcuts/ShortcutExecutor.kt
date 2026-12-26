package com.example.shortcuts

import android.content.Context
import android.content.Intent
import com.example.diagnostics.DiagnosticLogger
import com.example.navigation.CruzeRoutes
import com.example.models.ShortcutConfig
import com.example.models.ShortcutKind

sealed class ShortcutExecutionResult {
    data class NavigateTo(val route: String) : ShortcutExecutionResult()
    data object ToggleMute : ShortcutExecutionResult()
    data object OpenAudioControl : ShortcutExecutionResult()
    data class FeedbackMessage(val message: String) : ShortcutExecutionResult()
}

class ShortcutExecutor(
    private val context: Context,
    private val logger: DiagnosticLogger
) {
    fun execute(
        config: ShortcutConfig,
        onLaunchExternalApp: (String) -> Boolean
    ): ShortcutExecutionResult {
        return when (config.kind) {
            ShortcutKind.UNASSIGNED -> ShortcutExecutionResult.NavigateTo(CruzeRoutes.SETTINGS_SHORTCUTS)
            ShortcutKind.PLAYER -> ShortcutExecutionResult.NavigateTo(CruzeRoutes.PLAYER)
            ShortcutKind.LIBRARY -> ShortcutExecutionResult.NavigateTo(CruzeRoutes.LIBRARY)
            ShortcutKind.TELEMETRY -> ShortcutExecutionResult.NavigateTo(CruzeRoutes.TELEMETRY)
            ShortcutKind.SETTINGS -> ShortcutExecutionResult.NavigateTo(CruzeRoutes.SETTINGS)
            ShortcutKind.AUDIO_CONTROL -> ShortcutExecutionResult.OpenAudioControl
            ShortcutKind.EQUALIZER -> ShortcutExecutionResult.NavigateTo(CruzeRoutes.EQUALIZER)
            ShortcutKind.GPS_MAP -> ShortcutExecutionResult.NavigateTo(CruzeRoutes.GPS_MAP)
            ShortcutKind.RADIO -> launchHardwareFunction(
                candidatePackages = listOf("com.android.fmradio", "com.microntek.radio", "com.ts.radio"),
                fallbackMessage = "Módulo de Rádio FM/AM nativo não detectado neste dispositivo"
            )
            ShortcutKind.CAMERA -> launchHardwareFunction(
                candidatePackages = listOf("com.microntek.camera", "com.ts.camera", "com.android.camera2"),
                fallbackMessage = "Entrada de câmera auxiliar/ré não configurada neste dispositivo"
            )
            ShortcutKind.INSTALLED_APP -> {
                val pkg = config.targetPackageName
                if (pkg.isNullOrBlank()) {
                    ShortcutExecutionResult.FeedbackMessage("Nenhum aplicativo vinculado ao atalho")
                } else if (onLaunchExternalApp(pkg)) {
                    ShortcutExecutionResult.FeedbackMessage("Abrindo ${config.customLabel}")
                } else {
                    ShortcutExecutionResult.FeedbackMessage("Aplicativo não instalado ou indisponível")
                }
            }
        }
    }

    private fun launchHardwareFunction(
        candidatePackages: List<String>,
        fallbackMessage: String
    ): ShortcutExecutionResult {
        for (pkg in candidatePackages) {
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val started = runCatching { context.startActivity(launch) }.isSuccess
                if (started) {
                    return ShortcutExecutionResult.FeedbackMessage("Iniciando módulo")
                }
            }
        }
        return ShortcutExecutionResult.FeedbackMessage(fallbackMessage)
    }
}
