package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.models.LauncherSettings
import com.example.models.TelemetrySnapshot
import com.example.settings.SettingsCategory
import com.example.settings.SettingsScreen
import com.example.theme.CruzeLauncherTheme
import com.example.update.AppReleaseInfo
import com.example.update.AppUpdateManager
import com.example.update.AppUpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h720dp-land-mdpi")
class AppUpdateManagerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun isValidRepoSlug_acceptsOwnerRepoAndRejectsInvalidInputs() {
        assertTrue(AppUpdateManager.isValidRepoSlug("owner/repo"))
        assertTrue(AppUpdateManager.isValidRepoSlug("my-org/cruze_launcher.android"))
        assertTrue(AppUpdateManager.isValidRepoSlug(LauncherSettings.DEFAULT_UPDATE_REPO_SLUG))
        assertEquals("Vagner421/Cruze", LauncherSettings.DEFAULT_UPDATE_REPO_SLUG)
        assertFalse(AppUpdateManager.isValidRepoSlug(""))
        assertFalse(AppUpdateManager.isValidRepoSlug("onlyrepo"))
        assertFalse(AppUpdateManager.isValidRepoSlug("https://github.com/owner/repo"))
        assertFalse(AppUpdateManager.isValidRepoSlug("owner/repo/extra"))
        assertFalse(AppUpdateManager.isValidRepoSlug("owner with space/repo"))
    }

    @Test
    fun isNewerVersion_comparesSemanticAndShortVersionsAccurately() {
        assertTrue(AppUpdateManager.isNewerVersion("v1.2.0", "1.0"))
        assertTrue(AppUpdateManager.isNewerVersion("1.0.1", "1.0"))
        assertTrue(AppUpdateManager.isNewerVersion("V2.0", "1.9.9"))
        assertFalse(AppUpdateManager.isNewerVersion("v1.0.0", "1.0"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0", "1.0.0"))
        assertFalse(AppUpdateManager.isNewerVersion("v0.9.5", "1.0"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.1.0-beta1", "1.0"))
    }

    @Test
    fun isAllowedDownloadUrl_enforcesHttpsAndGithubHostsOnly() {
        assertTrue(
            AppUpdateManager.isAllowedDownloadUrl(
                "https://github.com/user/cruze/releases/download/v1.1/cruze.apk"
            )
        )
        assertTrue(
            AppUpdateManager.isAllowedDownloadUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/123/cruze.apk"
            )
        )
        assertTrue(
            AppUpdateManager.isAllowedDownloadUrl("https://api.github.com/repos/user/cruze/releases/assets/1")
        )
        assertFalse(
            AppUpdateManager.isAllowedDownloadUrl(
                "http://github.com/user/cruze/releases/download/v1.1/cruze.apk"
            )
        )
        assertFalse(AppUpdateManager.isAllowedDownloadUrl("https://evil.example.com/cruze.apk"))
        assertFalse(AppUpdateManager.isAllowedDownloadUrl("https://notgithub.com/user/cruze.apk"))
    }

    @Test
    fun parseReleaseJson_extractsApkAssetAndIgnoresMissingApk() {
        val withApk = """
            {
              "tag_name": "v1.2.0",
              "name": "Cruze Launcher 1.2.0",
              "body": "Transições mais rápidas e correções.",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://github.com/u/r/releases/download/v1.2.0/checksums.txt",
                  "size": 128
                },
                {
                  "name": "cruze-launcher-v1.2.0.apk",
                  "browser_download_url": "https://github.com/u/r/releases/download/v1.2.0/cruze-launcher-v1.2.0.apk",
                  "size": 12582912
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdateManager.parseReleaseJson(withApk)
        assertNotNull(parsed)
        assertEquals("v1.2.0", parsed?.tagName)
        assertEquals("cruze-launcher-v1.2.0.apk", parsed?.apkName)
        assertEquals(12582912L, parsed?.apkSizeBytes)

        val withoutApk = """
            {
              "tag_name": "v1.2.0",
              "name": "Sem APK",
              "assets": [
                {
                  "name": "notes.pdf",
                  "browser_download_url": "https://github.com/u/r/releases/download/v1.2.0/notes.pdf",
                  "size": 100
                }
              ]
            }
        """.trimIndent()
        assertNull(AppUpdateManager.parseReleaseJson(withoutApk))
    }

    @Test
    fun settingsSystemTab_displaysVersionRepoInputAndTriggersManualCheck() {
        var checkedSlug: String? = null
        composeRule.setContent {
            CruzeLauncherTheme(settings = LauncherSettings(), isNightHours = true) {
                SettingsScreen(
                    settings = LauncherSettings(updateRepoSlug = ""),
                    telemetrySnapshot = TelemetrySnapshot(),
                    installedApps = emptyList(),
                    diagnosticLogs = emptyList(),
                    recoveryCount = 0,
                    initialCategory = SettingsCategory.SYSTEM,
                    onUpdateSettings = {},
                    onSaveShortcut = {},
                    onOpenLibrary = {},
                    onOpenObdConfig = {},
                    onExportLogsText = { "" },
                    onClearLogs = {},
                    onResetSettings = {},
                    currentAppVersionName = "1.0",
                    currentAppVersionCode = 1L,
                    appUpdateState = AppUpdateState.Idle,
                    onCheckForAppUpdate = { slug -> checkedSlug = slug }
                )
            }
        }

        composeRule.onNodeWithTag("settings_update_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Versão instalada: v1.0 (1) • Verificação manual").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_repo_input").performTextInput("meuuser/cruze-launcher")
        composeRule.onNodeWithTag("settings_check_update_button").performClick()

        assertEquals("meuuser/cruze-launcher", checkedSlug)
    }

    @Test
    fun settingsSystemTab_displaysUpdateAvailableAndTriggersDownload() {
        var downloadedRelease: AppReleaseInfo? = null
        val release = AppReleaseInfo(
            tagName = "v1.3.0",
            versionName = "Cruze 1.3.0",
            releaseNotes = "Melhoria de desempenho.",
            apkName = "cruze-1.3.0.apk",
            apkDownloadUrl = "https://github.com/meuuser/cruze-launcher/releases/download/v1.3.0/cruze-1.3.0.apk",
            apkSizeBytes = 10_485_760L
        )
        composeRule.setContent {
            CruzeLauncherTheme(settings = LauncherSettings(updateRepoSlug = "meuuser/cruze-launcher"), isNightHours = true) {
                SettingsScreen(
                    settings = LauncherSettings(updateRepoSlug = "meuuser/cruze-launcher"),
                    telemetrySnapshot = TelemetrySnapshot(),
                    installedApps = emptyList(),
                    diagnosticLogs = emptyList(),
                    recoveryCount = 0,
                    initialCategory = SettingsCategory.SYSTEM,
                    onUpdateSettings = {},
                    onSaveShortcut = {},
                    onOpenLibrary = {},
                    onOpenObdConfig = {},
                    onExportLogsText = { "" },
                    onClearLogs = {},
                    onResetSettings = {},
                    currentAppVersionName = "1.0",
                    currentAppVersionCode = 1L,
                    appUpdateState = AppUpdateState.UpdateAvailable(release),
                    onDownloadAndInstallUpdate = { info -> downloadedRelease = info }
                )
            }
        }

        composeRule.onNodeWithTag("settings_update_available").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_download_update_button").performClick()
        assertEquals("v1.3.0", downloadedRelease?.tagName)
    }

    @Test
    fun settingsSystemTab_prefillsDefaultConfiguredRepository() {
        var checkedSlug: String? = null
        composeRule.setContent {
            CruzeLauncherTheme(settings = LauncherSettings(), isNightHours = true) {
                SettingsScreen(
                    settings = LauncherSettings(),
                    telemetrySnapshot = TelemetrySnapshot(),
                    installedApps = emptyList(),
                    diagnosticLogs = emptyList(),
                    recoveryCount = 0,
                    initialCategory = SettingsCategory.SYSTEM,
                    onUpdateSettings = {},
                    onSaveShortcut = {},
                    onOpenLibrary = {},
                    onOpenObdConfig = {},
                    onExportLogsText = { "" },
                    onClearLogs = {},
                    onResetSettings = {},
                    currentAppVersionName = "2.0",
                    currentAppVersionCode = 2L,
                    appUpdateState = AppUpdateState.Idle,
                    onCheckForAppUpdate = { slug -> checkedSlug = slug }
                )
            }
        }

        composeRule.onNodeWithTag("settings_update_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Versão instalada: v2.0 (2) • Verificação manual").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_check_update_button").performClick()
        assertEquals("Vagner421/Cruze", checkedSlug)
    }
}
