# Research Reference: ColorOS 17 Design, Shaders, Motion & Haptics

Compiled from:
- Target device: **OPPO CPH2797**, ColorOS `V17.0.0` (`CPH2797_17.0.1.200(EX01)`), Android 17 (API 37), `1080×2374 @ 420 dpi` (`2.625 px/dp`), `mBlurEnabled=true`
- Reference repos: [ItosEO/COUI-Kit](https://github.com/ItosEO/COUI-Kit), [syedarhamraza/one-dialer](https://github.com/syedarhamraza/one-dialer)
- Local reference spec: `~/Projects/beep/docs/coloros17-design-spec.md`
- OPPO APK inspected: `Secure Keyboard_17.0.5.apk` (`com.oplus.securitykeyboard` v17.0.5, `targetSdk=37`)
- Visual targets: Xiaohongshu ColorOS 17 Dark Frosted Glass keyboard screenshot & XiaoBu Keyboard (`小布输入法`) Light screenshot

---

## 1. Visual Design Tokens (Dark & Light)

### ColorOS 17 Frosted Glass Panel (`CouiGlassPanelDefaults`)
Extracted from `COUI-Kit/CouiGlassPanel.kt` & calibrated against ColorOS 17 screenshots:

| Property | Dark Mode | Light Mode |
| :--- | :--- | :--- |
| **Backdrop Blur Radius** | `24–36 px` (adjustable `1–120 px`) | `24–36 px` (adjustable `1–120 px`) |
| **COUI Glass Material Layer 1** | `#A4515151` (`LUMINOSITY` blend) | `#DCC8C8C8` (`LUMINOSITY` blend) |
| **COUI Glass Material Layer 2** | `#B30F0F0F` (`OVERLAY` blend) | `#376E6E6E` (`OVERLAY` blend) |
| **Practical View-Over-Compositor-Blur Panel Tint** | `#8C141418` – `#A618181C` | `#CCF2F3F6` – `#DCF5F6F8` |
| **Panel Top Corner Radius** | `26 dp` (squircle weight `2.5–3.0`, or follows Rounded Panel) | `26 dp` |
| **Panel Contour Rim Alpha (`edgeAlpha`)** | `0.80f` (tuned `0.45–0.75f` for subtle top rim) | `0.23f` (white specular rim) |
| **Panel Contour Rim Width** | `2.5–3.5 dp` effective falloff band (`1 px` crisp peak) | `2.5–3.5 dp` falloff band |
| **Panel Inner Glow Alpha** | `0.12f` | `0.145f` |

### Keyboard Keycap & Chrome Palette

| Element | Dark Mode Fill | Light Mode Fill | Corner Radius | Contour Rim |
| :--- | :--- | :--- | :--- | :--- |
| **Letter Keycap (`.keytop`)** | `rgba(255, 255, 255, 0.14)` (`#24FFFFFF`) | `rgba(255, 255, 255, 0.90)` (`#E6FFFFFF`) + subtle bottom ambient shadow | `9–10 dp` squircle | Top luminous white rim (`alpha ~0.32` dark / `0.85` light) + softer bottom catchlight (`0.7×` top), fading cleanly on vertical sides |
| **Modifier Keys** (`.keytop.dark`, `.keytop.for-modifier-key`, `.keytop.for-capslock-key`) | `rgba(255, 255, 255, 0.08)` (`#14FFFFFF`) | `rgba(0, 0, 0, 0.06)` (`#10000000`) | `9–10 dp` squircle | Matching subtle top/bottom contour rim; active Shift/Caps boosts glass luminance |
| **Spacebar** (`.space_bar`, `.keytop.for-space-bar`) | `rgba(255, 255, 255, 0.12)` (`#1FFFFFFF`) | `rgba(255, 255, 255, 0.92)` (`#EBFFFFFF`) | `9–10 dp` squircle | Top/bottom contour rim |
| **Top Toolbar Circular Pills** (`.access-point-menu-icon`, `.access-point-item-background`, `.background-icon.for-mic`) | `rgba(255, 255, 255, 0.11)` (`#1CFFFFFF`) | `rgba(255, 255, 255, 0.90)` (`#E6FFFFFF`) + dual soft shadow | Full circle (`CircleButton`) | `CouiContourStyle.CircleButton` specular rim |
| **Enter / Action Button** (`.keytop.for-action-key`, `.background-icon.for-action-key`) | **Dynamic Wallpaper Monet Accent** (HCT chroma-boosted) | **Dynamic Wallpaper Monet Accent** (HCT chroma-boosted) | `9–10 dp` squircle (or pill matching key shape) | Crisp top luminous rim + soft colored caustic outer glow (`CouiCausticShader`) + auto-contrast white/dark icon |
| **Key Preview Popup** (`BasicPopupView` / `MaterialPopupView` / `SilkPopupView`) | Frosted dark `#D8242428` | Frosted light `#F2FFFFFF` | `10–12 dp` squircle | Crisp contour rim + ambient drop shadow |

---

## 2. AGSL Shaders (Zero Jetpack Compose Dependency)

All shaders use `android.graphics.RuntimeShader` (Android 13 / API 33+, natively available on target API 37) attached directly to `android.graphics.Paint`:

### A. Luminous Contour Rim & Inner Glow (`CouiContour` / `CouiEdge`)
From `COUI-Kit/CouiContour.kt`, `CouiContourPresets.kt`, and `CouiEdge.kt`:
- **Squircle SDF (`sdRoundRect` / `smoothSDF_D`)**: Uses $L_p$ norm (`weight = 2.0` to `4.0`, with fast `lpNorm4` specialization) so corners have continuous ColorOS curvature rather than harsh circular joins.
- **Perimeter Directional Lighting (`blendEdge`)**: Computes perimeter distance around the rounded rect so:
  - Top edge (`near` / `far` depending on angle `uAngle = 0f`) gets the primary crisp luminous specular highlight.
  - Bottom edge gets the secondary softer catchlight (`bottomLineScale = 0.7f`).
  - Vertical left/right sides fade smoothly to zero (`sideFadeWidth`), preventing boxy full-border outlines.
- **Inner Glow (`blendMenuInnerGlow`)**: Subtle radial/SDF inward light wash with faint random soft-light noise dithering to prevent 8-bit color banding.
- **Presets (`CouiContourStyle`)**:
  - `Panel` — for the top keyboard container edge (`near=[2,8]`, `far=[2,2]`, `innerGlow=0.6×`, `fade=86*scale`)
  - `Button` — for individual keycaps (`near=[2,6]`, `far=[2,3]`, `innerGlow=1.0×`, `fade=120*scale`)
  - `CircleButton` — for circular toolbar pills (`reference=160×160`, tighter fade ratios `nearSolid=0.06`, `farSolid=0.01`)
- **Performance Caching Rule**: Never evaluate 35 live `RuntimeShader` draws per frame for idle keys. Pre-render keycap contour+fill layers into an LRU `Bitmap` cache keyed by `(widthPx, heightPx, radiusPx, style, fillArgb, rimAlphaQuantized)` and blit cached bitmaps at 120 fps. Only live-render shaders on resize or active touch spotlight!

### B. Touch-Reactive Fingertip Spotlight (`CouiSpotlight`)
From `COUI-Kit/CouiSpotlight.kt`:
- AGSL `SpotlightShader`: Computes 3D point-light distance from fingertip `(lightP.x, lightP.y, lightHeight=200px)` to fragment `(fragCoord.x, fragCoord.y, 0)` with smooth radial attenuation `smoothstep(1.0, 0.0, dist / radius)` + subtle grain noise (`0.08`) + `BlendMode.OVERLAY` (or `BlendMode.PLUS` for bright press flash).
- Driven by spring progress `0..1`:
  - **Press:** `response = 0.15s`, `bounce = 0f` (snappy bloom)
  - **Release:** `response = 0.40s`, `bounce = 0f` (smooth luminous decay while expanding radius slightly)
- Drawn ONLY on the currently pressed/fading key(s) — zero idle GPU cost.

### C. Caustic Outer Halo (`CouiCausticShader`)
From `COUI-Kit/CouiCausticShader.kt`:
- Soft downward-biased colored glow emitted by the accent Enter/Action key onto the frosted glass behind it (matching OPPO's `+` FAB caustic halo in `clock_dark_menu.png`).

---

## 3. Dynamic Wallpaper Accent (Monet + COUI HCT Chroma Boost)

From `COUI-Kit/HctColor.kt`:
1. Read live system Monet seed color from Android framework resources:
   - `android.R.color.system_accent1_400` / `system_accent1_500` (API 31+, automatically updates when wallpaper changes!).
2. Apply ColorOS 17's HCT chroma boost curve so desaturated/pastel wallpapers still yield a vibrant, jewel-like Enter button:
   ```text
   if grayscale (R == G == B): chroma = 0
   else: chroma = 80.0 * (1.0 - exp(-3.0 * hct.chroma / 80.0))
   ```
   Target tone: `~55–62` in Dark Mode (vivid luminous pop against dark glass) and `~48–54` in Light Mode.
3. Compute foreground icon/label contrast automatically using WCAG relative luminance (white `#FFFFFFFF` if dark/vibrant accent, near-black `#E6000000` if very bright pastel).
4. Provide fallback / override presets: `Wallpaper Dynamic (Monet)`, `COUI Blue (#0080FF)`, and `Custom Hex`.

---

## 4. Motion & Spring Physics (`CouiPressMotion` & `CouiSpring`)

From `COUI-Kit/CouiPressMotion.kt` and `CouiSpring.kt`:
- Spring conversion from ColorOS `(response, bounce)` to Android physics `(stiffness, dampingRatio)`:
  ```text
  stiffness = (2 * PI / response)^2
  dampingRatio = 1.0 - bounce
  ```
- **Key-press scale target (`CouiPressMotion`):**
  - Scales smoothly by key area: small letter keys compress to **`~0.88–0.91×`**, wider keys (spacebar, Enter, Shift) compress subtly less (`~0.93–0.96×`) via the aspect-ratio `candy` formula (`aspect > 2.0`).
  - **Press down:** fast response `0.18–0.25s`, critically damped (`bounce = 0.0`, `dampingRatio = 1.0`).
  - **Release:** elastic rebound `response = 0.35–0.45s`, gentle overshoot (`bounce = 0.35–0.45`, `dampingRatio = 0.55–0.65`).
  - Implemented via a zero-dependency Choreographer-driven analytical/semi-implicit damped spring animating `View.setScaleX/Y` directly on the hardware `RenderNode` (no AndroidX DynamicAnimation dependency bloat in DEX, native 120 fps).
- **Key Preview Popup Emergence:**
  - Scales in from `0.78×` → `1.02×` → `1.0×` with `pivotY = bottom` over ~180 ms when attached/shown.

---

## 5. OPPO `Secure Keyboard_17.0.5.apk` Findings

Decompiled `/home/archie/Downloads/Telegram Desktop/Secure Keyboard_17.0.5.apk` (`com.oplus.securitykeyboard` v17.0.5):
- Confirmed this APK is OPPO's password-input **Secure Keyboard** (not XiaoBu Keyboard / `小布输入法`), using `COUIKeyboardView` & `SecurityKeyboardView`.
- **Key Metrics Observed:**
  - Keycap corner radius: `6 dp` (secure keypad) / Popup radius: `8 dp` (Xiaohongshu ColorOS 17 IME uses softer `9–10 dp` squircle keys)
  - Dark mode Enter button default blue: `#247CFF` (Light mode: `#0066FF`)
  - Popup dark border: `1 px` `#1AFFFFFF` stroke
  - Nav bar height reference: `44 dp`
- **Major Discovery — Native OPPO ColorOS 17 O-Haptics Keyboard Tap (`com.oplus.securitykeyboardui.a`):**
  ```java
  LinearmotorVibrator vibrator =
      (LinearmotorVibrator) context.getSystemService("linearmotor");
  if (vibrator != null) {
      vibrator.vibrate(new WaveformEffect.Builder().setEffectType(490).build());
  }
  ```
  - Effect type **`490`** is OPPO's official crisp linear-motor keyboard tap waveform on ColorOS 17!
  - We can expose an optional **"ColorOS O-Haptics (Waveform 490)"** toggle in our settings, invoked safely via reflection with graceful fallback on non-OPPO devices.

---

## 6. Performance & Visual Effects Tiers (from `one-dialer` & `beep`)

| Tier | Live Blur | Contour Glow Rim | Key Spring Squeeze | Fingertip Spotlight | Caustic Enter Glow |
| :--- | :---: | :---: | :---: | :---: | :---: |
| **Full Luminous (Default)** | Yes | Yes (cached + panel AGSL) | Yes (120 fps) | Yes (AGSL) | Yes |
| **Balanced** | Yes | Yes (cached bitmaps) | Yes (120 fps) | Off (tint flash) | Subtle shadow |
| **Solid / Low Power** | Off | Subtle 1 px border | Optional | Off | Off |

Respects Android's `PowerManager.isPowerSaveMode()` and `Settings.Global.ANIMATOR_DURATION_SCALE == 0` automatically.
