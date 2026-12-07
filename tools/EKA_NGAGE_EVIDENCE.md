# EKA firmware and N-Gage installation evidence

## Provenance

The local EKA source remote is `https://github.com/afeimod/EKA2L1-Mod.git`, at commit `b2c393130083f133bd100f65f6142ed8d21e33c6`. Its working tree already contained local changes; those were retained. This task does not replace that fork with upstream or claim an upstream merge.

Official upstream master inspected through GitHub API was commit [`f996cc0d99849f1877a2af5ee8031270267252e9`](https://github.com/EKA2L1/EKA2L1/commit/f996cc0d99849f1877a2af5ee8031270267252e9).

Primary official Android sources:

- [Emulator.java](https://github.com/EKA2L1/EKA2L1/blob/f996cc0d99849f1877a2af5ee8031270267252e9/src/emu/android/app/src/main/java/com/github/eka2l1/emu/Emulator.java): native SIS install results, device firmware identities, and distinct N-Gage card JNI entry point.
- [AppsListFragment.java](https://github.com/EKA2L1/EKA2L1/blob/f996cc0d99849f1877a2af5ee8031270267252e9/src/emu/android/app/src/main/java/com/github/eka2l1/applist/AppsListFragment.java): N-Gage card installation is separate from SIS installation; card errors 1–4 are distinguished and successful installation refreshes/restarts the application listing. Device shortcuts identify firmware codes rather than assuming a device-list index.
- [PR #677](https://github.com/EKA2L1/EKA2L1/pull/677): primary history for the native N-Gage game-card installer and legacy stub/registration handling.

The standalone N-Gage2 installer UID is proven by the supplied executable and registration headers, not by an upstream hardcoded UID. Official upstream Android has no special `.n-gage` install JNI API in the inspected Java adapter. The firmware's guest importer must perform this installation.

## Source archive inventory and selected device

The original archive remains unchanged. SHA-256: `af542b0c1d145ae6a0e93de42eb31f351f9a5d09598ee5858b591e303aacfad8`. It contains 28,116 entries, including multiple devices and shared user disks:

| Device | Firmware metadata | Treatment |
| --- | --- | --- |
| N-Gage QD | RH-29 / epoc6 / machine UID 270512817 (`0x101FB2B1`) | Extract only its ROM and Z drive; register isolated C/D/E |
| Nokia N70 | RM-99 / epoc81a | Excluded |
| Nokia 5320 | RM-409 / epoc93fp2 | Excluded from QD preset; existing separate preset retained |
| Nokia 700 | RM-670 / epoc100 | Excluded |

QD ROM is 19,464,192 bytes. Its Z drive contains 1,153 files / 16,093,707 bytes. Version resource identifies `V 04.24`, `01-09-2005`, `RH-29`, `(c)NMP`; language variant C4. The generated QD ZIP contains these 1,154 ROM/Z files and one rewritten metadata file: 1,155 members / 35,558,032 expanded bytes. Shared C/E drives, games, and other devices are excluded. The generated manifest records the full original metadata/inventory and selected per-file hashes.

The N-Gage2 repair asset contains the Games client, standalone importer, and the inspected installed-package dependency/embedded closure: 11 packages, 299 files, 6,675,104 expanded bytes. Files are selected through package registry ownership records, not by copying the source's entire C/E drives. Existing 5320 split preset already includes these client components; the small additive asset repairs missing files while preserving existing files.

## Runtime and installer behavior

One JNI singleton uses one `files/eka` root. Firmware identities are registered before its first native start. Selection resolves firmware code, then uses native temporary boot and persisted selection branches; changing the directory of an initialized singleton is rejected. Destructive `rescanDevices` is not used. A missing newly registered device asks for app restart.

| Profile | C/D/E | Z |
| --- | --- | --- |
| `NOKIA_5320` | `data/drives/{c,d,e}` | `data/drives/z/rm-409` |
| `NGAGE_QD` | `data/drives/rh-29/{c,d,e}` | `data/drives/z/rh-29` |

QD catalogs scan EKA1 AIF registration headers as well as resource registrations. ROM-only entries remain hidden; matching live C/D/E registrations take precedence. Per-profile observed UID caches prevent catalog leakage.

As of 0.2.5, N-Gage1 cards are permitted only in QD and follow the user's directory-copy rule rather than the native single-card API: copy archive `System` trees into `files/eka/data/drives/rh-29/e/`; only when there is no `System`, map `apps` trees to `system/apps`. Matching is case-insensitive and existing target spelling is reused. The complete merged mapping is preflighted; different existing content is rejected before publication and only newly created paths are rolled back on failure. Successful copies trigger one guest-server refresh. The upstream native card entry point remains available but is not used by this path. SIS remains a separate native installer.

N-Gage2 is permitted only in the 5320 profile. The inspected executable `c:/sys/bin/ngiinstaller.exe` and its registration carry UID `0x20007B38`; the Games shell `e:/sys/bin/ngiplay0x20003b78.exe` carries `0x20003B78`. These identities document the supplied client; they are no longer prerequisites for merely copying an installation container.

As of 0.2.5, importing `.n-gage` publishes a durable pending container at the explicit shared path `files/eka/data/drives/e/n-gage/`, without launching the platform or importer, or resetting the guest. The host prompts the user to open the Games platform manually so its own auto-installer can process the pending file. The pending-packages UI only counts and explains this step. Copying a container, or its subsequent disappearance, does not prove successful game installation.

## MainActivity integration contract

Use `new EkaRuntime(context, handset.isQd() ? Profile.NGAGE_QD : Profile.NOKIA_5320)`.

Close the old guest/session/surface, invalidate stale UI/catalog callbacks, and serialize profile changes and runtime work on the same worker. Reject switches during install. Both firmware profiles keep the same emulator root.

Use `driveRoot(char)`, `packageRegistryDirectory()`, and `inspectPackageOwnership(uid, packages)` for storage and uninstall. Do not reconstruct shared-drive paths in the UI.

`installAuto` retains the result fields for compatibility but N-Gage2 returns `requiresClientLaunch=false` and `clientUid=0`. The UI uses the `NGAGE2` kind to label this as a copied pending package and explicitly asks the user to open the platform manually. `pendingNgage2Packages()` inventories the shared inbox; MainActivity's pending-packages action never launches anything. The legacy `continueNgage2Installation()` adapter only returns the Games identity, has no launch side effect, and is not invoked by MainActivity.

Before QD native initialization or firmware selection, `prepare` invokes the one-time legacy migration after preset extraction. Only shared E: `system/apps/{6R21,ZHEN,mb2}` move to RH-29 E: `system/apps`. Existing target data is retained, conflicting source content is archived under RH-29 E: `.qd-legacy-conflicts/`, and a completion marker is committed after successful cleanup. A failed attempt can be retried.

## Validation and practical limit

Commands run successfully:

```text
python3 tools/build-qd-preset.py --check
python3 tools/build-ngage2-client-preset.py --check
python3 tools/test-eka-device-install.py
```

The host regressions compile actual runtime/policy/helper Java sources with minimal Android stubs and a deterministic fake JNI boundary. They extract real generated assets and verify preserved files/metadata, ROM length, isolated drive paths, one-time legacy QD migration, durable shared pending imports, duplicate rejection, no launch/reset for a container copy, wrong-profile rejection, System/apps extraction and merge rules, conflicting-content rejection, ZIP traversal rejection, symbolic-link guards, one-time refresh, legacy ROM filtering, unsigned AIF UID, stale runtime rejection, and rejection of conflicting QD metadata before publishing firmware. These checks exercise host logic rather than native game compatibility.

This verifies host-side extraction and Java routing. It does not substitute for an Android device run of the native core, a QD game launch, or a real `.n-gage` guest installation. No native rebuild, full Gradle build, commit, push, or firmware-source rewrite was performed by this workstream.
