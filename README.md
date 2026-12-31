<div align="center">

<img src="androidApp/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="76" height="76" alt="追客 Logo" />

# 追客 · Trackr

<p align="center">
  <strong>本地优先的公交到站、地铁线网与天气出行助手</strong>
</p>

<p align="center">
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-E91E63?style=flat" alt="License" />
  </a>
  <a href="https://developer.android.com">
    <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?style=flat&logo=android&logoColor=white" alt="Android" />
  </a>
  <a href="https://kotlinlang.org">
    <img src="https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?style=flat&logo=kotlin&logoColor=white" alt="Kotlin" />
  </a>
  <a href="https://www.jetbrains.com/compose-multiplatform/">
    <img src="https://img.shields.io/badge/Compose%20Multiplatform-1.13.0-4285F4?style=flat&logo=jetpackcompose&logoColor=white" alt="Compose Multiplatform" />
  </a>
  <a href="https://m3.material.io/">
    <img src="https://img.shields.io/badge/Material%203%20Expressive-1.5.0-006874?style=flat" alt="Material 3 Expressive" />
  </a>
</p>

</div>

---

## 界面预览

| 公交首页 | 线路详情 | 在途车辆 | 站点详情 |
| :---: | :---: | :---: | :---: |
| <img src="screenshots/01_home_screen_light.png" width="210" alt="公交首页" /> | <img src="screenshots/02_line_detail_horizontal.png" width="210" alt="线路详情" /> | <img src="screenshots/04_fleet_radar_bus_list.png" width="210" alt="在途车辆" /> | <img src="screenshots/05_stop_detail_hub.png" width="210" alt="站点详情" /> |
| <img src="screenshots/06_search_screen.png" width="210" alt="搜索" /> | <img src="screenshots/09_more_screen_light.png" width="210" alt="我的" /> | <img src="screenshots/08_home_screen_dark.png" width="210" alt="深色首页" /> | <img src="screenshots/11_about_screen_light.png" width="210" alt="关于" /> |

> 截图由 Robolectric 在 JVM 上按 412 × 915 dp 渲染，不依赖真机；完整列表见 [截图物料库](screenshots/index.html)。

---

## 项目简介

追客（Trackr / BusOnRoad）是一款以 Android 为主、iOS 共用同一套 Compose Multiplatform 页面的出行助手。四个底部页签分别承载：

- **公交**：附近站点、收藏、追踪卡片与乘车码；
- **路线**：公交换乘规划、方案地图与预约提醒；
- **发现**：由本地规则 v2 驱动的城市信息流；
- **我的**：数据源规则、高德 Key、主题方案、提醒与关于。

应用基于 **Material Design 3 Expressive** 设计，采用 **MAD 分层架构 + Kotlin Multiplatform**：业务页面、状态与界面位于 `commonMain`，Android / iOS 平台能力经接口注入。**Trackr 引擎本身不内置、不提供任何实时公交数据**：使用前请在「我的 → 数据源」导入本地声明式 JSON 规则，或接入你自己部署的 Trackr 协议服务。

> 发布提示：Android 安装包不内置任何数据源和高德 Key；iOS 端请使用 Xcode 本地构建，详见 [iOS 启动工程](docs/ios.md)。

---

## 上游溯源

本项目源自并致敬上游开源项目：

