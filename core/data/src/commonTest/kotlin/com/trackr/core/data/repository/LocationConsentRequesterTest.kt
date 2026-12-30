package com.trackr.core.data.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class LocationConsentRequesterTest {

    @Test
    fun requestConsent_emitsToCollector() = runTest {
        val requester = MutableLocationConsentRequester()
        var received = 0
        val job = launch {
            requester.requests.collect { received++ }
        }
        requester.requestConsent()
        advanceUntilIdle()

        assertEquals(1, received)
        job.cancel()
    }

    @Test
    fun requestConsent_beforeCollect_stillDeliversBufferedSignal() = runTest {
        val requester = MutableLocationConsentRequester()
        requester.requestConsent()

        assertEquals(Unit, requester.requests.first())
    }

    @Test
    fun requestConsent_burstCollapsesToSinglePendingSignal() = runTest {
        val requester = MutableLocationConsentRequester()
        repeat(5) { requester.requestConsent() }

        var received = 0
        val job = launch {
            requester.requests.collect { received++ }
        }
        advanceUntilIdle()

        assertEquals(1, received, "快速重复点击只应弹出一次告知")
        job.cancel()
    }
}
