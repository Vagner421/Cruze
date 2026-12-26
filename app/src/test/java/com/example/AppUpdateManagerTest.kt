package com.example

import androidx.test.core.app.ApplicationProvider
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
    fun normalizeRepoSlug_stripsGithubUrlAndGitSuffix() {
        assertEquals("Vagner421/Cruze", AppUpdateManager.normalizeRepoSlug("https://github.com/Vagner421/Cruze.git"))
        assertEquals("Vagner421/Cruze", AppUpdateManager.normalizeRepoSlug("http://github.com/Vagner421/Cruze/"))
        assertEquals("Vagner421/Cruze", AppUpdateManager.normalizeRepoSlug("github.com/Vagner421/Cruze.git"))
        assertEquals("Vagner421/Cruze", AppUpdateManager.normalizeRepoSlug("  Vagner421/Cruze  "))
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
    fun parseReleasesListJson_skipsDraftsAndSelectsLatestPreRelease() {
        val json = """
            [
              {
                "tag_name": "v2.2-draft",
                "draft": true,
                "prerelease": false,
                "assets": [
                  {
                    "name": "cruze-v2.2-draft.apk",
                    "browser_download_url": "https://github.com/Vagner421/Cruze/releases/download/v2.2-draft/cruze-v2.2-draft.apk",
                    "size": 5000000
                  }
                ]
              },
              {
                "tag_name": "v2.1-beta",
                "name": "Cruze 2.1 Beta",
                "draft": false,
                "prerelease": true,
                "body": "Versão de teste.",
                "assets": [
                  {
                    "name": "cruze-v2.1-beta.apk",
                    "browser_download_url": "https://github.com/Vagner421/Cruze/releases/download/v2.1-beta/cruze-v2.1-beta.apk",
                    "size": 9000000
                  }
                ]
              }
            ]
        """.trimIndent()
        val found = AppUpdateManager.parseReleasesListJson(json)
        assertTrue(found is AppUpdateManager.ReleaseParseResult.Found)
        val info = (found as AppUpdateManager.ReleaseParseResult.Found).info
        assertEquals("v2.1-beta", info.tagName)
        assertTrue(info.isPreRelease)

        val onlyDrafts = """[{"tag_name":"v2.1","draft":true,"prerelease":false,"assets":[]}]"""
        assertEquals(AppUpdateManager.ReleaseParseResult.None, AppUpdateManager.parseReleasesListJson(onlyDrafts))

        val missingApk = """[{"tag_name":"v2.1","draft":false,"prerelease":true,"assets":[]}]"""
        assertEquals(
            AppUpdateManager.ReleaseParseResult.MissingApk("v2.1"),
            AppUpdateManager.parseReleasesListJson(missingApk)
        )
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

    @Test
    fun settingsSystemTab_showsPreReleaseBadgeWhenApplicable() {
        val preRelease = AppReleaseInfo(
            tagName = "v2.1-beta",
            versionName = "Cruze 2.1 Beta",
            releaseNotes = "Ajustes de pré-lançamento.",
            apkName = "cruze-2.1-beta.apk",
            apkDownloadUrl = "https://github.com/Vagner421/Cruze/releases/download/v2.1-beta/cruze-2.1-beta.apk",
            apkSizeBytes = 8_388_608L,
            isPreRelease = true
        )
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
                    appUpdateState = AppUpdateState.UpdateAvailable(preRelease)
                )
            }
        }

        composeRule.onNodeWithTag("settings_update_available").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_update_prerelease_badge").assertIsDisplayed()
    }

    @Test
    fun bundledGitHubRootCas_parseAllCertsAndCreateSslSocketFactory() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val count = AppUpdateManager.countBundledGitHubRoots(context)
        assertEquals(10, count)
        val factory = AppUpdateManager.buildGitHubSslSocketFactory(context)
        assertNotNull(factory)
    }
}
