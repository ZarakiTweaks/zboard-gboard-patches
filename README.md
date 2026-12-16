<h1 align="center">ColorOS 17 Gboard Patches</h1>

<p align="center">
  Morphe patch that brings the ColorOS 17 frosted glass aesthetic, luminous contour lighting, dynamic Monet Enter accent, and 120fps touch physics to Gboard.
</p>

<p align="center">
  <a href="https://github.com/asev/coloros17-gboard-patches/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/asev/coloros17-gboard-patches?display_name=tag&label=Release&style=for-the-badge"></a>
  <a href="https://github.com/asev/coloros17-gboard-patches/releases"><img alt="Total downloads" src="https://img.shields.io/github/downloads/asev/coloros17-gboard-patches/total?label=Downloads&style=for-the-badge"></a>
  <a href="https://morphe.software/add-source?github=asev/coloros17-gboard-patches"><img alt="Add to Morphe" src="https://img.shields.io/badge/Morphe-Add%20Source-00A8FF?style=for-the-badge"></a>
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/badge/License-GPLv3-blue?style=for-the-badge"></a>
</p>

## Preview

<table>
  <tr>
    <td align="center"><img src="assets/screenshots/keyboard-main.png" width="260" alt="Main Keyboard"/><br/><sub>Main Keyboard</sub></td>
    <td align="center"><img src="assets/screenshots/toolbox-menu.png" width="260" alt="Toolbox Menu"/><br/><sub>Toolbox Menu</sub></td>
    <td align="center"><img src="assets/screenshots/emoji-panel.png" width="260" alt="Emoji Panel"/><br/><sub>Emoji Panel</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="assets/screenshots/text-editing.png" width="260" alt="Text Editing"/><br/><sub>Text Editing</sub></td>
    <td align="center"><img src="assets/screenshots/one-handed.png" width="260" alt="One-Handed Mode"/><br/><sub>One-Handed Mode</sub></td>
    <td align="center"><img src="assets/screenshots/settings.png" width="260" alt="In-App Settings"/><br/><sub>ColorOS 17 UI Settings</sub></td>
  </tr>
</table>

## Features

- **Frosted Glass & Live Cross-Window Blur**: Real-time backdrop blur behind the keyboard panel with rounded top corners, seamless gesture-bar extension, and Dark / Light / Auto glass palettes (with safe software-canvas guards to prevent snapshot crashes).
- **Luminous Contour Lighting (AGSL)**: Hardware-accelerated `RuntimeShader` rendering feathered top/bottom optical bevels, crisp 1–2 px edge hairlines, and dithered inner glass mist across the panel top rim, keys, and circular toolbar controls (with an LRU software fallback pre-Android 13).
- **Dynamic Wallpaper (Monet) Enter / Search Button**: Tracks Android 12+ system wallpaper colors with optional HCT vibrancy boost, preset/custom swatches, or a normal frosted key glass mode.
- **ColorOS Icons & Typography**: Loads native system OPPO Sans / One Sans when available (with customizable 80–130% key font scaling), replaces key & toolbar icons with ColorOS-style outlines (toolbox, mic, emoji, 3-state shift/caps lock, backspace, search/return/done/next), adds an optional pastel gradient Writing Tools icon and centered 7-bar spacebar waveform, and supports hiding top-row number hints and right-aligning pinned toolbar tools.
- **Cohesive Sub-Panel Theming**: Extends frosted glass and contour styling across the Toolbox overflow menu, Emoji/GIF/Sticker header & footer bars, Text Editing grid, Clipboard cards, Translate bar, Voice/Rambler bar, and One-Handed side buttons.
- **120fps Touch Motion, Popups & O-Haptics**: Area-weighted damped harmonic spring squeeze/rebound, AGSL fingertip spotlight, directional neighbor-key proximity glow, minimal monochrome key popups (or Stock Gboard), automatic Battery Saver / Reduce Motion fallback, and optional OPPO/OnePlus O-Haptics (`WaveformEffect 490`).
- **Built-in Live Settings Screen**: Adds a **ColorOS 17 UI** screen directly inside Gboard Settings with an inline typing box for instant live tuning.

