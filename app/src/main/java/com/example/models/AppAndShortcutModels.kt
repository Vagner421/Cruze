package com.example.models

enum class AppSortOrder(val label: String) {
    PINNED_FIRST("Fixados primeiro"),
    ALPHABETICAL("Ordem alfabética"),
    MOST_USED("Mais usados")
}

data class LauncherAppInfo(
    val packageName: String,
    val label: String,
    val isSystemTool: Boolean = false,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val launchCount: Int = 0
)

enum class ShortcutSlot(val defaultLabel: String) {
    SHORTCUT_1("ATALHO 1"),
    SHORTCUT_2("ATALHO 2"),
    SHORTCUT_3("ATALHO 3"),
    SHORTCUT_4("ATALHO 4")
}

enum class ShortcutKind(val label: String) {
    UNASSIGNED("Não configurado"),
    PLAYER("Player de Música"),
    LIBRARY("Biblioteca Musical"),
    TELEMETRY("Telemetria"),
    SETTINGS("Configurações"),
    EQUALIZER("Equalizador"),
    GPS_MAP("Mapa GPS"),
    RADIO("Rádio FM/AM"),
    CAMERA("Câmera / Ré"),
    AUDIO_CONTROL("Controle de Áudio"),
    INSTALLED_APP("Aplicativo Instalado")
}

data class ShortcutConfig(
    val slot: ShortcutSlot,
    val kind: ShortcutKind = ShortcutKind.UNASSIGNED,
    val customLabel: String = slot.defaultLabel,
    val targetPackageName: String? = null
) {
    fun displayLabel(): String =
        if (kind == ShortcutKind.UNASSIGNED) slot.defaultLabel else customLabel.uppercase()
}
