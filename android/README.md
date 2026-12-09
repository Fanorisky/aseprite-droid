# Aseprite Android port

This project builds the current Aseprite C++ application as an Android native library. It retains the editor, tools, document formats, animation, Lua scripting and extension code. The Android platform adapter supplies a fullscreen window, input, file access and lifecycle handling. This is a local development port, not an official Aseprite Android release.

The implementation uses Skia raster rendering on the CPU and presents pixels through `ANativeWindow`. Android GPU acceleration is not implemented. Source support for touch, pen pressure/eraser/hover, mouse, keyboard, IME, clipboard and recovery is present, but device behavior and performance remain unverified. Compilation or packaging success must not be treated as proof that the complete editor works on hardware. See [PORT_STATUS.md](PORT_STATUS.md) for the current verification state and [ORIGIN.md](ORIGIN.md) for provenance.

No emulator tests are run for this work because the requested VPS environment is resource constrained. The optional device tests below require a separately connected Android device; they are not part of the ordinary build.

## Files and Android document providers

Open and Save use Android's Storage Access Framework (SAF), without an all-files storage permission.

- **Open** copies the selected content URI to a persistent working file in the app's private documents directory. The mapping back to the URI is stored, and the app requests a persistable grant when the provider supports it. Files with identical names from different URIs have separate working directories.
- **Save** of a mapped working file writes the completed local file back to its original URI. A read-only or revoked grant reports failure; it is not silently treated as a successful provider save.
- **Save As → Save a file** selects one output document. Use it for a single `.aseprite`, PNG, GIF or other file. It grants access to that document only.
- **Save As → Choose a folder for animation or sprite sheet files** selects a SAF tree and returns a working output path in its staging directory. Related numbered frames, subdirectories and JSON metadata are written to that selected tree. A single-file grant cannot authorize sibling sequence or metadata outputs; use the folder option for those exports.
- **Open with / Share** imports supported incoming image, Aseprite, binary, ZIP and Lua content URIs. Aseprite's existing file handling determines whether an imported item is a document, script or extension package. Extension installation still uses the application's extension UI. SAF stages the file; it does not install or execute an untrusted script automatically in Java.
- **Share** grants another app read access to the explicitly chosen app file using a content provider. The provider does not expose arbitrary filesystem paths and does not allow writes.

Working files, URI mappings and editor configuration belong to the application. Removing the app removes its private staging and configuration. Cloud providers, revoked grants and process termination during a provider write still require device testing. Save critical work to a chosen document provider rather than assuming a private working copy is an independent backup.

## Input and recovery

The Android backend maps one-finger drawing, long-press right-click, two-finger pan/pinch, undo/redo gestures, mouse and pen events to Aseprite events. A touch bar exposes commands and sticky modifier keys for use without a physical keyboard. The on-screen keyboard commits Unicode text through JNI, including supplementary characters; special keys and composition are handled by the IME bridge. Android Back maps to Escape. Text and image clipboard adapters are implemented; the native selection retains its richer mask/palette data for copies originating in the same app process.

The native editor requests a bounded background backup on pause. Surface recreation and recovery code exist, but there is no verified guarantee against every Android process-death case. Hardware pen pressure, palm handling, IME vendor differences, multiwindow transitions and recovery need device validation.

## Desktop isolation

Android behavior is compiled behind `LAF_ANDROID` in shared C++ sources and
`ANDROID` in CMake. Desktop rendering, zoom math, clipboard, text input, menu
handling, and recovery retain their upstream implementations. Android IME event
members and touch bar fields are excluded from desktop class layouts.

To check the desktop-visible C++ changes against the upstream baseline, install
`unifdef` and run from the repository root:

```bash
python3 android/tests/check_desktop_isolation.py --baseline upstream/main
```

The check compares existing modified C++ files in Aseprite and LAF for Windows,
macOS, and Linux, ignoring comments and whitespace. The LAF baseline commit must
be present locally (it is the gitlink recorded by the upstream Aseprite commit).
This source check supplements compilation and tests; it does not run desktop GUI
or Android device tests. Android-only CMake sources and library search flags are
also conditional on `ANDROID`.

## Build requirements

The pinned build configuration is:

| Component | Version or setting |
| --- | --- |
| Android minimum / target / compile API | 26 / 36 / 36 |
| Android NDK | `28.2.13676358` |
| CMake used by Gradle | `3.31.6` |
| Android Gradle Plugin / Gradle wrapper | `9.2.1` / `9.4.1` |
| Java | 17 or newer supported by the pinned Gradle/AGP |
| Skia | tag `m124-08a5439a6b`, read from `laf/misc/skia-tag.txt` |
| Android ABIs | `arm64-v8a`, `x86_64` |