## Installation (Morphe Manager)

### Option 1: One-Click Source Add
Tap the **Add to Morphe** badge at the top of this page (or open [`https://morphe.software/add-source?github=asev/coloros17-gboard-patches`](https://morphe.software/add-source?github=asev/coloros17-gboard-patches) on your phone) to register this repository in Morphe Manager.

### Option 2: Add Manually in Morphe Manager
1. Open **Morphe Manager** → **Patches** → **Add Source**.
2. Enter the GitHub repository: `asev/coloros17-gboard-patches` (or paste `https://raw.githubusercontent.com/asev/coloros17-gboard-patches/main/patches-bundle.json`).
3. Select **Gboard** (`18.8.3.1022711984-release-arm64-v8a` XAPK recommended; other versions can be patched with experimental version matching).
4. Ensure **ColorOS 17 UI & Glass** is checked, patch, and install.
5. Open **Gboard Settings → ColorOS 17 UI** to customize blur, glass opacity, contour glow, accent color, motion, and layout.

### Stacking with `jasonwu1994/Gboard-patches`
This patch is built to stack cleanly alongside [`jasonwu1994/Gboard-patches`](https://github.com/jasonwu1994/Gboard-patches) in the same Morphe patching pass (keeping Advanced Voice Typing / Rambler, AI Writing Tools, Clipboard Enhancements, etc.):
- When stacking both sources, **disable `Frosted Glass` and `Rounded Keyboard Panel`** from `Gboard-patches` so ColorOS 17 UI cleanly owns the blur and rounded panel layout (if left enabled, ColorOS 17 automatically detects external blur and avoids double-blurring).

## Compatibility

| Requirement | Support |
| --- | --- |
| **Gboard** | Tested on `18.8.3.1022711984-release-arm64-v8a` (XAPK); experimental support for other versions |
| **Backdrop Blur** | Android 12+ (API 31+) with cross-window blur enabled (gracefully falls back to frosted solid glass otherwise) |
| **AGSL Contour & Spotlight Shaders** | Android 13+ (API 33+) GPU `RuntimeShader` (software bitmap fallback on older APIs) |
| **O-Haptics (`EffectType 490`)** | OPPO / OnePlus devices with OPlus `LinearmotorVibrator` (optional toggle, off by default) |

## Building from Source

Requires **JDK 21** and Android SDK (set `sdk.dir` in `local.properties` or `ANDROID_HOME`).

```bash
# Build the Morphe patch bundle (.mpp) and regenerate patches-list.json
./gradlew :patches:buildAndroid :patches:generatePatchesList
```

The built bundle is written to `patches/build/libs/patches-<version>.mpp`.

### Local Dev Patching & ADB Testing
```bash
# One-time setup: downloads Morphe Desktop CLI, Gboard-patches .mpp, and creates a local dev keystore
./scripts/setup-tools.sh

# Build, patch alongside Gboard-patches under a side-by-side dev package, and install via ADB
./scripts/dev-deploy.sh stacked

# Or patch standalone on stock Gboard
./scripts/dev-deploy.sh standalone
```

### Publishing a New Release
1. Update `version` in `gradle.properties`.
2. Update `version`, `download_url`, `created_at`, and `description` in `patches-bundle.json`.
3. Run `./gradlew :patches:buildAndroid :patches:generatePatchesList` to regenerate `patches-list.json`.
4. Commit the updated metadata, push, and tag `v<version>` (e.g. `git tag v1.0.0 && git push origin v1.0.0`) — GitHub Actions (`.github/workflows/release.yml`) will automatically build, validate, and publish `patches-<version>.mpp` to GitHub Releases.

## Credits & Acknowledgments

- [Morphe](https://morphe.software/) for the patcher framework and Gradle tooling.
- [`jasonwu1994/Gboard-patches`](https://github.com/jasonwu1994/Gboard-patches) for Gboard Morphe architecture inspiration and seamless patch stacking.
- [`ItosEO/COUI-Kit`](https://github.com/ItosEO/COUI-Kit) and [`syedarhamraza/one-dialer`](https://github.com/syedarhamraza/one-dialer) for ColorOS 17 visual and motion design inspiration.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
