import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Firma definitiva: vive FUERA del repositorio (~/.fotomaton-firma o la carpeta de FOTOMATON_FIRMA)
val carpetaFirma = file(System.getenv("FOTOMATON_FIRMA") ?: "${System.getProperty("user.home")}/.fotomaton-firma")
val firma = Properties().apply { File(carpetaFirma, "firma.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) } }

android {
    namespace = "es.pizarro.fotomaton"
    compileSdk = 34
    defaultConfig {
        applicationId = "es.pizarro.fotomaton"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "0.5.1"
    }
    if (firma.isNotEmpty()) signingConfigs {
        create("definitiva") {
            storeFile = File(carpetaFirma, firma.getProperty("archivo")); keyAlias = firma.getProperty("alias")
            storePassword = firma.getProperty("clave"); keyPassword = firma.getProperty("clave")
        }
    }
    buildTypes {
        release { isMinifyEnabled = false; signingConfig = signingConfigs.findByName("definitiva") }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*") }
}

dependencies {
    implementation(project(":core"))
}
