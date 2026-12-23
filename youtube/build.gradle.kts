import java.util.Properties

// Tab YouTube, chuyển từ app "Play Youtube EQ". Mọi tài nguyên có tiền tố yt_ để không đè lên tài nguyên cùng tên của :app.
plugins { id("com.android.library") }

val oauth = Properties().apply { rootProject.file("oauth.properties").takeIf { it.exists() }?.reader()?.use { load(it) } }

android {
    namespace = "com.nhaceq.app"
    compileSdk = 36
    resourcePrefix = "yt_"

    defaultConfig {
        minSdk = 23
        // Giờ máy sớm hơn ngày build thì chắc chắn sai (làm tròn theo ngày để không build lại vô ích)
        val day = 24L * 60 * 60 * 1000
        buildConfigField("long", "BUILD_DAY", "${System.currentTimeMillis() / day * day}L")
        buildConfigField("String", "OAUTH_CLIENT_ID", "\"${oauth.getProperty("clientId", "").trim()}\"")
        buildConfigField("String", "OAUTH_CLIENT_SECRET", "\"${oauth.getProperty("clientSecret", "").trim()}\"")
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        // Trang YouTube nằm trong Activity thường nên phải dùng thuộc tính tint của Android, không dùng của AppCompat
        disable += "UseAppTint"
        targetSdk = 28
    }
    testOptions {
        targetSdk = 28
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric cài bộ mã hoá của Android cho cả tiến trình, làm hỏng HTTPS của test Java thường
            it.setForkEvery(1)
            it.maxParallelForks = 2
            it.systemProperty("live", project.hasProperty("live")) // test gọi YouTube thật: -Plive
            it.testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; setExceptionFormat("full") }
        }
    }
}

dependencies {
    // YouTube thay đổi thường xuyên: khi app báo lỗi tải nhạc, nâng phiên bản này trước tiên.
    // https://github.com/TeamNewPipe/NewPipeExtractor/releases
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.2")
    // Bản "nio" là bắt buộc để NewPipeExtractor chạy trên Android cũ.
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Bộ mã hoá MP3 (LAME viết bằng Java), giấy phép LGPL
    implementation("de.sciss:jump3r:1.0.5")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.github.bumptech.glide:glide:4.16.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    testImplementation("javazoom:jlayer:1.0.1")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:core:1.6.1")
}