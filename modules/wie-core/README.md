# WIE Android JNI module

This Android library contains the Java JNI facade and prebuilt native Rust library `libwie_android.so` for `arm64-v8a` and `armeabi-v7a`. It builds native libraries for integration; it does not build an APK.

## Build and stage native libraries

Install Rust, `cargo-ndk`, and Android NDK API 23 or newer. Set `ANDROID_NDK_HOME` (or `ANDROID_NDK_ROOT`) when the NDK is not already discoverable. From this module directory, run:

```sh
WIE_SOURCE=/path/to/mini ./scripts/build-native.sh
```

You can also pass the WIE workspace as the first argument:

```sh
./scripts/build-native.sh /path/to/mini
```

The script prepares the pinned source, builds only `wie_android --lib --package wie_android` for both supported ABIs at Android API 23, and calls `stage-native.py` after both builds succeed. Staging verifies ELF architecture, required JNI exports and Android dependencies, strips both outputs, then writes `native-build.json` with source/patch and library hashes. Gradle's `verifyWieNativeArtifacts` task rejects missing evidence, a changed patch, an old library or a partially staged ABI pair. Set `WIE_STRIP_TOOL` explicitly if the NDK strip executable cannot run on the host.

The permanent inputs are `native-source.json` and `patches/wipi-dynamic-mix.patch`, outside the disposable Gradle `build/` directory. The source is pinned to [jjongjjongs/Mini-moblie b628e983](https://github.com/jjongjjongs/Mini-moblie/commit/b628e983fb41ccbc8ff6a0864c84160c13e8d98e). The patch improves dynamic RGB565 alpha recognition and rechecks mutable colour keys on every draw. Without a path argument, `build-native.sh` prepares the pinned checkout under `build/wipi-source`; an existing checkout must match the same base and final source hashes. Read-only validation is available with `python3 scripts/prepare-native-source.py --check /path/to/mini`.

On an ARM Linux build host, the NDK's x86_64 compiler cannot run natively. The included `android-host-clang.sh` and `android-host-clang-armv7.sh` use host clang/lld with the NDK sysroot. Set the corresponding `CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER` / `CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER` and `CC_aarch64_linux_android` / `CC_armv7_linux_androideabi` wrappers when compiling each target. The armv7 wrapper's basename selects the correct target. Native build logs and `native-build.json` describe the actual outputs, rather than a successful Java-only build.


## Runtime notes

All methods on `WieNative` must be called from the same dedicated Java thread. The native implementation queues PCM samples for `WieCore.readAudio`; that method fills interleaved stereo output and returns the number of stereo frames. Mono samples are duplicated into left and right channels. The native queue is drained only in complete frames and is cleared when the stream format changes. MIDI synthesis and Android vibration callbacks are unsupported.

`WieCore.input(int)` accepts 22 host button bits. Existing numeric, directional and soft-key bit positions remain stable; bits 10/11 now expose the reference ABI's real CALL/HANGUP actions, and bit 21 exposes CLEAR. The facade sends only key down/up transitions. WIE has no save-state API; guest progress persists through RMS and its app-scoped filesystem. Changing framebuffer dimensions requires closing and loading the package again.

## Reference key ABI and regression checks

The bundled Mini Mobile libraries export `Java_com_jjongjjongs_minimobile_NativeBridge_nativeKey`. Its first Java integer is a **reference WIE wire code**, not an Android `KeyEvent.KEYCODE_*` and not a Rust `KeyCode` discriminant:

| JNI code | Rust key after `runner::key` conversion |
| --- | --- |
| 0–3 | UP, DOWN, LEFT, RIGHT |
| 4 | OK |
| 5–7 | LEFT_SOFT_KEY, RIGHT_SOFT_KEY, CLEAR |
| 8–17 | NUM0–NUM9 |
| 18–19 | STAR, HASH |
| 20–21 | CALL, HANGUP |

This order was recovered independently from **both packaged ARM libraries**: the JNI entry forwards its integer unchanged to `wie_android::runner::key`, which rejects values above 21 and indexes a byte table. `wie_backend::system::event_queue::KeyCode`'s own `Debug::fmt` label table identifies the resulting Rust variants. For example, Android `KEYCODE_6=13` incorrectly becomes NUM5; `KEYCODE_3=10`, `KEYCODE_5=12`, and `KEYCODE_9=16` incorrectly become NUM2, NUM4, and NUM8. The reference JNI has no volume codes even though the internal Rust enum contains volume variants. An older source-built `com.nokia.ultra.wie.WieNative` JNI accepted Android keycodes; its contract must not be used for these reference exports. A source checkout used to replace these libraries must implement the reference ABI above, and the audit below must pass before staging a replacement.

`WieKey` is the shared explicit target/host-bit/wire-code contract used by both `PortableKeyMapping` and `WieCore`. Kotlin/Java/Rust enum declaration order must not substitute for its explicit wire codes. Korean key preferences migrate to schema 2: valid semantic target IDs (including custom numeric/directional bindings and settings shortcuts) survive without permutation. Unsupported legacy `VOLUME_UP`/`VOLUME_DOWN` targets use that control's corrected default; they are not guessed to mean CALL/HANGUP. Only Korean key preferences are rewritten. The default MENU target opens host settings; CLEAR and END send real guest keys and remain configurable.

These checks require Python 3 and, for the integration test, `javac`/`java`. They do not run Gradle, compile native code, load games, access game data, install an APK or use a device:

```sh
python3 modules/wie-core/scripts/verify-key-abi.py
python3 modules/wie-core/scripts/run-key-regression.py
```

Run them from the repository root. For the old reference prebuilts, the first follows the actual JNI call and table-address instructions in both ELF files and decodes Rust labels. For the newly stripped source builds, it validates the pinned source wire mapping, unchanged JNI index forwarding and manifest-bound library hashes; this is explicitly source-build provenance, not a new instruction-level audit. The pinned checkout must be present for that mode. The second compiles into its own temporary directory and records the actual `NativeBridge.nativeKey` arguments through production `PortableKeyMapping -> WieCore.input -> WieNative.key`, covering all available body controls on six handset profiles, every control/target reassignment, saved custom mappings, held buttons and release transitions. Only Android types and the native boundary are substituted; no native runtime is started. Optional `--junit /path/to/junit-4.jar --hamcrest /path/to/hamcrest.jar` also runs the committed mapping/transition JUnit suites.

`run-host-smoke.sh` uses a separately built **host** `wie_android` library and the current `NativeBridge` declaration directly. `WIE_SOURCE` and `WIE_HOST_LIB` select the source/library, and additional arguments select package archives. A self-terminating fixture may report zero frames; this checks JNI lifecycle only. Set `WIE_REQUIRE_FRAMES=true` when a playable fixture is expected to publish non-black frames. Neither mode is Android GPU or battle-effect verification.

## Open-source notices

The WIE code is licensed under MIT. Offline notice files and Cargo inventories are in `src/main/assets/open-source/`. `cargo-dependencies-android.csv` lists the resolved Android-target package set; `cargo-license-files.csv` maps each cached registry `LICENSE*`, `COPYING*`, or `NOTICE*` source path to its verbatim bundled copy and SHA-256. The older `cargo-dependencies.csv` remains a broader workspace inventory. Some crates declare license expressions without shipping a matching notice file; those are visible as empty `license_assets` entries in the Android inventory.
