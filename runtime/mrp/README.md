# MRP native runtime

This module embeds the MRPBox C runtime and Unicorn ARM emulator. It executes the
real `cfunction.ext` runtime; the Java UI supplies the private filesystem root,
RGB565 framebuffer, key input, timers, audio and dialogs. Network entry points
use real IPv4 TCP/UDP sockets and DNS. HTTP is transported unchanged over TCP;
there is no fabricated response or legacy carrier proxy success. DNS completions
are dispatched between events on the emulator thread; resolver workers never
retain a VM pointer. Closing/reinitializing cancels pending results and sockets.
OS resolver calls already in progress may finish in a bounded pool of eight
host-only jobs, but cannot call a closed/replaced VM. DNS and connect operations
have a ten-second guest-visible deadline; no JNI/UI-thread network wait is added.

## Mythroad resources and network boundaries

`MrpPackageStore.mythroadRoot(id)` returns that installed app's private
`saveRoot(id)/mythroad`. `importMythroadResource(id, path, input)` accepts paths
relative to it or with one optional `mythroad/` prefix; the host strips a selected
parent directory before calling it. It returns `true` after atomic commit, or
`false` without consuming input if a case-insensitive name already exists.
The caller closes input and must stop the target guest while importing. Existing
saves are never overwritten; another installed application's directory is never
shared. Absolute paths, traversal, controls, drive names and symlinks are rejected.
Limits are 32 components, 2048 characters, 255 UTF-8 bytes per component, 64 MiB per
file, 256 MiB and 8192 files for the app's entire mythroad tree including saves.

The runtime reads the installed source filename from its manifest and launches
under that name when ASCII-compatible. Otherwise it uses a compatible container
internal name, then `game.mrp` as a fallback. Old `game.mrp` and save files remain.
Imported sibling `.mrp` files retain their filenames and are available to the
original guest runtime in the same isolated mythroad directory. This preserves
file associations but does not certify arbitrary launchers' in-guest app switching;
calling host `MR_START_DSM` twice without the guest's switch/stop protocol is not
a supported host switching API. No global cross-application save directory is added.

The native filesystem resolves case within each confined parent for reads and
writes, with no process `chdir`, and rejects every symlink path component. Real
network support does not resurrect discontinued servers, authentication services,
or the historic `10.0.0.172` carrier proxy. There is no additional TLS/HTTPS or
IPv6 implementation; a guest implementing its own TLS can use the TCP transport.
The transport regression uses only local DNS and loopback HTTP/UDP servers:

```sh
python3 runtime/mrp/tests/run-network-paths.py
```

## Provenance and offline notices

Upstream: <https://github.com/MrsEWE44/mrpbox-android-open>, pinned commit
`6315fea7cf997ffdef41844656a68f6c50151f7e`.

- [UPSTREAM.json](UPSTREAM.json) inventories upstream Git blobs and sizes.
- [NATIVE-BUILD.json](NATIVE-BUILD.json) records every native source hash, compiler
  and linker arguments, and both installed library hashes.
- [ASSETS.json](src/main/assets/mrp/ASSETS.json) records the original runtime and
  font asset hashes.
- [NOTICE.txt](src/main/assets/mrp/NOTICE.txt) is packaged for offline access,
  alongside the upstream MRPBox, Unicorn and stb license texts.

The runtime data files are byte-identical upstream assets. No independent
asset-specific license grant was identified; do not assume that the repository
GPL notice supplies additional rights to those files. See the notice before
redistributing runtime data or third-party MRP applications. Test applications
are downloaded into temporary directories only and are not packaged as games.

## Verify the checked-in native artifacts

From the repository root, with Python 3:

```sh
python3 runtime/mrp/build-native.py --check
```

This verifies the recorded native source hashes, both installed Android `.so`
hashes and sizes, and all three runtime data file hashes. It does not execute an
Android library. Gradle packages the prebuilt libraries from `src/main/jniLibs`;
it does not silently rebuild them.

