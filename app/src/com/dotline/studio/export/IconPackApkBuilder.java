package com.dotline.studio.export;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;

import com.dotline.studio.core.IconProcessor;
import com.dotline.studio.core.SourceLoader;
import com.dotline.studio.model.AppEntry;
import com.dotline.studio.model.StyleConfig;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Builds and v2-signs a real, installable Icon Pack APK completely on-device
 * using assets/iconpack_template.apk (500 pre-allocated drawable slots + dot iconmask).
 */
public class IconPackApkBuilder {
    public static final int MAX_SLOTS = 500;

    public interface ProgressListener {
        void onProgress(int current, int total, String message);
    }

    public static File buildSignedIconPackApk(Context ctx,
                                              List<AppEntry> apps,
                                              StyleConfig cfg,
                                              File outputFile,
                                              ProgressListener listener) throws Exception {
        int count = Math.min(apps.size(), MAX_SLOTS);
        Map<String, byte[]> replacements = new HashMap<>();
        List<String[]> appFilterItems = new ArrayList<>(count);
        List<String> drawableNames = new ArrayList<>(count);
        List<Bitmap> launcherSamples = new ArrayList<>(4);

        // Render up to MAX_SLOTS icons into crisp 192x192 PNG bytes
        int outSize = 192;
        for (int i = 0; i < count; i++) {
            AppEntry app = apps.get(i);
            if (listener != null && (i % 4 == 0 || i == count - 1)) {
                listener.onProgress(i + 1, count + 3, "Rendering " + app.label + "...");
            }
            Drawable d = SourceLoader.loadOriginalDrawable(ctx, app);
            Bitmap src = IconProcessor.drawableToSquareBitmap(d, 192);
            Bitmap processed = IconProcessor.process(src, outSize, cfg);
            src.recycle();

            if (launcherSamples.size() < 4 && (i == 0 || i == count / 4 || i == count / 2 || i == count - 1)) {
                launcherSamples.add(processed.copy(Bitmap.Config.ARGB_8888, false));
            }

            String slotName = String.format(Locale.US, "ic_%03d", i);
            replacements.put("res/drawable-nodpi-v4/" + slotName + ".png", toPng(processed));
            processed.recycle();

            appFilterItems.add(new String[]{app.componentInfo, slotName});
            drawableNames.add(slotName);
        }

        if (listener != null) {
            listener.onProgress(count + 1, count + 3, "Generating dot-matrix fallback mask...");
        }
        // Fallback iconmask/iconback so even unthemed apps #501+ automatically become dots!
        Bitmap mask = IconProcessor.generateIconMask(256, cfg);
        replacements.put("res/drawable-nodpi-v4/iconmask.png", toPng(mask));
        mask.recycle();

        Bitmap back = IconProcessor.generateIconBack(256, cfg);
        replacements.put("res/drawable-nodpi-v4/iconback.png", toPng(back));
        back.recycle();

        // Update pack launcher icon with a live 2x2 preview mosaic
        if (!launcherSamples.isEmpty()) {
            Bitmap mosaic = buildLauncherMosaic(launcherSamples, 256);
            replacements.put("res/mipmap-nodpi-v4/ic_launcher.png", toPng(mosaic));
            mosaic.recycle();
            for (Bitmap b : launcherSamples) b.recycle();
        }

        float scaleFactor = cfg.shape == StyleConfig.SHAPE_FRAMELESS ? 0.88f : 0.78f;
        replacements.put("res/xml/appfilter.xml",
                AxmlWriter.buildAppFilter(appFilterItems, scaleFactor));
        replacements.put("res/xml/drawable.xml",
                AxmlWriter.buildDrawableXml(cfg.packName, drawableNames));

        // Also include plain-text XML copies in assets/ (read by some Theme Park / launcher versions)
        byte[] plainAppFilter = buildPlainAppFilter(appFilterItems, scaleFactor);
        byte[] plainDrawable = buildPlainDrawableXml(cfg.packName, drawableNames);

        if (listener != null) {
            listener.onProgress(count + 2, count + 3, "Packaging aligned APK...");
        }

        AlignedZipWriter zw = new AlignedZipWriter();
        boolean sawAssetsAppFilter = false;
        boolean sawAssetsDrawable = false;
        try (InputStream assetIn = ctx.getAssets().open("iconpack_template.apk");
             ZipInputStream zis = new ZipInputStream(assetIn)) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                String name = e.getName();
                byte[] data;
                if (name.equals("assets/appfilter.xml")) {
                    data = plainAppFilter;
                    sawAssetsAppFilter = true;
                } else if (name.equals("assets/drawable.xml")) {
                    data = plainDrawable;
                    sawAssetsDrawable = true;
                } else if (replacements.containsKey(name)) {
                    data = replacements.get(name);
                } else {
                    data = readAll(zis);
                }
                boolean store = name.equals("resources.arsc")
                        || name.endsWith(".png")
                        || name.endsWith(".dex");
                zw.addEntry(name, data, store, 4);
                zis.closeEntry();
            }
        }
        if (!sawAssetsAppFilter) {
            zw.addEntry("assets/appfilter.xml", plainAppFilter, false, 4);
        }
        if (!sawAssetsDrawable) {
            zw.addEntry("assets/drawable.xml", plainDrawable, false, 4);
        }

        if (listener != null) {
            listener.onProgress(count + 3, count + 3, "Signing APK (v2)...");
        }
        AlignedZipWriter.Sections sections = zw.finish();
        File keyFile = new File(ctx.getFilesDir(), "dotline_pack_signing_key.bin");
        ApkV2Signer.SigningIdentity identity = ApkV2Signer.loadOrCreateIdentity(keyFile);

        File parent = outputFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            ApkV2Signer.signAndWrite(sections, identity, fos);
        }
        return outputFile;
    }

    private static Bitmap buildLauncherMosaic(List<Bitmap> samples, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.rgb(12, 14, 20));
        c.drawRoundRect(10, 10, size - 10, size - 10, 60, 60, bg);

        int pad = 26;
        int gap = 12;
        int cell = (size - pad * 2 - gap) / 2;
        int[][] pos = {{pad, pad}, {pad + cell + gap, pad},
                {pad, pad + cell + gap}, {pad + cell + gap, pad + cell + gap}};
        for (int i = 0; i < 4; i++) {
            Bitmap b = samples.get(i % samples.size());
            Bitmap scaled = Bitmap.createScaledBitmap(b, cell, cell, true);
            c.drawBitmap(scaled, pos[i][0], pos[i][1], null);
            scaled.recycle();
        }
        return out;
    }

    private static byte[] toPng(Bitmap bmp) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
        bmp.compress(Bitmap.CompressFormat.PNG, 100, bos);
        return bos.toByteArray();
    }

    private static byte[] buildPlainAppFilter(List<String[]> items, float scaleFactor) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n");
        sb.append("    <iconback img1=\"iconback\" />\n");
        sb.append("    <iconmask img1=\"iconmask\" />\n");
        sb.append("    <iconupon img1=\"iconupon\" />\n");
        sb.append(String.format(Locale.US, "    <scale factor=\"%.2f\" />\n", scaleFactor));
        for (String[] pair : items) {
            sb.append("    <item component=\"").append(escapeXml(pair[0]))
              .append("\" drawable=\"").append(escapeXml(pair[1])).append("\" />\n");
        }
        sb.append("</resources>\n");
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static byte[] buildPlainDrawableXml(String categoryTitle, List<String> names) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n");
        sb.append("    <version>1</version>\n");
        sb.append("    <category title=\"").append(escapeXml(categoryTitle != null ? categoryTitle : "DotLine Generated")).append("\" />\n");
        for (String n : names) {
            sb.append("    <item drawable=\"").append(escapeXml(n)).append("\" />\n");
        }
        sb.append("</resources>\n");
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static byte[] readAll(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) >= 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }
}
