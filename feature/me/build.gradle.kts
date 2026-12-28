// :feature:me：我的（设置、定时提醒编辑、高德 Key、关于）（重构计划 §2.2）。第 25 步页面全部在 commonMain。
// 共用依赖由约定插件 trackr.kmp.feature 提供。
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
            // 设计系统的图标（com.trackr.core.designsystem.resources.Res）要用 vectorResource
            implementation(libs.compose.mp.components.resources)
            // 本地 JSON 规则静态校验与域名隐私审计（RuleValidator）
            implementation(project(":core:network"))
            // 返回手势动画预览：Coil 3 多平台渲染远程 GIF（ImageLoader 复用应用级单例）
            implementation(libs.coil.compose)
        }
    }
}

compose.resources {
    packageOfResClass = "com.trackr.feature.me.resources"
}
