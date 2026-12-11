# Reproducing the WIPI native review and build

All commands below are run from `/root/nokia` unless a different directory is explicit. These are reproducible instructions, not a claim that the final two native libraries or APK were built. Final build/stage evidence belongs in [verify-wipi-review.md](verify-wipi-review.md).

## Source input identity

Base: [jjongjjongs/Mini-moblie@b628e983fb41ccbc8ff6a0864c84160c13e8d98e](https://github.com/jjongjjongs/Mini-moblie/commit/b628e983fb41ccbc8ff6a0864c84160c13e8d98e). The initial local delta is [verify-wipi-initial-local.patch](verify-wipi-initial-local.patch). This source is a Git partial clone/sparse checkout; its parent tree contains omitted blobs. A plain `git show --stat HEAD` triggered a promisor fetch which failed with GnuTLS -110. For local identities and the already-present patch use:

```sh
GIT_NO_LAZY_FETCH=1 git -C modules/wie-core/build/wipi-source cat-file -p HEAD
GIT_NO_LAZY_FETCH=1 git -C modules/wie-core/build/wipi-source diff --numstat
GIT_NO_LAZY_FETCH=1 git -C modules/wie-core/build/wipi-source diff -- wie_wipi_c/src/api/graphics.rs wie_wipi_c/src/api/graphics/pixel_op.rs
```

A clean reproduction must include both the pinned base and the final local delta, the exact lockfile, vendored third-party directories, fonts, platform firmware and compile-time data. Do not replace a missing include file with an invented empty file. In particular `wie_core_arm/src/binary_patches/parser.rs` includes `../../../data/binary_patches.toml`; omitting the tracked source resource caused both initial native builds to exit 101. Restore that file from the exact pinned tree and verify its Git blob identity. The same check applies to `wie_android/firmware`, MA3/OMA3 data, RustJava and `fonts`.

## Local plotting tests

The normal shell omits Rust from PATH. On this host either `/root/.cargo/bin` or the installed toolchain's `bin` must be prefixed. The installed toolchain is cargo 1.100.1 / rustc 1.100.1; the host is `aarch64-unknown-linux-gnu`.

```sh
cd /root/nokia/modules/wie-core/build/wipi-source
PATH=/root/.rustup/toolchains/stable-aarch64-unknown-linux-gnu/bin:$PATH \
  cargo test --locked --offline -p wie_wipi_c --lib api::graphics:: -- --test-threads=1
```

This exact command succeeded during the initial review with 100 passed, 0 failed, 403 filtered out. `cargo test --workspace` is unnecessary for this narrowly scoped pixel review and also compiles unrelated fixture-dependent crates.

Run the independent arithmetic and actual line audit from the outer repository root:

```sh
python3 modules/wie-core/audit/verify-wipi-probes.py
python3 modules/wie-core/audit/verify-wipi-lines.py
```

The probe script exits 0 when the no-key partition proof passes and reports keyed limitations explicitly in JSON. A no-key proof pass does not mean keyed rendering is correct. For the final 22-tagged source it also reports PASS for all 26 key/argument-order cases. The line runner exits the real Cargo status; the initial patch exited 101 with two independently reproduced failures, while the final reviewed source passes all 6 independent line tests. The final existing plotting suite passes 102 tests. Each invocation retains a timestamped `verify-wipi-run-*/` workspace, command, log and source hashes under the audit directory. The original production source is never rewritten by this runner. It uses `modules/wie-core/build/verify-wipi-audit-target` to avoid conflicting with a production ABI build. The copied workspace is intentionally smaller; it uses the original lockfile as input, while Cargo may prune unused lock entries without changing versions. Normal production tests and native builds retain `--locked`.

## Standard native build on a supported NDK host

The existing [build-native.sh](../scripts/build-native.sh) builds both supported ABIs at API 23, strips and installs both outputs:

```sh
cd /root/nokia/modules/wie-core
PATH=/root/.cargo/bin:$PATH \
ANDROID_NDK_HOME=/path/to/ndk \
WIE_SOURCE=/root/nokia/modules/wie-core/build/wipi-source \
  ./scripts/build-native.sh
```

Its Cargo operation is:

```sh
cargo ndk -t arm64-v8a -t armeabi-v7a -P 23 \
  -o /root/nokia/modules/wie-core/build/native-staging \
  build --locked --release -p wie_android
```

Do not run staging while the final algorithm is still changing. A final manifest should bind source file hashes, base SHA, patch SHA, lockfile SHA, toolchain versions and each unstripped/stripped output hash. `cargo --release` uses workspace LTO. The aarch64 `.cargo/config.toml` adds both 16 KiB maximum and common page-size linker flags. Do not claim byte-for-byte reproducibility across different checkout paths, compilers or strip tools without a second deterministic build comparison.

## This ARM Linux build host

Available verified tools:

| Input | Observed identity |
| --- | --- |
| Host | aarch64 Linux |
| cargo / rustc | 1.100.1 / 1.100.1 |
| Installed Rust targets | aarch64-linux-android, armv7-linux-androideabi, aarch64-unknown-linux-gnu |
| cargo-ndk | 4.1.2 |
| NDK | `/tmp/eka-android-sdk/ndk/30.0.16248370` |
| Native host clang/lld | Debian clang 19.1.7 / LLD 19.1.7 |

The installed NDK toolchain directory is named `linux-x86_64`; those executables cannot run natively on this host. [android-host-clang.sh](../scripts/android-host-clang.sh) uses host clang/lld with that NDK's headers, CRT, resource directory and Android runtime libraries. It selects `armv7a-linux-androideabi23` only if its invocation name contains `armv7`; otherwise it selects `aarch64-linux-android23`. Consequently the armv7 linker/CC wrapper must have `armv7` in its basename. A direct invocation under the common script name silently selects aarch64 and is not a valid armv7 command.

The implementation collaborator owns the build/stage operation and will supply the exact final target linker/CC environment and successful logs. Set both the Rust target linker and any C compiler invocation to the proper wrapper; do not assume environment variables for one target affect the other. The initial common shell had no `ANDROID_NDK_HOME`, `ANDROID_NDK_ROOT`, Rust target linker or CC variables set. The existence of old target artifacts does not establish that a current final link succeeded.

The generic script selects a tool named `llvm-strip` first, then generic `objcopy`. On this host only `/usr/bin/objcopy` was initially on PATH; availability is not proof it supports both Android architectures. Use a proven host-native LLVM strip and inspect its output before installation. Record `readelf` architecture, dynamic dependencies, exported JNI symbols and segment alignment for both outputs.

## Stage and package evidence

A native rebuild is complete only when both ABI links exit 0 and nonempty `libwie_android.so` outputs are verified. Staging is complete only when the approved stripped outputs match the two `src/main/jniLibs` files by SHA-256. The Gradle module [build.gradle](../build.gradle) has no Rust rebuild dependency. Its only native input is `src/main/jniLibs`.

`lead` handles an actual APK build because it writes app and other module build directories outside this reviewer's write scope. The top-level build supports `-PprestrippedNative=true` for externally stripped and verified native inputs on this cross-host environment. An APK result must be reported with its actual Gradle command, exit code and output artifact; do not present a suggested command as a completed build. The app's native existence guard cannot tell the age or source of a library.

After staging and a successful APK build, the reviewer can check the APK payload without installing or executing it:

```sh
python3 - <<'PY'
from pathlib import Path
import hashlib
import zipfile
root = Path('/root/nokia')
apk_path = root / 'app/build/outputs/apk/debug/app-debug.apk'
with zipfile.ZipFile(apk_path) as apk:
    for abi in ['arm64-v8a', 'armeabi-v7a']:
        local = root / 'modules/wie-core/src/main/jniLibs' / abi / 'libwie_android.so'
        staged = hashlib.sha256(local.read_bytes()).hexdigest()
        packaged = hashlib.sha256(apk.read(f'lib/{abi}/libwie_android.so')).hexdigest()
        print(abi, staged, packaged)
        assert staged == packaged, f'{abi} APK payload differs from staged input'
PY
```

If AGP intentionally strips again, compare the APK payload against its verified final stripped intermediate rather than assuming identical bytes. Neither local plotting tests nor a successful APK package build establish on-device title/frame equivalence or visual performance; those require running the representative titles.
