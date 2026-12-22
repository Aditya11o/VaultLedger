package com.example.version

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionControlTest {

    private val defaultUrl = AppReleaseConfig.DEFAULT_UPDATE_URL

    // -------------------------------------------------------------------------
    // sanitizeUpdateUrl / isAllowedUpdateUrl — Valid URLs
    // -------------------------------------------------------------------------

    @Test
    fun validDefaultUrl_isAccepted() {
        assertEquals(defaultUrl, AppReleaseConfig.sanitizeUpdateUrl(defaultUrl))
        assertTrue(AppReleaseConfig.isAllowedUpdateUrl(defaultUrl))
    }

    @Test
    fun validReleasesRootAndTrailingSlash_areAccepted() {
        val root = "https://github.com/Aditya11o/VaultLedger/releases"
        val trailingSlash = "https://github.com/Aditya11o/VaultLedger/releases/"
        assertEquals(root, AppReleaseConfig.sanitizeUpdateUrl(root))
        assertEquals(trailingSlash, AppReleaseConfig.sanitizeUpdateUrl(trailingSlash))
    }

    @Test
    fun validReleaseSubpaths_areAccepted() {
        val validUrls = listOf(
            "https://github.com/Aditya11o/VaultLedger/releases/tag/v1.1.0",
            "https://github.com/Aditya11o/VaultLedger/releases/download/v1.1.0/VaultLedger-v1.1.0.apk",
            "https://github.com/Aditya11o/VaultLedger/releases/download/v1.1.0/VaultLedger%20Release.apk",
            "https://github.com/Aditya11o/VaultLedger/releases?page=2",
            "https://github.com/Aditya11o/VaultLedger/releases/latest#assets",
            "https://github.com:443/Aditya11o/VaultLedger/releases/latest",
            "  https://github.com/Aditya11o/VaultLedger/releases/tag/v2.0  ",
            "HTTPS://GITHUB.COM/Aditya11o/VaultLedger/releases/latest"
        )
        validUrls.forEach { url ->
            assertEquals("Expected URL to be accepted: $url", url.trim(), AppReleaseConfig.sanitizeUpdateUrl(url))
        }
    }

    // -------------------------------------------------------------------------
    // sanitizeUpdateUrl — Scheme rejections
    // -------------------------------------------------------------------------

    @Test
    fun nonHttpsSchemes_fallBackToDefault() {
        val rejected = listOf(
            "http://github.com/Aditya11o/VaultLedger/releases/latest",
            "javascript:alert(1)",
            "JAVASCRIPT://github.com/Aditya11o/VaultLedger/releases/latest",
            "data:text/html,<script>alert(1)</script>",
            "ftp://github.com/Aditya11o/VaultLedger/releases/latest",
            "file:///Aditya11o/VaultLedger/releases/latest",
            "intent://github.com/Aditya11o/VaultLedger/releases/latest#Intent;end",
            "https:github.com/Aditya11o/VaultLedger/releases/latest"
        )
        rejected.forEach { url ->
            assertEquals("Expected scheme rejection for: $url", defaultUrl, AppReleaseConfig.sanitizeUpdateUrl(url))
        }
    }

    // -------------------------------------------------------------------------
    // sanitizeUpdateUrl — Host & lookalike rejections
    // -------------------------------------------------------------------------

    @Test
    fun foreignAndLookalikeHosts_fallBackToDefault() {
        val rejected = listOf(
            "https://evil.example/Aditya11o/VaultLedger/releases/latest",
            "https://www.github.com/Aditya11o/VaultLedger/releases/latest",
            "https://api.github.com/repos/Aditya11o/VaultLedger/releases/latest",
            "https://raw.githubusercontent.com/Aditya11o/VaultLedger/releases/latest",
            "https://github.com.evil.com/Aditya11o/VaultLedger/releases/latest",
            "https://evil-github.com/Aditya11o/VaultLedger/releases/latest",
            "https://evilgithub.com/Aditya11o/VaultLedger/releases/latest",
            "https://github.com./Aditya11o/VaultLedger/releases/latest",
            "https://g\u0456thub.com/Aditya11o/VaultLedger/releases/latest", // Cyrillic small i
            "https://github.co/Aditya11o/VaultLedger/releases/latest"
        )
        rejected.forEach { url ->
            assertEquals("Expected host rejection for: $url", defaultUrl, AppReleaseConfig.sanitizeUpdateUrl(url))
        }
    }

    // -------------------------------------------------------------------------
    // sanitizeUpdateUrl — Userinfo, port, path & traversal rejections
    // -------------------------------------------------------------------------

    @Test
    fun userinfoCredentials_fallBackToDefault() {
        val rejected = listOf(
            "https://user:pass@github.com/Aditya11o/VaultLedger/releases/latest",
            "https://user@github.com/Aditya11o/VaultLedger/releases/latest",
            "https://@github.com/Aditya11o/VaultLedger/releases/latest",
            "https://github.com@evil.com/Aditya11o/VaultLedger/releases/latest",
            "https://github.com:443@evil.com/Aditya11o/VaultLedger/releases/latest",
            "https://github.com\\@evil.com/Aditya11o/VaultLedger/releases/latest"
        )
        rejected.forEach { url ->
            assertEquals("Expected userinfo rejection for: $url", defaultUrl, AppReleaseConfig.sanitizeUpdateUrl(url))
        }
    }

    @Test
    fun nonStandardPorts_fallBackToDefault() {
        val rejected = listOf(
            "https://github.com:8443/Aditya11o/VaultLedger/releases/latest",
            "https://github.com:80/Aditya11o/VaultLedger/releases/latest",
            "https://github.com:8080/Aditya11o/VaultLedger/releases/latest",
            "https://github.com:0443/Aditya11o/VaultLedger/releases/latest",
            "https://github.com:/Aditya11o/VaultLedger/releases/latest"
        )
        rejected.forEach { url ->
            assertEquals("Expected port rejection for: $url", defaultUrl, AppReleaseConfig.sanitizeUpdateUrl(url))
        }
    }

    @Test
    fun disallowedPathsAndTraversal_fallBackToDefault() {
        val rejected = listOf(
            "https://github.com",
            "https://github.com/",
            "https://github.com/Aditya11o/VaultLedger",
            "https://github.com/Aditya11o/VaultLedger/issues",
            "https://github.com/Aditya11o/VaultLedger/releases-evil/latest",
            "https://github.com/OtherUser/VaultLedger/releases/latest",
            "https://github.com/Aditya11o/OtherRepo/releases/latest",
            "https://github.com/Aditya11o/VaultLedger/RELEASES/latest",
            "https://github.com/Aditya11o/VaultLedger/releases/../settings",
            "https://github.com/Aditya11o/VaultLedger/releases/.",
            "https://github.com/Aditya11o/VaultLedger/releases/tag/a/../b",
            "https://github.com/Aditya11o/VaultLedger/releases//latest",
            "https://github.com/Aditya11o/VaultLedger/releases/%2e%2e/settings",
            "https://github.com/Aditya11o/VaultLedger/releases/%2f../settings",
            "https://github.com/Aditya11o/VaultLedger/releases/tag/v1%5c..%5cother"
        )
        rejected.forEach { url ->
            assertEquals("Expected path rejection for: $url", defaultUrl, AppReleaseConfig.sanitizeUpdateUrl(url))
        }
    }

    @Test
    fun blankControlAndMalformedUrls_fallBackToDefault() {
        val rejected = listOf(
            "",
            "   ",
            "\t\n",
            "not a url",
            "https://[invalid",
            "https://github.com/Aditya11o/VaultLedger/releases/tag/v1\nhttps://evil.com",
            "https://github.com/Aditya11o/VaultLedger/releases/tag/v1 v2",
            "https://github.com/Aditya11o/VaultLedger/releases/tag/v1\\evil"
        )
        rejected.forEach { url ->
            assertEquals("Expected malformed rejection for: $url", defaultUrl, AppReleaseConfig.sanitizeUpdateUrl(url))
            assertFalse(AppReleaseConfig.isAllowedUpdateUrl(url))
        }
    }

    // -------------------------------------------------------------------------
    // AppVersionEvaluator edge cases
    // -------------------------------------------------------------------------

    @Test
    fun versionEvaluator_nullConfig_returnsUpToDate() {
        assertEquals(AppUpdateStatus.UP_TO_DATE, AppVersionEvaluator.evaluate(1, null))
    }

    @Test
    fun versionEvaluator_maintenanceTakesPrecedenceOverEverything() {
        val config = AppReleaseConfig(
            latestVersionCode = 5,
            minSupportedVersionCode = 4,
            forceUpdate = true,
            maintenanceMode = true
        )
        assertEquals(AppUpdateStatus.MAINTENANCE, AppVersionEvaluator.evaluate(1, config))
        assertEquals(AppUpdateStatus.MAINTENANCE, AppVersionEvaluator.evaluate(10, config))
    }

    @Test
    fun versionEvaluator_belowMinSupported_returnsForceUpdateEvenWhenForceFlagFalse() {
        val config = AppReleaseConfig(
            latestVersionCode = 3,
            minSupportedVersionCode = 2,
            forceUpdate = false,
            maintenanceMode = false
        )
        assertEquals(AppUpdateStatus.FORCE_UPDATE, AppVersionEvaluator.evaluate(1, config))
        assertEquals(AppUpdateStatus.OPTIONAL_UPDATE, AppVersionEvaluator.evaluate(2, config))
        assertEquals(AppUpdateStatus.UP_TO_DATE, AppVersionEvaluator.evaluate(3, config))
    }

    @Test
    fun versionEvaluator_forceFlagWithNewerLatest_returnsForceUpdate() {
        val config = AppReleaseConfig(
            latestVersionCode = 3,
            minSupportedVersionCode = 1,
            forceUpdate = true
        )
        assertEquals(AppUpdateStatus.FORCE_UPDATE, AppVersionEvaluator.evaluate(2, config))
        assertEquals(AppUpdateStatus.UP_TO_DATE, AppVersionEvaluator.evaluate(3, config))
        assertEquals(AppUpdateStatus.UP_TO_DATE, AppVersionEvaluator.evaluate(4, config))
    }

    @Test
    fun versionEvaluator_equalOrNewerInstalledVersion_returnsUpToDate() {
        val config = AppReleaseConfig(
            latestVersionCode = 2,
            minSupportedVersionCode = 2,
            forceUpdate = false
        )
        assertEquals(AppUpdateStatus.UP_TO_DATE, AppVersionEvaluator.evaluate(2, config))
        assertEquals(AppUpdateStatus.UP_TO_DATE, AppVersionEvaluator.evaluate(5, config))
    }

    @Test
    fun versionEvaluator_minSupportedAboveLatest_stillEnforcesMinSupported() {
        val config = AppReleaseConfig(
            latestVersionCode = 2,
            minSupportedVersionCode = 4,
            forceUpdate = false
        )
        assertEquals(AppUpdateStatus.FORCE_UPDATE, AppVersionEvaluator.evaluate(3, config))
        assertEquals(AppUpdateStatus.UP_TO_DATE, AppVersionEvaluator.evaluate(4, config))
    }

    // -------------------------------------------------------------------------
    // AppReleaseConfig.fromFields — missing & malformed Firestore fields
    // -------------------------------------------------------------------------

    @Test
    fun fromFields_nonExistentDocument_returnsNull() {
        assertNull(AppReleaseConfig.fromFields(exists = false, fields = mapOf("latestVersionCode" to 5L)))
    }

    @Test
    fun fromFields_emptyDocument_usesSafeDefaults() {
        val config = AppReleaseConfig.fromFields(exists = true, fields = emptyMap())
        assertEquals(
            AppReleaseConfig(
                latestVersionCode = 1,
                latestVersionName = "1.0",
                minSupportedVersionCode = 1,
                forceUpdate = false,
                maintenanceMode = false,
                maintenanceMessage = "",
                releaseNotes = emptyList(),
                updateUrl = defaultUrl,
                updatedAtMs = 0L
            ),
            config
        )
    }

    @Test
    fun fromFields_validDocument_parsesAllFieldsAndKeepsValidGithubUrl() {
        val url = "https://github.com/Aditya11o/VaultLedger/releases/tag/v1.2"
        val config = AppReleaseConfig.fromFields(
            exists = true,
            fields = mapOf(
                "latestVersionCode" to 2L,
                "latestVersionName" to "  1.2  ",
                "minSupportedVersionCode" to 1L,
                "forceUpdate" to true,
                "maintenanceMode" to false,
                "maintenanceMessage" to "  Upgrading  ",
                "releaseNotes" to listOf("  First note  ", "", "   ", 42, null, "Second note"),
                "updateUrl" to url,
                "updatedAtMs" to 1_700_000_000_000L
            )
        )
        assertEquals(
            AppReleaseConfig(
                latestVersionCode = 2,
                latestVersionName = "1.2",
                minSupportedVersionCode = 1,
                forceUpdate = true,
                maintenanceMode = false,
                maintenanceMessage = "Upgrading",
                releaseNotes = listOf("First note", "Second note"),
                updateUrl = url,
                updatedAtMs = 1_700_000_000_000L
            ),
            config
        )
    }

    @Test
    fun fromFields_malformedTypesAndNegativeValues_fallBackSafelyWithoutThrowing() {
        val config = AppReleaseConfig.fromFields(
            exists = true,
            fields = mapOf(
                "latestVersionCode" to "not-a-number",
                "latestVersionName" to "   ",
                "minSupportedVersionCode" to -5L,
                "forceUpdate" to "true",
                "maintenanceMode" to 1,
                "maintenanceMessage" to 12345,
                "releaseNotes" to "not-a-list",
                "updateUrl" to "https://evil.example/fake.apk",
                "updatedAtMs" to "bad-timestamp"
            )
        )
        assertEquals(
            AppReleaseConfig(
                latestVersionCode = 1,
                latestVersionName = "1.0",
                minSupportedVersionCode = 1,
                forceUpdate = false,
                maintenanceMode = false,
                maintenanceMessage = "",
                releaseNotes = emptyList(),
                updateUrl = defaultUrl,
                updatedAtMs = 0L
            ),
            config
        )
    }

    @Test
    fun fromFields_clampsMaintenanceMessageAndReleaseNotes() {
        val longMsg = "M".repeat(400)
        val longNote = "N".repeat(200)
        val manyNotes = (1..15).map { if (it == 1) longNote else "Note $it" }

        val config = AppReleaseConfig.fromFields(
            exists = true,
            fields = mapOf(
                "maintenanceMessage" to longMsg,
                "releaseNotes" to manyNotes,
                "latestVersionCode" to 0L,
                "minSupportedVersionCode" to 0L,
                "updateUrl" to "http://github.com/Aditya11o/VaultLedger/releases/latest"
            )
        )!!
        assertEquals(300, config.maintenanceMessage.length)
        assertEquals(10, config.releaseNotes.size)
        assertEquals(140, config.releaseNotes.first().length)
        assertEquals(1, config.latestVersionCode)
        assertEquals(1, config.minSupportedVersionCode)
        assertEquals(defaultUrl, config.updateUrl)
    }
}
