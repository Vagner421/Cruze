package com.example.models

enum class AudioSourceType(val label: String) {
    LOCAL_STORAGE("MÚSICA LOCAL"),
    USB_STORAGE("ÁUDIO USB")
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

enum class FileClassification(val label: String) {
    MUSIC("Música"),
    UNRECOGNIZED("Não reconhecido"),
    QUARANTINE("Quarentena")
}

data class AudioTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val folderName: String,
    val filePath: String,
    val contentUri: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val lastModifiedMs: Long,
    val sourceType: AudioSourceType = AudioSourceType.LOCAL_STORAGE,
    val isFavorite: Boolean = false,
    val playCount: Int = 0,
    val lastPlayedAtMs: Long = 0L,
    val isCorrupted: Boolean = false,
    val corruptedReason: String? = null
)

data class PlayerState(
    val currentTrack: AudioTrack? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: RepeatMode = RepeatMode.ALL,
    val volumeLevel: Float = 0.75f,
    val isMuted: Boolean = false,
    val queue: List<AudioTrack> = emptyList(),
    val status: ResourceState<Unit> = ResourceState.Empty("Nenhuma faixa carregada"),
    val statusBanner: String? = null
)

data class QuarantinedFile(
    val id: Long,
    val originalPath: String,
    val quarantinePath: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val quarantinedAtMs: Long,
    val classification: FileClassification,
    val reason: String
)

/**
 * Ordenação natural pelo nome do arquivo (respeita 01, 02, 03 ... 10 em ordem numérica real)
 * garantindo sequência fiel às pastas do pendrive USB mesmo quando tags MP3 estão bagunçadas.
 */
object TrackOrdering {
    private val CHUNK_REGEX = Regex("(\\d+|\\D+)")

    fun extractComparableFileName(track: AudioTrack): String {
        val rawPath = track.filePath.replace('\\', '/')
        val candidate = when {
            rawPath.startsWith("saf://") -> {
                val tail = rawPath.removePrefix("saf://").substringAfterLast('/')
                val decoded = runCatching { java.net.URLDecoder.decode(tail, "UTF-8") }.getOrDefault(tail)
                val afterColon = decoded.substringAfterLast(':')
                if (afterColon.isNotBlank() && !afterColon.all { it.isDigit() }) {
                    afterColon
                } else {
                    track.title
                }
            }
            rawPath.contains('/') -> rawPath.substringAfterLast('/')
            else -> rawPath
        }
        return candidate.ifBlank { track.title }.lowercase()
    }

    fun compareNatural(a: String, b: String): Int {
        val aParts = CHUNK_REGEX.findAll(a.lowercase()).map { it.value }.toList()
        val bParts = CHUNK_REGEX.findAll(b.lowercase()).map { it.value }.toList()
        val minLen = minOf(aParts.size, bParts.size)
        for (i in 0 until minLen) {
            val pa = aParts[i]
            val pb = bParts[i]
            val aIsNum = pa[0].isDigit()
            val bIsNum = pb[0].isDigit()
            val cmp = if (aIsNum && bIsNum) {
                val strippedA = pa.trimStart('0').ifEmpty { "0" }
                val strippedB = pb.trimStart('0').ifEmpty { "0" }
                when {
                    strippedA.length != strippedB.length -> strippedA.length.compareTo(strippedB.length)
                    strippedA != strippedB -> strippedA.compareTo(strippedB)
                    else -> pa.length.compareTo(pb.length)
                }
            } else {
                pa.compareTo(pb)
            }
            if (cmp != 0) return cmp
        }
        return aParts.size.compareTo(bParts.size)
    }

    val naturalTrackComparator: Comparator<AudioTrack> = Comparator { first, second ->
        val nameCmp = compareNatural(
            extractComparableFileName(first),
            extractComparableFileName(second)
        )
        if (nameCmp != 0) nameCmp else compareNatural(first.filePath, second.filePath)
    }

    fun sortNaturallyByFileName(tracks: List<AudioTrack>): List<AudioTrack> =
        tracks.sortedWith(naturalTrackComparator)

    fun folderQueueFor(allTracks: List<AudioTrack>, targetTrack: AudioTrack): List<AudioTrack> {
        val sameFolder = allTracks.filter { it.folderName == targetTrack.folderName }
        val valid = sameFolder.filterNot { it.isCorrupted }
        val base = when {
            valid.isNotEmpty() -> valid
            sameFolder.isNotEmpty() -> sameFolder
            else -> listOf(targetTrack)
        }
        return sortNaturallyByFileName(base)
    }
}
