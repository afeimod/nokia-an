# Third-party licenses and notices

Nokia Ultra's original code is licensed under **GNU GPL version 3 only (GPL-3.0-only)**; see the repository-root `LICENSE`. Independent third-party components retain their original licenses and copyright notices. That project-code license does not grant additional rights to firmware, fonts, trademarks, media or other assets.

The application provides **设置 → 开源协议**. Full texts and notices are bundled for offline reading; project-source links open only when selected. The packaged index is `app/src/main/assets/open-source/catalog.json`, with scope and modification notes in `app/src/main/assets/open-source/NOTICE.txt`.

| Component | License / notice | Local source of original text |
| --- | --- | --- |
| EKA2L1 | GPL-3.0-or-later | `runtime/eka/LICENSE` |
| JL-Mod / J2ME Loader | Apache-2.0; independent components retain their licenses | `runtime/jlmod/LICENSE`, `runtime/jlmod/src/assets/licenses.html` |
| HQX | LGPL-2.1-or-later | `runtime/jlmod/src/assets/licenses/HQX-LICENSE.txt`, `PresentationShaders-NOTICE.txt` |
| xBR-lv2 | MIT | `runtime/jlmod/src/assets/licenses/xBR-LICENSE.txt`, `PresentationShaders-NOTICE.txt` |
| Ruffle | MIT OR Apache-2.0 | `app/src/main/assets/browser/LICENSE_MIT`, `LICENSE_APACHE`, `THIRD_PARTY_NOTICES.txt` |
| Noto fonts | OFL-1.1 | `app/src/main/assets/browser/LICENSE_Noto_OFL`, `LICENSE_NotoSansSC_OFL` |
| AndroidX, Material, Kotlin and Apache-licensed Java dependencies | Apache-2.0; see component notices | App/runtime Gradle dependencies and preserved upstream notices |
| NoNonsense-FilePicker fork | MPL-2.0 | Upstream JL-Mod notices; full MPL text bundled |
| ASM | BSD-3-Clause | Original ASM license bundled |
| MobileFFmpeg | LGPL-3.0 | Upstream JL-Mod notices; LGPL-3.0 and incorporated GPL-3.0 texts bundled |
| Nokia M3G implementation | EPL-1.0 | Original source headers under `runtime/jlmod/src/cpp/m3g/`; EPL text bundled |
| TinySoundFont | MIT | `runtime/jlmod/src/cpp/mmapi_tsf/TinySoundFont/LICENSE` |
| Supersonic Brick Game Simulator 1.12 (user-supplied APK) | No open-source license identified; original rights retained | `app/src/main/assets/brick-game/NOTICE-brick-game.md`, `provenance.json` |
| WIE / Mini Korean handset runtime | MIT; Rust dependencies retain their own licenses | `modules/wie-core/src/main/assets/open-source/WIE-MIT-LICENSE.txt`, `cargo-dependencies.csv` |
| FCEUX (FC) | GPL-2.0-or-later, with original source copyright notices | `modules/console-core/src/main/assets/legal/NOTICE-FCEUX.txt`, `LICENSE-FCEUX.txt` |
| Snes9x (SFC) | Original **noncommercial** license | `modules/console-core/src/main/assets/legal/LICENSE-snes9x-upstream` |
| mGBA (GB/GBC/GBA) | MPL-2.0 | `modules/console-core/src/main/assets/legal/LICENSE-mGBA-upstream` |
| Genesis Plus GX (MD) | Original **noncommercial** license; independent components retain their licenses | `modules/console-core/src/main/assets/legal/LICENSE-Genesis-Plus-GX.txt` |
| Geargrafx (PCE) | GPL-3.0; original upstream full text preserved | `modules/console-core/src/main/assets/legal/LICENSE-Geargrafx.txt` |
| FDS `disksys.rom` BIOS image | No separate redistribution license identified; rights remain with original rightsholders | `app/src/main/assets/portable-bios/NOTICE-disksys.md`; SHA-256 `99c18490ed9002d9c6d999b9d8d15be5c051bdfa7cc7e73318053c9a994b0178` |

**Portable-console distribution scope:** Snes9x and Genesis Plus GX do not grant permission to sell the cores or use them in commercial products/activities. The user's ownership of NesStation does not override upstream component terms. This integration is not an assertion of commercial redistribution rights. The FCEUX source attribution is not FCEUmm; Genesis Plus GX must not be described as GPL-2.0. Complete source and other license obligations still apply to actual distributions, including the user-provided dynamic core binaries.

## Source and modifications

EKA2L1 binaries are pinned to [afeimod/EKA2L1-Mod at b2c393130083f133bd100f65f6142ed8d21e33c6](https://github.com/afeimod/EKA2L1-Mod/tree/b2c393130083f133bd100f65f6142ed8d21e33c6); see `tools/fetch-eka-runtime.py` and its runtime manifest. JL-Mod derives from [woesss/JL-Mod](https://github.com/woesss/JL-Mod) and [J2ME Loader](https://github.com/nikita36078/J2ME-Loader). Retain copyright and license headers in all modified files.

Nokia Ultra adapts runtime hosting, LCD rendering and input, bitmap reconstruction, and presentation-filter chaining. See the checked-out runtime/application sources and existing release history for the actual modifications. Upstream URLs alone do **not** supply the complete corresponding source of this modified application. Distributors must provide the corresponding source and other materials required by GPL/LGPL and other applicable licenses for their actual release. Adding this page does not claim that those separate obligations have been fulfilled or create a new written source offer.

The JL-Mod HTML is preserved as an **upstream historical attribution list**, not an assertion that every historical dependency or version is active. Ruffle's notices separately document the active 0.4.1 compatibility player and retained 0.8.0 resources.

## Assets and rights outside these code licenses

Nokia names/trademarks, firmware/ROM images, handset images, startup video, firmware audio, games, and user-supplied content retain their respective rights. The code licenses do not grant rights to those assets. Existing asset provenance remains in the asset source records.

The existing AnwindWeb reference resources include SimHei without an identified separate redistribution grant; neither Ruffle's code license nor Noto's font license extends to that font or the rest of the reference project. Preserve `browser/THIRD_PARTY_NOTICES.txt`, `font-sources.json` and `anwind-reference.json`. No new permission is asserted here.

## Bundled full-text copies

The copies in `app/src/main/assets/open-source/` preserve the original runtime/license texts. LGPL-3.0 and MPL-2.0 copies come from the system's unmodified `/usr/share/common-licenses/` collection. Component-specific copyright notices accompany the generic texts. See the packaged catalog for every offline document and source link.
