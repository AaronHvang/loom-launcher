plugins {
    id("com.android.application")
}

android {
    namespace = "com.leslie.tvhome"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.leslie.tvhome"
        minSdk = 28
        targetSdk = 31
        versionCode = 10
        versionName = "1.0.0"
    }

    // standard declares itself a home screen. guard does not: TCL's package verifier refuses any
    // APK that declares HOME unless TCL signed it, so there Tigris is opened as an app and kept in
    // front by the home guard (Guard.kt).
    flavorDimensions += "home"
    productFlavors {
        create("standard") { dimension = "home" }
        create("guard") { dimension = "home" }
    }

    buildFeatures.buildConfig = true

    signingConfigs {
        if (System.getenv("TIGRIS_KEYSTORE") != null) {
            create("stable") {
                storeFile = file(System.getenv("TIGRIS_KEYSTORE"))
                storePassword = System.getenv("TIGRIS_STORE_PASSWORD")
                keyAlias = System.getenv("TIGRIS_KEY_ALIAS")
                keyPassword = System.getenv("TIGRIS_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("stable") ?: signingConfigs.getByName("debug")
            // 对外发布的 release APK 只暴露 XTune + Bolt IPTV 两个 Top Shelf 源。
            // 自家调试用 debug build 保留全部 8 个源。
            buildConfigField("boolean", "SHELF_PUBLISH_MODE", "true")
        }
        debug {
            buildConfigField("boolean", "SHELF_PUBLISH_MODE", "false")
        }
    }

    lint {
        // Sideloaded onto one TV, never published to Play.
        disable += "ExpiredTargetSdkVersion"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // android.jar stubs org.json in JVM unit tests. This jar is tests only.
    testImplementation("org.json:json:20240303")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.palette:palette:1.0.0")
    implementation("dev.mobile:dadb:2.0.0")
    // 峰米固件 MediaPlayer prepare 偶发卡死，开机动画改用 ExoPlayer（实测稳定）；
    // Apple TV 航拍屏保也走同一个播放器，只保留一条依赖（1.11.1 已含 1.5.1 的全部能力）。
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    /** @author aaronhuang — 2026-11-15 Bug fix：补 media3-exoplayer-hls 模块。
     *  Bolt IPTV 的 MPEG-TS 直播流 URL 被某些源误识别为 HLS（.m3u8 或带 .ts 分片），
     *  ExoPlayer DefaultMediaSourceFactory 反射加载 HlsMediaSource.Factory 时
     *  ClassNotFoundException → Activity 在 HomeActivity.startBoltStream 里崩溃重启，
     *  导致用户看到黑屏 + 图标全部消失（AppRepo 随 Activity 销毁重建，缓存清空）。 */
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    // The page a phone opens from the QR code (wallpapers, uploads).
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.zxing:core:3.5.3")
}
