plugins {
    id("com.android.library")
}

android {
    namespace = "life.mosaic.tensorllm"
    compileSdk = 35
    defaultConfig { minSdk = 31 }
    // Share the BlueTTS worker with the standalone voice experiment.
    sourceSets.getByName("main").java.srcDir("../../poc/headset-audio/src/main/java")
    sourceSets.getByName("main").java.srcDir("../../poc/model-storage/src/main/java")
    sourceSets.getByName("main").assets.srcDir("../../scripts/voice_metadata")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.3")
}
