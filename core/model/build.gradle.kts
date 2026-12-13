// 领域模型：KMP 纯 Kotlin（Android + iosArm64 + iosSimulatorArm64），放 @Serializable 数据类、枚举、城市目录，
// 以及主题方案文件的导入导出（ThemeSchemeCodec）。
// 不依赖 Compose；页面直接拿来当参数的扁平模型在根目录 compose_stability.conf 里登记为稳定。
plugins {
    alias(libs.plugins.trackr.kmp.library)
    alias(libs.plugins.kotlin.plugin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serialization.core)
            // 主题方案 JSON 的读写
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        getByName("androidHostTest").dependencies {
            implementation(kotlin("test-junit"))
        }
    }
}
