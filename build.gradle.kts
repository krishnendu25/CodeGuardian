/**
 * Code Guardian - Android Studio Plugin
 * Author: Krishnendu Manna
 */
plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.0.20"
    id("org.jetbrains.intellij.platform") version "2.5.0"
}

group = "dev.guardian"
version = "1.0.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // Build against the platform that matches your Android Studio.
        // Android Studio "Quail" 2026.1.x is IntelliJ platform branch 261,
        // so we develop against IntelliJ IDEA Community 2024.2.
        intellijIdeaCommunity("2024.2")
        bundledPlugin("Git4Idea")
    }
    // Bundled into the plugin ZIP; used by the AI review agent for JSON.
    implementation("com.google.code.gson:gson:2.11.0")
}

intellijPlatform {
    pluginConfiguration {
        version = project.version.toString()
        ideaVersion {
            // Your AS is build 261.23567.x — this range covers it.
            sinceBuild = "242"
            untilBuild = "261.*"
        }
    }
}

kotlin {
    jvmToolchain(17)
}
