# DotLine Studio

An offline, lightweight Android app (`273 KB`) that samples your **installed apps** or any **existing third-party icon pack** and transforms them into **original-color Dot Matrix, Line Art, Halftone, or Scanline** icons — complete with an on-device **Icon Pack APK builder & APK Signature Scheme v2 signer**.

## Features

- **Dual Icon Sources** — Reads all installed apps (`PackageManager` + `QUERY_ALL_PACKAGES`) or samples any installed third-party icon pack (`appfilter.xml` + `createPackageContext`).
- **4 Rendering Modes**
  - **Dot Matrix** — Original-color LED dots with optional unlit background grid & glow halo.
  - **Line Art** — Multi-channel Sobel edge detection in original local colors or dominant brand color.
  - **Halftone** — Dot radius modulated by luminance/salience.
  - **Scanline** — Horizontal CRT-style colored line segments.
- **3 Color Modes** — `Original Colors`, `Brand Color` (silhouette tinted in dominant brand hue), and `Brand + White`.
- **Shapes & Backgrounds** — Circle, Squircle, Rounded, or Frameless with Black, Charcoal, Tinted (from brand color), or Clear backgrounds.
- **Live Preview & Per-App Actions** — Searchable 4-column live grid; tap any icon for a before/after preview, **Pin Shortcut to Home Screen** (works on stock Pixel Launcher & One UI), or **Save 512×512 PNG**.
- **On-Device Icon Pack APK Builder** — Bundles up to 500 rendered icons, a matching dot-matrix fallback `iconmask.png` (for apps #501+), binary `appfilter.xml`/`drawable.xml` (`AxmlWriter`), 4-byte aligned packaging (`AlignedZipWriter`), and **APK Signature Scheme v2** signing (`ApkV2Signer`) using a persistent device RSA-2048 key so rebuilds update cleanly in place.
- **ZIP Export** — Export all transformed PNGs alongside readable `appfilter.xml` and `drawable.xml`.

## Download & Install

Download the latest signed APK directly: **[DotLineStudio.apk (v1.0.1, 273 KB)](https://github.com/yplusq/dot-line-studio/raw/v1.0.1/releases/DotLineStudio.apk)**

1. Download `DotLineStudio.apk` on your Android phone (Android 8.0+).
2. Allow **Install unknown apps** when prompted.
3. Open **DotLine Studio**, pick your source (**Installed Apps** or an existing icon pack), tune the style, then open **Export → Build & Install Icon Pack APK**.
4. Apply the generated **DotLine Icon Pack** in **Nova Launcher, Lawnchair, Niagara, Smart Launcher, Action, Hyperion, Poco Launcher**, or **Samsung Good Lock → Theme Park**.

> **Tip:** On stock Pixel Launcher (which doesn't load third-party icon pack APKs natively), tap any icon in DotLine Studio and choose **Pin Shortcut to Home Screen**.

## Building from Source

Requires Java 11+ (OpenJDK 21 tested), Android SDK `platforms/android-35`, and `build-tools/35.0.0` (zero Gradle/Maven downloads needed):

```bash
./build.sh
```

Output: `dist/DotLineStudio.apk` (aligned and signed with v1/v2/v3).
