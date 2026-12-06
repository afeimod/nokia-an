# Brick Game Simulator port — source and attribution

This entry adapts the actual game implementation recovered from the APK supplied with this project. It is not an independently written Tetris substitute.

## Original material

- Supplied archive: `俄罗斯方块机.apk` (2,510,065 bytes).
- Android package: `com.supersonic.brickgame`.
- Application: **Brick Game Simulator / 砖机游戏集合**, version **1.12**, version code **9**.
- Attribution string in the original DEX: **supersonicTeam, 2012**.
- APK SHA-256: `7cd96775616417887149af9945eaf7d7928ff5a8c81209d37ef3190ec403ae68`.
- `classes.dex` SHA-256: `e5ac40326f66603169328d7070487afb06e43c427023771aacf942cd56d9a4d4`.

No LICENSE, LICENCE, COPYING or NOTICE file, or open-source license grant, was found in the supplied archive. The recovered game code, images, sounds and font retain their respective owners' rights. The repository's license for original project code does not purport to relicense this imported material. This notice is attribution and provenance, not a grant of permission to redistribute the original material; distribution authorization has not been established by this analysis.

The original **DS-Digital Italic** font identifies **Dusit Supasawat, DS-Font 1998**, and says **All Rights Reserved** in its TrueType name table. No separate font license was included in the APK.

## Scope of the port

`BrickCore.java` contains the recovered `Game`, `ChooseGame`, `Tetris` (including `Figure`), `Racing`, `Snake`, `Arkanoid`, `Frogger` and `GameOver` classes as instance-owned inner classes. The five original selectable games retain their original A–E order, 0–10 menu speed/level ranges, piece definitions, movement, collision rules, score awards, lives, progression, menu frame data and hold acceleration periods.

`BrickGameView.java` replaces only the old Android Activity/SurfaceView integration. It draws the original 10×20 board, 4×4 auxiliary display, bitmap labels, status icons and digital numbers using the original game-screen proportions. The flat LCD background color `#B1C2B1` was measured from the supplied screen image. The handset background, bezel, branding, original on-screen buttons, Mobclix advertising, ACRA crash reporting, network access, settings Activity and unused `RoadPassing` class are excluded. The entry opens on the original game-selection screen; the vendor splash and startup music are not played. Their small text resource and startup audio remain in the source asset set for traceability.

All 41 imported display/menu/font/audio files in `app/src/main/assets/brick-game` are byte-for-byte copies. `provenance.json` records their original APK paths and SHA-256 values, plus instruction fingerprints and DEX offsets for 183 original game methods (including anonymous timer classes). These fingerprints identify the source implementation; the Java adaptation naturally has different bytecode.

## Recovery and adaptations

The source was recovered with **jadx-core 1.5.3 / jadx-dex-input 1.5.3** in an isolated temporary analysis directory. The decompiler and its dependencies are analysis tools only and are not shipped or added as application dependencies.

Explicit changes from the old APK:

1. All global Activity/display state and originally static game timers become per-entry state. A single dedicated scheduler serializes input and game callbacks, publishes immutable display snapshots, and cancels obsolete generation callbacks. No original ad, analytics or crash-upload code is imported.
2. Android handset key down/up events replace the original touch-button flags. The original hold timers remain responsible for repetition. Host suspension clears held keys and freezes state; resuming does not cancel a live game's manual pause or start a selection.
3. Application-wide mute and the simulator's own persisted sound switch are combined. Original short sound effects are played through Android `SoundPool`; no network or telephone permission is needed. Vibration is left to the host handset feedback.
4. The reconstructed Tetris `drawFigure` outer switch uses the original shared-return control flow verified with jadx SIMPLE mode. RESTRUCTURE mode incorrectly emitted fallthrough between all seven shape families. A decompiler temporary-register alias in the rotation wall adjustment was restored to `virtCoords[1][j]`.
5. Two reproduced old-core input boundary defects receive narrow guards: rotating a piece cannot extend below the bottom of the board, and Frogger cannot jump above its row-7 goal while waiting for its award tick. Frogger speed is capped at the original menu maximum of 10 when starting another round, preventing eventual invalid timer periods.
6. Host preferences store per-game high scores in a separate `brick_original_1_12` preferences file. Resetting the simulator returns to game selection and resets the current score/lives while keeping high scores.

## Host integration

Create `new BrickGameView(context)` and embed that View within the existing LCD content area. There is no new Activity, manifest entry, native library, resource identifier, or Gradle dependency.

Call:

- `keyDown(int androidKeyCode)` once on physical down and `keyUp(int androidKeyCode)` once on release. The View also overrides Android `onKeyDown/onKeyUp`.
- `onHostPause()` for an overlay/help screen or Activity suspension. A running game remains manually paused after return.
- `onHostResume()` when visible again. The user must explicitly press Start to continue a paused game.
- `release()` when leaving permanently; the method is idempotent.
- `setMuted(boolean)` for the parent application's global sound gate.
- `toggleSound()` / `isSoundEnabled()` for the independent simulator sound preference.
- `resetToMenu()` after the host's new-game/select-game confirmation. The sequence pause → reset → resume remains on CHOOSE until an explicit Start.

Key mapping:

| Android key | Original control |
| --- | --- |
| DPAD or 2 / 4 / 6 / 8 | Up / left / right / down |
| DPAD_CENTER, ENTER or 5 | Rotate/action; select next A–E game in CHOOSE |
| SOFT_LEFT, CALL or 0 | Original pause/start button |
| 3 | Independent simulator sound switch |
| 7 or 9 | Reset to game selection (the host may intercept for confirmation) |

Other keys return false for host routing. The parent supplies first-use help and its own exit/options/menu handling.

Original hold periods are retained: Tetris left/right after 170 ms at 100 ms intervals, down at 55 ms; Arkanoid left/right after 100 ms at 60 ms intervals; accelerated action in racing/snake/Arkanoid at 100 ms. The host must not add a second repeat timer. Racing/Snake/Arkanoid use action to accelerate; Snake/Arkanoid action also starts their initially waiting game.

## Validation

`BrickCoreTest` runs on the host JVM with a virtual clock and real imported menu assets. It covers the original five-game order/wrap, frame data, menu ranges, duplicate key suppression, all 28 original piece/rotation definitions, two-line 300-point scoring and high-score persistence, hold/release, host pause/resume/reset, independent sound gates, instance isolation, release, all-game input smoke tests, and the two boundary guards. The View and core compile independently against Android API 35 with Java 17 source/target. Full application build and handset UI integration are handled by the parent task.
