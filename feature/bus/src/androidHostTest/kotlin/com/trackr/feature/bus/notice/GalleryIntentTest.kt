/*
 * 「去相册查看」Intent 的行为锁：直达单图必须用 content:// + 读授权 + 新任务栈，
 * 并且拒绝 file:// 地址（Android 7+ FileUriExposedException 的来源）。
 */
package com.trackr.feature.bus.notice

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GalleryIntentTest {

    private val mediaUri = "content://media/external/images/media/42"

    @Test
    fun `MediaStore content Uri 生成带读授权的 ACTION_VIEW`() {
        val uri = parseGalleryContentUri(mediaUri)
        assertNotNull(uri)

        val intent = galleryItemIntent(uri!!)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(uri, intent.data)
        assertEquals("image/*", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `拒绝 file 协议与空白地址`() {
        assertNull(parseGalleryContentUri("file:///sdcard/Pictures/BusNotices/a.png"))
        assertNull(parseGalleryContentUri("/sdcard/Pictures/BusNotices/a.png"))
        assertNull(parseGalleryContentUri(""))
        assertNull(parseGalleryContentUri(null))
        assertEquals(
            ContentResolver.SCHEME_CONTENT,
            parseGalleryContentUri("$mediaUri?foo=bar")?.scheme
        )
    }

    @Test
    fun `降级相册 Category 与 image 兜底 Intent`() {
        val galleryApp = galleryAppIntent()
        assertEquals(Intent.ACTION_MAIN, galleryApp.action)
        assertEquals(Intent.CATEGORY_APP_GALLERY, galleryApp.categories?.single())
        assertTrue(galleryApp.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)

        val fallback = galleryImageFallbackIntent()
        assertEquals(Intent.ACTION_VIEW, fallback.action)
        assertEquals("image/*", fallback.type)
        assertTrue(fallback.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }
}
