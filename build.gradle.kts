import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.1.21"
    kotlin("plugin.serialization") version "2.1.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21"
    id("org.jetbrains.compose") version "1.8.2"
}

group = "com.baimiao"
version = providers.gradleProperty("baimiao.version").get()

val appVersion = version.toString()

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("org.xerial:sqlite-jdbc:3.49.1.0")
    implementation("org.slf4j:slf4j-nop:2.0.17")

    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")

    implementation("net.java.dev.jna:jna:5.17.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.processResources {
    filesMatching("app.properties") {
        expand("version" to appVersion)
    }
}

tasks.test {
    useJUnit()
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = false
    }
}

compose.desktop {
    application {
        mainClass = "com.baimiao.desktop.MainKt"

        jvmArgs += listOf("-Dfile.encoding=UTF-8")

        // Keep serialization, JNA and optional TLS providers intact; jpackage still bundles a compact runtime.
        buildTypes.release {
            proguard {
                isEnabled = false
            }
        }

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Baimiao"
            packageVersion = appVersion
            // WiX MSI/EXE databases use code page 1252: installer metadata must stay ASCII.
            // The in-app UI and all user-facing copy remain Chinese.
            description = "Baimiao - a quiet, local-first comic reader for Windows"
            vendor = "Baimiao"
            copyright = "Copyright (c) 2026 Baimiao contributors. Personal local reading only."
            licenseFile.set(project.file("LICENSE"))

            modules(
                "java.sql",
                "java.naming",
                "java.logging",
                "java.prefs",
                "java.desktop",
                "jdk.unsupported",
                "jdk.crypto.ec",
            )

            windows {
                menuGroup = "Baimiao"
                shortcut = true
                perUserInstall = true
                dirChooser = true
                upgradeUuid = "3d7d6b2f-8e8e-4d7e-9c6e-5a6b7c8d9e0f"
                // The .ico is supplied when present in src/main/resources.
                val ico = project.file("src/main/resources/icon.ico")
                if (ico.exists()) {
                    iconFile.set(ico)
                }
            }
        }
    }
}
