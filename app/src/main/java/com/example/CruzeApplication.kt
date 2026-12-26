package com.example

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.apps.AndroidAppDrawerRepository
import com.example.apps.AppDrawerRepository
import com.example.diagnostics.CrashRecoveryManager
import com.example.diagnostics.DiagnosticLogger
import com.example.diagnostics.RotatingFileLogger
import com.example.gps.GpsNavigationTracker
import com.example.gps.OfflineMapManager
import com.example.music.AndroidMediaPlayerController
import com.example.music.AndroidUsbStorageMonitor
import com.example.music.AudioPlayerController
import com.example.music.FileQuarantineManager
import com.example.music.LocalFileQuarantineManager
import com.example.music.LocalMusicLibraryRepository
import com.example.music.MusicLibraryRepository
import com.example.music.UsbStorageMonitor
import com.example.services.MusicPlaybackService
import com.example.shortcuts.ShortcutExecutor
import com.example.storage.CruzeDatabase
import com.example.storage.DataStoreSettingsRepository
import com.example.storage.SettingsRepository
import com.example.telemetry.TelemetryRepository
import com.example.telemetry.TripFuelTracker
import com.example.theme.HomeWallpaperCache
import com.example.update.AppUpdateManager

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `fuel_trips` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `startedAtMs` INTEGER NOT NULL,
                `endedAtMs` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL,
                `distanceKm` REAL NOT NULL,
                `fuelLiters` REAL NOT NULL,
                `avgConsumptionKmPerL` REAL,
                `avgSpeedKmh` REAL,
                `maxSpeedKmh` REAL NOT NULL,
                `wasAutoSaved` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `fuel_accumulator_state` (
                `id` INTEGER NOT NULL,
                `overallDistanceKm` REAL NOT NULL,
                `overallFuelLiters` REAL NOT NULL,
                `currentTripStartedAtMs` INTEGER NOT NULL,
                `currentTripActiveMs` INTEGER NOT NULL,
                `currentTripDistanceKm` REAL NOT NULL,
                `currentTripFuelLiters` REAL NOT NULL,
                `currentTripMaxSpeedKmh` REAL NOT NULL,
                `isTripActive` INTEGER NOT NULL,
                `lastSampleAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
    }
}

class CruzeAppContainer(context: Context) {
    private val appContext = context.applicationContext

    val logger: DiagnosticLogger = RotatingFileLogger(appContext)
    val crashRecoveryManager = CrashRecoveryManager(appContext, logger)
    val settingsRepository: SettingsRepository = DataStoreSettingsRepository(appContext)

    val database: CruzeDatabase = Room.databaseBuilder(
        appContext,
        CruzeDatabase::class.java,
        "cruze_launcher.db"
    )
        .addMigrations(MIGRATION_1_2)
        .fallbackToDestructiveMigration(dropAllTables = false)
        .build()

    val tripFuelTracker = TripFuelTracker(
        fuelTripDao = database.fuelTripDao(),
        logger = logger
    )

    val musicLibraryRepository: MusicLibraryRepository = LocalMusicLibraryRepository(
        context = appContext,
        trackDao = database.trackDao(),
        logger = logger
    )

    val quarantineManager: FileQuarantineManager = LocalFileQuarantineManager(
        context = appContext,
        quarantineDao = database.quarantineDao(),
        logger = logger
    )

    val audioPlayerController: AudioPlayerController = AndroidMediaPlayerController(
        context = appContext,
        libraryRepository = musicLibraryRepository,
        settingsRepository = settingsRepository,
        logger = logger,
        onPlaybackServiceSignal = { isPlaying, track ->
            MusicPlaybackService.sync(
                context = appContext,
                isPlaying = isPlaying,
                title = track?.title,
                artist = track?.artist
            )
        }
    )

    val usbStorageMonitor: UsbStorageMonitor = AndroidUsbStorageMonitor(
        context = appContext,
        logger = logger,
        onUsbStateChanged = { /* Biblioteca observa via ViewModel sem afetar a Home */ }
    )

    val telemetryRepository = TelemetryRepository(
        context = appContext,
        logger = logger,
        onTelemetrySample = { snapshot -> tripFuelTracker.onTelemetrySample(snapshot) }
    )

    val appDrawerRepository: AppDrawerRepository = AndroidAppDrawerRepository(
        context = appContext,
        appMetadataDao = database.appMetadataDao(),
        logger = logger
    )

    val shortcutExecutor = ShortcutExecutor(appContext, logger)
    val gpsNavigationTracker = GpsNavigationTracker(appContext, logger)
    val offlineMapManager = OfflineMapManager(appContext, logger)
    val wallpaperCache = HomeWallpaperCache(appContext)
    val appUpdateManager = AppUpdateManager(appContext, logger)
}

class CruzeApplication : Application() {
    lateinit var container: CruzeAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = CruzeAppContainer(this)
        container.appUpdateManager.cleanupOldUpdates()
        val recovered = container.crashRecoveryManager.markSessionStarted()
        container.logger.info("App", "Cruze Launcher inicializada (recuperação=$recovered).")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!::container.isInitialized) return
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            container.appDrawerRepository.clearIconCache()
            container.musicLibraryRepository.clearArtCache()
            container.wallpaperCache.clear()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        if (!::container.isInitialized) return
        container.appDrawerRepository.clearIconCache()
        container.musicLibraryRepository.clearArtCache()
        container.wallpaperCache.clear()
    }
}