## Rebuild both Android ABIs

Required: Python 3, an executable host Clang and LLD, Android NDK sysroot and Clang
resource files, and the two pinned upstream Unicorn static archives. The helper
uses API 23 for `arm64-v8a` and `armeabi-v7a`, links with a 16 KiB maximum ELF page
size, and verifies each archive against its upstream Git blob before compiling.

On an ordinary Linux x86-64 host, set `NDK` to an installed NDK and use its native
compiler. NDK 30.0.16248370 was used for the shipped build:

```sh
NDK=/path/to/android-ndk/30.0.16248370
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
python3 runtime/mrp/build-native.py \
  --toolchain "$TOOLCHAIN" \
  --compiler "$TOOLCHAIN/bin/clang" \
  --linker "$TOOLCHAIN/bin/ld.lld" \
  --unicorn-dir /tmp/mrp-unicorn-pinned \
  --fetch-unicorn \
  --output /tmp/mrp-native-new-build
```

The output directory must not already exist. The download option fetches only
missing archives from the pinned commit and verifies their full size and Git
blob IDs. For an offline build, first provide these exact files and omit
`--fetch-unicorn`:

```text
/tmp/mrp-unicorn-pinned/arm64-v8a/libunicorn.a
/tmp/mrp-unicorn-pinned/armeabi-v7a/libunicorn.a
```

This repository was built on Linux aarch64, where NDK Linux executables are not
native. That build used `/usr/bin/clang-19`, `/usr/bin/ld.lld-19` and the NDK's
sysroot plus `lib/clang/21` resources. The equivalent command in that environment
is:

```sh
python3 runtime/mrp/build-native.py \
  --toolchain /tmp/eka-android-sdk/ndk/30.0.16248370/toolchains/llvm/prebuilt/linux-x86_64 \
  --compiler /usr/bin/clang-19 --linker /usr/bin/ld.lld-19 \
  --unicorn-dir /tmp/mrp-native-download \
  --output /tmp/mrp-native-rebuild
```

Each build retains a source snapshot, objects, both output libraries and a
`build-report.json`. Inspect the report and ELF output before installing. Add
`--install` to a build command only when intentionally replacing both checked-in
libraries and regenerating `NATIVE-BUILD.json`; without that flag the helper
writes exclusively to the explicit build output (and optional archive cache).
Run `--check` after installation. Rebuild the application APK with the normal
repository build after native installation.

These instructions reproduce the native build from pinned inputs; exact byte
identity across host compiler versions or absolute source/output paths is not
promised. The recorded report identifies the toolchain and arguments used by
each build. The upstream Unicorn archives are pinned binary inputs; rebuilding
Unicorn itself from source is a separate upstream build operation.

## Linux native smoke test

The host smoke compiles the actual production C sources against a real Linux
Unicorn library. JNI and Android Bitmap functions are boundary doubles. The
real runtime extension and fonts are copied from packaged assets, and a real,
fixed upstream `dsm_gm.mrp` launcher and `mpc.mrp` MiniPC editor are fetched into a
temporary filesystem and verified by Git blob ID. Neither is added to APK assets.

Requirements: a native Linux C compiler, zlib development headers/library, a JDK
with JNI headers, and a matching native `libunicorn.so.2`:

```sh
python3 runtime/mrp/tests/run-native-smoke.py \
  --unicorn /path/to/native/libunicorn.so.2 \
  --java-home /path/to/jdk \
  --cc clang-19
```

