import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
}

// 엔진(GeckoView)과 도구 모음의 버전. 보안 업데이트는 이 숫자를 올려서 받아요.
val mozilla = "162.0.2"
val abi = providers.gradleProperty("abi").getOrElse("arm64-v8a")
val signing = rootProject.file("signing.properties").takeIf { it.exists() }?.let { f -> Properties().apply { f.inputStream().use(::load) } }

android {
    namespace = "com.timmnery.enso"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.timmnery.enso"
        minSdk = 26
        targetSdk = 36
        versionCode = 23
        versionName = "0.18"
        ndk { abiFilters += abi }
        androidResources { localeFilters += listOf("ko", "en") }
    }
    // 엔진의 묶음 파일(omni.ja)은 압축하지 않아요. 압축해 두면 앱을 켤 때와 탭 프로세스가 뜰 때마다 통째로 풀어야 해서 느려져요.
    androidResources { noCompress += "ja" }
    signingConfigs {
        if (signing != null) create("mine") {
            storeFile = rootProject.file(signing.getProperty("file"))
            storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias")
            keyPassword = signing.getProperty("password")
        }
    }
    // -Ppreview: 동기화를 잠근 맛보기 파일. 폰에서 PC로 보내는 쪽을 다 확인하기 전까지 써요.
    defaultConfig { buildConfigField("boolean", "PREVIEW", project.hasProperty("preview").toString()) }
    buildTypes {
        // TEST가 켜진 것만 시험 서버에 붙을 수 있어요. 폰에 까는 release는 꺼져 있어요.
        // 이름이 달라서, 쓰던 엔소를 건드리지 않고 폰에 따로 깔려요. check도 이 설정을 물려받아요.
        debug { buildConfigField("boolean", "TEST", "true"); applicationIdSuffix = ".check" }
        create("check") {
            initWith(getByName("debug")); isDebuggable = false; matchingFallbacks += "release"
            // -Pfast: 고치면서 자주 확인할 때는 축소를 건너뛰어요. 마지막에는 꼭 빼고 확인해요.
            val small = !project.hasProperty("fast"); isMinifyEnabled = small; isShrinkResources = small
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        release {
            buildConfigField("boolean", "TEST", "false")
            // 첫 실기기 시험에는 -Pfast로, 시험해 본 것과 똑같이 줄이지 않은 코드를 넣어요.
            val small = !project.hasProperty("fast"); isMinifyEnabled = small; isShrinkResources = small
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("mine")
        }
    }
    lint { checkReleaseBuilds = false }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    packaging { jniLibs.useLegacyPackaging = true; resources.excludes += listOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/**") }
}

dependencies {
    implementation(project(":core"))
    for (name in listOf(
        "browser-engine-gecko", "browser-state", "browser-session-storage", "browser-icons", "browser-storage-sync", "browser-errorpages",
        "concept-engine", "concept-toolbar", "ui-widgets", "concept-storage", "concept-sync", "concept-fetch",
        "feature-accounts", "feature-addons", "feature-app-links", "feature-contextmenu", "feature-downloads", "feature-intent",
        "feature-media", "feature-prompts", "feature-readerview", "feature-session", "feature-sitepermissions", "feature-tabs", "feature-webcompat", "feature-webnotifications",
        "lib-dataprotect", "lib-state",
        "service-firefox-accounts", "service-sync-logins", "service-sync-autofill", "support-appservices", "support-base", "support-ktx", "support-utils", "support-webextensions",
    )) implementation("org.mozilla.components:$name:$mozilla")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.work:work-runtime:2.12.0")
    // 접는 폰이 반쯤 접혔는지 알려 줘요.
    implementation("androidx.window:window:1.5.1")
    // 알림 서버와 이야기할 때만 써요.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // QR 읽기. 구글 서비스 없이 폰 안에서만 처리해요.
    implementation("androidx.camera:camera-camera2:1.5.1")
    implementation("androidx.camera:camera-lifecycle:1.5.1")
    implementation("androidx.camera:camera-view:1.5.1")
    implementation("com.google.zxing:core:3.5.3")
}

// 엔진 안에 이미 들어 있는 부품(glean-native)이 따로 또 들어오지 않게 해요.
configurations.configureEach {
    resolutionStrategy.capabilitiesResolution.withCapability("org.mozilla.telemetry:glean-native") {
        candidates.firstOrNull { "geckoview" in it.id.displayName }?.let { select(it) }
    }
}
