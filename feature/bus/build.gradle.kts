// :feature:bus：公交首页（重构计划 §2.2）。第 19 步起 ViewModel、页面、Koin 模块、entry 都在 commonMain（v3 公交首页），
// androidMain 不再放页面。共用依赖由约定插件 trackr.kmp.feature 提供。
plugins {
    alias(libs.plugins.trackr.kmp.feature)
}

kotlin {
    android {
        // Compose 资源（页面文案）在 Android 上走 Android 资源 / assets 打进 APK。
        androidResources.enable = true
    }

    sourceSets {
        commonMain.dependencies {
            // :core:designsystem 的图标（Res.drawable.*）
            implementation(libs.compose.mp.components.resources)
            // 公告分享二维码：纯 Kotlin 生成 PNG 字节，不需要 Canvas 矩阵绘制
            implementation(libs.qrcode.kotlin)
            // 公告多图：AsyncImage + 复用 Ktor HttpClient 的网络 fetcher
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
            // 城市图标有界 LRU 锁（commonMain 纯 Kotlin）
            implementation(libs.atomicfu)
        }
        androidMain.dependencies {
            // 公告尾部引导图是 GIF，Android 需要显式的动图解码器（API 28+ 用 AnimatedImageDecoder）
            implementation(libs.coil.gif)
            // 隔离对照演示：Landscapist 核心解码/内存缓存引擎，只被 playground 引用，不接生产城市图标链路
            implementation(libs.landscapist.core)
        }
    }
}

compose.resources {
    packageOfResClass = "com.trackr.feature.bus.resources"
}
