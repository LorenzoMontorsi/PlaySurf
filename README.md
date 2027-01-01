# PlaySurf

PS3 games on Android (arm64), a sister project of
[WindSurf-Android](https://github.com/LorenzoMontorsi/WindSurf-Android).

PlaySurf is a small app around a native ARM64 PS3 core: [ARMSX3](https://github.com/ARMSX2/ARMSX3),
the Android port of [RPCS3](https://github.com/RPCS3/rpcs3). The emulation is entirely the
core's; PlaySurf adds a plain launcher and WindSurf's on-screen controller.

- **Firmware from Sony**: one button reads Sony's PS3 update list and downloads the current
  system software (PS3UPDAT.PUP) from Sony's own server, then installs it. A PUP you already
  have can be installed from a file instead.
- **Games where they are**: disc dumps (folders with `PS3_GAME`), `.iso` images and PSN/HDD
  titles are found in `/sdcard/PlaySurf/games` and in any folder you add. `.pkg` files found
  there (or picked) are installed into the emulated hard disk.
- **Controls**: WindSurf's touch pad (DualShock 3 layout, PS button, editable layout), and
  any Bluetooth/USB gamepad.
- Each game runs in its own process; quitting ends it, so the next game starts clean.

No PS3 firmware, games, keys or other files of Sony's are included. Use your own console's
games: dump your discs, and install your own PSN purchases with their licence files.

## Requirements

- Android 13 or newer, arm64 with ARMv8.2 (dot product, FP16): Snapdragon 8 Gen 1 and
  newer, Dimensity 8000/9000 and newer, recent Exynos/Tensor.
- Vulkan 1.1. Heavier games need a flagship-class GPU; see
  [RPCS3's compatibility list](https://rpcs3.net/compatibility) for how a game behaves on
  the emulator itself.

## Building

The core is built on Linux (WSL on Windows), the APK anywhere Android builds run.

```sh
scripts/build-core.sh          # Linux/WSL: ~4 GB of sources, a long first build (LLVM, RPCS3)
scripts/build-apk.sh release   # writes dist/PlaySurf-<version>-release.apk
```

`build-core.sh` downloads the NDK and CMake versions ARMSX3 builds with into its work folder
(`~/playsurf-build`), checks out the ARMSX3 commit pinned in `core/armsx3.rev`, applies
`core/patches/*.patch`, builds `libarmsx3-core.so` and the JNI glue `libarmsx3-jni.so` (ARMSX3's
`native-lib.cpp`, see `native/CMakeLists.txt`), strips both and puts them in
`android/app/src/main/jniLibs/arm64-v8a/`.

## Layout

| Path | What |
|---|---|
| `core/armsx3.rev` | the ARMSX3 commit PlaySurf is built on |
| `core/patches/` | PlaySurf's changes to it, applied in order |
| `native/` | build of the JNI glue |
| `android/app/.../com/armsx3/core/` | the classes the glue and the core call by name (JNI) |
| `android/app/.../playsurf/` | the app: library, firmware download, game screen |
| `android/app/.../playsurf/controller/` | the on-screen pad, from WindSurf |

## Licence

GPL-2.0-only, the licence of RPCS3 and ARMSX3, whose code the APK contains. See `LICENSE`.
The controller code comes from WindSurf-Android (LGPL-2.1), relicensed here under the GPL as
the LGPL allows.

PlayStation and PS3 are trademarks of Sony Interactive Entertainment. PlaySurf is not
affiliated with or endorsed by Sony, RPCS3 or ARMSX3.
