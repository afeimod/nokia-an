# Console core native builds

`src/main/cpp/CMakeLists.txt` builds five JNI shims: FCEUX (FC), Snes9x (SFC), mGBA (GB/GBC/GBA), and the local MD/PCE loader shims. Genesis Plus GX and Geargrafx libretro engines are packaged as separate prebuilt ARM libraries under `src/main/jniLibs/`.

## ABI build recipe

The native targets in this module are Android ARM libraries. This aarch64 host cannot execute the NDK's x86_64 compiler binaries natively, so the build that produced the checked-in staging used QEMU user mode wrappers around NDK 30.0.16248370. Repeating this cross-host recipe requires Linux aarch64, QEMU user-mode with an x86_64 userspace, CMake, Ninja, and the Android NDK at the paths below (or equivalent paths with the wrappers/toolchains adjusted). On Linux x86_64, use the standard Android NDK toolchain without QEMU instead.

Wrappers in `/tmp/nokia-check/bin` execute NDK LLVM tools using `/usr/bin/qemu-x86_64 -L /tmp/nokia-check/x86`. The compiler wrappers call `clang` and `clang++`; `ar-qemu` and `ranlib-qemu` call `llvm-ar` and `llvm-ranlib`. The linker wrapper calls NDK `ld.lld`. For a fresh environment, create wrappers with these contents (each is an executable shell script):

```sh
#!/bin/sh
exec /usr/bin/qemu-x86_64 -L /tmp/nokia-check/x86 /tmp/eka-android-sdk/ndk/30.0.16248370/toolchains/llvm/prebuilt/linux-x86_64/bin/clang "$@"
```

Use `clang++`, `llvm-ar`, `llvm-ranlib`, or `ld.lld` as the final executable path for the respective `clangxx-qemu`, `ar-qemu`, `ranlib-qemu`, or `ld.lld` wrapper. The toolchain files `/tmp/nokia-check/console-custom-toolchain.cmake` and `/tmp/nokia-check/console-armv7-toolchain.cmake` contain the architecture-specific settings shown here:

```cmake
# ARM64 file: console-custom-toolchain.cmake
set(CMAKE_SYSTEM_NAME Linux)
set(CMAKE_SYSTEM_PROCESSOR aarch64)
set(CMAKE_C_COMPILER "/tmp/nokia-check/bin/clang-qemu")
set(CMAKE_CXX_COMPILER "/tmp/nokia-check/bin/clangxx-qemu")
set(CMAKE_ASM_COMPILER "/tmp/nokia-check/bin/clang-qemu")
set(CMAKE_C_COMPILER_TARGET "aarch64-linux-android23")
set(CMAKE_CXX_COMPILER_TARGET "aarch64-linux-android23")
set(CMAKE_ASM_COMPILER_TARGET "aarch64-linux-android23")
set(CMAKE_SYSROOT "/tmp/eka-android-sdk/ndk/30.0.16248370/toolchains/llvm/prebuilt/linux-x86_64/sysroot")
set(CMAKE_TRY_COMPILE_TARGET_TYPE STATIC_LIBRARY)
set(CMAKE_AR "/tmp/nokia-check/bin/ar-qemu")
set(CMAKE_RANLIB "/tmp/nokia-check/bin/ranlib-qemu")
set(CMAKE_C_FLAGS_INIT "-DANDROID")
set(CMAKE_CXX_FLAGS_INIT "-DANDROID")
set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM NEVER)
set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY ONLY)
set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE ONLY)
set(CMAKE_FIND_ROOT_PATH_MODE_PACKAGE ONLY)
```

For ARMv7, use the same settings except `CMAKE_SYSTEM_PROCESSOR` is `armv7-a`; all compiler target values are `armv7a-linux-androideabi23`; and both `CMAKE_C_FLAGS_INIT` and `CMAKE_CXX_FLAGS_INIT` are `-DANDROID -march=armv7-a -mthumb`.

