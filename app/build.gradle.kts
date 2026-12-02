plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.dshweb.shell"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.dshweb.shell"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "0.4.3"
    }

    signingConfigs {
        create("release") {
            val path = System.getenv("DSHKC_KEYSTORE_PATH") ?: "${rootDir}/keystore.jks"
            val ks = file(path)
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("DSHKC_STORE_PASSWORD") ?: ""
                keyAlias = System.getenv("DSHKC_KEY_ALIAS") ?: "dshkc"
                keyPassword = System.getenv("DSHKC_KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources.excludes += setOf("/META-INF/*.kotlin_module")
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
}
