import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun properties(name: String) = Properties().apply { rootProject.file(name).takeIf { it.exists() }?.reader()?.use { load(it) } }

// Khoá ký bản phát hành. Mọi bản cập nhật phải ký cùng khoá này, mất khoá là không cập nhật được nữa.
val releaseKey = properties("keystore.properties")

android {
    namespace = "vn.autocar.headunit"
    compileSdk = 36

    defaultConfig {
        applicationId = "vn.autocar.headunit"
        minSdk = 23 // Android 6.0
        targetSdk = 28 // Cài trực tiếp bằng APK lên đầu Android 6, không phát hành qua Play
        versionCode = 2
        versionName = "1.1"
        buildConfigField("String", "UPDATE_REPO", "\"${properties("update.properties").getProperty("repo", "").trim()}\"")
    }

    buildFeatures { buildConfig = true }

    signingConfigs {
        if (!releaseKey.isEmpty) create("release") {
            storeFile = rootProject.file(releaseKey.getProperty("storeFile"))
            storePassword = releaseKey.getProperty("storePassword")
            keyAlias = releaseKey.getProperty("keyAlias")
            keyPassword = releaseKey.getProperty("storePassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Máy không có khoá phát hành thì ký bằng khoá debug để vẫn build thử được
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions { sourceCompatibility = JavaVersion.VERSION_1_8; targetCompatibility = JavaVersion.VERSION_1_8 }
    lint {
        disable += "ExpiredTargetSdkVersion"
        checkReleaseBuilds = false // Chạy riêng bằng lệnh gradlew lintDebug
    }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            // Robolectric cài bộ mã hoá của Android cho cả tiến trình, làm hỏng HTTPS của test Java thường
            it.setForkEvery(1)
            it.maxParallelForks = 2
            it.systemProperty("live", project.hasProperty("live")) // test gọi máy chủ thật: -Plive
            it.testLogging { events("passed", "failed", "skipped"); setExceptionFormat("full") }
        }
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8) } }

// Robolectric mang theo Conscrypt cho máy tính; bản Android trùng lớp và không nạp được trên JVM.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach { exclude("org.conscrypt", "conscrypt-android") }

dependencies {
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Android 6 chỉ có TLS 1.2, còn máy chủ chỉ đường OSRM bắt buộc TLS 1.3.
    implementation("org.conscrypt:conscrypt-android:2.5.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.16")
}