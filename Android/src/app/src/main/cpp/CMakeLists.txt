# Copyright 2026 Google LLC
# Copyright 2026 LocalJarvis contributors
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#
# LocalJarvis: CMake build for the llama.cpp JNI bridge.
#
# This always builds `liblocaljarvis.so` from `llama_jni.cpp`. The bridge uses
# `dlopen()`/`dlsym()` to talk to `libllama.so` at runtime, so the build itself
# does NOT link against libllama.so — the .so just needs to be packaged in the
# APK for the runtime loader to find it.
#
# When `libllama.so` is NOT present under `../jniLibs/${ANDROID_ABI}/`, the
# bridge's `nativeLoad` returns `-1` (because `dlopen("libllama.so")` fails),
# and the Kotlin layer in `LlamaCppModelHelper.ensureNativeLoaded()` surfaces a
# user-actionable error. Dropping the prebuilt `.so` files into
# `jniLibs/arm64-v8a/` and re-running the build is enough to turn on `.gguf`
# inference — no CMake change needed.

cmake_minimum_required(VERSION 3.22.1)

project(localjarvis LANGUAGES CXX)

add_library(localjarvis SHARED llama_jni.cpp)

# Speak modern C++ and the STL the rest of the app uses.
set_target_properties(localjarvis PROPERTIES
    CXX_STANDARD 17
    CXX_STANDARD_REQUIRED ON
    POSITION_INDEPENDENT_CODE ON)

# Log library for __android_log_print (debug traces).
find_library(log-lib log)

# The JNI bridge does not link against libllama.so at build time; it loads the
# library with dlopen() at runtime. This means a single liblocaljarvis.so build
# works with any llama.cpp version the user drops into jniLibs/, and the build
# itself never fails because of a missing libllama.so import library.
target_link_libraries(localjarvis
    ${log-lib}
    dl)

# Make sure the JNI headers are visible.
find_package(Java REQUIRED)
find_package(JNI REQUIRED)
target_include_directories(localjarvis PRIVATE ${JNI_INCLUDE_DIRS})

# Diagnose whether libllama.so is present at configure time, for log clarity.
set(JNI_LIBS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}")
if(EXISTS "${JNI_LIBS_DIR}/libllama.so")
    message(STATUS "LocalJarvis: libllama.so found under ${JNI_LIBS_DIR}. GGUF inference will be available at runtime.")
else()
    message(STATUS "LocalJarvis: libllama.so NOT found under ${JNI_LIBS_DIR}. liblocaljarvis.so will still be built, but nativeLoad() will return -1 until you drop libllama.so / libggml.so into jniLibs/${ANDROID_ABI}/.")
endif()
