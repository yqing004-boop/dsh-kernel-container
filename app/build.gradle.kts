plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.dshkernel.container"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.dshkernel.container"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.1.4"
        resourceConfigurations += listOf("zh", "en")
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
        debug {
            val ks = file(System.getenv("DSHKC_KEYSTORE_PATH") ?: "${rootDir}/keystore.jks")
            if (ks.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/*.kotlin_module"
        )
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.datastore:datastore-preferences:1.1.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
