package com.example

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.security.AppPermissionsHelper
import com.example.security.QrLoginCodec
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PermissionsAndLogoutTest {

    @Test
    fun `startup permissions include camera and media images on android 13 plus`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val required = AppPermissionsHelper.requiredStartupPermissions()

        assertTrue(required.contains(Manifest.permission.CAMERA))
        assertTrue(required.contains(Manifest.permission.READ_MEDIA_IMAGES))
        assertFalse(required.contains(Manifest.permission.WRITE_EXTERNAL_STORAGE))
        // MediaStore save on API 29+ requires no legacy WRITE_EXTERNAL_STORAGE permission
        assertTrue(AppPermissionsHelper.hasLegacyWriteStoragePermission(context))
    }

    @Test
    fun `qr decoders handle malformed buffers and recycled bitmaps safely without crashing`() {
        // Invalid dimensions & rowStride < width must return null safely
        assertNull(QrLoginCodec.decodeQrFromLumaBytes(ByteArray(0), 0, 0, 0))
        assertNull(QrLoginCodec.decodeQrFromLumaBytes(ByteArray(16), rowStride = 2, width = 4, height = 4))

        // Truncated last-row padding (common on Android CameraX HALs) must not throw
        val truncatedLastRow = ByteArray(3 * 16 + 10)
        assertNull(QrLoginCodec.decodeQrFromLumaBytes(truncatedLastRow, rowStride = 16, width = 10, height = 4))

        // Recycled bitmap must return null safely
        val recycled = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        recycled.recycle()
        assertNull(QrLoginCodec.decodeQrFromBitmap(recycled))
    }

    @Test
    fun `android 14 partial media access satisfies media read permission check`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val shadowApp = org.robolectric.Shadows.shadowOf(app)

        assertFalse(AppPermissionsHelper.hasMediaReadPermission(app))

        shadowApp.grantPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        assertTrue(AppPermissionsHelper.hasMediaReadPermission(app))
    }
}
