package com.dotline.studio.export;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;

import com.dotline.studio.core.IconProcessor;
import com.dotline.studio.core.SourceLoader;
import com.dotline.studio.model.AppEntry;
import com.dotline.studio.model.StyleConfig;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports all converted icons as 256x256 PNGs plus readable appfilter.xml and drawable.xml
 * bundled inside a shareable ZIP archive (great for backups or Samsung Theme Park).
 */
public class ZipExporter {
    public static File exportPngZip(Context ctx,
                                    List<AppEntry> apps,
                                    StyleConfig cfg,
                                    File outZip,
                                    IconPackApkBuilder.ProgressListener listener) throws Exception {
        File parent = outZip.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();

        StringBuilder appfilter = new StringBuilder();
        appfilter.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n");
        appfilter.append("    <iconback img1=\"iconback\" />\n");
        appfilter.append("    <iconmask img1=\"iconmask\" />\n");
        appfilter.append("    <scale factor=\"0.78\" />\n");

        StringBuilder drawableXml = new StringBuilder();
        drawableXml.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n");
        drawableXml.append("    <version>1</version>\n");
        drawableXml.append("    <category title=\"").append(escapeXml(cfg.packName)).append("\" />\n");

        int total = apps.size();
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outZip))) {
            for (int i = 0; i < total; i++) {
                AppEntry app = apps.get(i);
                if (listener != null && (i % 4 == 0 || i == total - 1)) {
                    listener.onProgress(i + 1, total + 1, "Exporting " + app.label + "...");
                }
                String safeName = sanitize(app.packageName) + "_" + String.format(Locale.US, "%03d", i);
                Drawable d = SourceLoader.loadOriginalDrawable(ctx, app);
                Bitmap src = IconProcessor.drawableToSquareBitmap(d, 256);
                Bitmap processed = IconProcessor.process(src, 256, cfg);
                src.recycle();

                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                processed.compress(Bitmap.CompressFormat.PNG, 100, bos);
                processed.recycle();

                zos.putNextEntry(new ZipEntry("icons/" + safeName + ".png"));
                zos.write(bos.toByteArray());
                zos.closeEntry();

                appfilter.append("    <item component=\"")
                        .append(escapeXml(app.componentInfo))
                        .append("\" drawable=\"").append(safeName).append("\" />\n");
                drawableXml.append("    <item drawable=\"").append(safeName).append("\" />\n");
            }

            // Include matching dot mask & back
            Bitmap mask = IconProcessor.generateIconMask(256, cfg);
            zos.putNextEntry(new ZipEntry("icons/iconmask.png"));
            ByteArrayOutputStream mbos = new ByteArrayOutputStream();
            mask.compress(Bitmap.CompressFormat.PNG, 100, mbos);
            mask.recycle();
            zos.write(mbos.toByteArray());
            zos.closeEntry();

            Bitmap back = IconProcessor.generateIconBack(256, cfg);
            zos.putNextEntry(new ZipEntry("icons/iconback.png"));
            ByteArrayOutputStream bbos = new ByteArrayOutputStream();
            back.compress(Bitmap.CompressFormat.PNG, 100, bbos);
            back.recycle();
            zos.write(bbos.toByteArray());
            zos.closeEntry();

            appfilter.append("</resources>\n");
            drawableXml.append("</resources>\n");

            zos.putNextEntry(new ZipEntry("appfilter.xml"));
            zos.write(appfilter.toString().getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("drawable.xml"));
            zos.write(drawableXml.toString().getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        if (listener != null) {
            listener.onProgress(total + 1, total + 1, "ZIP export ready!");
        }
        return outZip;
    }

    private static String sanitize(String s) {
        return s.toLowerCase(Locale.US).replaceAll("[^a-z0-9_]+", "_");
    }

    private static String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
