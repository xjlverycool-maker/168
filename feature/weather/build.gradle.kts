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
            implementation(project(":core:network"))
        }
    }
}

compose.resources {
    packageOfResClass = "com.trackr.feature.weather.resources"
}
