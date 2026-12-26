package com.example.music

import android.content.Context
import com.example.diagnostics.DiagnosticLogger
import com.example.models.FileClassification
import com.example.models.QuarantinedFile
import com.example.storage.QuarantineDao
import com.example.storage.QuarantineEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

interface FileQuarantineManager {
    val quarantinedFiles: Flow<List<QuarantinedFile>>
    fun classifyExtension(fileName: String, isCorrupted: Boolean): FileClassification
    suspend fun moveToQuarantine(filePath: String, reason: String): Result<QuarantinedFile>
    suspend fun restoreFromQuarantine(id: Long): Result<String>
    suspend fun permanentlyDelete(id: Long): Result<Unit>
}

class LocalFileQuarantineManager(
    private val context: Context,
    private val quarantineDao: QuarantineDao,
    private val logger: DiagnosticLogger
) : FileQuarantineManager {

    private val quarantineDir = File(context.filesDir, "quarantine").apply { mkdirs() }
    private val supportedAudioExtensions = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg")

    override val quarantinedFiles: Flow<List<QuarantinedFile>> =
        quarantineDao.observeAll().map { entities ->
            entities.map { entity ->
                QuarantinedFile(
                    id = entity.id,
                    originalPath = entity.originalPath,
                    quarantinePath = entity.quarantinePath,
                    fileName = entity.fileName,
                    fileSizeBytes = entity.fileSizeBytes,
                    quarantinedAtMs = entity.quarantinedAtMs,
                    classification = runCatching {
                        FileClassification.valueOf(entity.classification)
                    }.getOrDefault(FileClassification.QUARANTINE),
                    reason = entity.reason
                )
            }
        }

    override fun classifyExtension(fileName: String, isCorrupted: Boolean): FileClassification {
        if (isCorrupted) return FileClassification.QUARANTINE
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return if (ext in supportedAudioExtensions) {
            FileClassification.MUSIC
        } else {
            FileClassification.UNRECOGNIZED
        }
    }

    override suspend fun moveToQuarantine(filePath: String, reason: String): Result<QuarantinedFile> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(isSafeUserMediaPath(filePath)) {
                    "Proteção ativa: arquivos do sistema ou de outros aplicativos não podem ser movidos."
                }
                val source = File(filePath)
                require(source.exists() && source.isFile) {
                    "Arquivo de origem não encontrado."
                }

                val targetName = "${System.currentTimeMillis()}_${source.name}"
                val dest = File(quarantineDir, targetName)
                source.copyTo(dest, overwrite = false)
                val deletedOriginal = source.delete()
                if (!deletedOriginal) {
                    logger.warn("Quarantine", "Cópia isolada criada; remoção do original bloqueada pelo sistema.")
                }

                val now = System.currentTimeMillis()
                val entity = QuarantineEntity(
                    originalPath = filePath,
                    quarantinePath = dest.absolutePath,
                    fileName = source.name,
                    fileSizeBytes = dest.length(),
                    quarantinedAtMs = now,
                    classification = FileClassification.QUARANTINE.name,
                    reason = reason
                )
                val id = quarantineDao.insert(entity)
                logger.info("Quarantine", "Arquivo movido para quarentena: ${source.name}")
                QuarantinedFile(
                    id = id,
                    originalPath = entity.originalPath,
                    quarantinePath = entity.quarantinePath,
                    fileName = entity.fileName,
                    fileSizeBytes = entity.fileSizeBytes,
                    quarantinedAtMs = now,
                    classification = FileClassification.QUARANTINE,
                    reason = reason
                )
            }.onFailure { err ->
                logger.error("Quarantine", "Falha ao mover arquivo para quarentena", err)
            }
        }

    override suspend fun restoreFromQuarantine(id: Long): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val record = quarantineDao.getById(id)
                    ?: error("Registro de quarentena não encontrado.")
                val qFile = File(record.quarantinePath)
                val original = File(record.originalPath)
                val restoreTarget = if (original.parentFile?.canWrite() == true) {
                    original
                } else {
                    File(context.filesDir, "restored/${record.fileName}").apply {
                        parentFile?.mkdirs()
                    }
                }
                if (qFile.exists()) {
                    qFile.copyTo(restoreTarget, overwrite = true)
                    qFile.delete()
                }
                quarantineDao.deleteById(id)
                logger.info("Quarantine", "Arquivo restaurado para: ${restoreTarget.absolutePath}")
                restoreTarget.absolutePath
            }.onFailure { err ->
                logger.error("Quarantine", "Falha ao restaurar arquivo da quarentena", err)
            }
        }

    override suspend fun permanentlyDelete(id: Long): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val record = quarantineDao.getById(id)
                    ?: error("Registro de quarentena não encontrado.")
                val qFile = File(record.quarantinePath)
                if (qFile.exists()) {
                    qFile.delete()
                }
                quarantineDao.deleteById(id)
                logger.info("Quarantine", "Arquivo excluído definitivamente após confirmação: ${record.fileName}")
            }
        }

    private fun isSafeUserMediaPath(path: String): Boolean {
        val normalized = path.lowercase()
        val forbiddenPrefixes = listOf("/system", "/vendor", "/data/data", "/proc", "/dev", "/sys")
        return forbiddenPrefixes.none { normalized.startsWith(it) }
    }
}
