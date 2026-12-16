# Research Reference: Gboard 18.8.3 Internals & Morphe Compatibility

Compiled from decompiling `gboard-18-8-3-1022711984-release-arm64-v8a.xapk` (`com.google.android.inputmethod.latin.apk`, 4 DEX files), inspecting `jasonwu1994/Gboard-patches` (`v5.1.0`), and inspecting `MorpheApp/morphe-cli` (`v2.7.0`).

---

## 1. Unobfuscated Gboard UI Classes (Version-Resilient Hook Targets)

Unlike Gboard's obfuscated internal services (`Lpki;`, `Lrvy;`, `Lrrw;`), Gboard's core keyboard View hierarchy uses **unobfuscated class names** and standard Android `View` lifecycle methods:

| Class | Role in Gboard | Safe Hook Point(s) | Touched by `Gboard-patches`? |
| :--- | :--- | :--- | :--- |
| `com.google.android.libraries.inputmethod.inputview.InputView` | Root IME input container (`FrameLayout`) holding `KeyboardViewHolder`s (`e`=header, `f`=body, `g`=floating/extra) and drawing bottom nav padding in `onDraw(Canvas)` | Add/hook `onAttachedToWindow()V`, `onDetachedFromWindow()V`, `onWindowVisibilityChanged(I)V` | **No** (read-only reflection only) |
| `com.google.android.libraries.inputmethod.widgets.SoftKeyView` | Individual key container (`FrameLayout`) for every letter, modifier, space, enter, symbol, and toolbar key. Calls `drawableHotspotChanged(x, y)` in `onTouchEvent` | Add/hook `setPressed(Z)V` and `drawableHotspotChanged(FF)V` | **No** (`Gboard-patches` only hooks `s(SoftKeyDef, J)Z` for key binding) |
| `com.google.android.libraries.inputmethod.widgets.EnterSoftKeyView` | Subclass of `SoftKeyView` for Enter key (`setClipToOutline(true)` on API 30+) | Inherits `SoftKeyView` hooks automatically | **No** |
| `com.google.android.libraries.inputmethod.popup.BasicPopupView` | Base class of `MaterialPopupView` & `SilkPopupView` key-preview popups | Add/hook `onAttachedToWindow()V` / `onVisibilityChanged(Landroid/view/View;I)V` | **No** (`Gboard-patches` only hooks `b(...)` for Zhuyin popup action) |
| `com.google.android.libraries.inputmethod.widgets.SoftKeyboardView` | Main keyboard grid view handling touch dispatch | Not required for core UI/motion (kept clean) | `dispatchTouchEvent` (clipboard select-all) |

### Why This Matters
- **Zero obfuscated class names** in our core hooks → our patch stays compatible across Gboard `18.5.x`, `18.8.3`, and future Gboard `18.x`/`19.x` updates without maintaining version-specific obfuscation tables.
- **Zero bytecode conflicts** with `jasonwu1994/Gboard-patches`:
  - Critically, `GboardFrostedGlassLifecyclePatch` in `Gboard-patches` strictly asserts `registerCount == 11` on `Lpki;->onConfigureWindow(Landroid/view/Window;ZZ)V`. Because we **never touch `Lpki` at all**, we cannot break jasonwu's register checks or lifecycle hooks (`onWindowShown`, `onWindowHidden`, `onStartInputView`, `onConfigureWindow`).

---

## 2. Verified Gboard Semantic View Tags (from `style_sheet_default.binarypb` & Runtime)

Gboard assigns dot-delimited CSS selector strings to `View.getTag()`, allowing exact, theme-independent classification during a lightweight view-tree discovery pass:

### Panel & Surface Tags
- `.keyboard-base-area.keyboard-outline` — Docked keyboard root container
- `.keyboard-base-area` — Floating keyboard root container
- `.keyboard-header-area` / `.keyboard-header-area.panel.v2` — Top toolbar / suggestion header
- `.keyboard-body-area` — Key grid body container
- `.candidates-area` — Candidate / suggestion strip
- `.navbar.for-expression-footer` — Emoji / GIF / Sticker bottom bar
- `com.google.android.libraries.inputmethod.widgets.KeyboardHolder` — One-handed narrowed holder (untagged)

### Keycap & Button Tags
- `.keytop` — Standard alphanumeric keys
- `.keytop.dark`, `.keytop.for-modifier-key`, `.keytop.for-capslock-key`, `.keytop.for-capslock-key-holder` — Modifier keys (Shift, Backspace, 123, Comma, Globe)
- `.keytop.for-space-bar`, `.space_bar` — Space bar
- `.keytop.for-action-key`, `.keytop.for-action-key-holder`, `.background-icon.for-action-key` — Enter / Search / Go / Send action key (note: `.background-icon.for-action-key` may live on an `ImageView` whose foreground icon is separate or layered)
- `.access-point-menu-icon`, `.access-point-item-background`, `.background-icon.for-mic` — Top toolbar circular buttons (Toolkit, Mic, Emoji, Collapse, etc.)
- `.bg-chip-item-suggestion`, `.bg-chip-item-suggestion-widget`, `.keyboard-clipboard-item` — Suggestion chips & clipboard cards
- `.popup`, `.popup-highlight`, `.popup-item` — Key preview & long-press popup views
- **Exclusions:** Never restyle `.for-candidate-key` idle state as an opaque keycap (candidates rely on transparent released states).

---

## 3. Standalone + Coexistence Architecture (Blur, Rounded Panel & Settings)

