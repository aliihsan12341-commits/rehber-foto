import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Kept outside the repository: whoever holds this key can publish updates.
val signing = Properties().apply {
    val f = rootProject.file("../imza/imza.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "de.picsync.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "de.picsync.app.tr"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "0.6.4-tr"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file("../imza/rehber-foto.jks")
            storePassword = signing.getProperty("parola")
            keyAlias = "rehberfoto"
            keyPassword = signing.getProperty("parola")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // The test framework downloads into the home folder; its libraries fail on paths with special letters.
            val testHome = layout.buildDirectory.dir("test-home").get().asFile
            it.doFirst { testHome.mkdirs() }
            it.systemProperty("user.home", testHome.path)
            // On a Turkish system "WINDOWS" lowercases to "w\u0131ndows" and native test libraries are not found.
            it.systemProperty("user.language", "en")
            it.systemProperty("user.country", "US")
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(files("libs/bridge.aar"))

    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.core:core-ktx:1.16.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
}
