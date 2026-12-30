package com.dotline.studio.core;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import com.dotline.studio.model.StyleConfig;

/**
 * Pure Android Canvas/Bitmap rendering engine transforming any app or icon-pack
 * drawable into Dot Matrix, Line Art, Halftone, or Scanline icons in original colors.
 */
public class IconProcessor {

    public static Bitmap drawableToSquareBitmap(Drawable drawable, int size) {
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        if (drawable == null) return bmp;

        // Draw cleanly inside bounds; clip/normalize adaptive icons nicely
        Drawable copy = drawable.getConstantState() != null
                ? drawable.getConstantState().newDrawable().mutate()
                : drawable;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && copy instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable aid = (AdaptiveIconDrawable) copy;
            int pad = 0;
            // Adaptive icons include 16.6% outer bleed; zoom slightly for tighter glyph sampling
            int bleed = Math.round(size * 0.14f);
            Path clip = new Path();
            clip.addRoundRect(new RectF(pad, pad, size - pad, size - pad),
                    size * 0.24f, size * 0.24f, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            Drawable bg = aid.getBackground();
            if (bg != null) {
                bg.setBounds(-bleed, -bleed, size + bleed, size + bleed);
                bg.draw(canvas);
            }
            Drawable fg = aid.getForeground();
            if (fg != null) {
                fg.setBounds(-bleed, -bleed, size + bleed, size + bleed);
                fg.draw(canvas);
            }
            canvas.restore();
        } else {
            copy.setBounds(0, 0, size, size);
            copy.draw(canvas);
        }
        return bmp;
    }

    /** Extracts the dominant vibrant brand color of an icon (for tinted bg & brand modes). */
    public static int extractDominantColor(Bitmap src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int sampleStep = Math.max(1, Math.min(w, h) / 36);
        float[] hueWeights = new float[24];
        float[] hueR = new float[24];
        float[] hueG = new float[24];
        float[] hueB = new float[24];
        float[] hsv = new float[3];

        float totalAlpha = 0f;
        float sumR = 0f, sumG = 0f, sumB = 0f;

        for (int y = 0; y < h; y += sampleStep) {
            for (int x = 0; x < w; x += sampleStep) {
                int c = src.getPixel(x, y);
                int a = Color.alpha(c);
                if (a < 80) continue;
                int r = Color.red(c);
                int g = Color.green(c);
                int b = Color.blue(c);
                float af = a / 255f;
                totalAlpha += af;
                sumR += r * af;
                sumG += g * af;
                sumB += b * af;

                Color.RGBToHSV(r, g, b, hsv);
                float sat = hsv[1];
                float val = hsv[2];
                // Ignore near-white, near-black, and dull grays when looking for brand hue
                if (sat < 0.16f || val < 0.14f) continue;
                float weight = af * sat * sat * (0.4f + val);
                int bucket = Math.min(23, Math.max(0, (int) (hsv[0] / 15f)));
                hueWeights[bucket] += weight;
                hueR[bucket] += r * weight;
                hueG[bucket] += g * weight;
                hueB[bucket] += b * weight;
            }
        }

        int best = -1;
        float bestW = 0f;
        for (int i = 0; i < 24; i++) {
            // Smooth with neighbors for accurate hue dominance
            float wSum = hueWeights[i]
                    + 0.35f * hueWeights[(i + 23) % 24]
                    + 0.35f * hueWeights[(i + 1) % 24];
            if (wSum > bestW) {
                bestW = wSum;
                best = i;
            }
        }

        if (best >= 0 && hueWeights[best] > 0.01f) {
            int r = clampByte(hueR[best] / hueWeights[best]);
            int g = clampByte(hueG[best] / hueWeights[best]);
            int b = clampByte(hueB[best] / hueWeights[best]);
            Color.RGBToHSV(r, g, b, hsv);
            // Lift overly dark brand colors (e.g. dark brown Amazon / navy) slightly for LED visibility
            hsv[2] = Math.max(hsv[2], 0.62f);
            hsv[1] = Math.min(1f, Math.max(hsv[1], 0.55f));
            return Color.HSVToColor(hsv);
        }

        if (totalAlpha > 0f) {
            int r = clampByte(sumR / totalAlpha);
            int g = clampByte(sumG / totalAlpha);
            int b = clampByte(sumB / totalAlpha);
            Color.RGBToHSV(r, g, b, hsv);
            if (hsv[2] < 0.5f) hsv[2] = 0.85f;
            return Color.HSVToColor(hsv);
        }
        return Color.rgb(220, 228, 240);
    }

