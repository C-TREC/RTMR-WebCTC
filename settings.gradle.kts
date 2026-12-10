pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        maven("https://maven.architectury.dev/")
        maven("https://maven.minecraftforge.net/")
        mavenCentral()
        gradlePluginPortal()
    }

    plugins {
        val kotlinVersion = extra["kotlin.version"] as String

        kotlin("jvm") version kotlinVersion
        kotlin("multiplatform") version kotlinVersion
        kotlin("plugin.serialization") version kotlinVersion
        kotlin("plugin.js-plain-objects") version kotlinVersion

        id("architectury-plugin") version (extra["architectury_plugin_version"] as String)
        id("dev.architectury.loom") version (extra["loom_version"] as String)
        id("com.github.johnrengelman.shadow") version "8.1.1"
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }

    versionCatalogs {
        create("kotlinWrappers") {
            val wrappersVersion = "2026.4.4"
            from("org.jetbrains.kotlin-wrappers:kotlin-wrappers-catalog:$wrappersVersion")
        }
    }
}

rootProject.name = "WebCTC"
// shared models (Kotlin Multiplatform: JVM for the mod, JS for the web frontend)
include("common")
// web frontend (Kotlin/JS), served by the mod from assets/webctc/html
include("front")
// OpenAPI document generator (reads the router sources of :mc)
include("openapi-gen")
// Minecraft 1.20.1 mod, Architectury layout: mc = loader independent code, fabric / forge = loader entrypoints + jars
include("mc")
include("fabric")
include("forge")
