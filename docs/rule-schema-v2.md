# Trackr 本地 JSON 规则扩展规范（Schema v2）

本文承接 [Trackr 本地 JSON 规则规范（Schema v1）](rule-schema-v1.md)。v2 在 v1 的请求模板、字段映射（`FieldRule`）、轻量 JSONPath 与响应预处理（`extract` / `decode`）之上，补充了发现页、轨迹折线、路况与到站时间兜底估算等声明式能力。规则解释器仍以纯 Kotlin 实现于 `:core:network` 的 `commonMain`，Android 与 iOS 共用同一套引擎，**不执行任何脚本或动态代码**。

完整脱敏示例见 [rule-schema-v2-example.json](rule-schema-v2-example.json)；示例中的域名、路径与字段值均为占位符，不含任何第三方接口凭据、签名盐或真实抓包数据。

---

## 1. 从 v1 升级到 v2

将顶层 `schemaVersion` 改为 `2` 即启用 v2 校验。v1 已定义的全部字段与安全护栏继续有效：仅 HTTPS、静态域名白名单、私网 / 回环地址拦截、导入前列出接收定位的域名二次确认、双层禁用重定向、规则 JSON ≤ 256 KB、响应体 ≤ 2 MB、JSONPath 深度 ≤ 16、令牌隔离（敏感值只写 `{{token}}`）。

v2 新增或扩展的顶层字段：

| 字段 | 类型 | 说明 |
| :--- | :--- | :--- |
| `schemaVersion` | number | 固定为 `2` |
| `assetHosts` | array\<string\> | 可选；规则引用的图片等静态资源域名白名单，必须为 HTTPS 静态字面量 |
| `defaultRequest.warmupUrl` | string | 可选；预热请求 URL，用于降低二次请求的冷启动耗时；同样受静态域名白名单与 HTTPS 约束 |
| `capabilities.discovery` | boolean | 是否启用发现页 |
| `capabilities.polyline` | boolean | 是否启用线路轨迹折线 |
| `capabilities.trafficSegments` | boolean | 是否启用分段路况着色 |

---

## 2. 端点一览（v2 扩展部分）

| 端点 | 说明 |
| :--- | :--- |
| `endpoints.discovery` | 发现页数据源。含 `request`、`meta` 及各内容区块映射（如 `hots`），字段均按 `FieldRule` 解析 |
| `endpoints.lines` | 列出城市全部线路，结构同 `search.lines` |
| `endpoints.line.polylineRequest` | 线路轨迹折线第二请求，独立映射 `polyline` 坐标串与 `trafficSegments` 路况段 |
| `endpoints.line.busesRequest` | 在 v1 双请求基础上扩展 `nextDepartureFromStart`、`trafficSegments`、`fallbackEstimate` |
| `endpoints.line.operatingState` / `statusDescription` | 从主响应或车辆响应读取运营状态与文字说明，枚举名同 v1：`RUNNING` / `WAITING` / `SUSPENDED` / `ENDED` / `NO_REALTIME` |

### 2.1 `polylineRequest`

```json
"polylineRequest": {
  "request": { "url": "{{baseUrl}}/lines/{{lineId|url}}/polyline" },
  "polyline": "$.data.points",
  "trafficSegments": "$.data.segments[*]"
}
```

| 字段 | 说明 |
| :--- | :--- |
| `request` | 请求模板，可用 `lineId`、`directionHint` 等 `line` 端点变量 |
| `polyline` | 轨迹点数组或编码串的 JSONPath / 字段规则 |
| `trafficSegments` | 路况段数组路径，每段含起止站序与等级，用于按站间区间着色 |

### 2.2 `busesRequest` 扩展字段

| 字段 | 说明 |
| :--- | :--- |
| `orderResolve` | `"direct"` / `"byStopId"` / `"byCoord"`；`byCoord` 按车辆经纬度沿站表折线投影推算 `order` 与区间进度 |
| `nextDepartureFromStart` | 起点预计发车时间字段；主请求 `line` 读不到到站预测时作为车辆站序兜底输入 |
| `operatingState` | 运营状态字段规则；支持 `valueMap` 将数字码转为枚举名 |
| `trafficSegments` | 车辆响应里的分段路况映射（`itemsPath`、`fromOrder`、`toOrder`、`color`） |
| `fallbackEstimate` | 服务端未给到站时间 / 距离时的本地估算参数，见下表 |
| `buses` | 车辆映射，结构同 v1 |

`fallbackEstimate` 字段：

| 字段 | 说明 |
| :--- | :--- |
| `segmentDistances` | 站间距离数组：`{ "itemsPath": "...", "value": "..." }`，必需 |
| `segmentSpeeds` | 可选；站间速度数组；省略时复用 `trafficSegments` 映射出的速度 |
| `distanceToNextStop` | 距下一站距离字段规则，用于计算未到站时的首段耗时 |
| `dwellSecondsPerStop` | 每站停靠秒数（非负整数） |

引擎不会在 Kotlin 代码中硬编码任何数据源字段名；全部映射来自规则 JSON。

### 2.3 `endpoints.discovery`

```json
"discovery": {
  "request": { "url": "{{baseUrl}}/discover?city={{city.adcode|url}}" },
  "meta": { "city": "$.data.city", "updatedAt": "$.data.updatedAt" },
  "hots": {
    "itemsPath": "$.data.hots[*]",
    "title": "$.title",
    "subtitle": "$.subtitle",
    "image": "$.imageUrl",
    "targetUrl": "$.link"
  }
}
```

发现页资源 URL 若不在 `baseUrl` 下，需将对应 HTTPS 域名列入顶层 `assetHosts` 白名单。

---

## 3. 规则检查

与 v1 一致，可使用录好的响应离线跑通请求与映射，不连真服务器：

```bash
./gradlew :core:network:ruleCheck \
  -Prule=docs/rule-schema-v2-example.json \
  -Pfixtures=fixtures.json \
  -Pcity=310100 \
  -Pkeyword=1路 \
  -PlineId=L1
```

不给 `-Pfixtures` 时所有请求回 404，仅输出请求形态与校验结果；报告同时写入 `core/network/build/reports/ruleCheck/report.txt`。录制响应清单格式见 [rule-schema-v1.md](rule-schema-v1.md) 第 6 节。

---

## 4. 代码位置

| 内容 | 位置 |
| :--- | :--- |
| Schema、校验器与解释器 | `core/network/src/commonMain/kotlin/com/trackr/core/network/provider/rule/` |
| 响应预处理与编解码 | `core/network/src/commonMain/kotlin/com/trackr/core/network/provider/rule/RuleCodec.kt` |
| 车辆站序兜底估算 | `core/network/src/commonMain/kotlin/com/trackr/core/network/provider/rule/SegmentEtaEstimator.kt` |
| 轨迹与站间路况映射 | `core/network/src/commonMain/kotlin/com/trackr/core/network/provider/rule/RuleFieldMapper.kt` |
| 发现页适配 | `core/network/src/commonMain/kotlin/com/trackr/core/network/discover/RuleAwareDiscoverApi.kt` |
| 规则检查任务 | `core/network/build.gradle.kts`、`core/network/src/androidHostTest/.../rule/RuleCheckRunner.kt` |
