// :feature:metro：地铁线网（城市选择、线路图、站点详情、站到站换乘）。
// 共用依赖由约定插件 trackr.kmp.feature 提供；地铁客户端在 :core:network。
plugins {
    alias(libs.plugins.trackr.kmp.feature)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:network"))
            implementation(libs.compose.mp.components.resources)
            // 地铁城市目录的城市标识（cityicon）
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
        }
    }
}
