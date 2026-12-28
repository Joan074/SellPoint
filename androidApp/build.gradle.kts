// Solo empaqueta la app para Android: el código está en :composeApp
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "org.joan.project.android"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "org.joan.project"
        minSdk = 24
        // Desde el 35 Android dibuja la app bajo las barras del sistema: antes hay que adaptar las pantallas
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":composeApp"))
}
