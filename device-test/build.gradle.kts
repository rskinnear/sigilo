plugins { id("com.android.application") }

android {
    namespace = "sigilo.devicetest"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig { minSdk = 30; targetSdk = 36 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
}
