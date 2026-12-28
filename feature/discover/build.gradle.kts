// :feature:discover：原生 Compose「发现」一级页签（天气卡片 + 本地热点 + 微博热搜）。
// 共用依赖由约定插件 trackr.kmp.feature 提供；接口/仓库在 :core:network 与 :core:data。
plugins {
    alias(libs.plugins.trackr.kmp.feature)
}

kotlin {
    android {
        // Compose 资源（Hotspot 卡片背景图等）在 Android 上走 Android 资源 / assets 打进 APK。
        androidResources.enable = true
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.mp.components.resources)
            // 发现页配图：Coil 多平台，失败/加载占位在页面内处理
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
        }
    }
}

compose.resources {
    packageOfResClass = "com.trackr.feature.discover.resources"
}
