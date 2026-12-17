# IME Support

Lightweight client-side Fabric mod for smooth Japanese, Chinese, and Korean (CJK) IME input in Minecraft — with **zero Fabric API dependency**.

## Features

- **Zero Fabric API required** — ultra-lightweight (~220 KB), optional Mod Menu integration, and full vanilla Controls keybind sync.
- **Automatic gameplay IME switching** — disables CJK composition during gameplay so WASD/controls never get stuck, and restores your IME automatically in Chat, Signs, Anvil, Books, Command Blocks, and search boxes.
- **Custom in-game IME overlay (Windows)** — pure-Java Win32 TSF + IMM32 engine (no external `.dll`s) with themed Dark / OLED / Light vertical & horizontal candidate lists, inline preedit pill, mouse-click candidate selection, and live layout indicator badge.
- **Native macOS & Linux support** — Carbon TIS (macOS) and Fcitx5 / Fcitx4 / IBus (Linux X11 & Wayland) auto-switching with live layout badge.
- **Crisp CJK typography** — smooth 2× supersampled bilinear UI text and native OS CJK font fallback with proper regional Han Unification priority (JP / SC / TC / KR).
- **Auto-detected 5-language UI** — automatically matches Minecraft's language (English, Japanese, Simplified Chinese, Korean, Russian), defaulting to English for other locales.

## Platform Support Matrix

| Feature | Windows 7/10/11 | macOS | Linux (Fcitx5 / IBus) |
|---|---|---|---|
| Auto-disable IME during gameplay | Yes | Yes | Yes |
| Live keyboard/IME layout badge | Yes | Yes | Yes |
| Native CJK font fallback | Yes | Yes | Yes |
| Custom themed candidate list & preedit | Yes | OS native | OS native |

## License & Third-Party Notices

- **IME Support** is licensed under the **GNU Lesser General Public License v3.0 (`LGPL-3.0-only`)**. See [LICENSE](LICENSE) and [LICENSE-GPL-3.0.txt](LICENSE-GPL-3.0.txt) for full terms.
- Bundled UI font **Inter** (`assets/imesupport/font/inter_semibold.ttf`) is licensed under the **SIL Open Font License 1.1 (`OFL-1.1`)** by The Inter Project Authors. See [LICENSE-INTER-OFL.txt](LICENSE-INTER-OFL.txt).
