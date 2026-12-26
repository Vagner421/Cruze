package com.example.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.R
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
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val isPreRelease: Boolean = false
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
    private val gitHubSslSocketFactory: SSLSocketFactory? by lazy {
        buildGitHubSslSocketFactory(context)
    }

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
        val cleaned = normalizeRepoSlug(repoSlug)
        if (!isValidRepoSlug(cleaned)) {
            _state.value = AppUpdateState.Error("Informe o repositório no formato usuario/repositorio (ou URL do GitHub).")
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
                    _state.value = AppUpdateState.Error(formatNetworkError(err))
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
                        _state.value = AppUpdateState.Error(formatNetworkError(err))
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
        when (val latest = queryGitHubJson("https://api.github.com/repos/$repoSlug/releases/latest")) {
            is GitHubHttpResponse.Ok -> {
                val parsed = parseReleaseLookup(latest.body)
                return@runCatching when (parsed) {
                    is ReleaseParseResult.Found -> parsed.info
                    is ReleaseParseResult.MissingApk -> throw IllegalStateException(
                        "A release ${parsed.tagName} no GitHub ainda não possui um arquivo .apk anexado."
                    )
                    ReleaseParseResult.None -> null
                }
            }
            is GitHubHttpResponse.NotFound -> Unit
            is GitHubHttpResponse.RateLimited -> throw IllegalStateException(
                "Limite temporário da API do GitHub atingido. Tente mais tarde."
            )
            is GitHubHttpResponse.Unexpected -> throw IllegalStateException(
                "Resposta inesperada do GitHub (HTTP ${latest.code})."
            )
        }

        // Fallback: /releases/latest ignora Pre-releases e retorna 404 quando não há release final
        when (val listResp = queryGitHubJson("https://api.github.com/repos/$repoSlug/releases?per_page=10")) {
            is GitHubHttpResponse.Ok -> {
                when (val parsedList = parseReleasesListJson(listResp.body)) {
                    is ReleaseParseResult.Found -> return@runCatching parsedList.info
                    is ReleaseParseResult.MissingApk -> throw IllegalStateException(
                        "A release ${parsedList.tagName} no GitHub ainda não possui um arquivo .apk anexado."
                    )
                    ReleaseParseResult.None -> Unit
                }
            }
            is GitHubHttpResponse.NotFound -> Unit
            is GitHubHttpResponse.RateLimited -> throw IllegalStateException(
                "Limite temporário da API do GitHub atingido. Tente mais tarde."
            )
            is GitHubHttpResponse.Unexpected -> throw IllegalStateException(
                "Resposta inesperada do GitHub (HTTP ${listResp.code})."
            )
        }

        // Diagnóstico preciso: diferencia repositório ausente/privado de repositório sem Release publicada (ex.: Draft)
        when (val repoResp = queryGitHubJson("https://api.github.com/repos/$repoSlug")) {
            is GitHubHttpResponse.Ok -> throw IllegalStateException(
                "Repositório encontrado, mas não há nenhuma Release publicada (rascunhos/Drafts não aparecem). Publique a release ou Pre-release com um .apk."
            )
            is GitHubHttpResponse.NotFound -> throw IllegalStateException(
                "Repositório '$repoSlug' não encontrado ou privado no GitHub. Verifique o nome e se ele está público."
            )
            is GitHubHttpResponse.RateLimited -> throw IllegalStateException(
                "Limite temporário da API do GitHub atingido. Tente mais tarde."
            )
            is GitHubHttpResponse.Unexpected -> throw IllegalStateException(
                "Resposta inesperada do GitHub ao verificar repositório (HTTP ${repoResp.code})."
            )
        }
    }

    private fun queryGitHubJson(url: String): GitHubHttpResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            applyGitHubTls(this)
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "CruzeLauncher/$currentVersionName")
        }
        return try {
            when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    GitHubHttpResponse.Ok(body)
                }
                HttpURLConnection.HTTP_NOT_FOUND -> GitHubHttpResponse.NotFound
                HttpURLConnection.HTTP_FORBIDDEN -> GitHubHttpResponse.RateLimited
                else -> GitHubHttpResponse.Unexpected(code)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun applyGitHubTls(conn: HttpURLConnection) {
        if (conn is HttpsURLConnection) {
            gitHubSslSocketFactory?.let { conn.sslSocketFactory = it }
        }
    }

    private fun formatNetworkError(err: Throwable): String {
        val isTlsError = err is SSLException ||
            err.cause is SSLException ||
            (err.message?.contains("CertPathValidatorException", ignoreCase = true) == true) ||
            (err.message?.contains("Trust anchor", ignoreCase = true) == true)
        return if (isTlsError) {
            "Falha no certificado SSL do GitHub. Confira se a data e hora da central estão corretas."
        } else {
            err.message ?: "Não foi possível consultar o GitHub Releases."
        }
    }

    private sealed class GitHubHttpResponse {
        data class Ok(val body: String) : GitHubHttpResponse()
        data object NotFound : GitHubHttpResponse()
        data object RateLimited : GitHubHttpResponse()
        data class Unexpected(val code: Int) : GitHubHttpResponse()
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
                    applyGitHubTls(this)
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

    internal sealed class ReleaseParseResult {
        data class Found(val info: AppReleaseInfo) : ReleaseParseResult()
        data class MissingApk(val tagName: String) : ReleaseParseResult()
        data object None : ReleaseParseResult()
    }

    companion object {
        private const val UPDATES_SUBDIR = "updates"
        private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")

        /**
         * Constrói um SSLSocketFactory que mantém validação TLS e hostname completos,
         * somando os certificados raiz públicos oficiais do GitHub (Sectigo R46/E46, USERTrust,
         * DigiCert, ISRG, GlobalSign) aos certificados do sistema — corrigindo erros
         * CertPathValidatorException em centrais Android antigas sem desativar a segurança.
         */
        internal fun buildGitHubSslSocketFactory(context: Context): SSLSocketFactory? {
            return runCatching {
                val systemTmf = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm()
                ).apply {
                    init(null as KeyStore?)
                }
                val systemTm = systemTmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()

                val cf = CertificateFactory.getInstance("X.509")
                val bundledKs = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                    load(null, null)
                }
                var index = 0
                context.resources.openRawResource(R.raw.github_root_cas).use { input ->
                    val certs = cf.generateCertificates(input)
                    for (cert in certs) {
                        bundledKs.setCertificateEntry("github_ca_${index++}", cert)
                    }
                }
                if (index == 0) return null

                val bundledTmf = TrustManagerFactory.getInstance(
                    TrustManagerFactory.getDefaultAlgorithm()
                ).apply {
                    init(bundledKs)
                }
                val bundledTm = bundledTmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
                    ?: return null

                val compositeTm = object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                        if (systemTm != null) {
                            systemTm.checkClientTrusted(chain, authType)
                        } else {
                            bundledTm.checkClientTrusted(chain, authType)
                        }
                    }

                    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                        if (systemTm != null) {
                            try {
                                systemTm.checkServerTrusted(chain, authType)
                                return
                            } catch (_: CertificateException) {
                                // Tenta os certificados raiz públicos oficiais empacotados
                            }
                        }
                        bundledTm.checkServerTrusted(chain, authType)
                    }

                    override fun getAcceptedIssuers(): Array<X509Certificate> {
                        val all = mutableListOf<X509Certificate>()
                        systemTm?.acceptedIssuers?.let { all.addAll(it) }
                        all.addAll(bundledTm.acceptedIssuers)
                        return all.toTypedArray()
                    }
                }

                SSLContext.getInstance("TLS").apply {
                    init(null, arrayOf(compositeTm), null)
                }.socketFactory
            }.getOrNull()
        }

        internal fun countBundledGitHubRoots(context: Context): Int {
            return context.resources.openRawResource(R.raw.github_root_cas).use { input ->
                CertificateFactory.getInstance("X.509").generateCertificates(input).size
            }
        }

        fun normalizeRepoSlug(raw: String): String {
            return raw.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .trim('/')
                .removeSuffix(".git")
                .trim()
        }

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
            return (parseReleaseLookup(jsonBody) as? ReleaseParseResult.Found)?.info
        }

        internal fun parseReleaseLookup(jsonBody: String): ReleaseParseResult {
            return parseReleaseObject(JSONObject(jsonBody))
        }

        internal fun parseReleasesListJson(jsonBody: String): ReleaseParseResult {
            val array = JSONArray(jsonBody)
            var firstPublishedTagWithoutApk: String? = null
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                if (obj.optBoolean("draft", false)) continue
                when (val result = parseReleaseObject(obj)) {
                    is ReleaseParseResult.Found -> return result
                    is ReleaseParseResult.MissingApk -> {
                        if (firstPublishedTagWithoutApk == null) {
                            firstPublishedTagWithoutApk = result.tagName
                        }
                    }
                    ReleaseParseResult.None -> Unit
                }
            }
            return if (firstPublishedTagWithoutApk != null) {
                ReleaseParseResult.MissingApk(firstPublishedTagWithoutApk)
            } else {
                ReleaseParseResult.None
            }
        }

        private fun parseReleaseObject(obj: JSONObject): ReleaseParseResult {
            if (obj.optBoolean("draft", false)) return ReleaseParseResult.None
            val tagName = obj.optString("tag_name").trim()
            if (tagName.isBlank()) return ReleaseParseResult.None
            val releaseName = obj.optString("name").trim().ifBlank { tagName }
            val body = obj.optString("body").trim().take(600)
            val isPreRelease = obj.optBoolean("prerelease", false)
            val assets = obj.optJSONArray("assets") ?: JSONArray()
            val apkAsset = selectApkAsset(assets) ?: return ReleaseParseResult.MissingApk(tagName)
            return ReleaseParseResult.Found(
                AppReleaseInfo(
                    tagName = tagName,
                    versionName = releaseName,
                    releaseNotes = body,
                    apkName = apkAsset.first,
                    apkDownloadUrl = apkAsset.second,
                    apkSizeBytes = apkAsset.third,
                    isPreRelease = isPreRelease
                )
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
