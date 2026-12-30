package com.dotline.studio.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.dotline.studio.core.IconProcessor;
import com.dotline.studio.core.SourceLoader;
import com.dotline.studio.model.AppEntry;
import com.dotline.studio.model.StyleConfig;

import java.io.OutputStream;
import java.util.Locale;

/**
 * Before/After detail preview dialog supporting one-tap Home Screen Shortcut pinning
 * (works on ALL launchers including Pixel & Samsung One UI) and 512px PNG saving.
 */
public class AppDetailDialog {

    public static void show(Activity activity, AppEntry entry, StyleConfig cfg) {
        Dialog dlg = new Dialog(activity);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#141821"));
        bg.setCornerRadius(dp(activity, 24));
        bg.setStroke(dp(activity, 1), Color.parseColor("#262D3B"));
        card.setBackground(bg);
        int pad = dp(activity, 22);
        card.setPadding(pad, pad, pad, pad);

        // Title & package
        TextView title = new TextView(activity);
        title.setText(entry.label);
        title.setTextColor(Color.parseColor("#F5F7FA"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        TextView pkg = new TextView(activity);
        String sourceTag = entry.sourcePackPkg != null ? "  •  sampled from icon pack" : "";
        pkg.setText(entry.packageName + sourceTag);
        pkg.setTextColor(Color.parseColor("#838EA1"));
        pkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        pkg.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pkgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pkgLp.topMargin = dp(activity, 3);
        pkgLp.bottomMargin = dp(activity, 18);
        card.addView(pkg, pkgLp);

        // High-res original & transformed bitmaps
        Drawable d = SourceLoader.loadOriginalDrawable(activity, entry);
        Bitmap origBmp = IconProcessor.drawableToSquareBitmap(d, 384);
        int dominant = IconProcessor.extractDominantColor(origBmp);
        Bitmap transformed = IconProcessor.process(origBmp, 384, cfg);

        // Before -> After row
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);

        ImageView ivOrig = new ImageView(activity);
        ivOrig.setImageBitmap(origBmp);
        row.addView(wrapPreview(activity, ivOrig, "ORIGINAL"),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = new TextView(activity);
        arrow.setText("→");
        arrow.setTextColor(Color.parseColor("#5B6679"));
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        arrow.setPadding(dp(activity, 8), 0, dp(activity, 8), dp(activity, 18));
        row.addView(arrow);

        ImageView ivNew = new ImageView(activity);
        ivNew.setImageBitmap(transformed);
        row.addView(wrapPreview(activity, ivNew, StyleConfig.styleLabel(cfg.style).toUpperCase(Locale.US)),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(row);

        // Detected brand color pill
        LinearLayout colorPill = new LinearLayout(activity);
        colorPill.setOrientation(LinearLayout.HORIZONTAL);
        colorPill.setGravity(Gravity.CENTER);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.parseColor("#0D1017"));
        pillBg.setCornerRadius(dp(activity, 999));
        colorPill.setBackground(pillBg);
        colorPill.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));

        View swatch = new View(activity);
        GradientDrawable swBg = new GradientDrawable();
        swBg.setColor(dominant);
        swBg.setShape(GradientDrawable.OVAL);
        swatch.setBackground(swBg);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dp(activity, 12), dp(activity, 12));
        swLp.rightMargin = dp(activity, 8);
        colorPill.addView(swatch, swLp);

        TextView hexTv = new TextView(activity);
        hexTv.setText(String.format(Locale.US, "Detected Brand Color  #%06X", (0xFFFFFF & dominant)));
        hexTv.setTextColor(Color.parseColor("#B5BFCE"));
        hexTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        colorPill.addView(hexTv);

        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cpLp.gravity = Gravity.CENTER_HORIZONTAL;
        cpLp.topMargin = dp(activity, 14);
        cpLp.bottomMargin = dp(activity, 20);
        card.addView(colorPill, cpLp);

        // Pin shortcut button
        Button pinBtn = makeButton(activity, "Pin Shortcut to Home Screen", "#25D366", "#0A0E12", v -> {
            pinShortcut(activity, entry, transformed);
            dlg.dismiss();
        });
        card.addView(pinBtn);

        View sp = new View(activity);
        card.addView(sp, new LinearLayout.LayoutParams(1, dp(activity, 10)));

        // Save PNG button
        Button saveBtn = makeButton(activity, "Save PNG (512×512)", "#202736", "#E7ECF2", v -> {
            savePngToGallery(activity, entry, origBmp, cfg);
        });
        card.addView(saveBtn);

        View sp2 = new View(activity);
        card.addView(sp2, new LinearLayout.LayoutParams(1, dp(activity, 8)));

        Button closeBtn = makeButton(activity, "Close", "#00000000", "#8B95A7", v -> dlg.dismiss());
        card.addView(closeBtn);

        dlg.setContentView(card);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(
                    Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.9f),
                    LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
    }

    private static LinearLayout wrapPreview(Activity activity, ImageView iv, String caption) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(activity, 104), dp(activity, 104));
        box.addView(iv, ilp);

        TextView tv = new TextView(activity);
        tv.setText(caption);
        tv.setTextColor(Color.parseColor("#7D889B"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        tv.setLetterSpacing(0.08f);
        tv.setPadding(0, dp(activity, 8), 0, 0);
        box.addView(tv);
        return box;
    }

    private static void pinShortcut(Activity activity, AppEntry entry, Bitmap iconBmp) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(activity, "Requires Android 8.0+", Toast.LENGTH_SHORT).show();
            return;
        }
        ShortcutManager sm = activity.getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) {
            Toast.makeText(activity, "Launcher doesn't support pinned shortcuts", Toast.LENGTH_LONG).show();
            return;
        }
        Intent launch = new Intent(Intent.ACTION_MAIN);
        launch.addCategory(Intent.CATEGORY_LAUNCHER);
        launch.setClassName(entry.packageName, entry.activityName);
        launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);

        ShortcutInfo info = new ShortcutInfo.Builder(activity,
                "dotline_" + entry.packageName + "_" + System.currentTimeMillis())
                .setShortLabel(entry.label)
                .setLongLabel(entry.label)
                .setIcon(Icon.createWithBitmap(iconBmp))
                .setIntent(launch)
                .build();
        sm.requestPinShortcut(info, null);
    }

    private static void savePngToGallery(Activity activity, AppEntry entry, Bitmap origBmp, StyleConfig cfg) {
        try {
            Bitmap hiRes = IconProcessor.process(origBmp, 512, cfg);
            String fileName = "DotLine_" + entry.packageName.replaceAll("[^a-zA-Z0-9_]", "_") + ".png";
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cv.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/DotLineStudio");
            }
            Uri uri = activity.getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri != null) {
                try (OutputStream os = activity.getContentResolver().openOutputStream(uri)) {
                    hiRes.compress(Bitmap.CompressFormat.PNG, 100, os);
                }
                Toast.makeText(activity, "Saved to Pictures/DotLineStudio", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(activity, "Failed to save image", Toast.LENGTH_SHORT).show();
            }
            hiRes.recycle();
        } catch (Exception e) {
            Toast.makeText(activity, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static Button makeButton(Activity a, String text, String bgHex, String fgHex,
                                     View.OnClickListener listener) {
        Button b = new Button(a);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(fgHex));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(bgHex));
        gd.setCornerRadius(dp(a, 14));
        b.setBackground(gd);
        b.setPadding(dp(a, 16), dp(a, 12), dp(a, 16), dp(a, 12));
        b.setOnClickListener(listener);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private static int dp(Activity a, int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()));
    }
}
