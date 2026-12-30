package com.trackr.core.network.provider.rule

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 规则 v2 可选换乘算路 / 批量实时到站端点的静态校验、向后兼容与隐私审计。
 *
 * 全部使用 RFC 2606 保留域名，不引用任何真实第三方接口地址或密钥参数。
 */
class TransferEndpointValidationTest {

    private val baseEndpoints = buildJsonObject {
        put("cities", buildJsonObject {
            put("request", buildJsonObject { put("url", "https://rules.example.test/cities") })
            put("itemsPath", "$.cities[*]")
            put("cityId", "$.id")
            put("cityName", "$.name")
        })
        put("search", buildJsonObject {
            put("request", buildJsonObject { put("url", "https://rules.example.test/lines?q={{keyword|url}}") })
            put("lines", buildJsonObject {
                put("mode", "flat")
                put("itemsPath", "$.data[*]")
                put("lineId", "$.id")
                put("name", "$.name")
            })
        })
        put("line", buildJsonObject {
            put("request", buildJsonObject { put("url", "https://rules.example.test/lines/{{lineId|url}}") })
            put("stops", buildJsonObject {
                put("itemsPath", "$.stops[*]")
                put("stopId", "$.id")
                put("name", "$.name")
            })
        })
        put("stop", buildJsonObject {
            put("request", buildJsonObject { put("url", "https://rules.example.test/stops/{{stopId|url}}") })
            put("stops", buildJsonObject {
                put("itemsPath", "$.stops[*]")
                put("stopId", "$.id")
                put("name", "$.name")
            })
        })
    }

    private val transferEndpoint = buildJsonObject {
        put("request", buildJsonObject {
            put("url", "https://transfer.example.test/plan")
            put("query", buildJsonObject {
                put("originLat", "{{originLat}}")
                put("originLng", "{{originLng}}")
                put("destLat", "{{destLat}}")
                put("destLng", "{{destLng}}")
                put("departureTimeMillis", "{{departureTimeMillis}}")
                put("isScheduled", "{{isScheduled}}")
                put("strategyCode", "{{strategyCode}}")
            })
            // 复用既有 extract / decode 管线，不引入新 DSL
            put("response", kotlinx.serialization.json.buildJsonArray {
                add(buildJsonObject {
                    put("extract", buildJsonObject { put("after", "**YGKJ"); put("beforeLast", "YGKJ##") })
                })
            })
        })
        put("schemesPath", "$.schemes[*]")
        put("schemeId", "$.schemeId")
        put("durationSeconds", "$.duration")
        put("walkingMeters", "$.walkDistance")
        put("transferCount", "$.transferCount")
        put("costText", "$.priceDesc")
        put("tagsPath", "$.tags[*]")
        put("segmentsPath", "$.segments[*]")
        put("segment", buildJsonObject {
            put("type", buildJsonObject {
                put("path", "$.type")
                put("valueMap", buildJsonObject { put("0", "WALK"); put("1", "BUS"); put("2", "SUBWAY") })
            })
            put("lineId", "$.lineId")
            put("boardingStopId", "$.startStnId")
            put("candidateLinesPath", "$.sameDirectionLines[*]")
        })
    }

    private val batchRealtimeEndpoint = buildJsonObject {
        put("request", buildJsonObject {
            put("url", "https://realtime.example.test/batch")
            put("query", buildJsonObject {
                put("scene", "{{scene}}")
                put("lineStnPairs", "{{lineStnPairs}}")
            })
        })
        put("itemsPath", "$.realInfos[*]")
        put("lineId", "$.lineId")
        put("stopId", "$.stnId")
        put("busesPath", "$.buses[*]")
        put("etaSeconds", buildJsonObject { put("path", "$.travelTime"); put("default", -1) })
        put("distanceStops", buildJsonObject { put("path", "$.orderDiff"); put("default", -1) })
        put("isArrived", buildJsonObject { put("path", "$.state"); put("equals", "1") })
    }

    private fun ruleJson(
        schemaVersion: Int = 2,
        includeTransfer: Boolean = true,
        includeBatchRealtime: Boolean = true,
        declareTransferCapability: Boolean? = null,
        declareBatchCapability: Boolean? = null,
        transferOverride: JsonObject = transferEndpoint,
        batchOverride: JsonObject = batchRealtimeEndpoint
    ): String {
        val capabilities = buildJsonObject {
            if (declareTransferCapability != null) put("transfer", declareTransferCapability)
            if (declareBatchCapability != null) put("batchRealtime", declareBatchCapability)
        }
        val endpoints = buildJsonObject {
            for ((k, v) in baseEndpoints.entries) put(k, v)
            if (includeTransfer) put("transfer", transferOverride)
            if (includeBatchRealtime) put("batchRealtime", batchOverride)
        }
        return buildJsonObject {
            put("schemaVersion", schemaVersion)
            put("name", "换乘契约测试规则")
            put("baseUrl", "https://rules.example.test")
            put("capabilities", capabilities)
            put("endpoints", endpoints)
        }.toString()
    }

