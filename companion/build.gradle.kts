import org.jetbrains.kotlin.gradle.dsl.KotlinJvmOptions
import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
}

// Qonecta Unit Companion: la app del MÓVIL que habla con Qonecta Unit (coche).
// Fase 1: recibe la ruta del planificador del coche y la abre en Google Maps (Android Auto la proyecta).
android {
    compileSdk = 36
    namespace = "com.headqlink.unit.companion"

    defaultConfig {
        applicationId = "com.headqlink.unit.companion"
        minSdk = 26
        targetSdk = 35
        versionCode = 59
        versionName = "0.2.42"
        setProperty("archivesBaseName", "QonectaUnitCompanion_${versionName}")
    }

    signingConfigs {
        getByName("debug") {
            // La misma clave portátil que Qonecta Unit (firma/), para poder actualizar encima desde cualquier PC.
            val portable = rootProject.file("firma/debug.keystore")
            if (portable.exists()) {
                storeFile = portable
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    // Live logs to the developer's PC over Tailscale are a lab tool: the address lives in the
    // untracked local.properties (qonecta.labLogUrl) and only the debug and "lab" builds carry it.
    // The public release build has neither the address nor the switch.
    val labLogUrl = run {
        val f = rootProject.file("local.properties")
        if (!f.exists()) "" else Properties().apply { f.inputStream().use { load(it) } }
            .getProperty("qonecta.labLogUrl", "").trim()
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "LAB_LOG_URL", "\"$labLogUrl\"")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "LAB_LOG_URL", "\"\"")
        }
        create("lab") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
            buildConfigField("String", "LAB_LOG_URL", "\"$labLogUrl\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        (this as KotlinJvmOptions).jvmTarget = "11"
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation(project(":bridge"))
    implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8:1.9.0")
    implementation("androidx.annotation:annotation:1.7.1")
    implementation("androidx.core:core:1.12.0")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
}
