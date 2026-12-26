package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.diagnostics.RotatingFileLogger
import com.example.models.AudioTrack
import com.example.models.FileClassification
import com.example.models.LauncherSettings
import com.example.models.PlayerState
import com.example.models.RepeatMode
import com.example.models.SensorHealthState
import com.example.models.ShortcutConfig
import com.example.models.ShortcutKind
import com.example.models.ShortcutSlot
import com.example.models.SpeedDataOrigin
import com.example.models.TelemetrySnapshot
import com.example.models.TelemetrySourceType
import android.view.WindowManager
import com.example.music.AndroidMediaPlayerController
import com.example.music.AndroidUsbStorageMonitor
import com.example.music.LocalFileQuarantineManager
import com.example.music.LocalMusicLibraryRepository
import com.example.storage.CruzeDatabase
import com.example.telemetry.BroadcastTelemetryAdapter
import com.example.telemetry.CanBusTelemetryAdapter
import com.example.telemetry.Elm327Parser
import com.example.telemetry.TelemetryRepository
import org.junit.Assert.assertFalse
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1024dp-h600dp-land")
class CruzeLauncherRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `home renders CRUZE header, 6 bottom buttons, and clean car without subtitle or fake values`() {
        composeRule.waitForIdle()

        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            composeRule.activity.requestedOrientation
        )

        val flags = composeRule.activity.window.attributes.flags
        assertTrue((flags and WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0)

        // Barra superior exibe CRUZE no centro e sem imagem de logo
        composeRule.onNodeWithTag("top_status_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("top_bar_brand").assertIsDisplayed()
        composeRule.onNodeWithText("CRUZE").assertIsDisplayed()
        composeRule.onNodeWithTag("top_bar_clock").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_bar").assertIsDisplayed()

        // 2 botões fixos com ícones (Apps e Home) + 4 atalhos configuráveis somente texto
        composeRule.onNodeWithTag("nav_apps_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_home_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_shortcut_1_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_shortcut_2_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_shortcut_3_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_shortcut_4_button").assertIsDisplayed()
        composeRule.onNodeWithText("TELEMETRIA").assertIsDisplayed()
        composeRule.onNodeWithText("PLAYER").assertIsDisplayed()
        composeRule.onNodeWithText("ATALHO 3").assertIsDisplayed()
        composeRule.onNodeWithText("ATALHO 4").assertIsDisplayed()

        // Sem modo demonstração: sem faixas ou valores fictícios (inclusive da imagem de referência)
        composeRule.onNodeWithText("No Horizonte").assertDoesNotExist()
        composeRule.onNodeWithText("Caminho do Sol").assertDoesNotExist()
        composeRule.onNodeWithText("Cidade Vazia").assertDoesNotExist()
        composeRule.onNodeWithText("87°C").assertDoesNotExist()
        composeRule.onNodeWithText("90 °C").assertDoesNotExist()
        composeRule.onNodeWithText("12.4").assertDoesNotExist()
        composeRule.onNodeWithText("13.2").assertDoesNotExist()
        composeRule.onNodeWithText("74.230 km").assertDoesNotExist()
        composeRule.onNodeWithText("24 °C").assertDoesNotExist()
        composeRule.onNodeWithText("MODO DEMONSTRAÇÃO").assertDoesNotExist()

        // Frase central e textos extras da barra inferior removidos; toque central no carro preservado
        composeRule.onNodeWithText("CRUZE  •  MODO ECO").assertDoesNotExist()
        composeRule.onNodeWithText("CRUZE  •  OBD-II ATIVO").assertDoesNotExist()
        composeRule.onNodeWithText("-- km").assertDoesNotExist()
        composeRule.onNodeWithText("-- °C").assertIsDisplayed()
        composeRule.onNodeWithTag("home_telemetry_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("home_overall_consumption_touch").assertIsDisplayed()
        composeRule.onNodeWithTag("home_center_car_touch").assertIsDisplayed()
        composeRule.onNodeWithTag("home_player_card").assertIsDisplayed()
        composeRule.onNodeWithTag("home_empty_library_btn").assertIsDisplayed()

        // Sem mapas ou status de celular
        composeRule.onNodeWithText("GPS").assertDoesNotExist()
        composeRule.onNodeWithText("Rotas").assertDoesNotExist()
        composeRule.onNodeWithText("Bluetooth").assertDoesNotExist()
        composeRule.onNodeWithText("Wi-Fi").assertDoesNotExist()
    }

    @Test
    fun `persistent bars stay visible across Apps, Telemetry, Player, and car touch navigation`() {
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("home_center_car_touch").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("telemetry_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_home_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_apps_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_drawer_screen").assertIsDisplayed()
        composeRule.onNodeWithText("CRUZE").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_bar").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_shortcut_2_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("full_player_screen").assertIsDisplayed()
        composeRule.onNodeWithText("CRUZE").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_bar").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_shortcut_1_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("telemetry_screen").assertIsDisplayed()
        composeRule.onNodeWithText("CRUZE").assertIsDisplayed()
        composeRule.onNodeWithTag("bottom_nav_bar").assertIsDisplayed()

        // Botão Home físico / intent HOME da central deve sempre retornar para a página inicial
        composeRule.runOnUiThread {
            composeRule.activity.onNewIntent(
                Intent(composeRule.activity, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_apps_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_drawer_screen").assertIsDisplayed()

        composeRule.runOnUiThread {
            composeRule.activity.onKeyDown(
                android.view.KeyEvent.KEYCODE_HOME,
                android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_HOME)
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
    }

    @Test
    fun `telemetry uses GPS speed before OBD connects and switches to real OBD data upon connection`() {
        val settings = LauncherSettings()
        assertEquals("00:1D:A5:68:98:8C", settings.obdBluetoothMac)
        assertEquals(TelemetrySourceType.REAL_OBD2, settings.telemetrySource)

        // 1. Sem OBD e sem GPS -> tudo nulo (não mostra nada)
        val connectingSnap = TelemetrySnapshot(
            sourceType = TelemetrySourceType.REAL_OBD2,
            healthState = SensorHealthState.CONNECTING
        )
        val noData = TelemetryRepository.mergeSensorWithGpsFallback(connectingSnap, null, settings)
        assertNull(noData.speedKmh)
        assertEquals(SpeedDataOrigin.NONE, noData.speedOrigin)
        assertNull(noData.engineRpm)

        // 2. Sem OBD, mas com GPS -> velocidade vem do GPS
        val gpsOnly = TelemetryRepository.mergeSensorWithGpsFallback(connectingSnap, 54f, settings)
        assertEquals(54f, gpsOnly.speedKmh!!, 0.01f)
        assertEquals(SpeedDataOrigin.GPS, gpsOnly.speedOrigin)
        assertEquals(SensorHealthState.GPS_FALLBACK, gpsOnly.healthState)
        assertNull(gpsOnly.engineRpm)

        // 3. OBD conectado -> prioridade total aos dados reais do OBD-II
        val obdSnap = TelemetrySnapshot(
            speedKmh = 62f,
            speedOrigin = SpeedDataOrigin.OBD2,
            engineRpm = 1950f,
            coolantTempCelsius = 88,
            fuelConsumptionKmPerL = 13.5f,
            sourceType = TelemetrySourceType.REAL_OBD2,
            healthState = SensorHealthState.CONNECTED
        )
        val obdActive = TelemetryRepository.mergeSensorWithGpsFallback(obdSnap, 54f, settings)
        assertEquals(62f, obdActive.speedKmh!!, 0.01f)
        assertEquals(SpeedDataOrigin.OBD2, obdActive.speedOrigin)
        assertEquals(SensorHealthState.CONNECTED, obdActive.healthState)
        assertEquals(1950f, obdActive.engineRpm!!, 0.01f)
        assertEquals(88, obdActive.coolantTempCelsius)
        assertEquals(13.5f, obdActive.fuelConsumptionKmPerL!!, 0.01f)
    }

    @Test
    fun `elm327 parser decodes standard OBD-II hex PIDs and supported bitmasks accurately`() {
        // Bitmask 0100: 0xBE 0x3F 0xB8 0x11 -> PIDs 0x01,0x03..0x07,0x0B..0x11...
        val supported = Elm327Parser.parseSupportedPids("41 00 BE 3F B8 11>", 0x00)
        assertTrue(0x01 in supported)
        assertTrue(0x05 in supported)
        assertTrue(0x0C in supported)
        assertTrue(0x0D in supported)
        assertTrue(0x10 in supported)
        assertTrue(0x11 in supported)

        assertEquals(60f, Elm327Parser.parseSpeedKmh("41 0D 3C>")!!, 0.01f)
        assertEquals(800f, Elm327Parser.parseEngineRpm("41 0C 0C 80>")!!, 0.01f)
        assertEquals(87, Elm327Parser.parseCoolantTempC("41 05 7F>"))
        assertEquals(12.0f, Elm327Parser.parseMafGramsPerSec("41 10 04 B0>")!!, 0.01f)
        assertEquals(50.2f, Elm327Parser.parseEngineLoadPercent("41 04 80>")!!, 0.5f)
        assertEquals(20.0f, Elm327Parser.parseThrottlePercent("41 11 33>")!!, 0.5f)
        assertEquals(10.0f, Elm327Parser.parseTimingAdvanceDegrees("41 0E 94>")!!, 0.1f)
        assertEquals(25, Elm327Parser.parseIntakeAirTempC("41 0F 41>"))
        assertEquals(101, Elm327Parser.parseMapKpa("41 0B 65>"))
        assertEquals(100, Elm327Parser.parseBarometricPressureKpa("41 33 64>"))
        assertEquals(13.8f, Elm327Parser.parseControlModuleVoltage("41 42 35 E8>")!!, 0.05f)
        assertEquals(14.1f, Elm327Parser.parseAtVoltage("14.1V>")!!, 0.05f)
        assertEquals(95, Elm327Parser.parseEngineOilTempC("41 5C 87>"))
        assertEquals(22, Elm327Parser.parseAmbientAirTempC("41 46 3E>"))
        assertEquals(5.0f, Elm327Parser.parseEngineFuelRateLitersPerHour("41 5E 00 64>")!!, 0.05f)
        assertEquals(50.2f, Elm327Parser.parseFuelLevelPercent("41 2F 80>")!!, 0.5f)
        assertEquals(0.0f, Elm327Parser.parseShortTermFuelTrim("41 06 80>")!!, 0.1f)
        assertEquals(300, Elm327Parser.parseEngineRunTimeSeconds("41 1F 01 2C>"))
        assertEquals(120, Elm327Parser.parseDistanceWithMilKm("41 21 00 78>"))

        val milAndDtc = Elm327Parser.parseMilAndDtcCount("41 01 83 00 00 00>")!!
        assertTrue(milAndDtc.first)
        assertEquals(3, milAndDtc.second)
    }

    @Test
    fun `telemetry screen separates categories without scrolling across all tabs`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_shortcut_1_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("telemetry_cat_all").assertIsDisplayed()
        composeRule.onNodeWithTag("telemetry_cat_driving").assertIsDisplayed()
        composeRule.onNodeWithTag("telemetry_cat_fuel").assertIsDisplayed()
        composeRule.onNodeWithTag("telemetry_cat_engine").assertIsDisplayed()
        composeRule.onNodeWithTag("telemetry_cat_air_electrical").assertIsDisplayed()
        composeRule.onNodeWithTag("telemetry_cat_diagnostics").assertIsDisplayed()
        composeRule.onNodeWithTag("telemetry_widgets_grid").assertIsDisplayed()

        composeRule.onNodeWithTag("telemetry_cat_driving").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("CONDUÇÃO • VELOCIDADE E ROTAÇÃO").assertIsDisplayed()
        composeRule.onNodeWithText("CARGA DO MOTOR").assertIsDisplayed()

        composeRule.onNodeWithTag("telemetry_cat_fuel").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("COMBUSTÍVEL E MISTURA").assertIsDisplayed()
        composeRule.onNodeWithText("CONSUMO GERAL").assertIsDisplayed()
        composeRule.onNodeWithText("VIAGEM ATUAL").assertIsDisplayed()
        composeRule.onNodeWithText("CONSUMO INSTANTÂNEO").assertIsDisplayed()
        composeRule.onNodeWithTag("fuel_save_trip_button").assertIsDisplayed()
        composeRule.onNodeWithTag("fuel_reset_trip_button").assertIsDisplayed()
        composeRule.onNodeWithTag("fuel_reset_overall_button").assertIsDisplayed()
        composeRule.onNodeWithTag("fuel_trip_history_panel").assertIsDisplayed()

        composeRule.onNodeWithTag("telemetry_cat_engine").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MOTOR E TEMPERATURAS").assertIsDisplayed()
        composeRule.onNodeWithText("ARREFECIMENTO").assertIsDisplayed()

        composeRule.onNodeWithTag("telemetry_cat_air_electrical").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ADMISSÃO, PRESSÃO E ELÉTRICA").assertIsDisplayed()
        composeRule.onNodeWithText("BATERIA (ADAPTADOR)").assertIsDisplayed()

        composeRule.onNodeWithTag("telemetry_cat_diagnostics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("DIAGNÓSTICO DA ECU").assertIsDisplayed()
        composeRule.onNodeWithText("CÓDIGOS DE FALHA (DTC)").assertIsDisplayed()
    }

    @Test
    fun `music scanner ignores internal storage and GPS voice paths and separates by USB pendrive folders`() {
        assertTrue(AndroidUsbStorageMonitor.isInternalStoragePath("/storage/emulated/0/Music/test.mp3"))
        assertTrue(AndroidUsbStorageMonitor.isInternalStoragePath("/sdcard/iGO/content/voice/ptbr.ogg"))
        assertFalse(AndroidUsbStorageMonitor.isInternalStoragePath("/storage/USB1/Musicas/rock.mp3"))
        assertFalse(AndroidUsbStorageMonitor.isInternalStoragePath("/mnt/usb_storage/album/faixa.flac"))

        assertTrue(LocalMusicLibraryRepository.isIgnoredSystemOrGpsPath("/storage/USB1/iGO/voice/radar.mp3"))
        assertTrue(LocalMusicLibraryRepository.isIgnoredSystemOrGpsPath("/storage/USB1/Sygic/tts/alert.ogg"))
        assertTrue(LocalMusicLibraryRepository.isIgnoredSystemOrGpsPath("/storage/USB1/Android/data/cache.wav"))
        assertFalse(LocalMusicLibraryRepository.isIgnoredSystemOrGpsPath("/storage/USB1/Rock/01_Faixa.mp3"))
        assertFalse(LocalMusicLibraryRepository.isIgnoredSystemOrGpsPath("/mnt/media_rw/7A4F-12B0/Pop/track.m4a"))

        val roots = listOf("/storage/USB1", "/mnt/media_rw/7A4F-12B0")
        assertEquals(
            "Rock / Classicos",
            LocalMusicLibraryRepository.resolveUsbFolderName("/storage/USB1/Rock/Classicos/01.mp3", roots)
        )
        assertEquals(
            "Sertanejo",
            LocalMusicLibraryRepository.resolveUsbFolderName("/mnt/media_rw/7A4F-12B0/Sertanejo/faixa.mp3", roots)
        )
        assertEquals(
            LocalMusicLibraryRepository.ROOT_USB_FOLDER_LABEL,
            LocalMusicLibraryRepository.resolveUsbFolderName("/storage/USB1/solta.mp3", roots)
        )
    }

    @Test
    fun `obd config screen displays diagnostics, actionable steps, and reconnect controls`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_shortcut_1_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("telemetry_obd_config_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("obd_config_screen").assertIsDisplayed()
        composeRule.onNodeWithText("CONFIGURAÇÃO E DIAGNÓSTICO OBD-II").assertIsDisplayed()
        composeRule.onNodeWithText("O QUE FAZER:").assertIsDisplayed()
        composeRule.onNodeWithTag("obd_reconnect_button").assertIsDisplayed()
        composeRule.onNodeWithTag("obd_open_android_bt_button").assertIsDisplayed()
    }

    @Test
    fun `daylight soft light theme option is selectable in appearance settings and full player omits volume slider`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_apps_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_module_settings").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_theme_1").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_theme_1").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_apps_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_module_player").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("full_player_screen").assertIsDisplayed()
        composeRule.onNodeWithText("TOCANDO AGORA").assertIsDisplayed()
        composeRule.onNodeWithText("PLAYLISTS").assertDoesNotExist()
        composeRule.onNodeWithText("A SEGUIR").assertDoesNotExist()
        composeRule.onNodeWithText("EQ: DINÂMICO").assertDoesNotExist()
        composeRule.onNodeWithTag("player_volume_slider").assertDoesNotExist()
        composeRule.onNodeWithTag("player_favorite_button").assertDoesNotExist()

        composeRule.onNodeWithTag("player_open_library_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("music_library_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("library_breadcrumb").assertIsDisplayed()
        composeRule.onNodeWithTag("library_play_all_button").assertIsDisplayed()
        composeRule.onNodeWithTag("library_search_button").assertDoesNotExist()
        composeRule.onNodeWithText("Mais tocadas").assertDoesNotExist()
        composeRule.onNodeWithText("Artistas").assertDoesNotExist()
        composeRule.onNodeWithText("Álbuns").assertDoesNotExist()
        composeRule.onNodeWithText("Favoritos").assertDoesNotExist()
        composeRule.onNodeWithText("Recentes").assertDoesNotExist()
        composeRule.onNodeWithText("Gêneros").assertDoesNotExist()
    }

    @Test
    fun `real CAN telemetry adapter never invents data and reports unavailable`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val logger = RotatingFileLogger(context)
        val canAdapter = CanBusTelemetryAdapter(logger)
        canAdapter.start()

        val snap: TelemetrySnapshot = canAdapter.snapshots.first()
        assertNull(snap.speedKmh)
        assertNull(snap.engineRpm)
        assertNull(snap.coolantTempCelsius)
        assertNull(snap.fuelConsumptionKmPerL)
        assertEquals(SensorHealthState.UNAVAILABLE, snap.healthState)
    }

    @Test
    fun `quarantine protects system files and classifies extensions accurately`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val logger = RotatingFileLogger(context)
        val db = Room.inMemoryDatabaseBuilder(context, CruzeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val manager = LocalFileQuarantineManager(context, db.quarantineDao(), logger)

        assertEquals(FileClassification.MUSIC, manager.classifyExtension("faixa.flac", false))
        assertEquals(FileClassification.UNRECOGNIZED, manager.classifyExtension("doc.pdf", false))
        assertEquals(FileClassification.QUARANTINE, manager.classifyExtension("faixa.mp3", true))

        val systemAttempt = manager.moveToQuarantine("/system/media/audio.ogg", "teste")
        assertTrue(systemAttempt.isFailure)
        db.close()
    }

    @Test
    fun `shortcut unassigned defaults to ATALHO 1 and ATALHO 2 and updates when configured`() {
        val unassigned = ShortcutConfig(ShortcutSlot.SHORTCUT_1)
        assertEquals("ATALHO 1", unassigned.displayLabel())

        val configured = ShortcutConfig(
            slot = ShortcutSlot.SHORTCUT_2,
            kind = ShortcutKind.EQUALIZER,
            customLabel = "EQ"
        )
        assertEquals("EQ", configured.displayLabel())
    }

    @Test
    fun `broadcast telemetry adapter receives vehicle extras safely`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val logger = RotatingFileLogger(context)
        val adapter = BroadcastTelemetryAdapter(context, logger)
        adapter.start()

        val intent = Intent(BroadcastTelemetryAdapter.ACTION_VEHICLE_TELEMETRY).apply {
            setPackage(context.packageName)
            putExtra(BroadcastTelemetryAdapter.EXTRA_SPEED_KMH, 74f)
            putExtra(BroadcastTelemetryAdapter.EXTRA_ENGINE_RPM, 2100f)
            putExtra(BroadcastTelemetryAdapter.EXTRA_COOLANT_TEMP, 90)
            putExtra(BroadcastTelemetryAdapter.EXTRA_CONSUMPTION_KML, 14.2f)
        }
        context.sendBroadcast(intent)
        org.robolectric.shadows.ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val updated = adapter.snapshots.first()
        assertEquals(SensorHealthState.CONNECTED, updated.healthState)
        assertEquals(74f, updated.speedKmh)
        assertEquals(2100f, updated.engineRpm)
        assertEquals(90, updated.coolantTempCelsius)
        assertEquals(14.2f, updated.fuelConsumptionKmPerL)
        adapter.stop()
    }

    @Test
    fun `default playback repeats current folder sequentially without shuffle`() {
        val rock1 = AudioTrack(
            id = 1L,
            title = "Zebra",
            artist = "Banda A",
            album = "Rock",
            genre = "Rock",
            folderName = "Rock",
            filePath = "/usb/Rock/01 - Intro.mp3",
            contentUri = "/usb/Rock/01 - Intro.mp3",
            durationMs = 180_000L,
            fileSizeBytes = 1024L,
            lastModifiedMs = 1L
        )
        val rock2 = rock1.copy(id = 2L, title = "Alfa", filePath = "/usb/Rock/02 - Meio.mp3", contentUri = "/usb/Rock/02 - Meio.mp3")
        val pop1 = rock1.copy(
            id = 3L,
            title = "Pop 1",
            folderName = "Pop",
            filePath = "/usb/Pop/01 - Pop.mp3",
            contentUri = "/usb/Pop/01 - Pop.mp3"
        )
        val allTracks = listOf(pop1, rock2, rock1)
        val folderQueue = com.example.models.TrackOrdering.folderQueueFor(allTracks, rock1)

        assertEquals(listOf(rock1.filePath, rock2.filePath), folderQueue.map { it.filePath })
        val defaultState = PlayerState(currentTrack = rock2, queue = folderQueue)
        assertEquals(RepeatMode.ALL, defaultState.repeatMode)
        assertTrue(AndroidMediaPlayerController.shouldAutoContinueOnCompletion(defaultState))
        assertEquals(
            rock1.filePath,
            AndroidMediaPlayerController.resolveNextSequentialTrack(folderQueue, rock2, wrapAtEnd = true)?.filePath
        )

        val stopAtEndState = PlayerState(currentTrack = rock2, repeatMode = RepeatMode.OFF, queue = folderQueue)
        assertFalse(AndroidMediaPlayerController.shouldAutoContinueOnCompletion(stopAtEndState))
        assertNull(
            AndroidMediaPlayerController.resolveNextSequentialTrack(folderQueue, rock2, wrapAtEnd = false)
        )
    }

    @Test
    fun `tapping home overall consumption opens fuel dashboard directly`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_overall_consumption_touch").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("telemetry_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("fuel_dashboard_root").assertIsDisplayed()
        composeRule.onNodeWithTag("fuel_overall_card").assertIsDisplayed()
        composeRule.onNodeWithTag("fuel_current_trip_card").assertIsDisplayed()
    }

    @Test
    fun `trip fuel tracker accumulates distance and fuel and persists trip history in Room`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val logger = RotatingFileLogger(context)
        val db = Room.inMemoryDatabaseBuilder(context, CruzeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val tracker = com.example.telemetry.TripFuelTracker(db.fuelTripDao(), logger)

        // Simula sequência de 10 minutos (em passos de 5s) a 72 km/h e 6.0 L/h => 12.0 km rodados e 1.0 L gasto = 12.0 km/l
        val baseTime = 1_700_000_000_000L
        for (step in 0..120) {
            tracker.processTelemetrySample(
                TelemetrySnapshot(
                    speedKmh = 72f,
                    speedOrigin = SpeedDataOrigin.OBD2,
                    fuelRateLitersPerHour = 6.0f,
                    healthState = SensorHealthState.CONNECTED,
                    timestampMs = baseTime + (step * 5_000L)
                )
            )
        }
        val liveSummary = tracker.summary.value
        assertTrue(liveSummary.isTripActive)
        assertEquals(12.0f, liveSummary.currentTripDistanceKm, 0.05f)
        assertEquals(1.0f, liveSummary.currentTripFuelLiters, 0.02f)
        assertEquals(12.0f, liveSummary.overallDistanceKm, 0.05f)
        assertEquals(1.0f, liveSummary.overallFuelLiters, 0.02f)
        assertEquals(12.0f, liveSummary.overallConsumptionKmPerL!!, 0.1f)

        // Salva no Room e confirma persistência e limpeza da viagem atual mantendo geral
        val savedOk = tracker.saveCurrentTrip(wasAutoSaved = false)
        assertTrue(savedOk)
        val trips = db.fuelTripDao().observeTrips().first()
        assertEquals(1, trips.size)
        assertEquals(12.0f, trips.first().distanceKm, 0.1f)
        assertEquals(12.0f, trips.first().avgConsumptionKmPerL!!, 0.2f)
        assertEquals(12.0f, tracker.summary.value.overallConsumptionKmPerL!!, 0.2f)
        assertFalse(tracker.summary.value.isTripActive)

        tracker.resetOverallConsumption(alsoClearHistory = true)
        assertNull(tracker.summary.value.overallConsumptionKmPerL)
        assertEquals(0, db.fuelTripDao().observeTrips().first().size)

        db.close()
    }

    @Test
    fun `sequential folder queue skips corrupted tracks wraps forward and steps backward accurately`() {
        fun track(id: Long, folder: String, fileName: String, corrupted: Boolean = false) = AudioTrack(
            id = id,
            title = "Tag$id",
            artist = "Artista",
            album = folder,
            genre = folder,
            folderName = folder,
            filePath = "/usb/$folder/$fileName",
            contentUri = "/usb/$folder/$fileName",
            durationMs = 180_000L,
            fileSizeBytes = 1024L,
            lastModifiedMs = id,
            isCorrupted = corrupted
        )

        val allTracks = listOf(
            track(1, "Rock", "01.mp3"),
            track(2, "Rock", "02.mp3", corrupted = true),
            track(3, "Rock", "03.mp3"),
            track(4, "Rock", "10.mp3"),
            track(5, "Pop", "01.mp3"),
            track(6, "Pop", "02.mp3")
        )

        val rockQueue = com.example.models.TrackOrdering.folderQueueFor(allTracks, allTracks.first())
        assertEquals(
            listOf("/usb/Rock/01.mp3", "/usb/Rock/03.mp3", "/usb/Rock/10.mp3"),
            rockQueue.map { it.filePath }
        )

        // Também deve pular faixas corrompidas mesmo se já estiverem na fila
        val queueWithCorrupted = allTracks.filter { it.folderName == "Rock" }
        val nextAfter01 = AndroidMediaPlayerController.resolveNextSequentialTrack(
            queueWithCorrupted, queueWithCorrupted[0], wrapAtEnd = true
        )
        assertEquals("/usb/Rock/03.mp3", nextAfter01?.filePath)

        val nextAfter10 = AndroidMediaPlayerController.resolveNextSequentialTrack(
            queueWithCorrupted, queueWithCorrupted[3], wrapAtEnd = true
        )
        assertEquals("/usb/Rock/01.mp3", nextAfter10?.filePath)

        val prevBefore03 = AndroidMediaPlayerController.resolvePreviousSequentialTrack(
            queueWithCorrupted, queueWithCorrupted[2]
        )
        assertEquals("/usb/Rock/01.mp3", prevBefore03?.filePath)

        val prevBefore01 = AndroidMediaPlayerController.resolvePreviousSequentialTrack(
            queueWithCorrupted, queueWithCorrupted[0]
        )
        assertEquals("/usb/Rock/10.mp3", prevBefore01?.filePath)
    }

    @Test
    fun `audio eq math computes presets stereo balance and encodes band levels accurately`() {
        val bands = listOf(
            com.example.models.EqualizerBandInfo(0, 60, -1500, 1500, 0),
            com.example.models.EqualizerBandInfo(1, 230, -1500, 1500, 0),
            com.example.models.EqualizerBandInfo(2, 910, -1500, 1500, 0),
            com.example.models.EqualizerBandInfo(3, 3600, -1500, 1500, 0),
            com.example.models.EqualizerBandInfo(4, 14000, -1500, 1500, 0)
        )

        val bassLevels = com.example.models.AudioEqMath.presetBandLevelsMb(com.example.models.EqPreset.BASS, bands)
        assertEquals(5, bassLevels.size)
        assertTrue(bassLevels.first() > 500)
        assertEquals(0, bassLevels[2])

        val flatLevels = com.example.models.AudioEqMath.presetBandLevelsMb(com.example.models.EqPreset.FLAT, bands)
        assertTrue(flatLevels.all { it == 0 })

        // Balanço estéreo
        val (lCenter, rCenter) = com.example.models.AudioEqMath.computeStereoVolumes(0.8f, 0f)
        assertEquals(0.8f, lCenter, 0.001f)
        assertEquals(0.8f, rCenter, 0.001f)

        val (lLeft, rLeft) = com.example.models.AudioEqMath.computeStereoVolumes(0.8f, -1f)
        assertEquals(0.8f, lLeft, 0.001f)
        assertEquals(0.0f, rLeft, 0.001f)

        val (lRight, rRight) = com.example.models.AudioEqMath.computeStereoVolumes(0.8f, 0.5f)
        assertEquals(0.4f, lRight, 0.001f)
        assertEquals(0.8f, rRight, 0.001f)

        val encoded = com.example.models.AudioEqSettings.encodeBandLevels(listOf(300, -150, 0, 200, 450))
        assertEquals(listOf(300, -150, 0, 200, 450), com.example.models.AudioEqSettings.decodeBandLevels(encoded))
        assertEquals(3, LauncherSettings().crossfadeSeconds)
    }

    @Test
    fun `equalizer shortcut navigates directly to internal equalizer route`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val executor = com.example.shortcuts.ShortcutExecutor(context, RotatingFileLogger(context))
        val eqConfig = ShortcutConfig(
            slot = ShortcutSlot.SHORTCUT_3,
            kind = ShortcutKind.EQUALIZER,
            customLabel = "EQ"
        )
        val result = executor.execute(eqConfig) { false }
        assertTrue(result is com.example.shortcuts.ShortcutExecutionResult.NavigateTo)
        assertEquals(
            com.example.navigation.CruzeRoutes.EQUALIZER,
            (result as com.example.shortcuts.ShortcutExecutionResult.NavigateTo).route
        )
    }

    @Test
    fun `discrete EQ button in player header opens full equalizer screen with all controls`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_shortcut_2_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("full_player_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("player_open_eq_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("equalizer_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("eq_master_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("eq_reset_flat_button").assertIsDisplayed()
        composeRule.onNodeWithTag("eq_preset_rock").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("eq_bass_boost_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("eq_virtualizer_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("eq_loudness_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("eq_balance_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("eq_balance_center_button").assertIsDisplayed().performClick()

        composeRule.onNodeWithTag("eq_reset_flat_button").performClick()
        composeRule.onNodeWithTag("eq_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("full_player_screen").assertIsDisplayed()
    }

    @Test
    fun `screen power coordinator pauses when playing and resumes exact track and position on wake`() {
        val coordinator = com.example.music.ScreenPowerResumeCoordinator()

        // 1. Tocando -> tela desliga -> pausa e guarda posição exata
        val shouldPause = coordinator.onScreenOff(
            isCurrentlyPlaying = true,
            trackPath = "/usb/Rock/01.mp3",
            positionMs = 84_520L
        )
        assertTrue(shouldPause)
        assertTrue(coordinator.pausedByScreenOff)

        // Tela religa -> retorna exatamente faixa e posição salvas e limpa flag
        val resumeTarget = coordinator.consumeResumeTargetOnScreenOn()
        assertEquals("/usb/Rock/01.mp3", resumeTarget?.trackPath)
        assertEquals(84_520L, resumeTarget?.positionMs)
        assertFalse(coordinator.pausedByScreenOff)
        assertNull(coordinator.consumeResumeTargetOnScreenOn())

        // 2. Pausado manualmente antes de apagar a tela -> NÃO retoma ao religar
        val shouldPauseWhenManual = coordinator.onScreenOff(
            isCurrentlyPlaying = false,
            trackPath = "/usb/Rock/01.mp3",
            positionMs = 12_000L
        )
        assertFalse(shouldPauseWhenManual)
        assertNull(coordinator.consumeResumeTargetOnScreenOn())

        // 3. Ação manual enquanto tela desligada -> cancela retomada pendente
        coordinator.onScreenOff(true, "/usb/Rock/02.mp3", 33_000L)
        coordinator.clearPendingResume()
        assertNull(coordinator.consumeResumeTargetOnScreenOn())
    }

    @Test
    fun `rotating file logger updates memory ring buffer immediately and caps entries`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val logger = RotatingFileLogger(context, maxBytesPerFile = 64 * 1024L, maxMemoryEntries = 5)
        logger.clear()
        for (i in 1..8) {
            logger.info("PerfTest", "evento-$i")
        }
        val entries = logger.entries.value
        assertEquals(5, entries.size)
        assertEquals("evento-4", entries.first().message)
        assertEquals("evento-8", entries.last().message)
        assertTrue(logger.exportLogsText().contains("evento-8"))
        logger.clear()
    }
}