Configure using the supplied custom toolchain files:

```sh
NDK=/tmp/eka-android-sdk/ndk/30.0.16248370
SRC=/root/nokia/modules/console-core/src/main/cpp
WRAP=/tmp/nokia-check/bin

cmake -S "$SRC" -B /tmp/nokia-check/console-arm64 -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE=/tmp/nokia-check/console-custom-toolchain.cmake \
  -DCMAKE_BUILD_TYPE=Release \
  -DHAVE_POPCOUNT32=0 -DHAVE_SNPRINTF_L=0 \
  -DCMAKE_SHARED_LINKER_FLAGS="--ld-path=$WRAP/ld.lld"

cmake -S "$SRC" -B /tmp/nokia-check/console-armv7 -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE=/tmp/nokia-check/console-armv7-toolchain.cmake \
  -DCMAKE_BUILD_TYPE=Release \
  -DHAVE_POPCOUNT32=0 -DHAVE_SNPRINTF_L=0 \
  -DCMAKE_SHARED_LINKER_FLAGS="--ld-path=$WRAP/ld.lld"
```

The toolchain files set the Android API target to 23. ARM64 uses `aarch64-linux-android23`; ARMv7 uses `armv7a-linux-androideabi23`, `-march=armv7-a`, and `-mthumb`. The explicit linker path is needed to run `ld.lld` through QEMU. `HAVE_POPCOUNT32=0` and `HAVE_SNPRINTF_L=0` avoid host feature probes incorrectly enabling functions unavailable from this Android sysroot.

Build both trees with:

```sh
ninja -C /tmp/nokia-check/console-arm64 -j1
ninja -C /tmp/nokia-check/console-armv7 -j2
```

ARM64 linking was run serially because concurrent large links caused QEMU/lld crashes on this host. The CMake targets create `libnescore.so`, `libsnescore.so`, `libgbacore.so`, `libgenesicore.so`, and `libpcecore.so` in each build directory. The staged copies belong in `src/main/jniLibs/arm64-v8a/` and `src/main/jniLibs/armeabi-v7a/` respectively; strip symbols before staging when producing release artifacts. Do not copy `libc++_shared.so` into the module: the application already packages one matching NDK 30 runtime per ABI.

## Source and binary provenance

The emulator source directories are vendored without Git metadata in this checkout, so exact upstream commit IDs cannot be established from the local trees. Version identifiers visible in source include FCEUX 2.2.3 (`fceux/version.h`), Snes9x 1.63 (`snes9x/snes9x.h`), and mGBA 0.11.0 (`mgba/version.cmake`). These identify source-reported versions, not an independently verified upstream commit. Retain the per-core license and attribution files from `src/main/assets/legal/` when redistributing.

The two MD/PCE libretro binaries are separately staged vendor artifacts and are not generated by this CMake build. Their source revisions and build recipes are not available here, so they must not be described as reproducible from the vendored trees. For artifact identification, their SHA-256 values are:

| ABI | Genesis Plus GX binary | Geargrafx binary |
| --- | --- | --- |
| arm64-v8a | `9bbfba5a5739ec5ef2134a33d8af3bce654be885b4e98574309a5830e7be149a` | `28a28da6a88b72978408db587f8bac614cb624cb53715ff6b876dc1d4c9bba28` |
| armeabi-v7a | `abb53ffe49483991fdefb1127a9353f7110f9afc9d54f2ef38f5202cabfc0111` | `8f4e5a2d462668bb1a5175101876134c301e7a36e4328132af04aeedf6926d74` |

The matching native licenses are `LICENSE-Genesis-Plus-GX.txt` and `LICENSE-Geargrafx.txt`. The Genesis Plus GX license includes a restriction against sale/commercial activity; review it before distributing the application in any commercial context. The NDK LLVM/libc++ license notice used for the build toolchain is preserved in `src/main/assets/legal/LICENSE-LLVM-NDK.txt`.
