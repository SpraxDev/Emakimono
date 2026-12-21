
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun signingProperty(name: String): String? = providers.gradleProperty(name).orNull

android {
    namespace = "dev.sprax.emakimono"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.sprax.emakimono"
        minSdk = 29
        targetSdk = 37
        versionCode = 3
        versionName = "1.0.0-rc.1"
    }

    signingConfigs {
        getByName("debug") {
            file("debug.keystore").takeIf { it.exists() }?.let { storeFile = it }
        }
        signingProperty("emakimonoStoreFile")?.let { releaseStore ->
            create("release") {
                storeFile = file(releaseStore)
                storePassword = signingProperty("emakimonoStorePassword")
                keyAlias = signingProperty("emakimonoKeyAlias")
                keyPassword = signingProperty("emakimonoKeyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    // Raises navigationevent above the BOM to 1.2.0, which fixes the crash on back swipe with an open menu (b/515890298)
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.sqlite.framework)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
