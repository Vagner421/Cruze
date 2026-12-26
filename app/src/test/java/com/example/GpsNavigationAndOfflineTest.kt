package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.diagnostics.RotatingFileLogger
import com.example.gps.GpsNavigationMath
import com.example.gps.MapBoundingBox
import com.example.gps.OfflineMapManager
import com.example.gps.OfflineMapRegion
import com.example.gps.OfflineMapStorageTarget
import com.example.models.AudioTrack
import com.example.models.LauncherSettings
import com.example.models.ShortcutConfig
import com.example.models.ShortcutKind
import com.example.models.ShortcutSlot
import com.example.models.TelemetrySnapshot
import com.example.models.TrackOrdering
import com.example.music.UsbVolumeState
import com.example.navigation.CruzeRoutes
import com.example.settings.SettingsScreen
import com.example.shortcuts.ShortcutExecutor
import com.example.shortcuts.ShortcutExecutionResult
import com.example.theme.CruzeLauncherTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1024dp-h600dp-land")
class GpsNavigationAndOfflineTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `compass cardinal labels and angle normalization work across all quadrants`() {
        assertEquals("N", GpsNavigationMath.cardinalLabel(0f))
        assertEquals("N", GpsNavigationMath.cardinalLabel(355f))
        assertEquals("NE", GpsNavigationMath.cardinalLabel(45f))
        assertEquals("L", GpsNavigationMath.cardinalLabel(90f))
        assertEquals("SE", GpsNavigationMath.cardinalLabel(135f))
        assertEquals("S", GpsNavigationMath.cardinalLabel(180f))
        assertEquals("SO", GpsNavigationMath.cardinalLabel(225f))
        assertEquals("O", GpsNavigationMath.cardinalLabel(270f))
        assertEquals("NO", GpsNavigationMath.cardinalLabel(315f))
        assertEquals("--", GpsNavigationMath.cardinalLabel(null))
        assertEquals(270f, GpsNavigationMath.normalizeDegrees(-90f), 0.01f)
    }

    @Test
    fun `offline tile estimator computes realistic balanced zoom counts and flags oversized areas`() {
        // Pequena região urbana (~10 km x 10 km em São Paulo) -> seguro para baixar
        val cityBox = MapBoundingBox(
            north = -23.50,
            south = -23.60,
            east = -46.58,
            west = -46.68
        )
        val cityEstimate = GpsNavigationMath.estimateOfflineTiles(
            cityBox,
            zoomMin = GpsNavigationMath.DEFAULT_OFFLINE_ZOOM_MIN,
            zoomMax = GpsNavigationMath.DEFAULT_OFFLINE_ZOOM_MAX
        )
        assertTrue(cityEstimate.totalTiles in 20..GpsNavigationMath.MAX_OFFLINE_TILES)
        assertFalse(cityEstimate.exceedsSafeLimit)
        assertTrue(cityEstimate.estimatedMb > 0.2f)

        // Região continental -> deve bloquear por excesso de tiles
        val hugeBox = MapBoundingBox(
            north = -15.0,
            south = -28.0,
            east = -40.0,
            west = -55.0
        )
        val hugeEstimate = GpsNavigationMath.estimateOfflineTiles(hugeBox)
        assertTrue(hugeEstimate.exceedsSafeLimit)
    }

    @Test
    fun `GPS_MAP shortcut routes directly to built-in GPS navigation screen`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val executor = ShortcutExecutor(context, RotatingFileLogger(context))
        val cfg = ShortcutConfig(
            slot = ShortcutSlot.SHORTCUT_3,
            kind = ShortcutKind.GPS_MAP,
            customLabel = "GPS"
        )
        val result = executor.execute(cfg) { false }
        assertTrue(result is ShortcutExecutionResult.NavigateTo)
        assertEquals(CruzeRoutes.GPS_MAP, (result as ShortcutExecutionResult.NavigateTo).route)
    }

    @Test
    fun `settings alerts tab exposes master toggle, fuel 10 and 5 defaults, battery and restore action`() {
        var restoredClicked = false

        composeRule.setContent {
            CruzeLauncherTheme(settings = LauncherSettings(), isNightHours = true) {
                SettingsScreen(
                    settings = LauncherSettings(),
                    telemetrySnapshot = TelemetrySnapshot(),
                    installedApps = emptyList(),
                    diagnosticLogs = emptyList(),
                    recoveryCount = 0,
                    onUpdateSettings = {},
                    onSaveShortcut = {},
                    onOpenLibrary = {},
                    onOpenObdConfig = {},
                    onExportLogsText = { "" },
                    onClearLogs = {},
                    onResetSettings = {},
                    onRestoreDismissedAlerts = { restoredClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("settings_cat_alerts").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_alerts_master_switch").assertIsDisplayed()
        composeRule.onNodeWithText("Aviso de combustível baixo: 10%").assertIsDisplayed()
        composeRule.onNodeWithText("Reserva crítica de combustível: 5%").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_alert_mil_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_alert_battery_crit_switch").assertIsDisplayed()
        composeRule.onNodeWithText("Alertas inteligentes na Home").assertIsDisplayed()
        assertFalse(restoredClicked)
    }

    @Test
    fun `dynamic driving zoom responds to speed tiers with hysteresis`() {
        // Sem velocidade conhecida mantém zoom urbano
        assertEquals(
            GpsNavigationMath.ZOOM_URBAN,
            GpsNavigationMath.computeDynamicZoom(null, GpsNavigationMath.ZOOM_URBAN),
            0.001
        )
        // Parado/manobra (< 15 km/h) aproxima
        assertEquals(
            GpsNavigationMath.ZOOM_STOPPED_MANEUVER,
            GpsNavigationMath.computeDynamicZoom(5f, GpsNavigationMath.ZOOM_URBAN),
            0.001
        )
        // Histerese impede troca em 17 km/h saindo de manobra (limiar 15 + 4 = 19 km/h)
        assertEquals(
            GpsNavigationMath.ZOOM_STOPPED_MANEUVER,
            GpsNavigationMath.computeDynamicZoom(17f, GpsNavigationMath.ZOOM_STOPPED_MANEUVER),
            0.001
        )
        // Acima de 19 km/h vai para zoom urbano
        assertEquals(
            GpsNavigationMath.ZOOM_URBAN,
            GpsNavigationMath.computeDynamicZoom(22f, GpsNavigationMath.ZOOM_STOPPED_MANEUVER),
            0.001
        )
        // Avenida (45–75 km/h) -> só muda acima de 49 km/h saindo do urbano
        assertEquals(
            GpsNavigationMath.ZOOM_URBAN,
            GpsNavigationMath.computeDynamicZoom(47f, GpsNavigationMath.ZOOM_URBAN),
            0.001
        )
        assertEquals(
            GpsNavigationMath.ZOOM_AVENUE,
            GpsNavigationMath.computeDynamicZoom(55f, GpsNavigationMath.ZOOM_URBAN),
            0.001
        )
        // Rodovia (> 75 + 4 = 79 km/h) afasta mais
        assertEquals(
            GpsNavigationMath.ZOOM_AVENUE,
            GpsNavigationMath.computeDynamicZoom(78f, GpsNavigationMath.ZOOM_AVENUE),
            0.001
        )
        assertEquals(
            GpsNavigationMath.ZOOM_HIGHWAY,
            GpsNavigationMath.computeDynamicZoom(95f, GpsNavigationMath.ZOOM_AVENUE),
            0.001
        )
    }

    @Test
    fun `osmdroid archive key matches DatabaseFileArchive bit shift formula`() {
        // z=0, x=0, y=0 -> 0
        assertEquals(0L, GpsNavigationMath.osmdroidArchiveKey(0, 0, 0))
        // z=1: ((1 << 1) + 1) << 1 + 0 = 6
        assertEquals(6L, GpsNavigationMath.osmdroidArchiveKey(1, 1, 0))
        // z=12, x=1517, y=2322
        val z = 12
        val x = 1517
        val y = 2322
        val expected = (((z.toLong() shl z) + x.toLong()) shl z) + y.toLong()
        assertEquals(expected, GpsNavigationMath.osmdroidArchiveKey(z, x, y))
    }

    @Test
    fun `enumerateTiles matches estimateOfflineTiles count and respects Web Mercator bounds`() {
        val box = MapBoundingBox(
            north = -23.52,
            south = -23.58,
            east = -46.60,
            west = -46.67
        )
        val estimate = GpsNavigationMath.estimateOfflineTiles(box, zoomMin = 10, zoomMax = 14)
        val tiles = GpsNavigationMath.enumerateTiles(box, zoomMin = 10, zoomMax = 14)
        assertEquals(estimate.totalTiles, tiles.size)
        assertTrue(tiles.isNotEmpty())
        tiles.forEach { t ->
            val maxIndex = (1 shl t.z) - 1
            assertTrue(t.x in 0..maxIndex)
            assertTrue(t.y in 0..maxIndex)
        }
    }

    @Test
    fun `filterVisibleRegions hides USB regions when disconnected and keeps internal maps`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = OfflineMapManager(context, RotatingFileLogger(context))
        val bounds = MapBoundingBox(-23.5, -23.6, -46.5, -46.7)
        val internalRegion = OfflineMapRegion(
            id = "int1",
            name = "Centro",
            fileName = "cruze_region_int1.sqlite",
            sizeBytes = 1024L,
            tileCount = 10,
            zoomMin = 10,
            zoomMax = 15,
            bounds = bounds,
            createdAtMs = 1L,
            storageTarget = OfflineMapStorageTarget.INTERNAL
        )
        val usbRegion = OfflineMapRegion(
            id = "usb1",
            name = "Litoral",
            fileName = "cruze_region_usb1.sqlite",
            sizeBytes = 2048L,
            tileCount = 20,
            zoomMin = 10,
            zoomMax = 15,
            bounds = bounds,
            createdAtMs = 2L,
            storageTarget = OfflineMapStorageTarget.USB,
            storageRootPath = "/storage/USB1"
        )
        val all = listOf(internalRegion, usbRegion)

        val whenDisconnected = manager.filterVisibleRegions(all, UsbVolumeState(isConnected = false))
        assertEquals(listOf(internalRegion), whenDisconnected)

        val whenConnected = manager.filterVisibleRegions(
            all,
            UsbVolumeState(
                isConnected = true,
                label = "USB1",
                mountPath = "/storage/USB1",
                allMountPaths = listOf("/storage/USB1")
            )
        )
        assertEquals(all, whenConnected)
    }

    @Test
    fun `computeDrivingTiltDegrees returns 0 in 2D or browsing and ramps from 42 to 50 degrees in 3D`() {
        assertEquals(
            0f,
            GpsNavigationMath.computeDrivingTiltDegrees(speedKmh = 60f, is3dMode = false, headingUp = true, followVehicle = true),
            0.001f
        )
        assertEquals(
            0f,
            GpsNavigationMath.computeDrivingTiltDegrees(speedKmh = 60f, is3dMode = true, headingUp = false, followVehicle = true),
            0.001f
        )
        assertEquals(
            0f,
            GpsNavigationMath.computeDrivingTiltDegrees(speedKmh = 60f, is3dMode = true, headingUp = true, followVehicle = false),
            0.001f
        )
        assertEquals(
            GpsNavigationMath.TILT_3D_MIN_DEGREES,
            GpsNavigationMath.computeDrivingTiltDegrees(speedKmh = 0f, is3dMode = true, headingUp = true, followVehicle = true),
            0.001f
        )
        assertEquals(
            GpsNavigationMath.TILT_3D_MIN_DEGREES,
            GpsNavigationMath.computeDrivingTiltDegrees(speedKmh = null, is3dMode = true, headingUp = true, followVehicle = true),
            0.001f
        )
        assertEquals(
            46f,
            GpsNavigationMath.computeDrivingTiltDegrees(speedKmh = 40f, is3dMode = true, headingUp = true, followVehicle = true),
            0.01f
        )
        assertEquals(
            GpsNavigationMath.TILT_3D_MAX_DEGREES,
            GpsNavigationMath.computeDrivingTiltDegrees(speedKmh = 100f, is3dMode = true, headingUp = true, followVehicle = true),
            0.001f
        )
    }

    @Test
    fun `track natural filename ordering respects 01 2 10 regardless of scrambled ID3 tags and SAF paths`() {
        fun sample(id: Long, title: String, path: String) = AudioTrack(
            id = id,
            title = title,
            artist = "Artista",
            album = "Album",
            genre = "Rock",
            folderName = "USB",
            filePath = path,
            contentUri = path,
            durationMs = 180_000L,
            fileSizeBytes = 1024L,
            lastModifiedMs = id
        )

        val tracks = listOf(
            sample(1, "AAA Primeira", "/usb/USB/10 - Ultima.mp3"),
            sample(2, "ZZZ Terceira", "/usb/USB/01 - Abertura.mp3"),
            sample(3, "MMM Segunda", "/usb/USB/2 - Estrada.mp3"),
            sample(4, "BBB Quarta", "saf://tree/USB%3A03%20-%20Sertao.mp3")
        )

        val ordered = TrackOrdering.sortNaturallyByFileName(tracks)
        assertEquals(
            listOf(
                "/usb/USB/01 - Abertura.mp3",
                "/usb/USB/2 - Estrada.mp3",
                "saf://tree/USB%3A03%20-%20Sertao.mp3",
                "/usb/USB/10 - Ultima.mp3"
            ),
            ordered.map { it.filePath }
        )
    }

    @Test
    fun `folders-only split-pane library shows folders on left and tracks with artist on right`() {
        val rock1 = AudioTrack(
            id = 1L,
            title = "01 - Estrada",
            artist = "Banda Rock",
            album = "Disco A",
            genre = "Rock",
            folderName = "01 - Rock",
            filePath = "/usb/01 - Rock/01 - Estrada.mp3",
            contentUri = "/usb/01 - Rock/01 - Estrada.mp3",
            durationMs = 200_000L,
            fileSizeBytes = 1024L,
            lastModifiedMs = 1L
        )
        val pop1 = rock1.copy(
            id = 2L,
            title = "01 - Noite",
            artist = "Cantor Pop",
            folderName = "02 - Pop",
            filePath = "/usb/02 - Pop/01 - Noite.mp3",
            contentUri = "/usb/02 - Pop/01 - Noite.mp3"
        )
        val tracks = listOf(pop1, rock1)

        composeRule.setContent {
            CruzeLauncherTheme(settings = LauncherSettings(), isNightHours = true) {
                com.example.music.MusicLibraryScreen(
                    tracks = tracks,
                    scanState = com.example.models.ResourceState.Ready(tracks),
                    usbState = UsbVolumeState(isConnected = true, label = "USB CRUZE"),
                    hasStoragePermission = true,
                    hasUsbTreeConfigured = true,
                    playerState = com.example.models.PlayerState(currentTrack = rock1, queue = listOf(rock1)),
                    showAlbumArt = false,
                    quarantineCount = 0,
                    loadAlbumArt = { null },
                    onRequestPermission = {},
                    onSelectUsbFolder = {},
                    onRescanLibrary = {},
                    onPlayTrack = { _, _ -> },
                    onTogglePlayPause = {},
                    onOpenPlayer = {},
                    onQuarantineTrack = {},
                    onOpenQuarantine = {}
                )
            }
        }

        composeRule.onNodeWithTag("library_folders_pane").assertIsDisplayed()
        composeRule.onNodeWithTag("library_tracks_pane").assertIsDisplayed()
        composeRule.onNodeWithTag("library_search_button").assertDoesNotExist()
        composeRule.onNodeWithText("Mais tocadas").assertDoesNotExist()
        composeRule.onNodeWithText("Favoritos").assertDoesNotExist()

        // Pasta ativa inicial = pasta da música em reprodução (01 - Rock)
        composeRule.onNodeWithText("01 - Estrada").assertIsDisplayed()
        composeRule.onNodeWithText("Banda Rock").assertIsDisplayed()

        // Ao tocar na segunda pasta à esquerda, a lista da direita atualiza imediatamente
        composeRule.onNodeWithTag("library_folder_item_02 - Pop").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("01 - Noite").assertIsDisplayed()
        composeRule.onNodeWithText("Cantor Pop").assertIsDisplayed()
    }

    @Test
    fun `opening folders library auto-scrolls to current track with blue bar and TOCANDO badge`() {
        val folderTracks = (1..20).map { idx ->
            val num = idx.toString().padStart(2, '0')
            AudioTrack(
                id = idx.toLong(),
                title = "$num - Faixa $num",
                artist = "Artista $num",
                album = "Album",
                genre = "Rock",
                folderName = "01 - Estrada",
                filePath = "/usb/01 - Estrada/$num - Faixa $num.mp3",
                contentUri = "/usb/01 - Estrada/$num - Faixa $num.mp3",
                durationMs = 180_000L,
                fileSizeBytes = 1024L,
                lastModifiedMs = idx.toLong()
            )
        }
        val current = folderTracks[17] // Faixa 18 lá no fim da lista

        composeRule.setContent {
            CruzeLauncherTheme(settings = LauncherSettings(), isNightHours = true) {
                com.example.music.MusicLibraryScreen(
                    tracks = folderTracks,
                    scanState = com.example.models.ResourceState.Ready(folderTracks),
                    usbState = UsbVolumeState(isConnected = true, label = "USB CRUZE"),
                    hasStoragePermission = true,
                    hasUsbTreeConfigured = true,
                    playerState = com.example.models.PlayerState(
                        currentTrack = current,
                        isPlaying = true,
                        queue = folderTracks
                    ),
                    showAlbumArt = false,
                    quarantineCount = 0,
                    loadAlbumArt = { null },
                    onRequestPermission = {},
                    onSelectUsbFolder = {},
                    onRescanLibrary = {},
                    onPlayTrack = { _, _ -> },
                    onTogglePlayPause = {},
                    onOpenPlayer = {},
                    onQuarantineTrack = {},
                    onOpenQuarantine = {}
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("18 - Faixa 18").assertIsDisplayed()
        composeRule.onNodeWithTag("library_current_track_bar", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("library_current_track_badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("TOCANDO", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `wallpaper variant cycles smoothly and appears in appearance settings`() {
        assertEquals(
            com.example.models.WallpaperVariant.SHOWROOM,
            com.example.models.WallpaperVariant.STUDIO.next()
        )
        assertEquals(
            com.example.models.WallpaperVariant.STUDIO,
            com.example.models.WallpaperVariant.SHOWROOM.next()
        )

        var selectedVariant = com.example.models.WallpaperVariant.STUDIO
        composeRule.setContent {
            CruzeLauncherTheme(settings = LauncherSettings(wallpaperVariant = selectedVariant), isNightHours = true) {
                SettingsScreen(
                    settings = LauncherSettings(wallpaperVariant = selectedVariant),
                    telemetrySnapshot = TelemetrySnapshot(),
                    installedApps = emptyList(),
                    diagnosticLogs = emptyList(),
                    recoveryCount = 0,
                    onUpdateSettings = { transform ->
                        selectedVariant = transform(LauncherSettings(wallpaperVariant = selectedVariant)).wallpaperVariant
                    },
                    onSaveShortcut = {},
                    onOpenLibrary = {},
                    onOpenObdConfig = {},
                    onExportLogsText = { "" },
                    onClearLogs = {},
                    onResetSettings = {}
                )
            }
        }

        composeRule.onNodeWithTag("settings_wallpaper_0").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_wallpaper_1").assertIsDisplayed().performClick()
        assertEquals(com.example.models.WallpaperVariant.SHOWROOM, selectedVariant)
    }
}
