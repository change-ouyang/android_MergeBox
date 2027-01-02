plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mergebox.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mergebox.app"
        minSdk = 24
        targetSdk = 34

        // 版本由 tools/next_version.py 按 major.minor.patch（每段 0-99）进位计算，
        // CI 通过 MERGEBOX_VERSION* 传入；本地构建兜底 1.0.0。
        // versionCode 与版本三段一一对应且严格递增，保证能覆盖安装。
        val envVersionCode = System.getenv("MERGEBOX_VERSION_CODE")?.toIntOrNull()
        val envVersionName = System.getenv("MERGEBOX_VERSION")?.takeIf { it.isNotBlank() }
        versionCode = envVersionCode ?: 10000
        versionName = envVersionName ?: "1.0.0"

        // 镜像源：第一位可以换成自建反代，后面是公共镜像
        buildConfigField(
            "String",
            "MIRRORS",
            // 自建 Worker 放第一位：内容与官方一致，且通过 IP 优选后速度最快
            "\"https://img.datelive.de5.net,https://pixiv.re,https://pixiv.cat\""
        )
    }

    // 必须是先建好 signingConfigs，后面的 buildTypes 才拿得到
    signingConfigs {
        // 固定 debug 签名（keystore 已入库）。
        // CI 每次都是干净 runner，用 AGP 默认的 ~/.android/debug.keystore 会当场重新
        // 随机生成，签名一变系统就拒绝覆盖安装（报“应用未安装 / 签名不一致”）。
        maybeCreate("debug").apply {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }

        create("release") {
            val ks = System.getenv("KEYSTORE_PATH")
            if (!ks.isNullOrBlank()) {
                storeFile = rootProject.file(ks)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (!System.getenv("KEYSTORE_PATH").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            // 与 release 同包名 com.mergebox.app，固定 debug 签名可直接覆盖安装
            signingConfig = signingConfigs.getByName("debug")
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
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.6.0")

    // 纯 JVM 单测，CI 里跟着 assembleDebug 一起跑，防坑回归
    testImplementation("junit:junit:4.13.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
}