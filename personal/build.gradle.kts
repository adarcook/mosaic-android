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
        versionCode = 37
        versionName = "0.32-personal-voice"
        ndk { abiFilters += "arm64-v8a" }
        testInstrumentationRunner = "life.mosaic.tensorllm.MemoryAcceptance"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // Same pinned G5 dispatch prepared by the existing Tensor runtime script.
    sourceSets.getByName("main").jniLibs.srcDir("../poc/tensor-llm/src/main/jniLibs")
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
