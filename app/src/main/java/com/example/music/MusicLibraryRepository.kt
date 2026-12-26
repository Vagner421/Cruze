package com.example.music

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.LruCache
import com.example.diagnostics.DiagnosticLogger
import com.example.models.AudioSourceType
import com.example.models.AudioTrack
import com.example.models.ResourceState
import com.example.models.TrackOrdering
import com.example.storage.TrackDao
import com.example.storage.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

interface MusicLibraryRepository {
    val libraryState: StateFlow<ResourceState<List<AudioTrack>>>
    fun observeTracks(): Flow<List<AudioTrack>>
    suspend fun scanIncremental(
        hasPermission: Boolean,
        usbMountPaths: List<String> = emptyList(),
        usbTreeUri: String? = null
    )
    suspend fun recordPlayback(track: AudioTrack)
    suspend fun markCorrupted(trackId: Long, reason: String)
    fun getCachedAlbumArt(track: AudioTrack): Bitmap? = null
    suspend fun loadAlbumArt(track: AudioTrack): Bitmap?
    fun clearArtCache() {}
}

class LocalMusicLibraryRepository(
    private val context: Context,
    private val trackDao: TrackDao,
    private val logger: DiagnosticLogger
) : MusicLibraryRepository {

    private val supportedExtensions = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg")
    private val artCache = object : LruCache<String, Bitmap>(24) {}

    private val _libraryState = MutableStateFlow<ResourceState<List<AudioTrack>>>(ResourceState.Empty("Nenhuma música no pendrive"))
    override val libraryState: StateFlow<ResourceState<List<AudioTrack>>> = _libraryState.asStateFlow()

    override fun observeTracks(): Flow<List<AudioTrack>> {
        return trackDao.observeAllTracks().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override suspend fun scanIncremental(
        hasPermission: Boolean,
        usbMountPaths: List<String>,
        usbTreeUri: String?
    ) = withContext(Dispatchers.IO) {
        if (!hasPermission && usbTreeUri.isNullOrBlank() && usbMountPaths.isEmpty()) {
            _libraryState.value = ResourceState.Unavailable("Conecte um pendrive ou autorize a pasta USB")
            return@withContext
        }

        _libraryState.value = ResourceState.Loading
        runCatching {
            val existingByPath = trackDao.getAllTracksOnce().associateBy { it.filePath }
            val discoveredPaths = mutableSetOf<String>()
            val toUpsert = mutableListOf<TrackEntity>()

            // 1. Varredura direta nos pontos de montagem USB (Android 6..10 / sistemas 2DIN)
            for (usbRoot in usbMountPaths) {
                val rootDir = File(usbRoot)
                if (!rootDir.exists() || !rootDir.canRead()) continue
                rootDir.walkTopDown()
                    .onEnter { dir -> !isIgnoredSystemOrGpsPath(dir.absolutePath) }
                    .filter { it.isFile }
                    .forEach { file ->
                        val ext = file.extension.lowercase()
                        if (ext !in supportedExtensions) return@forEach
                        val path = file.absolutePath
                        if (isIgnoredSystemOrGpsPath(path)) return@forEach

                        discoveredPaths += path
                        val folderName = resolveUsbFolderName(path, usbMountPaths)
                        val size = file.length()
                        val modMs = file.lastModified()
                        val previous = existingByPath[path]
                        if (previous != null &&
                            previous.fileSizeBytes == size &&
                            previous.lastModifiedMs == modMs &&
                            previous.folderName == folderName
                        ) {
                            return@forEach
                        }
                        toUpsert += extractTrackEntityFromFile(
                            file = file,
                            folderName = folderName,
                            contentUri = Uri.fromFile(file).toString(),
                            previous = previous
                        )
                    }
            }

            // 2. Varredura via MediaStore filtrando ESTRITAMENTE pendrive USB (ignorando memória interna e arquivos de GPS)
            if (hasPermission) {
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.DATA,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.SIZE,
                    MediaStore.Audio.Media.DATE_MODIFIED
                )
                val cursor = context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    null,
                    null,
                    null
                )
                cursor?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val dataCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                    val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                    val modCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)

                    while (c.moveToNext()) {
                        val path = c.getString(dataCol) ?: continue
                        // Ignora memória interna (emulated/0, sdcard) e caminhos de GPS/sistema
                        if (AndroidUsbStorageMonitor.isInternalStoragePath(path)) continue
                        if (isIgnoredSystemOrGpsPath(path)) continue

                        val ext = path.substringAfterLast('.', "").lowercase()
                        if (ext !in supportedExtensions) continue
                        val file = File(path)
                        if (!file.exists()) continue

                        if (path in discoveredPaths) continue
                        discoveredPaths += path

                        val size = c.getLong(sizeCol)
                        val modMs = c.getLong(modCol) * 1000L
                        val folderName = resolveUsbFolderName(path, usbMountPaths)
                        val previous = existingByPath[path]
                        if (previous != null &&
                            previous.fileSizeBytes == size &&
                            previous.lastModifiedMs == modMs &&
                            previous.folderName == folderName
                        ) {
                            continue
                        }

                        val mediaId = c.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            mediaId
                        ).toString()

                        val duration = c.getLong(durationCol)
                        val rawTitle = c.getString(titleCol)?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
                        val rawArtist = c.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                            ?: "Artista desconhecido"
                        val rawAlbum = c.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                            ?: "Álbum desconhecido"
                        val genre = readGenreSafely(path)
                        val corrupted = duration <= 0L || size <= 0L

                        toUpsert += TrackEntity(
                            id = previous?.id ?: 0L,
                            title = rawTitle,
                            artist = rawArtist,
                            album = rawAlbum,
                            genre = genre,
                            folderName = folderName,
                            filePath = path,
                            contentUri = contentUri,
                            durationMs = duration,
                            fileSizeBytes = size,
                            lastModifiedMs = modMs,
                            sourceType = AudioSourceType.USB_STORAGE.name,
                            isFavorite = previous?.isFavorite ?: false,
                            playCount = previous?.playCount ?: 0,
                            lastPlayedAtMs = previous?.lastPlayedAtMs ?: 0L,
                            isCorrupted = corrupted,
                            corruptedReason = if (corrupted) "Duração ou arquivo inválido" else null
                        )
                    }
                }
            }

            // 3. Varredura via SAF (OpenDocumentTree) caso o pendrive tenha sido autorizado manualmente
            if (!usbTreeUri.isNullOrBlank()) {
                runCatching {
                    val rootTree = Uri.parse(usbTreeUri)
                    scanSafDocumentTree(
                        treeUri = rootTree,
                        existingByPath = existingByPath,
                        discoveredPaths = discoveredPaths,
                        toUpsert = toUpsert
                    )
                }.onFailure { err ->
                    logger.warn("MusicLibrary", "Falha ao ler pasta USB selecionada: ${err.message}")
                }
            }

            // Remove faixas antigas de memória interna ou arquivos removidos do pendrive
            val removedPaths = existingByPath.keys.filter { it !in discoveredPaths }
            if (removedPaths.isNotEmpty()) {
                trackDao.deleteByPaths(removedPaths)
                logger.info("MusicLibrary", "Removidas ${removedPaths.size} faixas antigas/ausentes.")
            }

            if (toUpsert.isNotEmpty()) {
                trackDao.upsertAll(toUpsert)
                logger.info("MusicLibrary", "Indexadas/atualizadas ${toUpsert.size} faixas do pendrive USB.")
            }

            val currentTracks = trackDao.getAllTracksOnce().map { it.toDomain() }
            _libraryState.value = if (currentTracks.isEmpty()) {
                ResourceState.Empty("Nenhuma música encontrada no pendrive USB")
            } else {
                ResourceState.Ready(currentTracks)
            }
        }.onFailure { err ->
            logger.error("MusicLibrary", "Erro na indexação da biblioteca USB", err)
            _libraryState.value = ResourceState.Error("Não foi possível ler o pendrive USB")
        }
    }

    private fun scanSafDocumentTree(
        treeUri: Uri,
        existingByPath: Map<String, TrackEntity>,
        discoveredPaths: MutableSet<String>,
        toUpsert: MutableList<TrackEntity>
    ) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val queue = ArrayDeque<Pair<String, String>>()
        queue.addLast(rootDocId to ROOT_USB_FOLDER_LABEL)

        while (queue.isNotEmpty()) {
            val (docId, folderLabel) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (c.moveToNext()) {
                    val childId = c.getString(idIdx) ?: continue
                    val name = c.getString(nameIdx) ?: continue
                    val mime = c.getString(mimeIdx) ?: ""

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!isIgnoredSystemOrGpsPath(name)) {
                            val nextFolderLabel = if (folderLabel == ROOT_USB_FOLDER_LABEL) {
                                name
                            } else {
                                "$folderLabel / $name"
                            }
                            queue.addLast(childId to nextFolderLabel)
                        }
                        continue
                    }

                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext !in supportedExtensions) continue
                    val safKey = "saf://$childId"
                    if (safKey in discoveredPaths) continue
                    discoveredPaths += safKey

                    val size = c.getLong(sizeIdx)
                    val modMs = c.getLong(modIdx)
                    val previous = existingByPath[safKey]
                    if (previous != null &&
                        previous.fileSizeBytes == size &&
                        previous.lastModifiedMs == modMs &&
                        previous.folderName == folderLabel
                    ) {
                        continue
                    }

                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    toUpsert += extractTrackEntityFromUri(
                        safKey = safKey,
                        displayName = name,
                        folderName = folderLabel,
                        docUri = docUri,
                        sizeBytes = size,
                        lastModifiedMs = modMs,
                        previous = previous
                    )
                }
            }
        }
    }

    private fun extractTrackEntityFromFile(
        file: File,
        folderName: String,
        contentUri: String,
        previous: TrackEntity?
    ): TrackEntity {
        val retriever = MediaMetadataRetriever()
        var title = file.nameWithoutExtension
        var artist = "Artista desconhecido"
        var album = "Álbum desconhecido"
        var genre = "Geral"
        var duration = 0L

        try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.takeIf { it.isNotBlank() }?.let { genre = it }
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever.release() }
        }

        val size = file.length()
        val corrupted = duration <= 0L || size <= 0L
        return TrackEntity(
            id = previous?.id ?: 0L,
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            folderName = folderName,
            filePath = file.absolutePath,
            contentUri = contentUri,
            durationMs = duration,
            fileSizeBytes = size,
            lastModifiedMs = file.lastModified(),
            sourceType = AudioSourceType.USB_STORAGE.name,
            isFavorite = previous?.isFavorite ?: false,
            playCount = previous?.playCount ?: 0,
            lastPlayedAtMs = previous?.lastPlayedAtMs ?: 0L,
            isCorrupted = corrupted,
            corruptedReason = if (corrupted) "Duração ou arquivo inválido" else null
        )
    }

    private fun extractTrackEntityFromUri(
        safKey: String,
        displayName: String,
        folderName: String,
        docUri: Uri,
        sizeBytes: Long,
        lastModifiedMs: Long,
        previous: TrackEntity?
    ): TrackEntity {
        val retriever = MediaMetadataRetriever()
        var title = displayName.substringBeforeLast('.')
        var artist = "Artista desconhecido"
        var album = "Álbum desconhecido"
        var genre = "Geral"
        var duration = 0L

        try {
            retriever.setDataSource(context, docUri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.takeIf { it.isNotBlank() }?.let { genre = it }
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
        } finally {
            runCatching { retriever.release() }
        }

        val corrupted = duration <= 0L || sizeBytes <= 0L
        return TrackEntity(
            id = previous?.id ?: 0L,
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            folderName = folderName,
            filePath = safKey,
            contentUri = docUri.toString(),
            durationMs = duration,
            fileSizeBytes = sizeBytes,
            lastModifiedMs = lastModifiedMs,
            sourceType = AudioSourceType.USB_STORAGE.name,
            isFavorite = previous?.isFavorite ?: false,
            playCount = previous?.playCount ?: 0,
            lastPlayedAtMs = previous?.lastPlayedAtMs ?: 0L,
            isCorrupted = corrupted,
            corruptedReason = if (corrupted) "Duração ou arquivo inválido" else null
        )
    }

    private fun readGenreSafely(path: String): String {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                ?.takeIf { it.isNotBlank() } ?: "Geral"
        } catch (_: Throwable) {
            "Geral"
        } finally {
            runCatching { retriever.release() }
        }
    }

    override suspend fun recordPlayback(track: AudioTrack) {
        withContext(Dispatchers.IO) {
            trackDao.recordPlay(track.id, System.currentTimeMillis())
        }
    }

    override suspend fun markCorrupted(trackId: Long, reason: String) {
        if (trackId <= 0L) return
        withContext(Dispatchers.IO) {
            trackDao.markCorrupted(trackId, reason)
            logger.warn("MusicLibrary", "Faixa #$trackId marcada com falha de leitura: $reason")
        }
    }

    override fun getCachedAlbumArt(track: AudioTrack): Bitmap? {
        if (track.filePath.isBlank()) return null
        return synchronized(artCache) {
            artCache.get(track.filePath)?.takeIf { !it.isRecycled }
        }
    }

    override suspend fun loadAlbumArt(track: AudioTrack): Bitmap? {
        if (track.filePath.isBlank()) return null
        synchronized(artCache) {
            artCache.get(track.filePath)?.let { if (!it.isRecycled) return it }
        }

        return withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                if (track.contentUri.startsWith("content://")) {
                    retriever.setDataSource(context, Uri.parse(track.contentUri))
                } else {
                    retriever.setDataSource(track.filePath)
                }
                val embedded = retriever.embeddedPicture ?: return@withContext null
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(embedded, 0, embedded.size, boundsOpts)
                val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, 320, 320)
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val bmp = BitmapFactory.decodeByteArray(embedded, 0, embedded.size, decodeOpts)
                if (bmp != null) {
                    synchronized(artCache) {
                        artCache.put(track.filePath, bmp)
                    }
                }
                bmp
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    override fun clearArtCache() {
        synchronized(artCache) {
            artCache.evictAll()
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    private fun TrackEntity.toDomain(): AudioTrack = AudioTrack(
        id = id,
        title = title,
        artist = artist,
        album = album,
        genre = genre,
        folderName = folderName,
        filePath = filePath,
        contentUri = contentUri,
        durationMs = durationMs,
        fileSizeBytes = fileSizeBytes,
        lastModifiedMs = lastModifiedMs,
        sourceType = runCatching { AudioSourceType.valueOf(sourceType) }
            .getOrDefault(AudioSourceType.USB_STORAGE),
        isFavorite = isFavorite,
        playCount = playCount,
        lastPlayedAtMs = lastPlayedAtMs,
        isCorrupted = isCorrupted,
        corruptedReason = corruptedReason
    )

    companion object {
        const val ROOT_USB_FOLDER_LABEL = "Raiz do Pendrive"

        /**
         * Extrai a estrutura real de pastas dentro do pendrive USB (ex.: "Rock / Clássicos"
         * ou "Raiz do Pendrive" se o arquivo estiver diretamente na raiz do volume).
         */
        fun resolveUsbFolderName(filePath: String, usbRoots: List<String> = emptyList()): String {
            val normalizedFile = filePath.replace('\\', '/')
            val matchedRoot = usbRoots
                .map { it.trimEnd('/') }
                .filter { it.isNotBlank() && normalizedFile.startsWith("$it/") }
                .maxByOrNull { it.length }

            val relativeFile = if (matchedRoot != null) {
                normalizedFile.removePrefix("$matchedRoot/")
            } else {
                val prefixes = listOf("/mnt/media_rw/", "/storage/", "/mnt/")
                val prefix = prefixes.firstOrNull { normalizedFile.startsWith(it) }
                if (prefix != null) {
                    val afterPrefix = normalizedFile.removePrefix(prefix)
                    afterPrefix.substringAfter('/', missingDelimiterValue = "")
                } else {
                    ""
                }
            }

            if (relativeFile.isBlank()) {
                return File(filePath).parentFile?.name ?: ROOT_USB_FOLDER_LABEL
            }
            val relativeDir = relativeFile.substringBeforeLast('/', missingDelimiterValue = "")
            return if (relativeDir.isBlank()) {
                ROOT_USB_FOLDER_LABEL
            } else {
                relativeDir.split('/').filter { it.isNotBlank() }.joinToString(" / ")
            }
        }

        /**
         * Bloqueia memória interna, pastas de sistema Android e pastas de voz/áudio de aplicativos GPS
         * (iGO, Sygic, Waze, Navitel, TTS, notificações, etc.).
         */
        fun isIgnoredSystemOrGpsPath(path: String): Boolean {
            val lower = path.lowercase()
            val blockedSegments = listOf(
                "/android/data",
                "/android/obb",
                "/igo",
                "/sygic",
                "/waze",
                "/navitel",
                "/here",
                "/tomtom",
                "/garmin",
                "/tts",
                "/voice",
                "/voices",
                "/ringtones",
                "/notifications",
                "/alarms",
                "/lost.dir",
                "/.trash",
                "/system volume information"
            )
            return blockedSegments.any { lower.contains(it) } ||
                lower.startsWith(".") ||
                lower.contains("/.")
        }
    }
}
