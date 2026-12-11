# WIPI native patch independent review

Review scope: `/root/nokia/modules/wie-core/build/wipi-source/`, started 2026-12-11 UTC by `verify-wipi`. The reviewer only writes provenance, reproducible-build documentation and tests under `modules/wie-core`; production pixel algorithms are maintained by `korean-effects`. No commit or push was performed. The outer Nokia checkout already contained many unrelated modifications and an untracked `modules/` tree on entry.

## Provenance and actual delta

The source checkout is detached at **b628e983fb41ccbc8ff6a0864c84160c13e8d98e** from **jjongjjongs/Mini-moblie**. This is a downstream fork of WIE; it must not be described as a patch independently verified in `dlunch/wie`.

Independent evidence:

- [GitHub commit API](https://api.github.com/repos/jjongjjongs/Mini-moblie/commits/b628e983fb41ccbc8ff6a0864c84160c13e8d98e), returned HTTP 200 during review. GitHub reported `verification.verified=true`, reason `valid`, verified at 2026-12-10T13:46:52Z.
- [Upstream commit](https://github.com/jjongjjongs/Mini-moblie/commit/b628e983fb41ccbc8ff6a0864c84160c13e8d98e), authored/committed by Claude at 2026-12-10T13:46:46Z. Author metadata alone is not validation of the rendering behavior.
- Local commit object: [verify-wipi-upstream-commit.txt](verify-wipi-upstream-commit.txt), SHA-256 `b119a9a53b95e5ca65212bb913c4b5b9003d4c270ab332bc0f022a795869c42f`.
- Exact tree `ad5da2574f0f7561bcafb40a81faca3e9075192b`, parent `712ba3ebeee83c8afe788ddc6410d27e3252b06f`, matching local and remote objects.
- Upstream graphics blob `c28732f1b8153e641cdc14c836ae8776ea7a271b`; upstream pixel-op blob `9029bfe4c05f8bcebc08df7bda0dacd3ed1552a3`; the API returns these same hashes. The upstream commit itself changes two files, +423/-1.

The upstream commit already introduces `PixelOp::Mix`, channel-wise alpha arithmetic, keyed fill/blit/framebuffer-copy handling, line dispatch through the guest operation, and Bresenham line enumeration. Those features were not invented in this Nokia checkout. The upstream commit's assertion that two black/white probes “see every step” is false; the local correction is separately attributable.

The initial local delta is saved as [verify-wipi-initial-local.patch](verify-wipi-initial-local.patch), SHA-256 `3d612225d91f69950c4c70ce06bbbc22b654d08b5a2bfa2d2893420c7dfae2cb`. At capture time it is +101/-18: graphics +77/-4 and pixel-op +24/-14. Earlier informal summaries of +96 were not exact; use this captured patch and `git diff --numstat`.

Initial working file identities:

| File | Git blob | SHA-256 |
| --- | --- | --- |
| graphics.rs | `32f437cba59940b5f59731313e8af0ae260c4e7a` | `7e39e8a0a182f7320c46c5e941303c8b8c3652b99fc646d01140ddde101324f3` |
| graphics/pixel_op.rs | `873bb081353db9931885233614b4d6619d2506ea` | `e30864a36520a8fec45ce5e617ff5f07807e636562aea6bc6c830b494d452b73` |
| Cargo.lock | `58db3704411998d8a4af30888a1a714e82fdbfd0` | `671ff77d5ddb156f5d4a489a54a12e4bae431540313940cb56dc7833bb2ada6b` |

These identities describe the initially reviewed patch. Later algorithm changes by the implementation collaborator require separate final fingerprints.

## Mathematical coverage of 11 probes

For a channel with destination `d`, source `s`, and integer alpha `a` in 0..=256:

```text
C_a(d,s) = floor((d*(256-a) + s*a) / 256)
           = d + floor((s-d)*a / 256).
```

Red/blue fields range 0..31 and green 0..63. Thus every channel difference belongs to [-63,63], and green realizes every difference in that interval. It is sufficient and necessary to compare the 127-component signatures

```text
S(a) = ( floor(k*a/256) : k = -63..63 ).
```

Equality of these signatures implies equality for every RGB565 destination/source pair, because each component is independent and stays within its field for this alpha domain. Unequal signatures supply a green-channel witness.

[verify-wipi-probes.py](verify-wipi-probes.py) parses the actual `MIX_PROBES` constant (rather than maintaining a second copy), compares the entire equivalence partition, and checks both argument orders. [verify-wipi-probe-results.json](verify-wipi-probe-results.json) records the actual result for the initial file hash.

Result: the 11 unkeyed probes give exactly **247 equivalence classes**, equal to all 127 differences, across the **32,896 pairs** of alphas in 0..=256. The arithmetic-equivalent nonsingleton classes are:

```text
[1,2,3,4], [84,85], [126,127], [129,130], [171,172], [252,253,254,255].
```

It is inaccurate to claim that the probes uniquely identify all 257 numeric alpha values. They identify every arithmetically different RGB565 result in the stated domain. The proof assumes an operation that really is the specified alpha equation; finitely many observations cannot prove arbitrary guest code belongs to that family.

The old black/white pair gives only **89 classes**. For alpha 128 and 129 both outputs are `0x7bef`. A 60-step green destination under a black source instead gives `0x03c0` and `0x03a0`, respectively. This provides a concrete counterexample to the upstream two-probe statement.

Keying is a separate qualification. If a probe's source equals the key, the guest returns the background, removing that arithmetic observation. The unkeyed partition proof does not establish keyed completeness. For example, key `0x0460` (35 << 5) aliases alpha 7/8 even across the 8 fixed + 11 refit probes, although source `0x0400` over black distinguishes them. The actual draw-line test below confirms that this is a production failure in the initial patch, not just a theoretical probe collision.

The proof is limited to 0..=256. `fit_mix` also tries -512..-1 and 257..768; this is not the full range of a signed or unsigned guest halfword. No claim of complete halfword-alpha coverage or arbitrary overflow behavior is made.

## Existing tests and independent line tests

The correct existing local plotting test command, from the native source directory, is:

```sh
PATH=/root/.rustup/toolchains/stable-aarch64-unknown-linux-gnu/bin:$PATH \
  cargo test --locked --offline -p wie_wipi_c --lib api::graphics:: -- --test-threads=1
```

It completed with cargo/rustc 1.100.1: **100 passed, 0 failed, 0 ignored, 403 filtered out**, compilation 22.63s, test execution 0.33s, exit 0. It includes existing real framebuffer/line/clip tests, not merely an Android Java compile. Warnings were pre-existing unused workspace dependencies, redundant homepage metadata and one unused `WIPICContext` import in m3d tests. No formatter or automated fix was run against collaborators' source.

The local tests newly added before this review include a real alpha-128/129 line, but the test named `a_key_in_the_probes_keeps_its_background_during_a_dynamic_mix` only calls classification, key detection and model application. It changes alpha, not the global key, and does not draw a framebuffer line. Its passing result therefore cannot establish dynamic-key behavior.

The reviewer added [verify-wipi-lines.rs](verify-wipi-lines.rs) and [verify-wipi-lines.py](verify-wipi-lines.py). The runner copies only the target crate and its test helper into a private audit workspace, preserves the production pixel-op file byte-for-byte, and appends the independent test include to the copied module. The guest oracle uses a separately written channel equation. Actual drawing calls `draw_line` and reads raw 16-bit framebuffer pixels, with the foreground encoded as RGB565. It does not call the production `alpha_mix` function to compute expected pixels.

Run from the Nokia root:

```sh
python3 modules/wie-core/audit/verify-wipi-lines.py
```

Validated initial-patch result: **1 passed, 2 failed, 503 filtered out**, cargo exit 101, compile 35.28s, test execution 0.01s. The output is retained in [cargo.log](verify-wipi-run-20261211T074135Z/cargo.log) and [result.json](verify-wipi-run-20261211T074135Z/result.json); source hashes were unchanged before/after the audit run.

| Actual line scenario | Initial patch result |
| --- | --- |
| Alpha 128→129, constant magenta key, 60-step green destination, black foreground | PASS, independent expected equation |
| Alpha 7→8, constant key `0x0460`, black destination, foreground `0x0400` | FAIL: second line pixel is `0x0000`, expected `0x0020` |
| Global key `0xf81f`→`0x1234`, alpha 128, white destination, foreground `0xf81f` | FAIL: second line remains `0xffff`, expected `0xfbff` |

The second failure follows the underconstrained refit signature. The third follows `MIX_KEYS` caching `(function,param,color)` without noticing changes to guest globals. The reviewer reported both reproductions to `korean-effects` and `lead`. The first audit attempt used ARGB for a 16-bit foreground in the dynamic-key test; that was a reviewer test error and is superseded by the corrected run above. Do not cite the first attempt as production evidence.

## ABI libraries, staging and APK

At review entry both `src/main/jniLibs` libraries were older prebuilts, with mtime 2026-12-10T02:55:13Z, before b628 (2026-12-10T13:46:46Z). [verify-wipi-initial-binaries.json](verify-wipi-initial-binaries.json) records ELF headers, sizes and hashes:

| ABI | Bytes | Initial SHA-256 |
| --- | ---: | --- |
| arm64-v8a | 47,835,496 | `b5ba3fcd2ee88ed2d67ff5e96b1ef6150a932bd34065974dd396133a7c9c5a14` |
| armeabi-v7a | 37,385,884 | `a694c4b194b63f34d5a97754386e7ba836944c732af0fa241adec3d824b9b6b0` |

The implementation collaborator reported that both earlier native build jobs exited 101 due to sparse-checkout omission of `data/binary_patches.toml`, before link. No new library was staged then. An existing target directory or intermediate `.rlib` is not a successful final two-ABI build.

The existing `app-debug.apk` (mtime 2026-12-11T04:48:02Z, 526,746,506 bytes, SHA-256 `dedc38eca744170e6082a098afecfccfb79e9f9dcc3f2eed70ddfedaa1a5e991`) and `app-debug_dp.apk` (mtime 04:50:50Z, 525,842,441 bytes, SHA-256 `bbed4044ea8fdf958ab84e78816105692d61ccc9d305dd06b7dfb10f4b3eec22`) both contain these exact initial WIE hashes for both ABIs. They do not contain the currently reviewed source patch.

The WIE Android Gradle module only consumes `src/main/jniLibs`. There is no Rust-build dependency in its Gradle task graph. The app checks native file existence and nonzero size, which cannot determine provenance. A green APK build from old jniLibs is not evidence that the pixel fix is shipped.

The reviewer does not run `assembleDebug`, which would write outside the authorized docs/tests area. `lead` handles the final APK build and supplies its concrete command/log. A final payload hash audit can be read-only. See [verify-wipi-reproducible-build.md](verify-wipi-reproducible-build.md) for reproduction and final gates.

## Final source and regression verification

`korean-effects` applied the follow-up without reviewer edits to production code. [verify-wipi-final-source.json](verify-wipi-final-source.json) binds the final reviewed source to the pinned base and lockfile. [verify-wipi-final-local.patch](verify-wipi-final-local.patch) is the final local delta, **+213/-41** (graphics +165/-4, pixel-op +48/-37), SHA-256 `b14b9b16e31e7b42c1ebfe6821b55cf0ffe35c39de5343221fdd9af930be5785`.

| Final file | SHA-256 |
| --- | --- |
| graphics.rs | `5a8618cca7f02b42302c2bccb7b06f9a8df8bf56e693458efe1bf73f92fe9a40` |
| graphics/pixel_op.rs | `6d32d58f0f80db1a858e7f20531ac2e9ff46324889054284b346e0f17c60f0b1` |
| Cargo.lock | `671ff77d5ddb156f5d4a489a54a12e4bae431540313940cb56dc7833bb2ada6b` |

The failures above describe only the initial file hashes. Both are **fixed and independently retested** in this final source. The follow-up changes 11 untagged probes to 22 tagged green probes, includes them before first alpha fitting as well as cache validation/refitting, and deletes the cross-draw `MIX_KEYS` cache. A tag has equal blue values in both operands, so it leaves the strength observation unchanged; a single key can remove at most one of the two differently tagged copies of a given green transition.

The old initial 8+32 recognition probes have only 237 arithmetic classes; for example they alias alpha 30/31. Adding the tagged probes to the initial `fit_mix` path is therefore material, not just a cache improvement. This is verified by code inspection and the independent first-alpha line test.

The updated [verify-wipi-final-probe-results.json](verify-wipi-final-probe-results.json) reads the actual production constructor and confirms **247 classes** for both argument orders. It exhaustively tests all **26 key/argument-order cases** where one of the probe operands can be the one key, with **no counterexamples**. Keys absent from the probe operands leave the unkeyed signature unchanged. This proves coverage of all ordinary-alpha arithmetic classes for the stipulated single-key equation; it does not expand the alpha domain beyond 0..=256 or prove arbitrary guest functions.

Final existing plotting command: **102 passed, 0 failed, 0 ignored, 403 filtered out**, test profile 2.02s, execution 0.32s, exit 0. The count increased by the two production regressions. Full evidence: [verify-wipi-final-existing-graphics.log](verify-wipi-final-existing-graphics.log).

Final independent line command: **6 passed, 0 failed, 0 ignored, 505 filtered out**, compile 34.50s, execution 0.02s, exit 0. [cargo.log](verify-wipi-run-20261211T081439Z/cargo.log) and [result.json](verify-wipi-run-20261211T081439Z/result.json) bind it to the exact final hashes and show source-before/source-after equality. The independent actual `draw_line` checks are:

- Alpha 128→129 uses the changed strength.
- Probe-key `0x0460` does not conceal alpha 7→8.
- Old key→ordinary color is blended after a global-key change.
- Ordinary color→new key preserves the background after a global-key change.
- Initial alpha 31 uses the correct arithmetic result.
- Sequence `[128] + [0..=256] + [128]` matches the guest equation for every actual line pixel, including both endpoints.

The missing resource is independently verified as restored verbatim from b628: `data/binary_patches.toml` Git blob `ddd2fae24c85d5136ab7e9fb476b6abefd11d8fb`, SHA-256 `cd299f70cc27f9508522d87e7bcb94ecd25de741d1676eb7828be981b3152657`. This is the tracked upstream file, not an empty replacement.

Remaining integration evidence: two successful ABI links, staging hashes and a new APK payload audit are still pending at this revision. The implementation collaborator reported that the subsequent arm64 build job `bash-feb19cfb02cb488e` also exited **101** and is inspecting its log before a retry; the cause is not yet independently established. Native source/math/host-line checks are green. No current claim is made that the final patch is already packaged or validated on a device.
