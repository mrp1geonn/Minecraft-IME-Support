# IME Support

Client-side Fabric mod for **Minecraft 1.21.11** that adds smooth Japanese, Chinese, and Korean (CJK) IME input with **zero Fabric API dependency** (~223 KB).

## Requirements

- **Minecraft:** `1.21.11`
- **Mod Loader:** Fabric Loader `>=0.16.0`
- **Java:** `21+`
- **Fabric API:** **Not required** (optional **Mod Menu** integration is supported)

## Features

- **Zero Fabric API required** — standalone client-side mod with optional Mod Menu button and bidirectional sync with vanilla **Controls → Key Binds**.
- **Automatic gameplay IME switching** — disables CJK composition during gameplay so `WASD` and movement keys never get stuck, and automatically restores your IME in Chat, Signs, Anvil, Book & Quill, Command Blocks, and search boxes.
- **Custom in-game IME overlay (Windows)** — pure-Java Win32 TSF + IMM32 engine (no external `.dll` files) with:
  - Inline preedit pill at the text cursor
  - **Vertical** and **Horizontal** candidate popups
  - Mouse-click candidate selection
  - Live keyboard/IME layout badge (`JP あ`, `JP ア`, `JP A`, `ZH 中`, `KO 한`, `RU`, `EN`, etc.)
- **Cross-platform support** — built primarily for **Windows 10/11**, with native **Linux** (Fcitx5 / Fcitx4 / IBus) and **macOS** (Carbon TIS) auto-switching + live layout badge, plus legacy IMM32 support for **Windows 7/8/8.1**.
- **Clean customizable UI** — press **`Delete`** (rebindable) or open via **Mod Menu**:
  - **Dark**, **OLED** (`#000000`), and **Light** themes
  - Optional downsampled backdrop blur + opacity slider (1% precision)
  - Draggable and resizable window with saved geometry
  - **Auto-Unload** (0 B idle GPU atlas footprint) and **Keep in RAM** memory modes
- **Crisp typography** — bundled **Inter** font (`OFL-1.1`) rendered via 1:1 physical-pixel FreeType Light Auto-Hinting with native OS CJK fallback fonts.
- **5-language UI** — automatically follows Minecraft's language (**English**, **Japanese**, **Simplified Chinese**, **Korean**, **Russian**).

## Platform Support

| Feature | Windows 10 / 11 | Windows 7 / 8 / 8.1 | Linux (Fcitx5 / IBus) | macOS |
|---|---|---|---|---|
| Auto-disable IME during gameplay | Yes | Yes | Yes | Yes |
| Live layout indicator badge | Yes | Yes | Yes | Yes |
| Native CJK font fallback | Yes | Partial | Yes | Yes |
| Custom in-game candidate popup & preedit | Yes (TSF + IMM32) | Yes (IMM32) | OS native | OS native |

## Building from Source

Requires **JDK 25** to run Gradle / Fabric Loom (`1.19.7`), targeting Java 21 bytecode:

```bash
./gradlew build
```

The built mod jar is output to `build/libs/imesupport-<version>.jar`.

## AI Disclosure & License

- **Code:** Developed with AI assistance.
- **Mod Icon:** Hand-drawn by `mrp1geonn`.
- **License:** **GNU Lesser General Public License v3.0 (`LGPL-3.0-only`)** — see [LICENSE](LICENSE) and [LICENSE-GPL-3.0.txt](LICENSE-GPL-3.0.txt).
- **Third-Party Font:** **Inter** (`assets/imesupport/font/inter_semibold.ttf`) is licensed under the **SIL Open Font License 1.1 (`OFL-1.1`)** — see [LICENSE-INTER-OFL.txt](LICENSE-INTER-OFL.txt).
