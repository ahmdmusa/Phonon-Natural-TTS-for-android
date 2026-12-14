plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val workspaceVersion = Regex("(?m)^version = \"([^\"]+)\"")
    .find(file("../../Cargo.toml").readText())!!.groupValues[1]

// The engine speaks through the same Kotlin wrapper apps copy, android/PhononTTS.kt, so it is
// compiled from there rather than kept as a second copy.
abstract class ShareWrapper : DefaultTask() {
    @get:InputFile abstract val source: RegularFileProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        source.get().asFile.copyTo(output.file("PhononTTS.kt").get().asFile, overwrite = true)
    }
}
val shareWrapper = tasks.register<ShareWrapper>("shareWrapper") { source.set(file("../PhononTTS.kt")) }
androidComponents.onVariants { it.sources.java?.addGeneratedSourceDirectory(shareWrapper, ShareWrapper::output) }

android {
    namespace = "ai.gradium.phonon.tts"
    compileSdk = 36
    defaultConfig {
        applicationId = "ai.gradium.phonon.tts"
        minSdk = 24
        targetSdk = 36
        versionCode = 4
        versionName = "0.8.7"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Only the phone ABI has a library: JNA ships 32-bit ones too, and an app that installs on
        // a 32-bit phone would crash the moment it loaded Phonon.
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    // Two builds of the same app: one carries the checkpoints in the APK, one downloads them once
    // on first setup. Same code, same manifest; only the assets differ.
    flavorDimensions += "models"
    productFlavors {
        create("embedded") {
            dimension = "models"
            versionNameSuffix = "-embedded"
        }
        create("download") {
            dimension = "models"
            versionNameSuffix = "-download"
        }
    }
    // What android/build.sh writes.
    sourceSets["main"].jniLibs.srcDir("../jniLibs")
    // What both engine apps share: the model folder and its import.
    sourceSets["main"].java.srcDir("../engine-common")
    buildTypes {
        release {
            isMinifyEnabled = true
            // So a release build installs for testing. Sign a published build with your own key.
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    // The checkpoints are already compressed containers; packing them again only costs the time
    // it takes to unpack them on the phone the first time they are used.
    androidResources {
        noCompress += listOf("gguf", "safetensors")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
