import com.android.build.gradle.internal.api.BaseVariantOutputImpl

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val appVersionCode = 8
val appVersionName = "1.7"
val resolvedAppName = if (appVersionCode == 1) "WhisperPlay" else "WhisperPlay v$appVersionName"
val resolvedApkBaseName = if (appVersionCode == 1) "WhisperPlay" else "WhisperPlay-v$appVersionName"

android {
    namespace = "com.whisperplay.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.whisperplay.app"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        resValue("string", "app_name", resolvedAppName)

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    applicationVariants.all {
        val isRelease = buildType.name == "release"
        outputs.all {
            (this as BaseVariantOutputImpl).outputFileName = if (isRelease) {
                "$resolvedApkBaseName-release.apk"
            } else {
                "$resolvedApkBaseName.apk"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            pickFirsts += setOf("lib/**/libc++_shared.so")
        }
    }
}

dependencies {
    implementation(project(":core:audio"))
    implementation(project(":core:model"))
    implementation(project(":core:sensevoice"))
    implementation(project(":core:settings"))
    implementation(project(":core:subtitle"))
    implementation(project(":core:translator"))
    implementation(project(":core:whisper"))
    implementation(project(":core:worker"))
    implementation(project(":feature:library"))
    implementation(project(":feature:player"))
    implementation(files("../core/sensevoice/libs/sherpa-onnx-1.13.8.aar"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.android)
}