A Linux host also needs Git, Python 3, Ninja and a C/C++ compiler for the host generator. Clone Aseprite recursively so its submodules are available. Build tooling downloads require network access. Keep substantial free disk space for Skia and Android objects; the required space depends on ABIs and build variants.

The commands below explicitly limit compilation to two jobs. Gradle's worker limit is also two. Start with ARM64 on a constrained machine; x86_64 is optional for compatible hardware and is not a reason to launch an emulator.

```bash
# Run from the Aseprite repository root.
export ANDROID_HOME=/opt/android-sdk
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
export ASEPRITE_BUILD_JOBS=2
export ASEPRITE_ABIS=arm64-v8a
```

Install platform 36, the pinned NDK and CMake through Android's SDK tools if they are not already present. Set the correct local SDK location in `android/local.properties`:

```properties
sdk.dir=/opt/android-sdk
```

The Gradle CMake configuration requests version `3.31.6`. If using a matching externally installed CMake, add its installation directory (the parent of `bin/cmake`) as `cmake.dir` in `local.properties`. Do not point it at a different version.

### Build the host generator

A small separate CMake project builds `gen` for the host. It uses Aseprite's real generator, configuration and LAF base code without configuring the desktop editor or its X11 backend.

```bash
./android/build-gen.sh
```

The default output is `../deps/build-gen-host/bin/gen` relative to the Aseprite root. An explicit first argument changes the build directory.

### Build Skia for Android

```bash
./android/build-skia.sh ../deps/skia "$ANDROID_NDK_HOME"
```

The script checks out and verifies the tag in `laf/misc/skia-tag.txt`, synchronizes Skia dependencies, then builds the requested ABIs with the NDK. ARM64 libraries are placed in `../deps/skia/out/Android-arm64`; x86_64 uses `out/Android-x64`. The script refuses a Skia checkout whose HEAD does not match the pinned tag.

To build both supported ABIs, set `ASEPRITE_ABIS=arm64-v8a,x86_64` before running it. Host `gen` must remain a host executable; it must not be cross-compiled for Android.

### Build the APK

The Gradle defaults use the sibling `../deps/skia` and `../deps/build-gen-host` directories shown above. Override `aseprite.skiaDir` and `aseprite.genExe` with absolute paths when using other locations.

```bash
cd android
./gradlew --no-daemon --max-workers=2 assembleDebug \
  -Paseprite.abis=arm64-v8a
```

Expected debug artifact: `app/build/outputs/apk/debug/app-debug.apk`. To build the release variant:

```bash
./gradlew --no-daemon --max-workers=2 assembleRelease \
  -Paseprite.abis=arm64-v8a
```

Expected release artifact: `app/build/outputs/apk/release/app-release.apk`. The current release configuration uses the local debug signing key for personal sideloading; it is not a publication signing setup. Updates must use the same signing key as the installed application.

The native build keeps Lua and WebSocket code enabled. Desktop news and automatic updater features are disabled. Fonts, skins, palettes, strings, scripts and other `data/` assets are packaged into `data.zip`, installed into private app storage using a staging directory, and replaced after app updates.

## Optional verification on a physical device

Do not run these commands on an emulator in the constrained VPS environment. With an authorized USB/network-connected device, install the APK and inspect startup, drawing, selections, undo/redo, layers, timeline playback, file round trips, SAF exports, keyboard/pen input, clipboard and background recovery.

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n org.aseprite.android/.AsepriteActivity
```

Framework instrumentation source is included for provider staging, URI writeback, read-only errors, tree sequence/JSON export, extension fallback and share provider scope. It starts the real NativeActivity and is optional:

```bash
./gradlew --no-daemon --max-workers=2 assembleDebugAndroidTest \
  -Paseprite.abis=arm64-v8a
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w \
  org.aseprite.android.test/org.aseprite.android.DocumentStorageInstrumentation
```

These tests have not been run on a device during this porting session. They do not cover drawing tools, pressure latency, animation performance or all provider implementations.

A debuggable APK can also run a Lua script at startup using the `org.aseprite.android.TEST_SCRIPT` intent extra. The path must name an existing file inside the app's private `files` directory. The Java entry point rejects this hook for non-debuggable builds and for paths outside that sandbox. This is a test helper, not an external script execution feature.

## License

Aseprite's [EULA](../EULA.txt) section 2(g) allows compilation and modification for personal purposes or to propose a contribution. Section 2(b) prohibits distribution of the software to third parties, apart from the stated evaluation-version exception. This repository work does not grant permission to publish or distribute an Android APK. LAF and other components keep their own licenses and headers. No APK publication or upstream submission is performed by these build instructions.
