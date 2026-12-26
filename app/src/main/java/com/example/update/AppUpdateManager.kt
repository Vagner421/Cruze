package com.example.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.diagnostics.DiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long
)

sealed class AppUpdateState {
    data object Idle : AppUpdateState()
    data object Checking : AppUpdateState()
    data class UpToDate(val currentVersion: String, val checkedTag: String) : AppUpdateState()
    data class UpdateAvailable(val info: AppReleaseInfo) : AppUpdateState()
    data class Downloading(
        val info: AppReleaseInfo,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : AppUpdateState() {
        val progressFraction: Float
            get() = if (totalBytes > 0L) {
                (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
    }
    data class ReadyToInstall(val info: AppReleaseInfo, val apkFile: File) : AppUpdateState()
    data class NeedsInstallPermission(val info: AppReleaseInfo, val apkFile: File) : AppUpdateState()
    data class Error(val message: String) : AppUpdateState()
}

/**
 * Atualizador manual via GitHub Releases (HTTPS estrito, validação de pacote e FileProvider restrito).
 * Não realiza requisições automáticas em segundo plano: só executa quando o usuário toca em Verificar.
 */
class AppUpdateManager(
    private val context: Context,
    private val logger: DiagnosticLogger
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private var activeJob: Job? = null

    val currentVersionName: String
        get() = runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            info.versionName ?: BuildConfig.VERSION_NAME
        }.getOrDefault(BuildConfig.VERSION_NAME)

    val currentVersionCode: Long
        get() = runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        }.getOrDefault(BuildConfig.VERSION_CODE.toLong())

    private fun updatesDir(): File = File(context.cacheDir, UPDATES_SUBDIR).apply {
        if (!exists()) mkdirs()
    }

    fun cleanupOldUpdates() {
        scope.launch(Dispatchers.IO) {
            runCatching {
                updatesDir().listFiles()?.forEach { file ->
                    if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                        file.delete()
                    }
                }
            }
        }
    }

    fun checkForUpdate(repoSlug: String) {
        val cleaned = repoSlug.trim().removePrefix("https://github.com/").removeSuffix("/")
        if (!isValidRepoSlug(cleaned)) {
            _state.value = AppUpdateState.Error("Informe o repositório no formato usuario/repositorio.")
            return
        }
        activeJob?.cancel()
        _state.value = AppUpdateState.Checking
        activeJob = scope.launch {
            val result = withContext(Dispatchers.IO) { fetchLatestRelease(cleaned) }
            result.fold(
                onSuccess = { release ->
                    if (release == null) {
                        _state.value = AppUpdateState.Error("A última release no GitHub não possui um arquivo .apk anexado.")
                    } else if (isNewerVersion(release.tagName, currentVersionName)) {
                        logger.info("AppUpdate", "Nova versão encontrada: ${release.tagName} (atual: $currentVersionName)")
                        _state.value = AppUpdateState.UpdateAvailable(release)
                    } else {
                        _state.value = AppUpdateState.UpToDate(currentVersionName, release.tagName)
                    }
                },
                onFailure = { err ->
                    logger.warn("AppUpdate", "Falha ao verificar atualização: ${err.message}")
                    _state.value = AppUpdateState.Error(
                        err.message ?: "Não foi possível consultar o GitHub Releases."
                    )
                }
            )
        }
    }

    fun downloadAndInstall(info: AppReleaseInfo) {
        if (!isAllowedDownloadUrl(info.apkDownloadUrl)) {
            _state.value = AppUpdateState.Error("URL de download bloqueada por segurança (apenas HTTPS do GitHub).")
            return
        }
        activeJob?.cancel()
        _state.value = AppUpdateState.Downloading(info, 0L, info.apkSizeBytes)
        activeJob = scope.launch {
            val downloadResult = withContext(Dispatchers.IO) { downloadApk(info) }
            downloadResult.fold(
                onSuccess = { apkFile ->
                    if (!verifyDownloadedApk(apkFile)) {
                        apkFile.delete()
                        _state.value = AppUpdateState.Error(
                            "O APK baixado é inválido ou não pertence a este aplicativo."
                        )
                        return@fold
                    }
                    logger.info("AppUpdate", "APK validado: ${apkFile.name} (${apkFile.length()} bytes)")
                    triggerInstallOrRequestPermission(info, apkFile)
                },
                onFailure = { err ->
                    if (err is CancellationException) {
                        _state.value = AppUpdateState.UpdateAvailable(info)
                    } else {
                        logger.warn("AppUpdate", "Erro no download da atualização: ${err.message}")
                        _state.value = AppUpdateState.Error(err.message ?: "Falha ao baixar o arquivo APK.")
                    }
                }
            )
        }
    }

