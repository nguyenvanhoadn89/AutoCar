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
        versionCode = 17
        versionName = "1.3.13"
        buildConfigField("String", "UPDATE_REPO", "\"${properties("update.properties").getProperty("repo", "").trim()}\"")
    }

    buildFeatures { buildConfig = true }
    // Giải nén thư viện gốc khi cài thay vì nạp thẳng từ APK, vì trình nạp của Android 6 trên đầu xe hay bị hãng sửa.
    packaging.jniLibs.useLegacyPackaging = true
    packaging.resources.excludes += listOf("META-INF/README.md", "META-INF/CHANGES", "META-INF/COPYRIGHT", "META-INF/DEPENDENCIES",
        "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")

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
            isMinifyEnabled = false // NewPipeExtractor chạy JavaScript qua Rhino, dùng reflection
            // Máy không có khoá phát hành thì ký bằng khoá debug để vẫn build thử được
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // Phải từ Java 14 trở lên thì công cụ của Android mới chuyển được các lớp record trong NewPipeExtractor
    compileOptions { isCoreLibraryDesugaringEnabled = true; sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint {
        disable += listOf("ExpiredTargetSdkVersion", "UseAppTint") // MainActivity không dùng AppCompat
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
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

// Robolectric mang theo Conscrypt cho máy tính; bản Android trùng lớp và không nạp được trên JVM.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach { exclude("org.conscrypt", "conscrypt-android") }

dependencies {
    implementation(project(":youtube"))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5") // mô-đun youtube cần
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Android 6 chỉ có TLS 1.2, còn máy chủ chỉ đường OSRM bắt buộc TLS 1.3.
    implementation("org.conscrypt:conscrypt-android:2.5.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.media3:media3-session:1.8.0")
}