    @Test
    fun v2TransferAndBatchRealtime_validates_andAuditsLocationHost() {
        val valid = assertIs<RuleValidationResult.Valid>(
            RuleValidator.inspect(ruleJson(declareTransferCapability = true, declareBatchCapability = true))
        )
        val inspection = valid.inspection
        assertTrue(inspection.capabilities.transfer)
        assertTrue(inspection.capabilities.batchRealtime)
        assertTrue(inspection.hasLocationHosts)

        val transferHost = inspection.hosts.first { it.host == "transfer.example.test" }
        assertTrue("transfer" in transferHost.endpoints)
        assertTrue(transferHost.receivesLocation, "起终点坐标属于用户位置，transfer 域名必须标记为接收位置")

        val realtimeHost = inspection.hosts.first { it.host == "realtime.example.test" }
        assertTrue("batchRealtime" in realtimeHost.endpoints)
        assertFalse(realtimeHost.receivesLocation, "批量实时到站端点不得携带用户坐标")
    }

    @Test
    fun schemaV1WithTransferEndpoint_isRejected() {
        val invalid = assertIs<RuleValidationResult.Invalid>(RuleValidator.inspect(ruleJson(schemaVersion = 1)))
        assertTrue(
            invalid.errors.any { it.contains("endpoints.transfer / endpoints.batchRealtime 需要 schemaVersion 2") },
            invalid.errors.toString()
        )
    }

    @Test
    fun declaredTransferCapability_withoutEndpoint_isRejected() {
        val invalid = assertIs<RuleValidationResult.Invalid>(
            RuleValidator.inspect(ruleJson(includeTransfer = false, declareTransferCapability = true))
        )
        assertTrue(
            invalid.errors.any { it.contains("capabilities.transfer 声明为 true，但未配置 endpoints.transfer") },
            invalid.errors.toString()
        )
    }

    @Test
    fun declaredBatchRealtimeCapability_withoutEndpoint_isRejected() {
        val invalid = assertIs<RuleValidationResult.Invalid>(
            RuleValidator.inspect(ruleJson(includeBatchRealtime = false, declareBatchCapability = true))
        )
        assertTrue(
            invalid.errors.any { it.contains("capabilities.batchRealtime 声明为 true，但未配置 endpoints.batchRealtime") },
            invalid.errors.toString()
        )
    }

    @Test
    fun transferEndpointWithHttpUrl_isRejectedByHttpsGuard() {
        val httpTransfer = buildJsonObject {
            for ((k, v) in transferEndpoint.entries) {
                if (k == "request") {
                    put("request", buildJsonObject {
                        for ((rk, rv) in (v as JsonObject).entries) {
                            if (rk == "url") put("url", "http://transfer.example.test/plan") else put(rk, rv)
                        }
                    })
                } else put(k, v)
            }
        }
        val invalid = assertIs<RuleValidationResult.Invalid>(
            RuleValidator.inspect(ruleJson(transferOverride = httpTransfer))
        )
        assertTrue(
            invalid.errors.any { it.contains("endpoints.transfer.request.url") && it.contains("https://") },
            invalid.errors.toString()
        )
    }

    @Test
    fun invalidTransferJsonPath_isRejectedWithFieldLocation() {
        val badPath = buildJsonObject {
            for ((k, v) in transferEndpoint.entries) {
                if (k == "schemesPath") put("schemesPath", "schemes[*]") else put(k, v)
            }
        }
        val invalid = assertIs<RuleValidationResult.Invalid>(
            RuleValidator.inspect(ruleJson(transferOverride = badPath))
        )
        assertTrue(
            invalid.errors.any { it.contains("endpoints.transfer.schemesPath") && it.contains("必须以 $ 开头") },
            invalid.errors.toString()
        )
    }

    @Test
    fun batchRealtimeCarryingOriginCoords_isFlaggedInPrivacyAudit() {
        val coordLeak = buildJsonObject {
            for ((k, v) in batchRealtimeEndpoint.entries) {
                if (k == "request") {
                    put("request", buildJsonObject {
                        for ((rk, rv) in (v as JsonObject).entries) {
                            if (rk == "query") {
                                put("query", buildJsonObject {
                                    for ((qk, qv) in (rv as JsonObject).entries) put(qk, qv)
                                    put("originLat", "{{originLat}}")
                                })
                            } else put(rk, rv)
                        }
                    })
                } else put(k, v)
            }
        }
        val valid = assertIs<RuleValidationResult.Valid>(
            RuleValidator.inspect(ruleJson(batchOverride = coordLeak))
        )
        val host = valid.inspection.hosts.first { it.host == "realtime.example.test" }
        assertTrue(host.receivesLocation, "任何携带坐标的端点都必须被隐私审计标记")
    }

    @Test
    fun v2WithoutTransferEndpoints_preservesBackwardCompatibility() {
        val valid = assertIs<RuleValidationResult.Valid>(
            RuleValidator.inspect(ruleJson(includeTransfer = false, includeBatchRealtime = false))
        )
        assertFalse(valid.inspection.capabilities.transfer)
        assertFalse(valid.inspection.capabilities.batchRealtime)
        assertEquals(1, valid.inspection.hosts.filter { it.host == "rules.example.test" }.size)
    }

}
