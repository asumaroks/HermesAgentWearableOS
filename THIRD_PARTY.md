# Bundled assets

- xterm.js 5.5.0, MIT, https://github.com/xtermjs/xterm.js — JS/CSS under `app/src/main/assets/terminal`, license in the same directory.
- qrcode-generator 1.4.4, MIT, https://github.com/kazuhikoarase/qrcode-generator — JS under `companion`; original copyright/license headers retained.
- Gradle wrapper 8.13, Apache-2.0, https://github.com/gradle/gradle — generated wrapper scripts and JAR.

Dependency coordinates and versions are declared in the Gradle build files. Existing third-party comments are preserved.

- Termux terminal-emulator Java sources, commit `8629e632fcb95da272221be327db653fb24befe9`, https://github.com/termux/termux-app. Sources preserved verbatim under `app/src/main/java/com/termux/terminal`; upstream licensing notice in `TERMUX-LICENSE.md`, GPLv3 text in `LICENSE`. Native terminal uses only the emulator with a WebSocket output adapter. Existing source comments are unchanged. xterm assets are retained from the recovered implementation but are not the Wear renderer.
