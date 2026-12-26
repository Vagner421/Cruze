package com.example.gps

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import com.example.diagnostics.DiagnosticLogger
import com.example.music.UsbVolumeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Gerenciador de mapas offline OpenStreetMap totalmente estável em Kotlin Coroutines.
 *
 * Por que não usa `CacheManager` / `AsyncTask` do osmdroid:
 * - Elimina crashes de thread/SQLite lock/contexto enquanto o mapa está aberto.
 * - Grava sempre em arquivo `.part` temporário isolado e só publica o `.sqlite` ao concluir.
 * - Suporta escolha direta de destino entre Memória Interna e Pendrive USB (direto ou SAF).
 */
class OfflineMapManager(
    context: Context,
    private val logger: DiagnosticLogger
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val osmdroidBaseDir: File = File(appContext.filesDir, "osmdroid").apply { mkdirs() }
    val tileCacheDir: File = File(osmdroidBaseDir, "tiles").apply { mkdirs() }
    private val tempDownloadDir: File = File(osmdroidBaseDir, "tmp").apply { mkdirs() }
    private val indexFile = File(osmdroidBaseDir, "offline_regions.json")

    private val lock = Any()
    private var downloadJob: Job? = null
    private var activeTempFile: File? = null
    private var currentUsbState: UsbVolumeState = UsbVolumeState()
    private var currentUsbTreeUri: String? = null

    private val _regions = MutableStateFlow<List<OfflineMapRegion>>(emptyList())
    val regions: StateFlow<List<OfflineMapRegion>> = _regions.asStateFlow()

    private val _downloadState = MutableStateFlow<OfflineDownloadState>(OfflineDownloadState.Idle)
    val downloadState: StateFlow<OfflineDownloadState> = _downloadState.asStateFlow()

    init {
        configureOsmdroid()
        scope.launch {
            cleanStaleTempFiles()
            reloadRegions()
        }
    }

    fun configureOsmdroid() {
        val config = Configuration.getInstance()
        config.userAgentValue = appContext.packageName
        config.osmdroidBasePath = osmdroidBaseDir
        config.osmdroidTileCache = tileCacheDir
        config.tileDownloadThreads = 2.toShort()
        config.tileFileSystemCacheMaxBytes = 150L * 1024L * 1024L
        config.tileFileSystemCacheTrimBytes = 120L * 1024L * 1024L
    }

    fun onEnvironmentChanged(usbState: UsbVolumeState, mapUsbTreeUri: String?) {
        synchronized(lock) {
            currentUsbState = usbState
            currentUsbTreeUri = mapUsbTreeUri
        }
        scope.launch { reloadRegions() }
    }

    fun getStorageDestinations(usbState: UsbVolumeState, mapUsbTreeUri: String?): List<StorageDestinationInfo> {
        val internalFree = readFreeBytes(osmdroidBaseDir)
        val internal = StorageDestinationInfo(
            target = OfflineMapStorageTarget.INTERNAL,
            label = "Interna",
            freeBytes = internalFree,
            available = true,
            needsSafAuthorization = false
        )

        val usbMount = usbState.mountPath
        val directUsbDir = usbMount?.let { File(it, USB_MAPS_FOLDER) }
        val directUsbWritable = usbState.isConnected && directUsbDir != null && canWriteDirectory(directUsbDir)
        val safConfigured = !mapUsbTreeUri.isNullOrBlank() && canAccessTreeUri(mapUsbTreeUri)

        val usbFree = if (usbState.isConnected && usbMount != null) {
            readFreeBytes(File(usbMount))
        } else {
            0L
        }

        val usb = StorageDestinationInfo(
            target = OfflineMapStorageTarget.USB,
            label = usbState.label ?: "USB",
            freeBytes = usbFree,
            available = usbState.isConnected && (directUsbWritable || safConfigured),
            needsSafAuthorization = usbState.isConnected && !directUsbWritable && !safConfigured
        )

        return listOf(internal, usb)
    }

    /**
     * Retorna apenas arquivos `.sqlite` acessíveis agora.
     * Se o pendrive for desconectado, automaticamente ignora regiões USB e mantém
     * apenas os arquivos salvos na memória interna.
     */
    fun getExistingArchiveFiles(usbState: UsbVolumeState = currentUsbState): List<File> = synchronized(lock) {
        val activeUsbPaths = if (usbState.isConnected) usbState.allMountPaths else emptyList()
        _regions.value.mapNotNull { region ->
            when (region.storageTarget) {
                OfflineMapStorageTarget.INTERNAL -> {
                    val file = File(osmdroidBaseDir, region.fileName)
                    if (file.exists() && file.length() > 0L) file else null
                }
                OfflineMapStorageTarget.USB -> {
                    val root = region.storageRootPath
                    if (!root.isNullOrBlank() && activeUsbPaths.any { root.startsWith(it) || it == root }) {
                        val file = File(File(root, USB_MAPS_FOLDER), region.fileName)
                        if (file.exists() && file.length() > 0L) file else null
                    } else {
                        // Se foi salvo via SAF, tenta manter cópia local de leitura se existir ou ignora ao desconectar USB
                        null
                    }
                }
            }
        }
    }

    /**
     * Regiões visíveis para a lista no modal (oculta regiões USB quando o pendrive não está conectado).
     */
    fun filterVisibleRegions(
        allRegions: List<OfflineMapRegion>,
        usbState: UsbVolumeState
    ): List<OfflineMapRegion> {
        return allRegions.filter { region ->
            if (region.storageTarget == OfflineMapStorageTarget.INTERNAL) {
                true
            } else {
                usbState.isConnected && (
                    region.storageRootPath != null &&
                        usbState.allMountPaths.any { region.storageRootPath.startsWith(it) || it == region.storageRootPath }
                    ) || (usbState.isConnected && !region.safDocumentUri.isNullOrBlank())
            }
        }
    }

    fun reloadRegions() {
        val loaded = synchronized(lock) { readIndexFromDisk() }
        _regions.value = loaded
    }

    fun totalUsedBytes(visibleList: List<OfflineMapRegion> = _regions.value): Long =
        visibleList.sumOf { it.sizeBytes }

    fun suggestRegionName(): String {
        val date = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date())
        return "Área $date"
    }

    fun startDownloadVisibleArea(
        rawName: String,
        box: MapBoundingBox,
        storageTarget: OfflineMapStorageTarget,
        usbState: UsbVolumeState,
        mapUsbTreeUri: String?,
        zoomMin: Int = GpsNavigationMath.DEFAULT_OFFLINE_ZOOM_MIN,
        zoomMax: Int = GpsNavigationMath.DEFAULT_OFFLINE_ZOOM_MAX
    ) {
        if (_downloadState.value is OfflineDownloadState.Downloading) return

        val estimate = GpsNavigationMath.estimateOfflineTiles(box, zoomMin, zoomMax)
        if (estimate.exceedsSafeLimit) {
            _downloadState.value = OfflineDownloadState.Failed(
                "Área muito grande (${estimate.totalTiles} tiles). Aproxime o zoom e tente novamente."
            )
            return
        }

        val internalFree = readFreeBytes(osmdroidBaseDir)
        val requiredTempBytes = estimate.estimatedBytes + SAFETY_MARGIN_BYTES
        if (internalFree in 1 until requiredTempBytes) {
            _downloadState.value = OfflineDownloadState.Failed(
                "Espaço interno temporário insuficiente para baixar este mapa."
            )
            return
        }

        val usbMount = usbState.mountPath
        val directUsbDir = if (storageTarget == OfflineMapStorageTarget.USB && usbState.isConnected && usbMount != null) {
            File(usbMount, USB_MAPS_FOLDER).takeIf { canWriteDirectory(it) }
        } else {
            null
        }
        val useSafUsb = storageTarget == OfflineMapStorageTarget.USB && directUsbDir == null && !mapUsbTreeUri.isNullOrBlank()

        if (storageTarget == OfflineMapStorageTarget.USB) {
            if (!usbState.isConnected) {
                _downloadState.value = OfflineDownloadState.Failed("Pendrive USB desconectado. Selecione Memória interna.")
                return
            }
            if (directUsbDir == null && !useSafUsb) {
                _downloadState.value = OfflineDownloadState.Failed(
                    "Autorize uma pasta no pendrive USB para salvar os mapas."
                )
                return
            }
            val usbFree = usbMount?.let { readFreeBytes(File(it)) } ?: 0L
            if (usbFree in 1 until requiredTempBytes) {
                _downloadState.value = OfflineDownloadState.Failed(
                    "Espaço insuficiente no pendrive USB para este mapa."
                )
                return
            }
        }

        val regionName = rawName.trim().ifBlank { suggestRegionName() }.take(40)
        val regionId = UUID.randomUUID().toString().take(8)
        val fileName = "$REGION_FILE_PREFIX$regionId.sqlite"
        val tempFile = File(tempDownloadDir, "$fileName.part")

        synchronized(lock) {
            activeTempFile = tempFile
        }

        _downloadState.value = OfflineDownloadState.Downloading(
            regionName = regionName,
            target = storageTarget,
            completedTiles = 0,
            totalTiles = estimate.totalTiles,
            currentZoom = zoomMin
        )

        downloadJob = scope.launch {
            var db: SQLiteDatabase? = null
            var savedTiles = 0
            var failedTiles = 0
            var safUriString: String? = null
            val providerName = TileSourceFactory.MAPNIK.name()

            try {
                tempDownloadDir.mkdirs()
                if (tempFile.exists()) tempFile.delete()

                val tiles = GpsNavigationMath.enumerateTiles(
                    box = estimate.bounds,
                    zoomMin = zoomMin,
                    zoomMax = zoomMax,
                    maxCount = GpsNavigationMath.MAX_OFFLINE_TILES
                )
                if (tiles.isEmpty()) {
                    throw IllegalStateException("Nenhum tile encontrado na área selecionada.")
                }

                db = SQLiteDatabase.openOrCreateDatabase(tempFile, null)
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS tiles (key INTEGER PRIMARY KEY, provider TEXT, tile BLOB)"
                )

                val userAgent = "${appContext.packageName}/1.0 (CruzeLauncher Automotive Map)"
                var inTransaction = false
                var batchCount = 0

                db.beginTransaction()
                inTransaction = true

                try {
                    tiles.forEachIndexed { index, tile ->
                        coroutineContext.ensureActive()

                        val bytes = fetchTileBytes(tile.z, tile.x, tile.y, userAgent)
                        if (bytes != null && bytes.isNotEmpty()) {
                            val cv = ContentValues(3).apply {
                                put("key", GpsNavigationMath.osmdroidArchiveKey(tile.z, tile.x, tile.y))
                                put("provider", providerName)
                                put("tile", bytes)
                            }
                            db.insertWithOnConflict("tiles", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                            savedTiles++
                            batchCount++
                            if (batchCount >= TRANSACTION_BATCH_SIZE) {
                                db.setTransactionSuccessful()
                                db.endTransaction()
                                db.beginTransaction()
                                batchCount = 0
                            }
                        } else {
                            failedTiles++
                        }

                        if (index % PROGRESS_EMIT_STEP == 0 || index == tiles.lastIndex) {
                            _downloadState.value = OfflineDownloadState.Downloading(
                                regionName = regionName,
                                target = storageTarget,
                                completedTiles = index + 1,
                                totalTiles = tiles.size,
                                currentZoom = tile.z
                            )
                        }

                        // Pausa gentil para respeitar limites do servidor OpenStreetMap
                        delay(TILE_POLITE_DELAY_MS)
                    }
                    if (inTransaction) {
                        db.setTransactionSuccessful()
                    }
                } finally {
                    if (inTransaction) {
                        runCatching { db.endTransaction() }
                    }
                }

                runCatching { db.close() }
                db = null

                if (savedTiles == 0) {
                    throw IllegalStateException("Sem conexão com o servidor de mapas. Verifique sua internet.")
                }

                // Publica arquivo final atomicamente no destino escolhido
                val finalSizeBytes: Long
                val savedRootPath: String?
                when {
                    storageTarget == OfflineMapStorageTarget.INTERNAL -> {
                        val destFile = File(osmdroidBaseDir, fileName)
                        if (destFile.exists()) destFile.delete()
                        if (!tempFile.renameTo(destFile)) {
                            tempFile.copyTo(destFile, overwrite = true)
                            tempFile.delete()
                        }
                        finalSizeBytes = destFile.length()
                        savedRootPath = null
                    }
                    directUsbDir != null -> {
                        val destFile = File(directUsbDir, fileName)
                        tempFile.copyTo(destFile, overwrite = true)
                        tempFile.delete()
                        finalSizeBytes = destFile.length()
                        savedRootPath = usbMount
                    }
                    useSafUsb && mapUsbTreeUri != null -> {
                        val copied = copyToSafTree(tempFile, mapUsbTreeUri, fileName)
                        if (copied == null) {
                            throw IllegalStateException("Não foi possível gravar na pasta USB autorizada.")
                        }
                        safUriString = copied.toString()
                        finalSizeBytes = tempFile.length()
                        tempFile.delete()
                        savedRootPath = null
                    }
                    else -> throw IllegalStateException("Destino de armazenamento indisponível.")
                }

                val region = OfflineMapRegion(
                    id = regionId,
                    name = regionName,
                    fileName = fileName,
                    sizeBytes = finalSizeBytes.coerceAtLeast(0L),
                    tileCount = savedTiles,
                    zoomMin = zoomMin,
                    zoomMax = zoomMax,
                    bounds = estimate.bounds,
                    createdAtMs = System.currentTimeMillis(),
                    storageTarget = storageTarget,
                    storageRootPath = savedRootPath,
                    safDocumentUri = safUriString
                )
                saveRegionRecord(region)
                _downloadState.value = OfflineDownloadState.Completed(region)
                logger.info(
                    "OfflineMap",
                    "Mapa salvo (${storageTarget.label}): ${region.name}, $savedTiles tiles (${GpsNavigationMath.formatBytesMb(finalSizeBytes)}), falhas=$failedTiles"
                )
            } catch (_: CancellationException) {
                runCatching { db?.close() }
                runCatching { tempFile.delete() }
                _downloadState.value = OfflineDownloadState.Idle
                logger.info("OfflineMap", "Download offline cancelado pelo usuário.")
            } catch (err: Throwable) {
                runCatching { db?.close() }
                runCatching { tempFile.delete() }
                val message = err.message ?: "Erro ao baixar mapa offline."
                _downloadState.value = OfflineDownloadState.Failed(message)
                logger.warn("OfflineMap", "Falha segura no download offline: $message")
            } finally {
                synchronized(lock) {
                    if (activeTempFile == tempFile) {
                        activeTempFile = null
                    }
                    downloadJob = null
                }
            }
        }
    }

    fun cancelDownload() {
        val job: Job?
        val tempFile: File?
        synchronized(lock) {
            job = downloadJob
            tempFile = activeTempFile
        }
        job?.cancel()
        scope.launch {
            runCatching { tempFile?.delete() }
        }
        _downloadState.value = OfflineDownloadState.Idle
    }

    fun clearDownloadStatus() {
        if (_downloadState.value !is OfflineDownloadState.Downloading) {
            _downloadState.value = OfflineDownloadState.Idle
        }
    }

    fun deleteRegion(regionId: String) {
        scope.launch {
            val updated = synchronized(lock) {
                val current = readIndexFromDisk()
                val target = current.firstOrNull { it.id == regionId }
                if (target != null) {
                    deleteRegionFile(target)
                }
                val remaining = current.filterNot { it.id == regionId }
                writeIndexToDisk(remaining)
                remaining
            }
            _regions.value = updated
            logger.info("OfflineMap", "Região offline removida (id=$regionId).")
        }
    }

    private fun deleteRegionFile(region: OfflineMapRegion) {
        runCatching {
            when (region.storageTarget) {
                OfflineMapStorageTarget.INTERNAL -> {
                    File(osmdroidBaseDir, region.fileName).delete()
                }
                OfflineMapStorageTarget.USB -> {
                    if (!region.storageRootPath.isNullOrBlank()) {
                        File(File(region.storageRootPath, USB_MAPS_FOLDER), region.fileName).delete()
                    }
                    if (!region.safDocumentUri.isNullOrBlank()) {
                        DocumentsContract.deleteDocument(appContext.contentResolver, Uri.parse(region.safDocumentUri))
                    }
                }
            }
        }
    }

    private fun fetchTileBytes(z: Int, x: Int, y: Int, userAgent: String): ByteArray? {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL("https://tile.openstreetmap.org/$z/$x/$y.png")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", userAgent)
                instanceFollowRedirects = true
            }
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                connection.inputStream.use { it.readBytes() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    private fun copyToSafTree(sourceFile: File, treeUriString: String, fileName: String): Uri? {
        return runCatching {
            val treeUri = Uri.parse(treeUriString)
            val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            val createdUri = DocumentsContract.createDocument(
                appContext.contentResolver,
                parentUri,
                "application/x-sqlite3",
                fileName
            ) ?: return@runCatching null

            appContext.contentResolver.openOutputStream(createdUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, bufferSize = 16 * 1024)
                }
            } ?: return@runCatching null
            createdUri
        }.getOrNull()
    }

    private fun canWriteDirectory(dir: File): Boolean = runCatching {
        if (!dir.exists() && !dir.mkdirs()) return@runCatching false
        val probe = File(dir, ".cruze_write_probe")
        val ok = runCatching {
            probe.writeText("ok")
            probe.delete()
            true
        }.getOrDefault(false)
        ok
    }.getOrDefault(false)

    private fun canAccessTreeUri(treeUriString: String): Boolean = runCatching {
        val uri = Uri.parse(treeUriString)
        val perms = appContext.contentResolver.persistedUriPermissions
        perms.any { it.uri == uri && it.isWritePermission }
    }.getOrDefault(false)

    private fun readFreeBytes(path: File): Long = runCatching {
        val stat = StatFs(path.absolutePath)
        stat.availableBlocksLong * stat.blockSizeLong
    }.getOrDefault(0L)

    private fun cleanStaleTempFiles() {
        runCatching {
            tempDownloadDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".part")) file.delete()
            }
        }
    }

    private fun saveRegionRecord(region: OfflineMapRegion) {
        val updated = synchronized(lock) {
            val current = readIndexFromDisk().filterNot { it.id == region.id }
            val next = listOf(region) + current
            writeIndexToDisk(next)
            next
        }
        _regions.value = updated
    }

    private fun readIndexFromDisk(): List<OfflineMapRegion> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val fileName = obj.optString("fileName")
                    val targetName = obj.optString("storageTarget", OfflineMapStorageTarget.INTERNAL.name)
                    val target = runCatching { enumValueOf<OfflineMapStorageTarget>(targetName) }
                        .getOrDefault(OfflineMapStorageTarget.INTERNAL)
                    val rootPath = obj.optString("storageRootPath").takeIf { it.isNotBlank() }
                    val safUri = obj.optString("safDocumentUri").takeIf { it.isNotBlank() }

                    val resolvedSize = if (target == OfflineMapStorageTarget.INTERNAL) {
                        val f = File(osmdroidBaseDir, fileName)
                        if (!f.exists() || f.length() <= 0L) continue
                        f.length()
                    } else {
                        val recorded = obj.optLong("sizeBytes", 0L)
                        if (!rootPath.isNullOrBlank()) {
                            val f = File(File(rootPath, USB_MAPS_FOLDER), fileName)
                            if (f.exists() && f.length() > 0L) f.length() else recorded
                        } else {
                            recorded
                        }
                    }

                    add(
                        OfflineMapRegion(
                            id = obj.optString("id"),
                            name = obj.optString("name", "Região salva"),
                            fileName = fileName,
                            sizeBytes = resolvedSize,
                            tileCount = obj.optInt("tileCount", 0),
                            zoomMin = obj.optInt("zoomMin", GpsNavigationMath.DEFAULT_OFFLINE_ZOOM_MIN),
                            zoomMax = obj.optInt("zoomMax", GpsNavigationMath.DEFAULT_OFFLINE_ZOOM_MAX),
                            bounds = MapBoundingBox(
                                north = obj.optDouble("north"),
                                south = obj.optDouble("south"),
                                east = obj.optDouble("east"),
                                west = obj.optDouble("west")
                            ),
                            createdAtMs = obj.optLong("createdAtMs", 0L),
                            storageTarget = target,
                            storageRootPath = rootPath,
                            safDocumentUri = safUri
                        )
                    )
                }
            }.sortedByDescending { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    private fun writeIndexToDisk(regions: List<OfflineMapRegion>) {
        runCatching {
            val arr = JSONArray()
            regions.forEach { region ->
                arr.put(
                    JSONObject().apply {
                        put("id", region.id)
                        put("name", region.name)
                        put("fileName", region.fileName)
                        put("sizeBytes", region.sizeBytes)
                        put("tileCount", region.tileCount)
                        put("zoomMin", region.zoomMin)
                        put("zoomMax", region.zoomMax)
                        put("north", region.bounds.north)
                        put("south", region.bounds.south)
                        put("east", region.bounds.east)
                        put("west", region.bounds.west)
                        put("createdAtMs", region.createdAtMs)
                        put("storageTarget", region.storageTarget.name)
                        region.storageRootPath?.let { put("storageRootPath", it) }
                        region.safDocumentUri?.let { put("safDocumentUri", it) }
                    }
                )
            }
            indexFile.writeText(arr.toString())
        }
    }

    companion object {
        const val REGION_FILE_PREFIX = "cruze_region_"
        const val USB_MAPS_FOLDER = "CruzeMaps"
        private const val SAFETY_MARGIN_BYTES = 5L * 1024L * 1024L
        private const val TRANSACTION_BATCH_SIZE = 15
        private const val PROGRESS_EMIT_STEP = 2
        private const val TILE_POLITE_DELAY_MS = 45L
    }
}
