import java.util.Properties

plugins { id("com.android.application") }

// The key that signs the published versions is kept out of the project. Without it, the debug one is used.
val signing = Properties().apply {
    File(System.getenv("SIGILO_SIGNING") ?: "${System.getProperty("user.home")}/.config/sigilo/signing.properties")
        .takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "sigilo.keyboard"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        applicationId = "io.github.rskinnear.sigilo"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    if (!signing.isEmpty) signingConfigs.create("release") {
        storeFile = file(signing.getProperty("file"))
        storePassword = signing.getProperty("password")
        keyAlias = signing.getProperty("alias")
        keyPassword = signing.getProperty("password")
    }
    buildTypes.getByName("release") {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
    }
    sourceSets.getByName("main").assets.srcDir("../dictionaries")
    // By default the build adds a list of its parts that only Google can read.
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
}

dependencies { implementation(project(":engine")) }
