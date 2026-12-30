package com.dotline.studio.model;

/**
 * Complete rendering configuration shared across live preview, shortcut pinning,
 * PNG ZIP export, and on-device Icon Pack APK generation.
 */
public class StyleConfig {
    public static final int STYLE_DOT_MATRIX = 0;
    public static final int STYLE_LINE = 1;
    public static final int STYLE_HALFTONE = 2;
    public static final int STYLE_SCANLINE = 3;

    public static final int COLOR_ORIGINAL = 0;
    public static final int COLOR_BRAND_GLYPH = 1;
    public static final int COLOR_BRAND_ACCENT = 2;

    public static final int SHAPE_CIRCLE = 0;
    public static final int SHAPE_SQUIRCLE = 1;
    public static final int SHAPE_ROUNDED = 2;
    public static final int SHAPE_FRAMELESS = 3;

    public static final int BG_BLACK = 0;
    public static final int BG_CHARCOAL = 1;
    public static final int BG_TINTED = 2;
    public static final int BG_TRANSPARENT = 3;

    public int style = STYLE_DOT_MATRIX;
    public int colorMode = COLOR_ORIGINAL;
    public int shape = SHAPE_CIRCLE;
    public int bgMode = BG_CHARCOAL;

    public int gridSize = 13;          // 7..25 (dots/lines density)
    public float dotScale = 0.78f;     // 0.35..0.98 (relative to cell size)
    public float lineThickness = 1.6f; // 0.6..3.6
    public float threshold = 0.22f;    // 0.05..0.65 (cutoff for edges/dots)
    public float saturation = 1.25f;   // 0.5..2.0 (vibrance boost)
    public boolean showUnlitGrid = true;
    public boolean glowEffect = true;
    public boolean highContrast = false;
    public String packName = "DotLine Icon Pack";

    public StyleConfig copy() {
        StyleConfig c = new StyleConfig();
        c.style = style;
        c.colorMode = colorMode;
        c.shape = shape;
        c.bgMode = bgMode;
        c.gridSize = gridSize;
        c.dotScale = dotScale;
        c.lineThickness = lineThickness;
        c.threshold = threshold;
        c.saturation = saturation;
        c.showUnlitGrid = showUnlitGrid;
        c.glowEffect = glowEffect;
        c.highContrast = highContrast;
        c.packName = packName;
        return c;
    }

    public String cacheKey() {
        return style + "_" + colorMode + "_" + shape + "_" + bgMode
                + "_" + gridSize + "_" + Math.round(dotScale * 100)
                + "_" + Math.round(lineThickness * 10)
                + "_" + Math.round(threshold * 100)
                + "_" + Math.round(saturation * 100)
                + "_" + (showUnlitGrid ? 1 : 0)
                + "_" + (glowEffect ? 1 : 0)
                + "_" + (highContrast ? 1 : 0);
    }

    public static String styleLabel(int s) {
        switch (s) {
            case STYLE_LINE: return "Line Art";
            case STYLE_HALFTONE: return "Halftone";
            case STYLE_SCANLINE: return "Scanline";
            default: return "Dot Matrix";
        }
    }

    public static String colorModeLabel(int m) {
        switch (m) {
            case COLOR_BRAND_GLYPH: return "Brand Color";
            case COLOR_BRAND_ACCENT: return "Brand + White";
            default: return "Original";
        }
    }

    public static String shapeLabel(int sh) {
        switch (sh) {
            case SHAPE_SQUIRCLE: return "Squircle";
            case SHAPE_ROUNDED: return "Rounded";
            case SHAPE_FRAMELESS: return "Frameless";
            default: return "Circle";
        }
    }

    public static String bgLabel(int bg) {
        switch (bg) {
            case BG_BLACK: return "Black";
            case BG_TINTED: return "Tinted";
            case BG_TRANSPARENT: return "Clear";
            default: return "Charcoal";
        }
    }
}
