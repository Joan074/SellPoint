import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.plugin.compose)
}

kotlin {
    android {
        namespace = "org.joan.project"
        compileSdk {
            version = release(37) { minorApiLevel = 1 }
        }
        minSdk = 24
        // Sin esto las fuentes y los iconos no llegan a la app de Android
        androidResources { enable = true }
    }

    jvm("desktop")
    jvmToolchain(17)

    sourceSets {
        getByName("commonMain") {
            dependencies {
                implementation(libs.koin.core)
                implementation(libs.koin.compose)

                implementation(project.dependencies.platform(libs.ktor.bom))
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.kotlinx.json)
                implementation(libs.ktor.client.logging)

                implementation(libs.kotlinx.serialization.json)
                implementation(libs.kotlinx.coroutines.core)

                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.resources)
                implementation(libs.compose.icons)

                // Image loading with Coil3
                implementation(libs.coil3.compose)

                // Date/time multiplatform
                implementation(libs.kotlinx.datetime)

                // Persistent settings
                implementation(libs.multiplatform.settings)

                implementation(project(":shared"))
            }
        }

        getByName("commonTest") {
            dependencies {
                implementation(kotlin("test"))
            }
        }

        getByName("desktopMain") {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)

                // Ktor CIO engine (desktop only)
                implementation(libs.ktor.client.cio)

                implementation(libs.logback)

                implementation(libs.openpdf)

                // Coil3 OkHttp network fetcher (JVM desktop)
                implementation(libs.coil3.network.okhttp)
            }
        }

        getByName("desktopTest") {
            dependencies {
                implementation(libs.compose.ui.test)
            }
        }

        getByName("androidMain") {
            dependencies {
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.core.ktx)

                // Ktor OkHttp engine (Android)
                implementation(libs.ktor.client.okhttp)

                // Coil3 OkHttp network fetcher (Android)
                implementation(libs.coil3.network.okhttp)

                // Koin Android
                implementation(libs.koin.android)
            }
        }
    }
}

compose.desktop {
    application {
        mainClass = "org.joan.project.MainKt"
        nativeDistributions {
            targetFormats(
                TargetFormat.Exe,
                TargetFormat.Dmg,
                TargetFormat.Msi,
                TargetFormat.Deb
            )
            packageName = "SellPointJoan"
            packageVersion = "1.0.0"
            windows {
                iconFile.set(project.file("src/desktopMain/resources/logo.ico"))
            }
        }
    }
}
