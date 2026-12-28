// :feature:weather：天气与生活指数（从参考项目 weather-api 移植）。
// 共用依赖由约定插件 trackr.kmp.feature 提供；网络与天气客户端在 :core:network。
plugins {
    alias(libs.plugins.trackr.kmp.feature)
}

kotlin {
    android {
        // Compose 资源（页面文案 + files/cities.json）在 Android 上走 Android 资源 / assets 打进 APK。
        androidResources.enable = true
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.compose.mp.components.resources)
            implementation(libs.compose.mp.ui.tooling.preview)
            implementation(libs.kotlinx.collections.immutable)
            implementation(project(":core:network"))
            // 顶部头图 Meteocons Lottie 动态图标（离线 JSON 资源，纯 Kotlin 渲染，无平台委托）
            implementation(libs.compottie)
        }
        commonTest.dependencies {
            // VehicleLimitRule 等数据类含 JsonElement 字段，测试构造默认参数时需要该类型可见
            implementation(libs.kotlinx.serialization.json)
        }
    }
}

compose.resources {
    packageOfResClass = "com.trackr.feature.weather.resources"
}
