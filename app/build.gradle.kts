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
        versionCode = 1
        versionName = "1.0.0"
    }

    // 测试版与正式版并存：test flavor 包名加 .test 后缀、独立存档，
    // 启动时按 packageName 置 TestMode（资源无限 + 手动触发兽潮）
    flavorDimensions += "edition"
    productFlavors {
        create("formal") { dimension = "edition" }
        create("test") {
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
    // 美术升级 S1：Spine 官方 Android runtime（Canvas 直绘，不用 SpineView/libGDX 框架）。
    // 版本与编辑器导出 major.minor 强绑定，锁定 4.2；分发须持有 Spine Editor 许可证，
    // 购证前含 runtime 的包只本地验证不外发（docs/art_upgrade/S0_SPINE_COMPATIBILITY.md）。
    implementation("com.esotericsoftware.spine:spine-android:4.2.12")
    testImplementation("junit:junit:4.13.2")
}

// 测试 stdout（状态切换日志）打印到控制台
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
    }
}
