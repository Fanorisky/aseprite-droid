Android port completion requires verified application behavior, not compilation alone.

| Requirement | Evidence required | Status |
| --- | --- | --- |
| Current upstream editor retained | Main branch source and full app target, Lua enabled | Built |
| ARM64 and x86_64 native APK | Reproducible signed builds and ELF inspection | Built and verified |
| App opens and renders | Installed APK, screenshot and logcat | Pending |
| Tools, selections, layers and animation | GUI and Lua integration exercise | Pending |
| Document save and reopen | Pixel/frame/layer comparison after round trip | Pending |
| SAF open/save/export | System picker and URI writeback runtime checks | Static implementation; device pending |
| Touch, stylus, keyboard and IME | Event handling checks and runtime input | Static implementation; device pending |
| Pause/resume and recovery | Surface recreation and background save checks | Host recovery tests; device pending |
| Packaging and documentation | Clean reproducible instructions and deliverable APK | Built |

Original Aseprite application features remain the implementation target. Physical stylus pressure and real-device performance must be distinguished from emulator evidence.

The user requested no emulator testing because the VPS is resource constrained. No further emulator is launched. Validation uses native compilation, APK/ELF inspection, source review and lightweight host checks; device runtime remains unverified until the user tests the APK on hardware. Native compilation is limited to two jobs by default.