### A. Standalone Mode (No `jasonwu1994/Gboard-patches` Needed)
When our patch runs by itself (or when the user enables only non-visual jasonwu patches like **Rambler / Advanced Voice Typing**, **AI Writing Tools**, **Clipboard Enhancements**):
1. **Live Backdrop Blur:** Uses `HiddenApiBypass.addHiddenApiExemptions("L")` + `View.getViewRootImpl().createBackgroundBlurDrawable()` on `.keyboard-base-area` (with rounded top corners, e.g., `26 dp`).
2. **Software-Canvas Safety (`CopyImageView` Crash Guard):** `BackgroundBlurDrawable.draw(Canvas)` calls `Canvas.drawRenderNode(...)`, which throws on software canvases (Gboard's `CopyImageView` takes software snapshots during transitions). Our composite `LayerDrawable` **must** guard blur drawing with `canvas.isHardwareAccelerated()` inside a `try/catch` (with failure counter fail-closed fallback), just as proven in `GboardFrostedGlassLayerDrawable`.
3. **First-Frame Blur Commit:** Creating `BackgroundBlurDrawable` inside `onPreDraw` requires one `decor.postOnAnimation { blurView.invalidate() }` redraw so `ViewRootImpl` commits the blur region even when the keyboard sits idle.
4. **Seamless Navigation Strip (`InputView`):** On API 36/37, Gboard paints its own bottom nav strip in `InputView.onDraw(Canvas)` using `getPaddingBottom()`. We disable that opaque fill (`setWillNotDraw(true)`) and attach a matching `BackgroundBlurDrawable` + panel glass tint overlay in `InputView.getOverlay()` covering `[height - paddingBottom, height]`, while squaring off the bottom corners of `.keyboard-base-area` so the frosted glass flows seamlessly to the screen edge.
5. **Rounded Top Panel Outline & Contour Glow:** Clip `.keyboard-base-area` to the top-rounded squircle/rounded-rect outline and draw our ColorOS 17 top luminous contour rim + soft inner glow as an overlay (`view.getOverlay().add(panelContourDrawable)`), so it always renders cleanly above the blurred background and never gets occluded by child header/body tints.
6. **Hide-Animation Grace Period:** Keep the frosted glass active for `~500 ms * animatorDurationScale` after window hide starts so the keyboard does not flash back to opaque stock during slide-down dismissal.

### B. Coexistence Mode (If User Also Leaves `Gboard-patches` Visual Patches Enabled)
- **If `GboardFrostedGlassRuntime` is active:** Detect whether `.keyboard-base-area`'s background class name contains `GboardFrostedGlassLayerDrawable` / `ThemeBlurBackground`. If detected, skip installing a second `BackgroundBlurDrawable` (avoiding double-blur & fighting over `setBackground()`), and instead layer our ColorOS 17 panel contour rim overlay, glass keycaps, Monet Enter button, and spring/spotlight motion cleanly on top!
- **If `Rounded Keyboard Panel` is active:** Inspect the existing `GradientDrawable` / `Outline` corner radii on `.keyboard-base-area` so our panel contour rim automatically hugs the user's configured corner radius.

### C. Non-Colliding Settings Integration
- `Gboard-patches` injects `gboard_patches_entry` ("Patches") into `res/xml/settings.xml` and `res/xml/settings_legacy.xml`, with authority `<pkg>.gboard_patches`.
- Our patch injects a distinct `coloros17_ui_settings_entry` ("ColorOS 17 UI") right alongside it, pointing to our own `ColorOs17SettingsActivity` and `ColorOs17SettingsProvider` (authority `<pkg>.coloros17_gboard`).
- Uses `PreferenceManager` / CE-safe storage with Direct Boot lock guard (`UserManager.isUserUnlocked()`) so Gboard never crashes on the lockscreen before first unlock!

---

## 4. Morphe Multi-Bundle & Linux Dev Workflow

Verified directly in `MorpheApp/morphe-cli` (`PatchCommand.kt` & `MultiSourceLoader.kt`):
- **Gradle Plugin:** `id("app.morphe.patches") version "2.1.2"` (`morphe-patcher: 2.6.0`), hosted at `https://maven.pkg.github.com/MorpheApp/registry` (requires GitHub PAT with `read:packages` in `~/.gradle/gradle.properties` as `gpr.user` / `gpr.key`).
- **Extension Format:** Android library module compiled via `extension { name = "extensions/coloros17-gboard.mpe" }` (or `.rve`), containing Java/Kotlin runtime code + `hiddenapibypass:4.3`. Note: Morphe extensions carry DEX classes (not JAR/AAR resources), so AGSL shaders, icons, and UI strings are embedded directly in code or injected via the resource patch.
- **Single-Pass Multi-Bundle Patching (CLI):**
  ```bash
  java -jar tools/morphe-desktop-2.7.0-all.jar patch \
    -p tools/patches-5.1.0.mpp \
      -d "Frosted Glass" \
      -d "Rounded Keyboard Panel" \
      -e "Package Rename" -O packageName=dev.archie.coloros17.gboard -O appName="Gboard ColorOS17" \
    -p patches/build/libs/coloros17-gboard-patches-*.mpp \
    --keystore tools/dev.keystore \
    --out build/gboard-coloros17-dev.apk \
    tools/base/gboard-18.8.3.xapk
  ```
  - `morphe-desktop-2.7.0-all.jar` natively accepts `.xapk` directly and supports `--install` via ADB!
  - Notice how `-d "Frosted Glass"` lets you keep **Rambler (`Advanced Voice Typing`)**, **AI Writing Tools**, **Clipboard Enhancements**, etc., from `jasonwu1994/Gboard-patches` while our standalone ColorOS 17 patch owns the entire frosted glass + rounded panel + contour glow + animations! (And even without `-d`, coexistence mode prevents conflicts.)
- **Morphe Manager (Android):** Enable **Expert Mode** in Morphe Manager Settings → add both `jasonwu1994/Gboard-patches` and our repo under **Sources** → toggle your preferred patches from both sources in a single patch job.