For an offline run pass `--sample /path/to/dsm_gm.mrp` and
`--editor-sample /path/to/mpc.mrp`. Only the exact pinned 41,315-byte launcher
(Git blob `2ea16cc0283c50d671bf558c1d698ad97b27c3f9`) and 144,474-byte MiniPC
(Git blob `5985b339c85aace1ac439ca8daf888f2ad1a7f2f`) are accepted. The host copies it to `mythroad/game.mrp`, matching the runtime's
implicit `mythroad/` filename prefix. The fixture checks that a missing guest
reports an error without a started callback, actual extension bootstrap,
framebuffer drawing and RGB565 bitmap upload, pause/resume, stop while paused,
synchronous join, and restart. A supplementary ARM endless-loop check uses the
real Unicorn engine and production stop/pause helpers to verify that bounded
execution slices permit shutdown. The real MiniPC path opens its own editor,
saves Chinese and ASCII input, opens the document again, and verifies cancellation
preserves it. Observation wrappers forward every operation to the real production
bridge and Unicorn; the guest's `editGetText()` call is observed, not synthesized.
The test verifies that resume completes before each `MR_DIALOG_EVENT` and that
failed bitmap uploads retry and static frames replay after overlay dismissal.
Additional platform contracts use real mapped guest memory to verify UTF-16BE,
surrogate pairs, alias-safe text storage, completed-frame publication and reserved
queue capacity for pause/reply/resume under input flooding.
Add `--frame /tmp/mrp-frame.png` to export a PNG of the actual MiniPC framebuffer
after text entry, or `--diagnostics` for native bridge diagnostics.

The smoke also invokes all eight production file-path ABI entries with null,
low, high, out-of-arena and unterminated guest strings, including both rename
arguments. These must return their normal failure values without dereferencing
invalid host pointers. Production execution now yields every 100,000 instructions
on the emulation thread. Repeated host runs using wall-clock timeouts observed
resume PCs in neighbouring ABI slots; count slicing avoided those failures. This
is an observed regression and workaround, not proof of an internal Unicorn cause.

A separate deterministic boundary regression is available without Android/JNI:

```sh
python3 runtime/mrp/tests/run-count-boundaries.py \
  --unicorn /path/to/native/libunicorn.so.2 --cc clang-19
```

It runs 128,000 slices across 64 combinations: budgets 1–8, ARM/Thumb guest and
ABI stub states, and optional simulated SMC stop/flush/restart. It verifies stub
address, call count, resume PC and CPSR Thumb state. It does not detect actual
self-modifying instructions or certify the Android Unicorn binaries.

The verified Linux aarch64 run used Unicorn 2.1.4, Clang 19 and JDK 21 headers:
The original 53-assertion run rendered the real launcher's update/network menu;
the expanded input-return run also renders the real MiniPC document after four
accept/cancel cycles on its 240×320 framebuffer. The test specifically exposed and regresses the 64-bit-host/32-bit-guest
startup layout and the implicit guest filename prefix. Guest structures now
have fixed-width addresses with compile-time size assertions: startup 12 bytes,
extension state 20 bytes, DSM function table 212 bytes. Failed guest startup is
propagated to the host instead of being reported as success.

Editor replies are retained while the host is paused and dispatched only after
`resumeApp`; host pause/resume requests are idempotent and input events leave
reserved queue capacity for control events. JNI exchanges editor code units using
`NewString`/`GetStringChars`, avoiding modified UTF-8 corruption. The documented
UTF-16BE platform encoding remains the default; strictly valid multibyte UTF-8
editors such as the pinned MiniPC preserve their original encoding on reply.
Returned text stays in mapped guest-owned memory until `editRelease`, and failed
allocation cannot invalidate the previous text. A null `editGetText` maps to guest
address zero. Complete frames are published separately from in-progress draws;
failed uploads do not consume the sequence, and resume replays the last frame.
The MiniPC application itself truncates supplementary Unicode characters in its
old text library: surrogate-pair preservation is verified at the platform/guest
memory boundary, while the actual application roundtrip covers Chinese BMP and
ASCII text. This does not claim arbitrary games support emoji.

This test does not load the shipped Android `.so` into ART and does not certify
Android audio output, rendering, IME, lifecycle integration, performance or
compatibility with arbitrary MRP games. Device testing remains required for
those boundaries.
