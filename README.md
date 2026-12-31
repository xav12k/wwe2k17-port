# WWE 2K17 for Android

An unofficial Android port of the Xbox 360 version of WWE 2K17, **made by Shadow Xavier**. The game's code is translated ahead of
time into C++ (static recompilation, [ReXGlue SDK](https://github.com/rexglue/rexglue-sdk)) and drawn with Vulkan. It is not an
emulator.

> **No game content here.** This repository has no game files, no pictures from the game and no recompiled game code. You need your
> own legally obtained copy of WWE 2K17. See [DISCLAIMER.md](DISCLAIMER.md).

## What it does

- Matches, entrances, menus, saves and DLC from your own copy
- Frame generation: 30 shown at 60 (cooler), or 60 shown at 120 on strong phones ([how](docs/FRAME_GENERATION.md))
- Frame skip for weak phones: the GPU draws every 2nd frame while the game keeps its pace (frame generation is off with it)
- Resolution from 360p to 1440p, dynamic resolution, a sharpening upscaler
- Less heat: the resolution goes down a step before the phone gets too hot
- Touch controls and gamepads ([controls](docs/CONTROLS.md)), a mods folder, your own graphics driver

## Building

`.github/workflows/build.yml` builds the engine and the app. The recompiled code, the launcher's pictures and the signing key are kept
in a private place; the finished APK is locked, because it holds the recompiled game code. To build it yourself:

1. Make the recompiled code from your own `default.xex` with `rexglue codegen` and `wwe2k17_manifest.toml` (into `generated/default/`).
2. Add your own `assets/intro.mp4`, `android/res/` (app icon), `android/assets/` pictures and `android/debug.keystore`.
3. Run `tools/android/build_sdk.sh`, `build_game.sh`, `build_framegen.sh` and `build_apk.sh`.

## Credits

- [ReXGlue SDK](https://github.com/rexglue/rexglue-sdk) (Tom Clay and contributors), based on Xenia (Ben Vanik and contributors)
- [WWE 2K14 Recomp](https://github.com/jarrodfeng/wwe2k14-recomp) by Jarrod: the renderer work and most engine patches (BSD 3-Clause)
- [WWE '13 Recomp for Android](https://github.com/dzepdzep/wwe13-recomp-android) by dzepdzep: speed and heat fixes (BSD 3-Clause)
- The WWE 2K15 and WWE 2K16 Android ports: several fixes
- [WWE2K17iOS](https://github.com/ibuhs/WWE2K17iOS) by ibuhs: the idea for the GPU wait heat fix
- [Bloodframe](https://github.com/ducvd89/bloodframe) (MIT) and MAKO FG by Eugenio Segala (CC BY-NC 4.0, downloaded by the app, not included)
- [libadrenotools](https://github.com/bylaws/libadrenotools) (BSD 2-Clause), [SDL](https://github.com/libsdl-org/SDL) (zlib)

## Licence

BSD 3-Clause ([LICENSE](LICENSE)): you may use this code, but you must keep the credits above and the licence text. The licence covers
only the code written for this project, not the game. WWE 2K17 and all its content belong to their owners; this project has nothing
to do with them.