    fun installPendingApk() {
        val current = _state.value
        val (info, file) = when (current) {
            is AppUpdateState.ReadyToInstall -> current.info to current.apkFile
            is AppUpdateState.NeedsInstallPermission -> current.info to current.apkFile
            else -> return
        }
        if (!file.exists()) {
            _state.value = AppUpdateState.UpdateAvailable(info)
            return
        }
        triggerInstallOrRequestPermission(info, file)
    }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.onFailure { err ->
                logger.warn("AppUpdate", "Não foi possível abrir ajuste de fontes desconhecidas: ${err.message}")
            }
        }
    }

    fun cancelDownload() {
        val prevInfo = (_state.value as? AppUpdateState.Downloading)?.info
        activeJob?.cancel()
        activeJob = null
        scope.launch(Dispatchers.IO) {
            runCatching {
                updatesDir().listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
            }
        }
        _state.value = if (prevInfo != null) AppUpdateState.UpdateAvailable(prevInfo) else AppUpdateState.Idle
    }

    fun dismissState() {
        _state.value = AppUpdateState.Idle
    }

    private fun triggerInstallOrRequestPermission(info: AppReleaseInfo, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            _state.value = AppUpdateState.NeedsInstallPermission(info, apkFile)
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            _state.value = AppUpdateState.ReadyToInstall(info, apkFile)
        }.onFailure { err ->
            logger.error("AppUpdate", "Falha ao abrir instalador nativo do Android", err)
            _state.value = AppUpdateState.Error("Não foi possível abrir o instalador do Android.")
        }
    }

    private fun fetchLatestRelease(repoSlug: String): Result<AppReleaseInfo?> = runCatching {
        val apiUrl = "https://api.github.com/repos/$repoSlug/releases/latest"
        val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "CruzeLauncher/$currentVersionName")
        }
        try {
            val code = conn.responseCode
            when (code) {
                HttpURLConnection.HTTP_OK -> Unit
                HttpURLConnection.HTTP_NOT_FOUND -> throw IllegalStateException("Repositório ou release não encontrada no GitHub.")
                HttpURLConnection.HTTP_FORBIDDEN -> throw IllegalStateException("Limite temporário da API do GitHub atingido. Tente mais tarde.")
                else -> throw IllegalStateException("Resposta inesperada do GitHub (HTTP $code).")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            parseReleaseJson(body)
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadApk(info: AppReleaseInfo): Result<File> = runCatching {
        val dir = updatesDir()
        // Limpa APKs anteriores antes de baixar novo
        dir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }

        val safeName = info.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val partFile = File(dir, "$safeName.part")
        val finalFile = File(dir, safeName)

        var currentUrl = info.apkDownloadUrl
        var connection: HttpURLConnection? = null
        try {
            var redirects = 0
            while (true) {
                if (!isAllowedDownloadUrl(currentUrl)) {
                    throw SecurityException("Redirecionamento bloqueado: domínio não autorizado.")
                }
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 25_000
                    setRequestProperty("Accept", "application/octet-stream")
                    setRequestProperty("User-Agent", "CruzeLauncher/$currentVersionName")
                }
                connection = conn
                val code = conn.responseCode
                if (code in 301..308) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirecionamento sem destino.")
                    conn.disconnect()
                    redirects++
                    if (redirects > 5) throw IllegalStateException("Muitos redirecionamentos durante o download.")
                    currentUrl = location
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("Falha ao baixar APK (HTTP $code).")
                }
                break
            }

            val conn = connection ?: throw IllegalStateException("Conexão inválida.")
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes
            var downloaded = 0L
            var lastUiUpdateMs = 0L

            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastUiUpdateMs >= 200L || (total > 0L && downloaded >= total)) {
                            lastUiUpdateMs = now
                            _state.value = AppUpdateState.Downloading(info, downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            if (partFile.length() <= 0L) {
                throw IllegalStateException("Arquivo baixado está vazio.")
            }
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            finalFile
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        } finally {
            connection?.disconnect()
        }
    }

    private fun verifyDownloadedApk(apkFile: File): Boolean {
        return runCatching {
            val archive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
            archive != null && archive.packageName == context.packageName
        }.getOrDefault(false)
    }

    companion object {
        private const val UPDATES_SUBDIR = "updates"
        private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")

        fun isValidRepoSlug(slug: String): Boolean = REPO_SLUG_REGEX.matches(slug.trim())

        fun normalizeVersionParts(raw: String): List<Int> {
            val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            val core = cleaned.substringBefore('-').substringBefore('+')
            return core.split('.')
                .mapNotNull { segment -> segment.takeWhile { it.isDigit() }.toIntOrNull() }
                .ifEmpty { listOf(0) }
        }

        fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
            val remote = normalizeVersionParts(remoteTag)
            val current = normalizeVersionParts(currentVersion)
            val maxLen = maxOf(remote.size, current.size)
            for (i in 0 until maxLen) {
                val r = remote.getOrElse(i) { 0 }
                val c = current.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        fun isAllowedDownloadUrl(rawUrl: String): Boolean {
            return runCatching {
                val uri = URI(rawUrl.trim())
                if (!uri.scheme.equals("https", ignoreCase = true)) return false
                val host = uri.host?.lowercase() ?: return false
                host == "github.com" ||
                    host == "api.github.com" ||
                    host.endsWith(".githubusercontent.com")
            }.getOrDefault(false)
        }

        internal fun parseReleaseJson(jsonBody: String): AppReleaseInfo? {
            val obj = JSONObject(jsonBody)
            val tagName = obj.optString("tag_name").trim()
            if (tagName.isBlank()) return null
            val releaseName = obj.optString("name").trim().ifBlank { tagName }
            val body = obj.optString("body").trim().take(600)
            val assets = obj.optJSONArray("assets") ?: JSONArray()
            val apkAsset = selectApkAsset(assets) ?: return null
            return AppReleaseInfo(
                tagName = tagName,
                versionName = releaseName,
                releaseNotes = body,
                apkName = apkAsset.first,
                apkDownloadUrl = apkAsset.second,
                apkSizeBytes = apkAsset.third
            )
        }

        private fun selectApkAsset(assets: JSONArray): Triple<String, String, Long>? {
            for (i in 0 until assets.length()) {
                val item = assets.optJSONObject(i) ?: continue
                val name = item.optString("name")
                val url = item.optString("browser_download_url")
                val size = item.optLong("size", 0L)
                if (name.endsWith(".apk", ignoreCase = true) && isAllowedDownloadUrl(url)) {
                    return Triple(name, url, size)
                }
            }
            return null
        }
    }
}
