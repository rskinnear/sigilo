plugins { kotlin("multiplatform") }

kotlin {
    jvmToolchain(21)
    jvm()
    js {
        browser()
        useEsModules()
        binaries.library()
    }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
