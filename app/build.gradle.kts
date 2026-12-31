import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val uploadStoreFile = providers.environmentVariable("NATIVE_GALLERY_UPLOAD_KEYSTORE").orNull
val uploadStorePassword = providers.environmentVariable("NATIVE_GALLERY_UPLOAD_STORE_PASSWORD").orNull
val uploadKeyAlias = providers.environmentVariable("NATIVE_GALLERY_UPLOAD_KEY_ALIAS").orNull
val uploadKeyPassword = providers.environmentVariable("NATIVE_GALLERY_UPLOAD_KEY_PASSWORD").orNull
val uploadSigningValues = listOf(
    uploadStoreFile,
    uploadStorePassword,
    uploadKeyAlias,
    uploadKeyPassword
)
val uploadSigningProvided = uploadSigningValues.any { !it.isNullOrBlank() }
val uploadSigningConfigured = uploadSigningValues.all { !it.isNullOrBlank() }
val targetDeviceAbi = providers.gradleProperty("targetDeviceAbi").orNull

require(targetDeviceAbi == null || targetDeviceAbi in setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")) {
    "targetDeviceAbi must name a supported Android ABI."
}

require(!uploadSigningProvided || uploadSigningConfigured) {
    "Set all four NATIVE_GALLERY_UPLOAD_* variables, or leave all four unset for an unsigned release build."
}

android {
    namespace = "com.example.nativegallery"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.swailumzafar.nativegallery"
        minSdk = 26
        targetSdk = 36
        versionCode = 91
        versionName = "0.9.88"
        testInstrumentationRunner = when {
            providers.gradleProperty("galleryLaunchSmoke").orNull == "true" ->
                "com.example.nativegallery.ui.GalleryLaunchReleaseInstrumentation"
            providers.gradleProperty("videoEditorReleaseSmoke").orNull == "true" ->
                "com.example.nativegallery.ui.VideoEditorReleaseInstrumentation"
            else -> "androidx.test.runner.AndroidJUnitRunner"
        }
        targetDeviceAbi?.let { abi -> ndk { abiFilters += abi } }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (uploadSigningConfigured) {
            create("release") {
                storeFile = file(requireNotNull(uploadStoreFile))
                storePassword = requireNotNull(uploadStorePassword)
                keyAlias = requireNotNull(uploadKeyAlias)
                keyPassword = requireNotNull(uploadKeyPassword)
            }
        }
    }

    buildTypes {
        getByName("debug") {
            // Run instrumentation beside an installed optimized build, with separate data.
            if (providers.gradleProperty("galleryIsolatedDebug").orNull == "true") {
                applicationIdSuffix = ".uitest"
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (uploadSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("benchmark") {
            initWith(getByName("release"))
            // Installable over local builds, with production compilation and shrinking enabled.
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

// Run only after a successful local optimized installation. Building an APK,
// installing a debug build and running the test task never invoke this hook.
val galleryAdb = androidComponents.sdkComponents.adb
val compileGallery = rootProject.layout.projectDirectory.file("scripts/compile-gallery.sh")
tasks.matching { it.name == "installBenchmark" || it.name == "installRelease" }.configureEach {
    doLast {
        val adb = galleryAdb.get().asFile.absolutePath
        val command = compileGallery.asFile.readText().replace("\r\n", "\n")
        // adb inherits ANDROID_SERIAL. Never select an arbitrary connected device.
        val process = ProcessBuilder(adb, "shell", "sh", "-s").redirectErrorStream(true).start()
        process.outputStream.bufferedWriter().use { it.write(command) }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        logger.lifecycle(output.trim())
        check(process.waitFor() == 0) {
            "Photo Lane installed, but precompilation failed. With multiple devices set ANDROID_SERIAL."
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    // Activity 1.11+ is compiled against API 36; keep the latest API-35-compatible stable line.
    //noinspection GradleDependency
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    // Keep Lifecycle lint checks compatible with the project's AGP 8.7 / Compose 2024 toolchain.
    //noinspection GradleDependency
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    //noinspection GradleDependency
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.10.1")
    implementation("androidx.media3:media3-ui:1.10.1")
    implementation("androidx.media3:media3-transformer:1.10.1")
    implementation("androidx.media3:media3-effect:1.10.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.2@aar")
    implementation("org.opencv:opencv:4.12.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.window:window:1.5.1")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    //noinspection GradleDependency
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    // Compose's transitive Espresso 3.5 uses an InputManager API removed on newer Android.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.23.0")
}
