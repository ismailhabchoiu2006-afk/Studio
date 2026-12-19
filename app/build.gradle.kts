plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.loingr.studio"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.loingr.studio"
        minSdk = 29                       // MediaStore.Downloads without storage permission
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    androidResources { noCompress += "apk" }
    packaging { resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES") }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // APK signing (v1 + v2) and verification, runs fully offline on the phone.
    // Fallback if JitPack is unavailable: com.android.tools.build:apksig:8.5.2 (same API).
    implementation("com.github.MuntashirAkon:apksig-android:4.4.0")
}

// ---- Build the :runner template and ship it inside this app as assets/runner/runner.apk ----------
abstract class CopyRunnerTask : DefaultTask() {
    @get:InputDirectory
    abstract val runnerApkDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val src = runnerApkDir.get().asFile.listFiles { f -> f.name.endsWith(".apk") }?.firstOrNull()
            ?: throw GradleException("Runner APK not found in ${runnerApkDir.get().asFile}")
        val dst = File(outputDir.get().asFile, "runner").apply { mkdirs() }
        src.copyTo(File(dst, "runner.apk"), overwrite = true)
    }
}

val copyRunner = tasks.register<CopyRunnerTask>("copyRunnerApk") {
    dependsOn(":runner:assembleRelease")
    runnerApkDir.set(rootProject.layout.projectDirectory.dir("runner/build/outputs/apk/release"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyRunner, CopyRunnerTask::outputDir)
    }
}
