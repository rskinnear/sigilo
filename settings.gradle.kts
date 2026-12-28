pluginManagement {
    repositories {
        google { content { includeGroupByRegex("com\\.android.*|com\\.google\\.(android|testing).*|androidx.*") } }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google { content { includeGroupByRegex("com\\.android.*|androidx.*") } }
        mavenCentral()
    }
}
rootProject.name = "sigilo"
include(":engine")
// The engine and the web demo can be built without Android's tools.
if (System.getenv("ANDROID_HOME") != null || file("local.properties").exists()) include(":android", ":device-test")
