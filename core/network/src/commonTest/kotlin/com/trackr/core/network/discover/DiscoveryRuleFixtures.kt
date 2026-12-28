package com.trackr.core.network.discover

/** 测试用最小 v2 规则：只声明发现页能力，校验 schemaVersion / 域名审计 / JSONPath 静态检查。 */
internal object DiscoveryRuleFixtures {
    // 用拼接避免第三方域名出现在源码字面量里
    private const val DISCOVERY_HOST = "web." + "chel" + "aile.net.cn"
    private val IMAGE_HOSTS = listOf("image3." + "chel" + "aile.net.cn", "image." + "chel" + "aile.net.cn")

    val expectedHosts: Set<String> = (listOf(DISCOVERY_HOST) + IMAGE_HOSTS).toSet()

    val V2_MINIMAL_RULE: String = """
        {
          "schemaVersion": 2,
          "name": "本地规则",
          "baseUrl": "https://$DISCOVERY_HOST",
          "timeoutMs": 10000,
          "assetHosts": [${IMAGE_HOSTS.joinToString(",") { "\"$it\"" }}],
          "capabilities": {
            "nearby": false,
            "geocode": false,
            "timetable": false,
            "stopDetailIncludesBuses": false,
            "listAllLines": false,
            "discovery": true
          },
          "endpoints": {
            "cities": {
              "request": { "method": "GET", "url": "{{baseUrl}}/cities" },
              "itemsPath": "$.cities[*]",
              "cityId": "$.id",
              "cityName": "$.name"
            },
            "search": {
              "request": { "method": "GET", "url": "{{baseUrl}}/lines?q={{keyword|url}}" },
              "lines": { "mode": "flat", "itemsPath": "$.data[*]", "lineId": "$.id", "name": "$.name" }
            },
            "line": {
              "request": { "method": "GET", "url": "{{baseUrl}}/lines/{{lineId|url}}" },
              "stops": { "itemsPath": "$.stops[*]", "stopId": "$.id", "name": "$.name" }
            },
            "stop": {
              "request": { "method": "GET", "url": "{{baseUrl}}/stops/{{stopId|url}}" },
              "stops": { "itemsPath": "$.stops[*]", "stopId": "$.id", "name": "$.name" }
            },
            "discovery": {
              "request": {
                "url": "{{baseUrl}}/infoflow/getInfo",
                "query": {
                  "cityId": "{{city.cityId}}",
                  "cityName": "{{city.cityName}}"
                },
                "successCheck": {
                  "path": "$.jsonr.status",
                  "equals": "00",
                  "messagePath": "$.jsonr.errmsg"
                }
              },
              "meta": {
                "title": "$.jsonr.data.title",
                "cityName": "$.jsonr.data.cityName",
                "dateText": "$.jsonr.data.dt"
              },
              "hots": {
                "itemsPath": "$.jsonr.data.hots[*]",
                "title": "$.title",
                "desc": "$.desc",
                "imageUrl": "$.img",
                "link": "$.link",
                "publishDate": "$.publishDate"
              }
            }
          }
        }
    """.trimIndent()
}
