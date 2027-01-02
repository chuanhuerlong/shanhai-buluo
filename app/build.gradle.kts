import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.shanhai.tribe"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.shanhai.tribe"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "1.0.11"
    }

    // 测试版与正式版并存：test flavor 包名加 .test 后缀、独立存档，
    // 启动时按 packageName 置 TestMode（资源无限 + 手动触发兽潮）
    flavorDimensions += "edition"
    productFlavors {
        create("formal") { dimension = "edition" }
        create("beta") {
            dimension = "edition"
            applicationIdSuffix = ".test"
            resValue("string", "app_name", "山海部落测试版")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    testOptions {
        unitTests {
            // JVM 单测中 android.util.Log 等桩方法静默返回默认值
            isReturnDefaultValues = true
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.02.00"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // 美术升级 S9：免费动画路线（自研程序化骨骼+精灵切片+序列帧），无第三方动画 runtime 依赖，
    // 无许可证负担（docs/art_upgrade/S9_S13_FREE_ANIMATION_REPORT.md）。
    testImplementation("junit:junit:4.13.2")
}

// 测试 stdout（状态切换日志）打印到控制台
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
    }
}
