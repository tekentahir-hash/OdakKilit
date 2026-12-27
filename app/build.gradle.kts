plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val build = (System.getenv("BUILD_NUMBER") ?: "1").toInt()
val keystore: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "com.odakkilit.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.odakkilit.app"
        minSdk = 26
        targetSdk = 36
        versionCode = build
        versionName = "1.0.$build"
    }
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = "odakkilit"
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }
    // web: siteden indirilen APK. play: Google Play sürümü. korumali: "Ayarları koruma" (erişilebilirlik) içeren sürüm.
    flavorDimensions += "dagitim"
    productFlavors {
        create("web") { dimension = "dagitim" }
        create("play") { dimension = "dagitim" }
        create("korumali") { dimension = "dagitim" }
    }
    sourceSets {
        getByName("play").java.srcDir("src/destek_yok/java")
        getByName("korumali").java.srcDir("src/destek_yok/java")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // Dil uygulama içinden seçildiği için Play bütün dilleri birlikte yüklemeli.
    bundle { language { enableSplit = false } }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    testImplementation("junit:junit:4.13.2")
}
