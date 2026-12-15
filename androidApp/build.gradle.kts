plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.sidpatchy.Starling"
    compileSdk = 37

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
        }
    }

    defaultConfig {
        applicationId = "com.sidpatchy.Starling"
        minSdk = 24
        targetSdk = 36
        versionCode = providers.gradleProperty("starlingVersionCode").get().toInt()
        versionName = providers.gradleProperty("starlingVersion").get()
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
}
