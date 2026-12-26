package com.example.music

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.storage.StorageManager
import com.example.diagnostics.DiagnosticLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class UsbVolumeState(
    val isConnected: Boolean = false,
    val label: String? = null,
    val mountPath: String? = null,
    val allMountPaths: List<String> = emptyList()
)

interface UsbStorageMonitor {
    val usbState: StateFlow<UsbVolumeState>
    fun startObserving()
    fun stopObserving()
    fun refreshUsbVolumes()
    fun isPathOnRemovableUsb(path: String): Boolean
}

class AndroidUsbStorageMonitor(
    private val context: Context,
    private val logger: DiagnosticLogger,
    private val onUsbStateChanged: (UsbVolumeState) -> Unit
) : UsbStorageMonitor {

    private val _usbState = MutableStateFlow(UsbVolumeState())
    override val usbState: StateFlow<UsbVolumeState> = _usbState.asStateFlow()

    private var registered = false

    private val mediaReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val path = intent.data?.path
            logger.info("UsbMonitor", "Evento de armazenamento: $action (${path ?: "sem caminho"})")
            when (action) {
                Intent.ACTION_MEDIA_MOUNTED -> refreshUsbVolumes()
                Intent.ACTION_MEDIA_UNMOUNTED,
                Intent.ACTION_MEDIA_EJECT,
                Intent.ACTION_MEDIA_REMOVED,
                Intent.ACTION_MEDIA_BAD_REMOVAL -> refreshUsbVolumes()
            }
        }
    }

    override fun startObserving() {
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                addAction(Intent.ACTION_MEDIA_EJECT)
                addAction(Intent.ACTION_MEDIA_REMOVED)
                addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
                addDataScheme("file")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(mediaReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(mediaReceiver, filter)
            }
            registered = true
        }
        refreshUsbVolumes()
    }

    override fun stopObserving() {
        if (registered) {
            runCatching { context.unregisterReceiver(mediaReceiver) }
            registered = false
        }
    }

    override fun refreshUsbVolumes() {
        val detected = detectRemovableUsb()
        _usbState.value = detected
        onUsbStateChanged(detected)
    }

    override fun isPathOnRemovableUsb(path: String): Boolean {
        return _usbState.value.allMountPaths.any { path.startsWith(it) }
    }

    private fun detectRemovableUsb(): UsbVolumeState {
        return runCatching {
            val discoveredPaths = linkedSetOf<String>()
            var primaryLabel: String? = null

            // 1. StorageManager.storageVolumes (API 24+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                sm?.storageVolumes?.filter { it.isRemovable && it.state == "mounted" }?.forEach { vol ->
                    if (primaryLabel == null) {
                        primaryLabel = vol.getDescription(context)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        vol.directory?.absolutePath?.let { discoveredPaths += it }
                    } else {
                        // Reflection fallback em API 24..29 para StorageVolume.getPath()
                        runCatching {
                            val method = vol.javaClass.getMethod("getPath")
                            (method.invoke(vol) as? String)?.let { p ->
                                if (!isInternalStoragePath(p)) discoveredPaths += p
                            }
                        }
                    }
                }
            }

            // 2. Diretórios comuns de pendrive USB em centrais 2DIN (Android 6..12)
            val candidateRoots = listOf("/storage", "/mnt", "/mnt/media_rw")
            for (rootPath in candidateRoots) {
                val root = File(rootPath)
                if (!root.exists() || !root.isDirectory) continue
                root.listFiles()?.forEach { dir ->
                    val nameLower = dir.name.lowercase()
                    val isKnownNonUsb = nameLower in setOf(
                        "emulated", "self", "sdcard", "sdcard0", "asec", "obb", "runtime", "secure", "media_rw"
                    )
                    if (dir.isDirectory && !isKnownNonUsb && dir.canRead() && !isInternalStoragePath(dir.absolutePath)) {
                        discoveredPaths += dir.absolutePath
                        if (primaryLabel == null) primaryLabel = dir.name
                    }
                }
            }

            // 3. /proc/mounts para pontos de montagem USB com vfat/exfat/ntfs/fuseblk
            val procMounts = File("/proc/mounts")
            if (procMounts.exists() && procMounts.canRead()) {
                procMounts.readLines().forEach { line ->
                    val parts = line.split(' ')
                    if (parts.size >= 3) {
                        val mountPoint = parts[1]
                        val fsType = parts[2].lowercase()
                        val looksLikeUsbFs = fsType in setOf("vfat", "exfat", "ntfs", "fuseblk", "sdfat", "texfat")
                        val looksLikeUsbPath = mountPoint.startsWith("/storage/") || mountPoint.startsWith("/mnt/")
                        if (looksLikeUsbFs && looksLikeUsbPath && !isInternalStoragePath(mountPoint)) {
                            val f = File(mountPoint)
                            if (f.exists() && f.isDirectory && f.canRead()) {
                                discoveredPaths += mountPoint
                                if (primaryLabel == null) primaryLabel = f.name
                            }
                        }
                    }
                }
            }

            if (discoveredPaths.isNotEmpty()) {
                val pathsList = discoveredPaths.toList()
                logger.info("UsbMonitor", "Pendrive(s) detectado(s): $pathsList")
                UsbVolumeState(
                    isConnected = true,
                    label = primaryLabel ?: "USB",
                    mountPath = pathsList.first(),
                    allMountPaths = pathsList
                )
            } else {
                UsbVolumeState(isConnected = false)
            }
        }.getOrElse { err ->
            logger.warn("UsbMonitor", "Leitura USB indisponível: ${err.message}")
            UsbVolumeState(isConnected = false)
        }
    }

    companion object {
        fun isInternalStoragePath(path: String): Boolean {
            val lower = path.lowercase()
            return lower.startsWith("/storage/emulated") ||
                lower.startsWith("/storage/self") ||
                lower == "/sdcard" ||
                lower.startsWith("/sdcard/") ||
                lower.startsWith("/data/") ||
                lower.startsWith("/system/")
        }
    }
}
