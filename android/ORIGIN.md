# Origin of the Android port

The upstream application baseline for this work is Aseprite commit `83d394b3ef422217504cd378a7dddffc8a250c48`, with its LAF submodule pinned to `67424920043b8bfe895bba4420e51b01e5ccb7d0` before local Android changes.

The Android platform and packaging implementation was adapted from the community repository `ArtByteFilip/aseprite-mobile`, revision `b726e458211af77691e22b7ac66ab49b82bd183e`. That reference supplied the initial NativeActivity/Java shell, LAF Android window/event/input backend, Skia raster presentation adapter, mobile touch-bar design and Android build scripts. Its independent imported repository history does not establish an exact corresponding upstream Aseprite base. The reference is not an official Aseprite Android release, and its README claims were not taken as evidence of successful Android runtime behavior.

This work adapts those pieces onto the upstream baseline above, retaining current editor code and desktop platform branches. It adds SAF document selection and URI writeback, export-folder trees, private staging and asset installation, sharing, IME and Unicode fixes, lifecycle/recovery handling, clipboard adapters, cross-build changes and optional validation tooling. Source headers and applicable original license notices are preserved. Added or modified application files remain governed by the Aseprite EULA; LAF files retain their MIT notices. Bundled third-party projects retain their respective licenses.

LibreSprite's Android build and `LibreSprite/ls-android-deps` were studied as architectural references for host generation, native packaging, assets, gestures and lifecycle. The port does not replace LAF/Skia with LibreSprite's SHE renderer. No claim is made that LibreSprite's GPL code can be incorporated into the EULA-covered Aseprite application without the relevant rights.

Aseprite remains subject to [EULA.txt](../EULA.txt), including the personal-purpose/source-contribution restriction in section 2(g), the distribution restriction in section 2(b), and preservation of copyright notices. This origin note does not change any license or authorize public APK redistribution. The work is local; no release publication, push or upstream pull request is implied.

Verification is tracked in [PORT_STATUS.md](PORT_STATUS.md). Android device runtime, input behavior, storage providers and recovery remain unverified until tested on hardware. The requested development environment does not run emulator tests.
