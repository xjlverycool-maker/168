package com.trackr.feature.weather

import com.trackr.core.data.repository.CachedCityCatalogRepository
import com.trackr.core.data.repository.CityCatalogRepository
import com.trackr.core.network.weather.CityCatalog
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class CityCatalogRepositoryTest {

    private val json = """
        [
          {"id":"076","name":"西安","pinyin":"XiAn","province":"陕西","lat":34.27,"lng":108.94,"hot":true},
          {"id":"027","name":"北京","pinyin":"BeiJing","province":"北京","lat":39.92,"lng":116.38}
        ]
    """.trimIndent()

    @Test
    fun parsesOnceAndCaches() = runTest {
        var reads = 0
        val repository = CachedCityCatalogRepository {
            reads++
            json
        }
        val first = repository.get()
        val second = repository.get()
        assertEquals(1, reads)
        assertSame(first, second)
        assertEquals(2, first.cities.size)
        assertEquals("西安", first.byId("076")?.name)
        assertEquals(listOf("北京"), first.search("bj").map { it.name })
    }

    @Test
    fun failedReadIsNotCachedAndCanBeRetried() = runTest {
        var reads = 0
        val repository = CachedCityCatalogRepository {
            reads++
            if (reads == 1) throw IllegalStateException("io") else json
        }
        assertFailsWith<IllegalStateException> { repository.get() }
        val catalog: CityCatalog = repository.get()
        assertEquals(2, reads)
        assertEquals(2, catalog.cities.size)
    }
}
