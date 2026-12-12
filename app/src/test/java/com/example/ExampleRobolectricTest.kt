package com.example

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches VaultLedger`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("VaultLedger", appName)
    }

    @Test
    fun `manifest declares required permissions optional camera feature and FileProvider`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val pkgInfo = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS or PackageManager.GET_CONFIGURATIONS
        )

        val permissions = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue("INTERNET permission missing", Manifest.permission.INTERNET in permissions)
        assertTrue("CAMERA permission missing", Manifest.permission.CAMERA in permissions)
        assertTrue("POST_NOTIFICATIONS permission missing", Manifest.permission.POST_NOTIFICATIONS in permissions)

        val cameraFeature = pkgInfo.reqFeatures?.firstOrNull { it.name == PackageManager.FEATURE_CAMERA }
        assertNotNull("Optional camera uses-feature missing", cameraFeature)
        assertEquals(
            "Camera feature must be optional (required=false)",
            0,
            cameraFeature!!.flags and android.content.pm.FeatureInfo.FLAG_REQUIRED
        )

        val expectedAuthority = "${context.packageName}.fileprovider"
        val fileProvider = pkgInfo.providers?.firstOrNull { it.authority == expectedAuthority }
        assertNotNull("FileProvider authority $expectedAuthority missing", fileProvider)
        assertEquals("androidx.core.content.FileProvider", fileProvider!!.name)
        assertFalse("FileProvider must not be exported", fileProvider.exported)
        assertTrue("FileProvider must grant URI permissions", fileProvider.grantUriPermissions)

        // Verify FileProvider URI resolution for cacheDir/receipts matches MainActivity.createTempReceiptUri
        val receiptsDir = File(context.cacheDir, "receipts").apply { mkdirs() }
        val testFile = File(receiptsDir, "receipt_test.jpg").apply { writeText("img") }
        val uri = FileProvider.getUriForFile(context, expectedAuthority, testFile)
        assertEquals("content", uri.scheme)
        assertEquals(expectedAuthority, uri.authority)
    }
}
