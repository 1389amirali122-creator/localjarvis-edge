# LocalJarvis native libraries

This folder holds the prebuilt `.so` files that ship the llama.cpp runtime so that
`LlamaCppModelHelper` can run `.gguf` models.

Drop the following files here (built from your local llama.cpp checkout or copied
from another LocalJarvis build):

- `arm64-v8a/libllama.so`
- `arm64-v8a/libggml.so`
- `arm64-v8a/liblocaljarvis.so` (built from `src/main/cpp/llama_jni.cpp` — you can
  also let CMake build it for you by running the Gradle `externalNativeBuild`
  task; in that case, only `libllama.so` and `libggml.so` need to be vendored
  here, and CMake will produce `liblocaljarvis.so` for you.)
- `arm64-v8a/libc++_shared.so` (optional; if absent, AGP pulls one in from the
  NDK automatically thanks to `pickFirsts` in `app/build.gradle.kts`.)

The directory is currently empty by design: the upstream Edge Gallery build does
not need any of these files, and LocalJarvis only enables `.gguf` inference when
they are present. Until you drop the `.so` files in, importing a `.gguf` model
will succeed (the model shows up in the picker), but the first inference attempt
returns a clear error message instructing the user to vendor the libraries.

See `src/main/cpp/CMakeLists.txt` and
`src/main/java/com/google/ai/edge/gallery/runtime/LlamaCppModelHelper.kt` for
how the bridge is wired up.
