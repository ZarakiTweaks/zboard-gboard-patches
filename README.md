# ColorOS 17 Gboard Patches (Morphe)

Standalone Morphe patches that transform **Gboard** with the **ColorOS 17** frosted-glass design language, luminous top & bottom contour glow (*凝光视效*), dynamic wallpaper (Material You / Monet) Enter button, 120 fps damped-spring touch physics, fingertip AGSL spotlight glow, glass key preview popups, and optional native ColorOS O-Haptics (`WaveformEffect 490`).

Designed to work **100% standalone** on stock Gboard **and** stack cleanly in a single Morphe pass alongside [`jasonwu1994/Gboard-patches`](https://github.com/jasonwu1994/Gboard-patches) (keeping **Rambler / Advanced Voice Typing**, AI Writing Tools, Clipboard Enhancements, etc.) with zero bytecode collisions.

## Included Features
- **Live Cross-Window Backdrop Blur + Seamless Nav Bar** (`BackgroundBlurDrawable` via `ViewRootImpl` with software-canvas `CopyImageView` crash protection and graceful coexistence if jasonwu's `Frosted Glass` is also enabled).
- **ColorOS 17 Luminous Contour Glow (`CouiContour` AGSL `RuntimeShader`)** — continuous $L_p$ squircle SDF, brighter top specular rim, softer bottom catchlight, smooth vertical side fade, and soft inner glow on the keyboard panel top edge, keycaps, and circular toolbar buttons (pre-cached per geometry for locked 120 fps typing).
- **Dynamic Wallpaper (Monet) Enter Button** — live Android `system_accent1_*` extraction + ColorOS HCT chroma enhancement, optional soft colored caustic outer halo, and automatic WCAG contrast foreground tinting (plus COUI Blue, Rose Pink, Emerald, Amber, and Custom Hex options).
- **120 fps ColorOS Touch Motion & O-Haptics** — area/aspect-calibrated damped harmonic spring press & rebound (`CouiPressMotion`), fingertip radial AGSL spotlight (`CouiSpotlight`), frosted glass key preview popups with spring pop-in, and optional OPPO ColorOS 17 `LinearmotorVibrator` Waveform `490` keyboard tap.
- **In-Gboard `"ColorOS 17 UI"` Settings Screen** — interactive live mini-keyboard preview card + full controls for Dark/Light/Auto mode, Visual Effects Tier, blur strength, panel & key opacity, corner radii, contour intensity, accent colors, motion, and haptics.

## Build & Dev Deployment on Linux

```bash
# 1. One-time local tools setup (morphe-desktop, jasonwu .mpp, base XAPK, dev keystore)
./scripts/setup-tools.sh

# 2. Build .mpp, dual-patch with jasonwu1994/Gboard-patches (side-by-side dev package), and ADB install
./scripts/dev-deploy.sh stacked

# Or patch standalone on stock Gboard
./scripts/dev-deploy.sh standalone
```

## Research Documentation
- [ColorOS 17 Design, Shaders, Motion & Haptics Research](docs/RESEARCH_COLOROS17_DESIGN.md)
- [Gboard 18.8.3 Internals & Morphe Compatibility](docs/RESEARCH_GBOARD_MORPHE.md)
