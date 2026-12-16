import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.com.techfix.displaytest"
    // Atualize compileSdk/targetSdk para a versão estável exigida pela Google Play no momento da publicação.
    compileSdk = 36

    defaultConfig {
        applicationId = "br.com.techfix.displaytest"
        minSdk = 26
        targetSdk = 36
        versionCode = 7
        versionName = "1.6"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Assinatura de debug: permite instalar o APK direto (Bluetooth/cabo).
            // Para a Google Play, configure sua própria chave de upload.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            // Remove verificações de nulo geradas pelo Kotlin (menos código no APK).
            freeCompilerArgs.addAll("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions")
        }
    }
    // Remove arquivos de metadados do Kotlin que o app não usa.
    packaging {
        resources {
            excludes += setOf("kotlin/**", "kotlin-tooling-metadata.json", "DebugProbesKt.bin", "META-INF/*.version", "META-INF/*.kotlin_module")
        }
    }
    lint { checkReleaseBuilds = false }
}

// Sem bibliotecas de terceiros (nem AndroidX).
