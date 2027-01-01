package com.trackr.feature.bus.citypicker

import com.skydoves.landscapist.core.model.ImageResult
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 隔离演示守卫：未经过规则白名单审计的地址绝不能触发 Landscapist 出网或解码 */
@RunWith(RobolectricTestRunner::class)
class LandscapistCityLogoDemoTest {

    @Test
    fun submitApprovedBytes_rejectsNonHttpsAndOversizedPayload() {
        assertThrows(IllegalArgumentException::class.java) {
            LandscapistCityLogoDemo.submitApprovedBytes("http://example.com/a.png", byteArrayOf(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            LandscapistCityLogoDemo.submitApprovedBytes(
                "https://example.com/a.png",
                ByteArray(1024 * 1024 + 1)
            )
        }
    }

    @Test
    fun load_rejectsNonApprovedUrlWithoutNetworkFetch() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) {
            LandscapistCityLogoDemo.load("http://example.com/a.png")
        }
        val result = LandscapistCityLogoDemo.load("https://example.com/unapproved.png").last()
        assertTrue(result is ImageResult.Failure)
        val failure = result as ImageResult.Failure
        val message = failure.message ?: failure.throwable?.message.orEmpty()
        assertTrue(message.contains("未经规则白名单审计"))
    }
}
