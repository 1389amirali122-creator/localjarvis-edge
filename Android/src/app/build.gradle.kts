/*
 * Copyright 2025 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.application)
  // Note: set apply to true to enable google-services (requires google-services.json).
  alias(libs.plugins.google.services) apply false
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.protobuf)
  alias(libs.plugins.hilt.application)
  alias(libs.plugins.oss.licenses)
  alias(libs.plugins.ksp)
}

android {
  lint { abortOnError = false; checkReleaseBuilds = false }
  namespace = "com.google.ai.edge.gallery"
  compileSdk { this.version = release(37) { minorApiLevel = 1 } }

  defaultConfig {
    ndk { abiFilters += "arm64-v8a" }
    // LocalJarvis: renamed application id from the upstream Edge Gallery package.
    applicationId = "com.localjarvis"
    minSdk = 31
    targetSdk = 37
    versionCode = 60
    versionName = "1.0.0-jarvis"

    // Needed for HuggingFace auth workflows.
    // Use the scheme of the "Redirect URLs" in HuggingFace app.
    manifestPlaceholders["appAuthRedirectScheme"] =
        "REPLACE_WITH_YOUR_REDIRECT_SCHEME_IN_HUGGINGFACE_APP"
    manifestPlaceholders["applicationName"] = "com.google.ai.edge.gallery.GalleryApplication"
    manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher"

    buildConfigField("String", "FEEDBACK_API_KEY", "\"\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    // LocalJarvis: native build flags for llama.cpp JNI bridge. These are only consumed when
    // the matching `android.externalNativeBuild.cmake.path` is set below, which in turn only
    // happens when `src/main/cpp/CMakeLists.txt` exists. This keeps the upstream .litertlm-only
    // build working untouched when the cpp folder is absent.
    externalNativeBuild {
      cmake {
        arguments += listOf("-DANDROID_STL=c++_shared")
        cFlags += "-DLOCALJARVIS_LLAMA=1"
        cppFlags += "-DLOCALJARVIS_LLAMA=1"
        // Build only the arm64-v8a ABI to match the prebuilt .so files.
        abiFilters += "arm64-v8a"
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("debug")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  packaging {
    jniLibs {
      pickFirsts.add("**/liblitertlm_jni.so")
      // LocalJarvis: Vosk, NDK-built llama.cpp and prebuilt .so files may each ship their own
      // copy of libc++_shared.so. Pick any one of them at packaging time to avoid duplicate
      // .so collisions during APK assembly.
      pickFirsts.add("**/libc++_shared.so")
    }
  }

  // LocalJarvis: only wire up the CMake native build when the llama.cpp bridge sources are
  // vendored in. When `src/main/cpp/CMakeLists.txt` is absent (the default upstream checkout),
  // the build behaves exactly as before and only ships the .litertlm runtime. Prebuilt
  // `*.so` files dropped into `src/main/jniLibs/arm64-v8a/` are always packaged, regardless.
  externalNativeBuild {
    val cmakeLists = file("src/main/cpp/CMakeLists.txt")
    if (cmakeLists.exists()) {
      cmake {
        path = cmakeLists
        version = "3.22.1"
      }
    }
  }
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_11)
    freeCompilerArgs.addAll("-Xskip-metadata-version-check")
  }
}

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.ui)
  implementation(libs.androidx.ui.graphics)
  implementation(libs.androidx.ui.tooling.preview)
  implementation(libs.androidx.material3)
  implementation(libs.androidx.compose.navigation)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.kotlin.reflect)
  implementation(libs.material.icon.extended)
  implementation(libs.androidx.work.runtime)
  implementation(libs.androidx.datastore)
  implementation(libs.com.google.code.gson)
  implementation(libs.androidx.lifecycle.process)
  implementation(libs.androidx.security.crypto)
  implementation(libs.androidx.webkit)
  implementation(libs.litertlm)
  implementation(libs.commonmark)
  implementation(libs.richtext)
  implementation(libs.camerax.core)
  implementation(libs.camerax.camera2)
  implementation(libs.camerax.lifecycle)
  implementation(libs.camerax.view)
  implementation(libs.openid.appauth)
  implementation(libs.androidx.splashscreen)
  implementation(libs.protobuf.javalite)
  implementation(libs.protobuf.kotlin.lite)
  implementation(libs.hilt.android)
  implementation(libs.hilt.navigation.compose)
  implementation(libs.play.services.oss.licenses)
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.analytics)
  implementation(libs.firebase.messaging)
  implementation(libs.androidx.exifinterface)
  implementation(libs.moshi.kotlin)
  ksp(libs.hilt.android.compiler)
  ksp("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.0")
  annotationProcessor("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.0")
  testImplementation(libs.junit)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.ui.test.junit4)
  androidTestImplementation(libs.hilt.android.testing)
  debugImplementation(libs.androidx.ui.tooling)
  debugImplementation(libs.androidx.ui.test.manifest)
  ksp(libs.moshi.kotlin.codegen)
  implementation(libs.mlkit.genai.prompt)
  implementation(libs.mcp.kotlin.sdk)
  implementation(libs.ktor.client.android)
  implementation(libs.ktor.client.core)
  implementation(libs.tasks.vision)
  implementation(libs.tasks.retrieval)
  implementation(libs.tasks.audio)
  implementation(libs.tasks.decision)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.transformer)
  implementation(libs.androidx.media3.ui)
  implementation(libs.coil.compose)
  implementation(libs.androidx.xr.projected)
  implementation(libs.mlkit.genai.common)
  implementation(libs.mlkit.genai.speech.recognition)
  implementation(libs.mlkit.genai.text.to.speech)
  implementation(libs.mlkit.genai.schema)
  ksp(libs.mlkit.genai.schema.compiler)
  implementation(libs.mlkit.genai.decision)
  implementation(libs.androidx.pdf.core)
  implementation(libs.androidx.pdf.document.service)

  // LocalJarvis: Vosk offline speech recognition for Persian (fa) STT. The upstream Edge
  // Gallery ships only MLKit / MediaPipe / system speech engines, which do not include
  // offline Persian. Vosk runs fully offline with a small (~50 MB) Persian acoustic model
  // loaded from the user's storage.
  implementation("com.alphacephei:vosk-android:0.3.47")
  // LocalJarvis: document/file picker for importing custom .litertlm and .gguf model files
  // from any folder via the Storage Access Framework. androidx.activity.compose already
  // exposes the launcher primitives, this only pulls in the typed contracts helpers.
  implementation("androidx.documentfile:documentfile:1.0.1")
}

configurations.all { resolutionStrategy.force("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.0") }

protobuf {
  protoc { artifact = "com.google.protobuf:protoc:4.26.1" }
  generateProtoTasks {
    all().forEach { task ->
      task.builtins {
        create("java") { option("lite") }
        create("kotlin") { option("lite") }
      }
    }
  }
}
