// Template ("runner") app. It is built ONCE by Gradle and embedded inside the converter app
// (app/src/main/assets/runner/runner.apk). The converter patches its binary manifest and assets.
// No AndroidX on purpose: AndroidX injects package-derived permissions into the manifest which
// would break the placeholder-based package rename.
plugins {
    id("com.android.application")
}

android {
    namespace = "com.loingr.runner"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.loingr.runner.template"      // == ApkAssembler.PLACEHOLDER_PACKAGE
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "LOINGR_VERSION_PLACEHOLDER"         // == ApkAssembler.PLACEHOLDER_VERSION
    }

    buildTypes {
        release {
            isMinifyEnabled = false      // keep res/mipmap-*/ic_launcher.png paths intact
            isShrinkResources = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}