- **上游仓库**：[5151561/Trackr](https://github.com/5151561/Trackr)
- **开源协议**：[MIT License](LICENSE)

本工作副本基于上游 MIT 协议独立维护与扩展，新增了本地规则 v2、发现信息流、天气、地铁线网、位置隐私与出网治理等能力；引擎本身不内置、不提供任何实时公交数据。完整 MIT 许可证原文可在 App「我的 → 关于」中查看。

---

## 核心能力

### 公交首页

- **附近站点**：按距离列出周边站点，直接展开多条线路的到站状态；悬浮「乘车码」按钮在列表滚动或离开顶部时平滑收起为 48 dp 图标，并为首屏状态文字动态让出空间。
- **收藏与分组**：线路、站点、换乘路线统一收藏，按上车站展示到站时间，支持排序、分组与自定义颜色。
- **追踪卡片**：显示下一班倒计时、剩余站数与结束入口，切换页面不丢状态。
- **城市切换**：首页标题切换城市，收藏与数据源按城市适配。

### 线路、站点与轨迹

- **线路详情**：横排 / 竖排走向条，标出站序、途经车辆与当前候车站；支持换向、分组时刻表、收藏与追踪。
- **轨迹路况画布**：基于 Canvas 的车辆轨迹与路况展示，支持拖动、双指缩放、回中，并随缩放分级显示站名。
- **站点详情与一起等**：多物理站台切换、地铁换乘标签、多条线路合并等车，支持确认上车与定时提醒。
- **到站前提醒**：单线路、一起等与多程路线均可创建定时提醒，到点自动开始追踪。

### 路线规划

- 输入起终点，优先走高德公交算路（Android SDK / iOS Web），按「最快 / 少换乘 / 少走路」标注方案。
- 支持预约出发时间、路线预约与批量实时到站；方案可存为收藏路线或直接开始追踪其中一程。
- 地图方案折线、起终点标记、定位蓝点与夜间样式同步主题；未配置地图 Key 时自动退化为本地站点搜索与本地换乘规划。

### 发现信息流

- 由规则 v2 的 `endpoints.discovery` 驱动，展示本地热点、演出展览、本地招聘、航空动态与轻松内容等卡片。
- 未配置发现能力时展示克制的规则扩展引导；定位查询受隐私门控保护，未授权时引导手动选点。
- 卡片统一 24 dp 外层圆角与 8 dp 同心内层圆角，图标全部使用 `TrackrIcons` 矢量图标。

### 天气与地铁线网

- **天气**：接入彩云天气与高德地点能力，展示实况、逐小时预报、7 日预报、三日对比、分钟级降水、预警以及限行 / 生活指数；头部接入 [Meteocons — Animated Weather Icons](https://github.com/basmilius/meteocons)（[官网](https://meteocons.com/)）Lottie 动效。
- **地铁线网**：以高德地铁静态数据（`webapi.amap.com/subway/data/*`）为主体，结合第三方地铁页明文接口补充城市码映射与站点提示，构建可离线浏览的拓扑线网；纯 Canvas 渲染线路、换乘站、线路色块与八方位站名避让，不依赖公交数据源或高德 Key。

### 我的与个性化

- **数据源管理**：本地规则多份导入与切换、令牌分隔存储、域名白名单二次确认。
- **高德三槽 Key**：Android 平台 Key、iOS 平台 Key 与 Web 服务 Key 分开保存，应用内即时生效。
- **主题方案导入导出**：自定义配色方案可导出备份，也可粘贴导入他人分享的方案；内置浅色 / 深色、配色风格与自定义颜色面板。
- **彩带动画与弹层**：庆祝彩带、对话框与底部弹层均遵循 `LocalAnimationEnabled` 与系统减弱动画设置。
- **长辈版**：单列大字号、64 dp 以上触控目标，系统字体放大 2 倍不截断。

---

## 数据源接入

Trackr 提供两种数据源模式，均不内置任何第三方实时数据：

1. **本地 JSON 规则（v1 / v2）**：在「我的 → 数据源 → 本地规则」导入 `.json` 文件或粘贴 JSON，由纯 Kotlin 规则引擎在客户端直接请求 HTTPS 接口并完成字段映射。
   - v1 规范见 [rule-schema-v1.md](docs/rule-schema-v1.md)；v2 扩展规范见 [rule-schema-v2.md](docs/rule-schema-v2.md)，脱敏示例见 [rule-schema-v2-example.json](docs/rule-schema-v2-example.json)。录制夹具与私有研究文档仅本地留存，不随公开仓库分发。
   - 安全护栏：仅 HTTPS、静态域名白名单、私网 / 回环地址拦截、导入前列出接收定位的域名二次确认、双层禁用重定向、响应体与 JSONPath 深度硬上限、令牌隔离。
2. **自建 Trackr 协议服务（v1）**：部署一个实现 [Trackr 数据源协议](docs/provider-api.md) 的 HTTPS 服务（HTTP + JSON，任意语言均可），填写服务地址与可选 `Authorization: Bearer` 令牌。

定位隐私与出网治理贯穿所有链路：真实坐标出网前必须经过 `LocationSanitizer` 与 `OutboundPrivacy` / `LocationPrivacyRepository` 门控；非本机明文 HTTP 由 `NoCleartextHttpPlugin` 拒绝；天气与位置请求必须命中 `WeatherOutboundHosts` 白名单；批量实时到站不携带用户坐标，也不写入远程缓存或日志。

---

## 架构与文档

| 文档 | 内容 |
| :--- | :--- |
| [rule-schema-v1.md](docs/rule-schema-v1.md) | 本地 JSON 规则规范与安全护栏 |
| [provider-api.md](docs/provider-api.md) | Trackr 标准数据源协议（v1） |
| [amap.md](docs/amap.md) | 高德 SDK 接入、生命周期与排障 |
| [ios.md](docs/ios.md) | iOS 启动工程与打包说明 |
| [testing.md](docs/testing.md) | 测试策略与常用命令 |
| [theming.md](docs/theming.md) | 多主题规范与设计令牌 |

v2 扩展规范与脱敏示例见 [rule-schema-v2.md](docs/rule-schema-v2.md) 与 [rule-schema-v2-example.json](docs/rule-schema-v2-example.json)。

---

## 工程结构

共 **24 个构建模块**（23 个 Gradle 子工程 + `build-logic` 约定插件）：

```text
:androidApp          Android 壳：Activity、追踪服务、通知、桌面微件、定位、厂商系统适配
:composeApp          根 Composable：主题、4 个页签、长辈版单栈、NavDisplay、Koin 装配；iosMain 为 iOS 宿主入口
:core:model          纯 Kotlin 领域模型
:core:domain         纯领域逻辑：到站规则、追踪状态机、几何投影、位置隐私策略
:core:designsystem   设计系统：颜色、字体、TrackrIcons、矢量图标与通用文案
:core:network        Ktor 客户端、规则引擎、数据源协议、公交数据源 / 地铁线网 / 高德 / 天气等接口实现
:core:data           仓库实现、追踪会话、缓存协调、位置隐私与城市数据
:core:database       Room 数据库与迁移 schema
:core:datastore      DataStore：设置、高德 Key、追踪会话
:core:navigation     Navigation 3 页面键与返回栈配置
:core:ui             跨 feature 共用组件：乘车码、授权弹窗、到站样式、动效开关
:core:testing        仓库 Fake 与测试支撑
:feature:bus         公交首页
:feature:search      搜索
:feature:stop        站点详情、一起等
:feature:line        线路详情、时刻表、轨迹画布
:feature:route       路线规划、路线详情、高德地图、预约出发
:feature:favorites   收藏编辑与分组排序
:feature:me          我的、数据源、高德 Key、主题方案、提醒、关于
:feature:weather     天气与分钟级降水
:feature:metro       地铁线网与城市列表
:feature:discover    发现信息流
:baselineprofile     Baseline Profile 生成器与 Macrobenchmark
build-logic          约定插件：Android 应用 / KMP 库 / KMP Feature 统一构建配置
iosApp/              Xcode 宿主（UIKit 薄壳）与 TrackrWidgets 扩展
```

约定：

- UI 单向数据流：`ViewModel` 暴露 `StateFlow<UiState>`，页面为无状态 `Screen(state, onEvent)`。
- feature 只依赖 `:core:*`，feature 之间不互相依赖；跨模块组件下沉到 `:core:ui` / `:core:designsystem`。
- `commonMain` 不出现 `java.*` / `android.*`；高德 Android SDK 仅出现在 `:feature:route` 的 `androidMain` 与 `:androidApp`。
- 改 Room 表必须升版本并补 `Migration` 与 schema；`remote_cache` 只存公开静态数据。

---

## 技术栈

| 模块 | 方案 |
| :--- | :--- |
| 语言 | Kotlin 2.5.0、Coroutines、Flow |
| UI | Jetpack Compose / Compose Multiplatform 1.13.0、Material 3 Expressive 1.5.0 |
| 导航 | Navigation 3 1.2.0（KMP 版，类型安全页面键、每页签独立返回栈） |
| 依赖注入 | Koin 4.2.2 |
| 网络 | Ktor 3.6.2（Android OkHttp / iOS Darwin）、Kotlinx Serialization |
| 本地存储 | Room 2.8.5、DataStore Preferences |
| 桌面微件 | Glance 1.2.0、WorkManager |
| 天气动效 | Compottie 2.4.0（Meteocons Lottie 离线资源） |
| 地图与算路 | Android：高德 3dmap + location + search；iOS：高德 Web 与原生 SDK |
| 设备兼容 | DeviceCompat 2.6（HyperOS / MIUI / ColorOS / OriginOS / HarmonyOS 识别） |
| 构建 | Gradle 9.8、AGP 9.5.0、Version Catalogs、约定插件 |
| 性能与测试 | Baseline Profile、Macrobenchmark、Compose 稳定性配置、JUnit 4、Robolectric、Turbine、Ktor MockEngine |

---

## 构建与运行

### 环境要求

- JDK 21
- Android Studio 最新稳定版（需支持 AGP 9.5）
- Android 8.0（API 26）及以上设备
- `compileSdk 37.2` / `targetSdk 36` / `minSdk 26`

### 常用命令

```bash
# 全量单元测试（验收标准，不需要真机）
./gradlew test

# 只跑某个模块 / 测试类
./gradlew :feature:bus:testAndroidHostTest --tests "com.trackr.feature.bus.home.BusHomeViewModelTest"

# 编译并安装 Debug
./gradlew :androidApp:assembleDebug
./gradlew :androidApp:installDebug

# 覆盖率报告
./gradlew jacocoTestReport
```

### 打包 Release

```bash
./gradlew :androidApp:assembleRelease
```

按 ABI 产出 `arm64-v8a` 与 `armeabi-v7a` 两个安装包（高德原生库仅支持 arm），应用内更新会按设备架构匹配。仓库已配置 GitHub Actions 工作流，发布 Release 时可自动在云端编译签名并上传 APK。

### 重新生成 README 截图

```bash
./gradlew :androidApp:testDebugUnitTest --tests "com.trackr.ui.ScreenshotGeneratorTest"
```

产物位于 `androidApp/build/screenshots/promo/`，复制到 `screenshots/` 即可；由 Robolectric native graphics 渲染，无需模拟器。

---

## 高德 Key 说明

路线规划与地点搜索依赖高德能力，Key 分槽存储、互不回落：

| Key 类型 | 用途 |
| :--- | :--- |
| Android 平台 Key | 地图渲染、输入提示、公交算路 SDK（绑定包名 + 签名 SHA-1） |
| iOS 平台 Key | iOS 地图与搜索（绑定 Bundle ID） |
| Web 服务 Key | REST 算路 / 地点兜底与天气位置反查 |

生效优先级：`App 内「我的 → 高德 Key」填写的 > local.properties / 环境变量注入 > 空`。两个平台都没有平台 Key 时，路线页仍可用本地站点搜索与当前数据源的本地换乘规划兜底，不初始化高德 SDK。构建时注入可在 `local.properties` 填写 `AMAP_ANDROID_KEY` / `AMAP_WEB_KEY`，或使用同名环境变量。

---

## iOS 开发

已提供复用 CMP 页面的 Xcode 宿主，打开 `iosApp/Trackr.xcodeproj` 的 Trackr scheme 即可构建。模拟器运行、存储说明、Key 配置与当前能力边界见 [iOS 启动工程](docs/ios.md)。

---

## 免责声明

本项目仅用于学习与技术交流。Trackr 引擎本身不内置、不提供任何实时公交数据，也不保证任何第三方接口的可用性与准确性。

本地 JSON 规则与自建服务均由使用者自行配置，请仅接入你有权访问的数据来源，遵守数据提供方的服务条款、接口频率限制与相关法律法规；因违规使用或依赖数据产生的任何责任与损失由使用者自行承担。定位相关请求默认受隐私门控保护，是否向规则声明的域名发送坐标以导入确认与用户授权为准。

---

## 许可证

本项目采用 [MIT License](LICENSE)。

Copyright (c) 2026 busonroad contributors

---

## 致敬

感谢上游原作者 [5151561](https://github.com/5151561) 及 [5151561/Trackr](https://github.com/5151561/Trackr) 的开源工作。
