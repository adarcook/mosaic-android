plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "life.mosaic.personal"
    compileSdk = 35
    defaultConfig {
        applicationId = "life.mosaic.tensorllm"
        minSdk = 31
        targetSdk = 35
        versionCode = 36
        versionName = "0.31-personal-memory"
        ndk { abiFilters += "arm64-v8a" }
        testInstrumentationRunner = "life.mosaic.tensorllm.MemoryAcceptance"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.keepDebugSymbols += "**/libLiteRtDispatch_GoogleTensor.so"
    }
}

dependencies {
    implementation(project(":feature:memory"))
    implementation(project(":feature:voice"))
    androidTestImplementation(project(":core:database"))
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
}
