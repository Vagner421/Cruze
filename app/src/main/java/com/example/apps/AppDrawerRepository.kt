package com.example.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import com.example.diagnostics.DiagnosticLogger
import com.example.models.AppSortOrder
import com.example.models.LauncherAppInfo
import com.example.storage.AppMetadataDao
import com.example.storage.AppMetadataEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

interface AppDrawerRepository {
    fun observeApps(sortOrder: AppSortOrder, includeHidden: Boolean = false): Flow<List<LauncherAppInfo>>
    suspend fun refreshInstalledApps()
    suspend fun setPinned(packageName: String, pinned: Boolean)
    suspend fun setHidden(packageName: String, hidden: Boolean)
    suspend fun launchExternalApp(packageName: String): Result<Unit>
    fun loadAppIconDrawable(packageName: String): Drawable?
    suspend fun loadAppIconBitmap(packageName: String, targetPx: Int = 72): Bitmap?
    fun clearIconCache() {}
}

class AndroidAppDrawerRepository(
    private val context: Context,
    private val appMetadataDao: AppMetadataDao,
    private val logger: DiagnosticLogger
) : AppDrawerRepository {

    private val packageManager: PackageManager = context.packageManager
    private val _rawInstalledApps = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    private val iconCache = object : LruCache<String, Bitmap>(48) {}

    override fun observeApps(
        sortOrder: AppSortOrder,
        includeHidden: Boolean
    ): Flow<List<LauncherAppInfo>> {
        return combine(_rawInstalledApps, appMetadataDao.observeAll()) { installed, metadataList ->
            val metaMap = metadataList.associateBy { it.packageName }
            val merged = installed.map { (pkg, label) ->
                val meta = metaMap[pkg]
                LauncherAppInfo(
                    packageName = pkg,
                    label = label,
                    isPinned = meta?.isPinned ?: false,
                    isHidden = meta?.isHidden ?: false,
                    launchCount = meta?.launchCount ?: 0
                )
            }.filter { includeHidden || !it.isHidden }

            when (sortOrder) {
                AppSortOrder.PINNED_FIRST -> merged.sortedWith(
                    compareByDescending<LauncherAppInfo> { it.isPinned }.thenBy { it.label.lowercase() }
                )
                AppSortOrder.ALPHABETICAL -> merged.sortedBy { it.label.lowercase() }
                AppSortOrder.MOST_USED -> merged.sortedWith(
                    compareByDescending<LauncherAppInfo> { it.launchCount }.thenBy { it.label.lowercase() }
                )
            }
        }
    }

    override suspend fun refreshInstalledApps() = withContext(Dispatchers.IO) {
        runCatching {
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    mainIntent,
                    PackageManager.ResolveInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(mainIntent, 0)
            }

            val selfPackage = context.packageName
            val list = resolveInfos
                .mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == selfPackage) return@mapNotNull null
                    val label = info.loadLabel(packageManager).toString().takeIf { it.isNotBlank() } ?: pkg
                    pkg to label
                }
                .distinctBy { it.first }

            _rawInstalledApps.value = list
            logger.info("AppDrawer", "Carregados ${list.size} aplicativos instalados.")
        }.onFailure { err ->
            logger.error("AppDrawer", "Falha ao listar aplicativos", err)
        }
        Unit
    }

    override suspend fun setPinned(packageName: String, pinned: Boolean) {
        withContext(Dispatchers.IO) {
            val current = appMetadataDao.getByPackage(packageName) ?: AppMetadataEntity(packageName)
            appMetadataDao.upsert(current.copy(isPinned = pinned))
        }
    }

    override suspend fun setHidden(packageName: String, hidden: Boolean) {
        withContext(Dispatchers.IO) {
            val current = appMetadataDao.getByPackage(packageName) ?: AppMetadataEntity(packageName)
            appMetadataDao.upsert(current.copy(isHidden = hidden))
        }
    }

    override suspend fun launchExternalApp(packageName: String): Result<Unit> =
        withContext(Dispatchers.Main) {
            runCatching {
                val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
                    ?: error("Aplicativo não instalado ou sem atividade inicial.")
                launchIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                )
                context.startActivity(launchIntent)
                logger.info("AppDrawer", "Aplicativo iniciado: $packageName")
            }.onSuccess {
                withContext(Dispatchers.IO) {
                    val current = appMetadataDao.getByPackage(packageName) ?: AppMetadataEntity(packageName)
                    appMetadataDao.upsert(current.copy(launchCount = current.launchCount + 1))
                }
            }.onFailure { err ->
                logger.error("AppDrawer", "Erro ao abrir $packageName", err)
            }
        }

    override fun loadAppIconDrawable(packageName: String): Drawable? {
        return runCatching { packageManager.getApplicationIcon(packageName) }.getOrNull()
    }

    override suspend fun loadAppIconBitmap(packageName: String, targetPx: Int): Bitmap? {
        val cacheKey = "$packageName@$targetPx"
        synchronized(iconCache) {
            iconCache.get(cacheKey)?.let { if (!it.isRecycled) return it }
        }
        return withContext(Dispatchers.IO) {
            val drawable = loadAppIconDrawable(packageName) ?: return@withContext null
            val bitmap = runCatching {
                val bmp = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
                bmp
            }.getOrNull()
            if (bitmap != null) {
                synchronized(iconCache) {
                    iconCache.put(cacheKey, bitmap)
                }
            }
            bitmap
        }
    }

    override fun clearIconCache() {
        synchronized(iconCache) {
            iconCache.evictAll()
        }
    }
}