    public static Bitmap process(Bitmap src, int outSize, StyleConfig cfg) {
        int dominant = extractDominantColor(src);
        Bitmap out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);

        boolean drawBg = cfg.shape != StyleConfig.SHAPE_FRAMELESS
                && cfg.bgMode != StyleConfig.BG_TRANSPARENT;

        Path shapePath = buildShapePath(outSize, cfg.shape);
        if (drawBg) {
            Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgPaint.setStyle(Paint.Style.FILL);
            if (cfg.bgMode == StyleConfig.BG_BLACK) {
                bgPaint.setColor(Color.rgb(7, 8, 12));
            } else if (cfg.bgMode == StyleConfig.BG_TINTED) {
                float[] hsv = new float[3];
                Color.colorToHSV(dominant, hsv);
                hsv[1] = Math.min(0.65f, hsv[1] * 0.72f);
                hsv[2] = 0.16f;
                int topCol = Color.HSVToColor(hsv);
                hsv[2] = 0.08f;
                int botCol = Color.HSVToColor(hsv);
                bgPaint.setShader(new LinearGradient(0, 0, outSize, outSize,
                        topCol, botCol, Shader.TileMode.CLAMP));
            } else {
                bgPaint.setShader(new LinearGradient(0, 0, outSize, outSize,
                        Color.rgb(26, 30, 40), Color.rgb(14, 16, 22), Shader.TileMode.CLAMP));
            }
            canvas.drawPath(shapePath, bgPaint);

            Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1.2f, outSize * 0.012f));
            if (cfg.bgMode == StyleConfig.BG_TINTED) {
                borderPaint.setColor(Color.argb(72, Color.red(dominant),
                        Color.green(dominant), Color.blue(dominant)));
            } else {
                borderPaint.setColor(Color.argb(38, 255, 255, 255));
            }
            canvas.drawPath(shapePath, borderPaint);
        }

        // Render pattern onto an inner layer clipped to shape if framed
        Bitmap pattern = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888);
        Canvas pCanvas = new Canvas(pattern);

        switch (cfg.style) {
            case StyleConfig.STYLE_LINE:
                renderLineArt(src, pCanvas, outSize, cfg, dominant);
                break;
            case StyleConfig.STYLE_HALFTONE:
                renderHalftone(src, pCanvas, outSize, cfg, dominant);
                break;
            case StyleConfig.STYLE_SCANLINE:
                renderScanlines(src, pCanvas, outSize, cfg, dominant);
                break;
            default:
                renderDotMatrix(src, pCanvas, outSize, cfg, dominant);
                break;
        }

        if (cfg.shape != StyleConfig.SHAPE_FRAMELESS) {
            canvas.save();
            canvas.clipPath(shapePath);
            canvas.drawBitmap(pattern, 0, 0, null);
            canvas.restore();
        } else {
            canvas.drawBitmap(pattern, 0, 0, null);
        }
        pattern.recycle();
        return out;
    }

    private static void renderDotMatrix(Bitmap src, Canvas canvas, int outSize,
                                        StyleConfig cfg, int dominant) {
        int n = Math.max(7, Math.min(25, cfg.gridSize));
        float pad = cfg.shape == StyleConfig.SHAPE_FRAMELESS
                ? outSize * 0.05f : outSize * 0.135f;
        float span = outSize - 2f * pad;
        float step = span / n;
        float maxRadius = step * 0.5f * cfg.dotScale;
        float unlitRadius = Math.max(1.0f, step * 0.12f);

        int sw = src.getWidth();
        int sh = src.getHeight();
        int[] pixels = new int[sw * sh];
        src.getPixels(pixels, 0, sw, 0, 0, sw, sh);

        // Estimate background color from outer corners for smart glyph/background separation
        int cornerColor = estimateBackgroundColor(pixels, sw, sh);

        Paint unlitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        unlitPaint.setColor(Color.argb(46, 150, 165, 195));

        Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        float center = outSize * 0.5f;
        float circleLimit = (outSize * 0.5f) - outSize * 0.06f;

        for (int gy = 0; gy < n; gy++) {
            for (int gx = 0; gx < n; gx++) {
                float cx = pad + (gx + 0.5f) * step;
                float cy = pad + (gy + 0.5f) * step;

                if (cfg.shape == StyleConfig.SHAPE_CIRCLE) {
                    float dx = cx - center;
                    float dy = cy - center;
                    if (dx * dx + dy * dy > circleLimit * circleLimit) continue;
                }

                // Sample 4x4 subgrid inside cell
                int avg = sampleCell(pixels, sw, sh, gx, gy, n);
                int a = Color.alpha(avg);
                float af = a / 255f;

                int r = Color.red(avg);
                int g = Color.green(avg);
                int b = Color.blue(avg);
                float lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
                float diffBg = colorDistance(avg, cornerColor);

                boolean isBackgroundPlate = (cornerColor != 0) && diffBg < cfg.threshold * 0.85f;
                boolean visible = af > 0.25f;

                if (cfg.colorMode == StyleConfig.COLOR_BRAND_GLYPH) {
                    // Only light up the foreground glyph silhouette in the dominant brand color
                    if (!visible || (diffBg < cfg.threshold * 1.15f && lum > 0.82f)
                            || (isBackgroundPlate && cornerColor != 0)) {
                        if (cfg.showUnlitGrid && cfg.bgMode != StyleConfig.BG_TRANSPARENT
                                && cfg.shape != StyleConfig.SHAPE_FRAMELESS) {
                            canvas.drawCircle(cx, cy, unlitRadius, unlitPaint);
                        }
                        continue;
                    }
                    int col = adjustColor(dominant, cfg.saturation, cfg.highContrast ? 1.15f : 1.0f);
                    float strength = Math.min(1f, Math.max(0.55f, diffBg * 1.6f));
                    drawLedDot(canvas, cx, cy, maxRadius * (0.78f + 0.22f * strength), col,
                            cfg.glowEffect, dotPaint, glowPaint, specPaint);
                } else if (cfg.colorMode == StyleConfig.COLOR_BRAND_ACCENT) {
                    if (!visible || (lum < cfg.threshold * 0.55f && cfg.bgMode != StyleConfig.BG_TRANSPARENT)) {
                        if (cfg.showUnlitGrid && cfg.bgMode != StyleConfig.BG_TRANSPARENT
                                && cfg.shape != StyleConfig.SHAPE_FRAMELESS) {
                            canvas.drawCircle(cx, cy, unlitRadius, unlitPaint);
                        }
                        continue;
                    }
                    int col;
                    if (!isBackgroundPlate && diffBg > Math.max(0.24f, cfg.threshold)) {
                        // Crisp white/bright highlight for the inner logo glyph
                        col = Color.rgb(245, 248, 255);
                    } else {
                        col = adjustColor(dominant, cfg.saturation, 0.96f);
                    }
                    drawLedDot(canvas, cx, cy, maxRadius, col, cfg.glowEffect,
                            dotPaint, glowPaint, specPaint);
                } else {
                    // Original colors mode (preserves every original color per cell!)
                    if (!visible || (lum < cfg.threshold * 0.35f && af < 0.9f)) {
                        if (cfg.showUnlitGrid && cfg.bgMode != StyleConfig.BG_TRANSPARENT
                                && cfg.shape != StyleConfig.SHAPE_FRAMELESS) {
                            canvas.drawCircle(cx, cy, unlitRadius, unlitPaint);
                        }
                        continue;
                    }
                    int col = adjustColor(avg, cfg.saturation, cfg.highContrast ? 1.18f : 1.04f);
                    if (cfg.bgMode != StyleConfig.BG_TRANSPARENT && lum < 0.08f) {
                        if (cfg.showUnlitGrid) {
                            canvas.drawCircle(cx, cy, unlitRadius, unlitPaint);
                        }
                        continue;
                    }
                    // Keep white logo glyphs crisp on solid colored icons
                    if (lum > 0.88f) {
                        col = Color.rgb(242, 245, 252);
                    }
                    drawLedDot(canvas, cx, cy, maxRadius, col, cfg.glowEffect,
                            dotPaint, glowPaint, specPaint);
                }
            }
        }
    }

    private static void drawLedDot(Canvas canvas, float cx, float cy, float r, int color,
                                   boolean glow, Paint dotPaint, Paint glowPaint, Paint specPaint) {
        int cr = Color.red(color);
        int cg = Color.green(color);
        int cb = Color.blue(color);
        if (glow && r >= 2.5f) {
            glowPaint.setColor(Color.argb(64, cr, cg, cb));
            canvas.drawCircle(cx, cy, r * 1.38f, glowPaint);
        }
        dotPaint.setColor(Color.rgb(cr, cg, cb));
        canvas.drawCircle(cx, cy, r, dotPaint);
        if (r >= 4.0f) {
            specPaint.setColor(Color.argb(85, 255, 255, 255));
            canvas.drawCircle(cx - r * 0.28f, cy - r * 0.28f, r * 0.22f, specPaint);
        }
    }

    private static void renderLineArt(Bitmap src, Canvas canvas, int outSize,
                                      StyleConfig cfg, int dominant) {
        int work = Math.max(48, Math.min(96, 32 + cfg.gridSize * 3));
        Bitmap small = Bitmap.createScaledBitmap(src, work, work, true);
        int[] px = new int[work * work];
        small.getPixels(px, 0, work, 0, 0, work, work);
        small.recycle();

        float pad = cfg.shape == StyleConfig.SHAPE_FRAMELESS
                ? outSize * 0.06f : outSize * 0.145f;
        float span = outSize - 2f * pad;
        float scale = span / work;
        float stroke = Math.max(1.2f, cfg.lineThickness * (outSize / 160f));
        float thr = Math.max(0.06f, cfg.threshold * 0.9f);

        // Optional subtle faint grid behind line art for matrix vibe
        if (cfg.showUnlitGrid && cfg.bgMode != StyleConfig.BG_TRANSPARENT
                && cfg.shape != StyleConfig.SHAPE_FRAMELESS) {
            Paint gPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            gPaint.setColor(Color.argb(22, 160, 175, 205));
            gPaint.setStrokeWidth(1f);
            int gCount = 8;
            float gStep = span / gCount;
            for (int i = 0; i <= gCount; i++) {
                float p = pad + i * gStep;
                canvas.drawLine(pad, p, pad + span, p, gPaint);
                canvas.drawLine(p, pad, p, pad + span, gPaint);
            }
        }

        // Compute Sobel gradient across luminance AND RGB channels so flat color edges pop!
        float[] mag = new float[work * work];
        int[] edgeCol = new int[work * work];
        float maxMag = 0.001f;

        for (int y = 1; y < work - 1; y++) {
            for (int x = 1; x < work - 1; x++) {
                float gxR = 0, gyR = 0, gxG = 0, gyG = 0, gxB = 0, gyB = 0, gxA = 0, gyA = 0;
                int[] kx = {-1, 0, 1, -2, 0, 2, -1, 0, 1};
                int[] ky = {-1, -2, -1, 0, 0, 0, 1, 2, 1};
                int idx = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int c = px[(y + dy) * work + (x + dx)];
                        float a = Color.alpha(c) / 255f;
                        float r = Color.red(c) / 255f * a;
                        float g = Color.green(c) / 255f * a;
                        float b = Color.blue(c) / 255f * a;
                        int wx = kx[idx];
                        int wy = ky[idx];
                        gxR += r * wx; gyR += r * wy;
                        gxG += g * wx; gyG += g * wy;
                        gxB += b * wx; gyB += b * wy;
                        gxA += a * wx; gyA += a * wy;
                        idx++;
                    }
                }
                float mR = (float) Math.hypot(gxR, gyR);
                float mG = (float) Math.hypot(gxG, gyG);
                float mB = (float) Math.hypot(gxB, gyB);
                float mA = (float) Math.hypot(gxA, gyA);
                float m = Math.max(Math.max(mR, mG), Math.max(mB, mA));
                int pos = y * work + x;
                mag[pos] = m;
                if (m > maxMag) maxMag = m;
                edgeCol[pos] = px[pos];
            }
        }

        // Glow pass + crisp line pass using pixel points/connected micro-segments
        Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStrokeWidth(stroke * 2.6f);

        Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeWidth(stroke);

        int brandCol = adjustColor(dominant, cfg.saturation, 1.15f);

        // Two passes: glow underneath, crisp edges on top
        int passes = cfg.glowEffect ? 2 : 1;
        for (int pass = 0; pass < passes; pass++) {
            boolean isGlowPass = (cfg.glowEffect && pass == 0);
            Paint p = isGlowPass ? glowPaint : linePaint;
            for (int y = 1; y < work - 1; y++) {
                for (int x = 1; x < work - 1; x++) {
                    int pos = y * work + x;
                    float norm = mag[pos] / maxMag;
                    if (norm < thr) continue;

                    float intensity = Math.min(1f, (norm - thr) / (1f - thr + 0.001f) * 1.4f + 0.35f);
                    int col;
                    if (cfg.colorMode == StyleConfig.COLOR_ORIGINAL) {
                        int srcC = edgeCol[pos];
                        if (Color.alpha(srcC) < 40) {
                            col = brandCol;
                        } else {
                            col = adjustColor(srcC, cfg.saturation, 1.25f);
                            // Ensure dark edges still glow visibly on dark background
                            float[] hsv = new float[3];
                            Color.colorToHSV(col, hsv);
                            if (hsv[2] < 0.55f) {
                                col = blend(col, brandCol, 0.72f);
                            }
                        }
                    } else if (cfg.colorMode == StyleConfig.COLOR_BRAND_ACCENT) {
                        col = norm > 0.58f ? Color.rgb(245, 248, 255) : brandCol;
                    } else {
                        col = brandCol;
                    }

                    int alpha = isGlowPass
                            ? clampByte(intensity * 65f)
                            : clampByte(intensity * 255f);
                    p.setColor(Color.argb(alpha, Color.red(col), Color.green(col), Color.blue(col)));

                    float fx = pad + x * scale;
                    float fy = pad + y * scale;
                    // Connect horizontally/vertically to neighboring edge pixels for smooth vector-like strokes
                    boolean connected = false;
                    if (x + 1 < work - 1 && mag[pos + 1] / maxMag >= thr) {
                        canvas.drawLine(fx, fy, fx + scale, fy, p);
                        connected = true;
                    }
                    if (y + 1 < work - 1 && mag[pos + work] / maxMag >= thr) {
                        canvas.drawLine(fx, fy, fx, fy + scale, p);
                        connected = true;
                    }
                    if (x + 1 < work - 1 && y + 1 < work - 1
                            && mag[pos + work + 1] / maxMag >= thr) {
                        canvas.drawLine(fx, fy, fx + scale, fy + scale, p);
                        connected = true;
                    }
                    if (!connected) {
                        canvas.drawPoint(fx, fy, p);
                    }
                }
            }
        }
    }

    private static void renderHalftone(Bitmap src, Canvas canvas, int outSize,
                                       StyleConfig cfg, int dominant) {
        int n = Math.max(8, Math.min(26, cfg.gridSize + 2));
        float pad = cfg.shape == StyleConfig.SHAPE_FRAMELESS
                ? outSize * 0.05f : outSize * 0.13f;
        float span = outSize - 2f * pad;
        float step = span / n;
        float maxR = step * 0.54f * cfg.dotScale;

        int sw = src.getWidth();
        int sh = src.getHeight();
        int[] pixels = new int[sw * sh];
        src.getPixels(pixels, 0, sw, 0, 0, sw, sh);

        int cornerColor = estimateBackgroundColor(pixels, sw, sh);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);

        for (int gy = 0; gy < n; gy++) {
            // Subtle brick offset for authentic halftone look
            float xOff = (gy % 2 == 1) ? step * 0.25f : -step * 0.05f;
            for (int gx = 0; gx < n; gx++) {
                float cx = pad + (gx + 0.5f) * step + xOff;
                float cy = pad + (gy + 0.5f) * step;
                if (cx < pad * 0.5f || cx > outSize - pad * 0.5f) continue;

                int avg = sampleCell(pixels, sw, sh, gx, gy, n);
                float af = Color.alpha(avg) / 255f;
                if (af < 0.2f) continue;

                float lum = (0.299f * Color.red(avg) + 0.587f * Color.green(avg)
                        + 0.114f * Color.blue(avg)) / 255f;
                float diff = colorDistance(avg, cornerColor);
                float factor;
                if (cfg.colorMode == StyleConfig.COLOR_BRAND_GLYPH) {
                    factor = diff * af;
                } else {
                    factor = Math.max(lum * 0.9f, diff * 0.85f) * af;
                }
                if (factor < cfg.threshold * 0.65f) continue;

                float r = Math.min(maxR, Math.max(step * 0.08f, maxR * factor * 1.15f));
                int col = cfg.colorMode == StyleConfig.COLOR_ORIGINAL
                        ? adjustColor(avg, cfg.saturation, 1.1f)
                        : adjustColor(dominant, cfg.saturation, 1.1f);
                if (cfg.glowEffect) {
                    glow.setColor(Color.argb(48, Color.red(col), Color.green(col), Color.blue(col)));
                    canvas.drawCircle(cx, cy, r * 1.3f, glow);
                }
                p.setColor(col);
                canvas.drawCircle(cx, cy, r, p);
            }
        }
    }

    private static void renderScanlines(Bitmap src, Canvas canvas, int outSize,
                                        StyleConfig cfg, int dominant) {
        int rows = Math.max(10, Math.min(34, cfg.gridSize + 8));
        int cols = Math.max(20, rows * 2);
        float pad = cfg.shape == StyleConfig.SHAPE_FRAMELESS
                ? outSize * 0.06f : outSize * 0.135f;
        float span = outSize - 2f * pad;
        float rowStep = span / rows;
        float colStep = span / cols;

        int sw = src.getWidth();
        int sh = src.getHeight();
        int[] pixels = new int[sw * sh];
        src.getPixels(pixels, 0, sw, 0, 0, sw, sh);

        int cornerColor = estimateBackgroundColor(pixels, sw, sh);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStrokeCap(Paint.Cap.ROUND);
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setStrokeCap(Paint.Cap.ROUND);

        for (int ry = 0; ry < rows; ry++) {
            float cy = pad + (ry + 0.5f) * rowStep;
            for (int cxIdx = 0; cxIdx < cols; cxIdx++) {
                float sx = pad + cxIdx * colStep;
                int c = sampleRegion(pixels, sw, sh,
                        cxIdx / (float) cols, ry / (float) rows,
                        (cxIdx + 1) / (float) cols, (ry + 1) / (float) rows);
                float af = Color.alpha(c) / 255f;
                if (af < 0.25f) continue;

                float lum = (0.299f * Color.red(c) + 0.587f * Color.green(c)
                        + 0.114f * Color.blue(c)) / 255f;
                float diff = colorDistance(c, cornerColor);
                float val = cfg.colorMode == StyleConfig.COLOR_BRAND_GLYPH ? diff : Math.max(lum, diff * 0.7f);
                if (val < cfg.threshold * 0.6f) continue;

                float thickness = Math.max(1.0f, rowStep * cfg.dotScale * 0.72f * Math.min(1f, 0.35f + val));
                int col = cfg.colorMode == StyleConfig.COLOR_ORIGINAL
                        ? adjustColor(c, cfg.saturation, 1.12f)
                        : adjustColor(dominant, cfg.saturation, 1.12f);

                if (cfg.glowEffect) {
                    glow.setColor(Color.argb(50, Color.red(col), Color.green(col), Color.blue(col)));
                    glow.setStrokeWidth(thickness * 1.9f);
                    canvas.drawLine(sx, cy, sx + colStep * 0.96f, cy, glow);
                }
                p.setColor(col);
                p.setStrokeWidth(thickness);
                canvas.drawLine(sx, cy, sx + colStep * 0.96f, cy, p);
            }
        }
    }

    /** Generates a launcher-compatible dot-matrix iconmask (opaque = cut out, transparent = keep). */
    public static Bitmap generateIconMask(int size, StyleConfig cfg) {
        Bitmap mask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(mask);
        // Fill fully opaque black so gaps are masked out
        canvas.drawColor(Color.BLACK);

        Paint punch = new Paint(Paint.ANTI_ALIAS_FLAG);
        punch.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));

        int n = Math.max(7, Math.min(20, cfg.gridSize));
        float pad = size * 0.12f;
        float step = (size - 2f * pad) / n;
        float r = step * 0.5f * Math.max(0.55f, cfg.dotScale);
        for (int gy = 0; gy < n; gy++) {
            for (int gx = 0; gx < n; gx++) {
                float cx = pad + (gx + 0.5f) * step;
                float cy = pad + (gy + 0.5f) * step;
                canvas.drawCircle(cx, cy, r, punch);
            }
        }
        return mask;
    }

    /** Generates a matching iconback drawable for unthemed apps #501+. */
    public static Bitmap generateIconBack(int size, StyleConfig cfg) {
        Bitmap back = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        if (cfg.shape == StyleConfig.SHAPE_FRAMELESS || cfg.bgMode == StyleConfig.BG_TRANSPARENT) {
            return back;
        }
        Canvas canvas = new Canvas(back);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(cfg.bgMode == StyleConfig.BG_BLACK ? Color.rgb(7, 8, 12) : Color.rgb(18, 21, 29));
        canvas.drawPath(buildShapePath(size, cfg.shape), p);
        return back;
    }

    public static Path buildShapePath(int size, int shape) {
        Path path = new Path();
        float pad = size * 0.045f;
        RectF r = new RectF(pad, pad, size - pad, size - pad);
        if (shape == StyleConfig.SHAPE_CIRCLE) {
            path.addOval(r, Path.Direction.CW);
        } else if (shape == StyleConfig.SHAPE_ROUNDED) {
            float rad = size * 0.22f;
            path.addRoundRect(r, rad, rad, Path.Direction.CW);
        } else {
            // Smooth squircle
            float rad = size * 0.31f;
            path.addRoundRect(r, rad, rad, Path.Direction.CW);
        }
        return path;
    }

    private static int sampleCell(int[] pixels, int w, int h, int gx, int gy, int n) {
        return sampleRegion(pixels, w, h, gx / (float) n, gy / (float) n,
                (gx + 1) / (float) n, (gy + 1) / (float) n);
    }

    private static int sampleRegion(int[] pixels, int w, int h,
                                    float x0f, float y0f, float x1f, float y1f) {
        int x0 = Math.max(0, (int) (x0f * w));
        int y0 = Math.max(0, (int) (y0f * h));
        int x1 = Math.min(w, Math.max(x0 + 1, (int) (x1f * w)));
        int y1 = Math.min(h, Math.max(y0 + 1, (int) (y1f * h)));

        long aSum = 0, rSum = 0, gSum = 0, bSum = 0;
        int count = 0;
        int stepX = Math.max(1, (x1 - x0) / 4);
        int stepY = Math.max(1, (y1 - y0) / 4);
        for (int y = y0; y < y1; y += stepY) {
            int row = y * w;
            for (int x = x0; x < x1; x += stepX) {
                int c = pixels[row + x];
                int a = Color.alpha(c);
                aSum += a;
                if (a > 0) {
                    rSum += (long) Color.red(c) * a;
                    gSum += (long) Color.green(c) * a;
                    bSum += (long) Color.blue(c) * a;
                }
                count++;
            }
        }
        if (count == 0 || aSum == 0) return Color.TRANSPARENT;
        int avgA = (int) (aSum / count);
        int avgR = (int) (rSum / aSum);
        int avgG = (int) (gSum / aSum);
        int avgB = (int) (bSum / aSum);
        return Color.argb(avgA, avgR, avgG, avgB);
    }

    private static int estimateBackgroundColor(int[] pixels, int w, int h) {
        int[] xs = {w / 8, w - w / 8 - 1, w / 8, w - w / 8 - 1, w / 2, w / 2};
        int[] ys = {h / 8, h / 8, h - h / 8 - 1, h - h / 8 - 1, h / 10, h - h / 10 - 1};
        long r = 0, g = 0, b = 0, a = 0;
        for (int i = 0; i < xs.length; i++) {
            int c = pixels[Math.max(0, Math.min(h - 1, ys[i])) * w + Math.max(0, Math.min(w - 1, xs[i]))];
            int ca = Color.alpha(c);
            a += ca;
            r += Color.red(c) * ca;
            g += Color.green(c) * ca;
            b += Color.blue(c) * ca;
        }
        if (a < 300) return 0; // transparent background
        return Color.argb(255, (int) (r / a), (int) (g / a), (int) (b / a));
    }

    private static float colorDistance(int c1, int c2) {
        if (c2 == 0) return Color.alpha(c1) / 255f;
        float dr = (Color.red(c1) - Color.red(c2)) / 255f;
        float dg = (Color.green(c1) - Color.green(c2)) / 255f;
        float db = (Color.blue(c1) - Color.blue(c2)) / 255f;
        return (float) Math.sqrt((dr * dr + dg * dg + db * db) / 3.0);
    }

    private static int adjustColor(int color, float satBoost, float valBoost) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(1f, hsv[1] * satBoost);
        hsv[2] = Math.min(1f, hsv[2] * valBoost);
        return Color.HSVToColor(hsv);
    }

    private static int blend(int c1, int c2, float ratio) {
        float inv = 1f - ratio;
        return Color.rgb(
                clampByte(Color.red(c1) * inv + Color.red(c2) * ratio),
                clampByte(Color.green(c1) * inv + Color.green(c2) * ratio),
                clampByte(Color.blue(c1) * inv + Color.blue(c2) * ratio));
    }

    private static int clampByte(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }
}
