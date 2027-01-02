import java.util.Properties

plugins { id("com.android.application") }
android {
    namespace = "org.beebplayer.android"
    compileSdk = 37
    defaultConfig { applicationId = "org.beebplayer.android"; minSdk = 26; targetSdk = 36; resValue("string", "app_name", "Beeb"); versionCode = 7; versionName = "0.1.6"; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { buildConfig = true; resValues = true }
    val keyPath = providers.environmentVariable("BEEB_KEYSTORE_PATH").orNull
    // Opt in per checkout. Hosted builds always use a disposable Gradle signer.
    if (!providers.environmentVariable("CI").isPresent && !providers.environmentVariable("GITHUB_ACTIONS").isPresent) {
        val local = rootProject.file("local.properties")
        val properties = Properties()
        if (local.isFile) local.inputStream().use { properties.load(it) }
        properties.getProperty("beeb.debugKeyId")?.let { id ->
            require(id.matches(Regex("[a-z0-9_-][a-z0-9_.-]*/[a-z0-9_-][a-z0-9_.-]*")))
            val dir = File(System.getProperty("user.home"), ".android/beeb/$id")
            val password = File(dir, "password").readText().trim()
            val key = File(dir, "beeb-development.p12")
            require(key.isFile && password.isNotEmpty()) { "Restore the Beeb Preview signing identity from backup" }
            signingConfigs.getByName("debug") {
                storeFile = key
                storeType = "PKCS12"
                storePassword = password
                keyAlias = "beeb-development"
                keyPassword = password
            }
        }
    }
    signingConfigs {
        if (keyPath != null) create("localRelease") {
            storeFile = file(keyPath)
            storePassword = providers.environmentVariable("BEEB_KEYSTORE_PASSWORD").orNull
            keyAlias = providers.environmentVariable("BEEB_KEY_ALIAS").orElse("beeb").get()
            keyPassword = providers.environmentVariable("BEEB_KEYSTORE_PASSWORD").orNull
        }
    }
    buildTypes { debug { applicationIdSuffix = ".debug"; resValue("string", "app_name", "Beeb Preview") }; release { isMinifyEnabled = false; if (keyPath != null) signingConfig = signingConfigs.getByName("localRelease") } }
}
dependencies {
    implementation("androidx.tvprovider:tvprovider:1.1.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}
