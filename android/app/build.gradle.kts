import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "casa.panel"
    compileSdk = 34

    defaultConfig {
        applicationId = "casa.panel"
        minSdk = 29
        targetSdk = 34
        versionCode = 6
        versionName = "1.5"
    }

    // Tu firma, si creaste una con herramientas/crear-firma.sh (git la ignora). Sin ella se usa la de depuración de tu equipo.
    val firma = rootProject.file("firma/firma.properties")
    if (firma.exists()) {
        val p = Properties().apply { firma.inputStream().use(::load) }
        signingConfigs.getByName("debug") {
            storeFile = rootProject.file("firma/panel.jks")
            storePassword = p.getProperty("clave")
            keyAlias = "panel"
            keyPassword = p.getProperty("clave")
        }
    }
    buildTypes { release { signingConfig = signingConfigs.getByName("debug"); isMinifyEnabled = false } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false }
}
// Sin dependencias: solo Kotlin y la plataforma Android.
