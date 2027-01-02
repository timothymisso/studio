plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "it.studio2"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    defaultConfig {
        applicationId = "it.studio2"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
                targets += "studio_whisper"
            }
        }
        // QNN (Whisper locale) è distribuito solo per arm64-v8a.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            // R8: code shrinking + resource shrinking riducono dimensione APK e
            // tempo di avvio. Le regole di conservazione sono in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            // Le librerie QNN/ORT vengono caricate per percorso (dlopen): devono
            // essere estratte in nativeLibraryDir, come fa il packaging legacy.
            useLegacyPackaging = true
            // Il runtime QNN porta con sé decine di backend per tutti i SoC Qualcomm;
            // per Whisper locale su Snapdragon 8 Elite (HTP v79) servono solo questi.
            excludes += listOf(
                "lib/arm64-v8a/libQnnGpu.so",
                "lib/arm64-v8a/libQnnDsp*.so",
                "lib/arm64-v8a/libQnnHtpV68*.so",
                "lib/arm64-v8a/libQnnHtpV69*.so",
                "lib/arm64-v8a/libQnnHtpV73*.so",
                "lib/arm64-v8a/libQnnHtpV75*.so",
                "lib/arm64-v8a/libQnnHtpV81*.so",
                "lib/arm64-v8a/libQnnHtpV85*.so",
            )
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "/META-INF/DEPENDENCIES"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.documentfile)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Networking + serialization
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // PDF text extraction
    implementation("io.legere:pdfiumandroid:1.0.29")

    // Audio playback (gTTS mp3 a 1.2x)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.common)

    // Whisper locale sperimentale: ONNX Runtime + Qualcomm QNN (NPU) + FFT/mel
    implementation(libs.ortAndroid)
    implementation(libs.ortQnn)
    implementation(libs.qnnRuntime)
    implementation(libs.jtransforms)
    runtimeOnly(libs.jlargeArrays)
    runtimeOnly(libs.commonsMath3)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation("junit:junit:4.13.2")
    testImplementation(libs.mockwebserver)
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
