package com.dotline.studio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.dotline.studio.core.SourceLoader;
import com.dotline.studio.export.ExportProvider;
import com.dotline.studio.export.IconPackApkBuilder;
import com.dotline.studio.export.ZipExporter;
import com.dotline.studio.model.AppEntry;
import com.dotline.studio.model.IconPackInfo;
import com.dotline.studio.model.StyleConfig;
import com.dotline.studio.ui.AppDetailDialog;
import com.dotline.studio.ui.IconGridAdapter;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * DotLine Studio — On-device app that samples installed apps or existing icon packs
 * and converts them into colored Dot Matrix, Line Art, Halftone, or Scanline icon packs.
 */
public class MainActivity extends Activity {
    private static final int BG_DARK = Color.parseColor("#0B0D12");
    private static final int BG_SURFACE = Color.parseColor("#131720");
    private static final int BG_ELEVATED = Color.parseColor("#1C2230");
    private static final int STROKE_COLOR = Color.parseColor("#252D3D");
    private static final int TEXT_PRIMARY = Color.parseColor("#F3F6FA");
    private static final int TEXT_MUTED = Color.parseColor("#8C96A8");
    private static final int ACCENT = Color.parseColor("#25D366");
    private static final int ACCENT_DARK = Color.parseColor("#09110C");

    private final StyleConfig config = new StyleConfig();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private List<IconPackInfo> iconPacks = new ArrayList<>();
    private IconPackInfo selectedSource;
    private List<AppEntry> allApps = new ArrayList<>();
    private List<AppEntry> filteredApps = new ArrayList<>();
    private String searchQuery = "";

    private IconGridAdapter adapter;
    private TextView countPill;
    private TextView sourceBtn;
    private LinearLayout controlBody;
    private int activeTab = 0;
    private final TextView[] tabViews = new TextView[4];
    private final Runnable refreshRunnable = () -> {
        if (adapter != null) adapter.updateStyle(config);
    };

    private File pendingInstallApk;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        if (w != null) {
            w.setStatusBarColor(BG_DARK);
            w.setNavigationBarColor(BG_SURFACE);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG_DARK);

        // Handle system bar / notch insets cleanly on Android 10–16 (targetSdk 35)
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            v.setPadding(0, top, 0, bottom);
            return insets;
        });

        // ---- Header ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(14), dp(16), dp(10));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText("DotLine Studio");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Original-color dot & line icon generator");
        subtitle.setTextColor(TEXT_MUTED);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        titleCol.addView(subtitle);

        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        countPill = new TextView(this);
        countPill.setText("Loading...");
        countPill.setTextColor(Color.parseColor("#A7F3C1"));
        countPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        countPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        countPill.setBackground(roundedRect(Color.parseColor("#13281C"), 999, 1, Color.parseColor("#1E4E33")));
        header.addView(countPill);

        root.addView(header);

        // ---- Source & Search Row ----
        LinearLayout toolsRow = new LinearLayout(this);
        toolsRow.setOrientation(LinearLayout.HORIZONTAL);
        toolsRow.setGravity(Gravity.CENTER_VERTICAL);
        toolsRow.setPadding(dp(16), 0, dp(16), dp(10));

        sourceBtn = new TextView(this);
        sourceBtn.setText("Source: Installed Apps ▾");
        sourceBtn.setTextColor(TEXT_PRIMARY);
        sourceBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sourceBtn.setMaxLines(1);
        sourceBtn.setPadding(dp(12), dp(9), dp(12), dp(9));
        sourceBtn.setBackground(roundedRect(BG_ELEVATED, 12, 1, STROKE_COLOR));
        sourceBtn.setOnClickListener(v -> showSourcePicker());
        LinearLayout.LayoutParams srcLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srcLp.rightMargin = dp(8);
        toolsRow.addView(sourceBtn, srcLp);

        EditText search = new EditText(this);
        search.setHint("Filter apps (e.g. WhatsApp)...");
        search.setHintTextColor(Color.parseColor("#5C6678"));
        search.setTextColor(TEXT_PRIMARY);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        search.setSingleLine(true);
        search.setPadding(dp(12), dp(8), dp(12), dp(8));
        search.setBackground(roundedRect(BG_SURFACE, 12, 1, STROKE_COLOR));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s.toString().trim().toLowerCase(Locale.US);
                applyFilter();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        toolsRow.addView(search, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        root.addView(toolsRow);

        // ---- Live Preview Grid ----
        adapter = new IconGridAdapter(this, config);
        GridView grid = new GridView(this);
        grid.setNumColumns(4);
        grid.setHorizontalSpacing(dp(4));
        grid.setVerticalSpacing(dp(2));
        grid.setPadding(dp(10), dp(4), dp(10), dp(8));
        grid.setClipToPadding(false);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, pos, id) -> {
            AppEntry entry = adapter.getItem(pos);
            if (entry != null) {
                AppDetailDialog.show(this, entry, config);
            }
        });
        root.addView(grid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- Bottom Control Deck ----
        LinearLayout deck = new LinearLayout(this);
        deck.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable deckBg = new GradientDrawable();
        deckBg.setColor(BG_SURFACE);
        deckBg.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0});
        deckBg.setStroke(dp(1), STROKE_COLOR);
        deck.setBackground(deckBg);

        // Tabs
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(dp(12), dp(10), dp(12), dp(6));
        String[] names = {"Style", "Tune", "Shape", "Export"};
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView tv = new TextView(this);
            tv.setText(names[i]);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setPadding(dp(8), dp(8), dp(8), dp(8));
            tv.setOnClickListener(v -> {
                activeTab = idx;
                renderActiveTab();
            });
            tabViews[i] = tv;
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = dp(3);
            tlp.rightMargin = dp(3);
            tabRow.addView(tv, tlp);
        }
        deck.addView(tabRow);

        ScrollView ctrlScroll = new ScrollView(this);
        controlBody = new LinearLayout(this);
        controlBody.setOrientation(LinearLayout.VERTICAL);
        controlBody.setPadding(dp(16), dp(6), dp(16), dp(14));
        ctrlScroll.addView(controlBody);
        deck.addView(ctrlScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(225)));

        root.addView(deck);
        setContentView(root);

        renderActiveTab();
        loadSourcesAndApps();
    }

    private void loadSourcesAndApps() {
        bg.execute(() -> {
            List<IconPackInfo> packs = SourceLoader.discoverIconPacks(this);
            IconPackInfo chosen = selectedSource != null ? selectedSource : packs.get(0);
            List<AppEntry> apps = SourceLoader.loadApps(this, chosen.packageName);
            handler.post(() -> {
                iconPacks = packs;
                selectedSource = chosen;
                allApps = apps;
                String shortLabel = chosen.packageName == null ? "Installed Apps" : chosen.label.replace("Pack: ", "");
                if (shortLabel.length() > 16) shortLabel = shortLabel.substring(0, 15) + "…";
                sourceBtn.setText(shortLabel + " ▾");
                applyFilter();
            });
        });
    }

    private void applyFilter() {
        filteredApps = new ArrayList<>();
        for (AppEntry e : allApps) {
            if (searchQuery.isEmpty()
                    || e.label.toLowerCase(Locale.US).contains(searchQuery)
                    || e.packageName.toLowerCase(Locale.US).contains(searchQuery)) {
                filteredApps.add(e);
            }
        }
        adapter.setItems(filteredApps);
        countPill.setText(filteredApps.size() + " icons");
    }

    private void showSourcePicker() {
        if (iconPacks.isEmpty()) return;
        String[] labels = new String[iconPacks.size()];
        for (int i = 0; i < iconPacks.size(); i++) labels[i] = iconPacks.get(i).label;
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Choose Icon Source")
                .setItems(labels, (dialog, which) -> {
                    selectedSource = iconPacks.get(which);
                    countPill.setText("Loading...");
                    adapter.clearAllCaches();
                    loadSourcesAndApps();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void scheduleRefresh() {
        handler.removeCallbacks(refreshRunnable);
        handler.postDelayed(refreshRunnable, 60);
    }

    private void renderActiveTab() {
        for (int i = 0; i < tabViews.length; i++) {
            boolean active = (i == activeTab);
            tabViews[i].setTextColor(active ? ACCENT_DARK : TEXT_MUTED);
            tabViews[i].setBackground(roundedRect(
                    active ? ACCENT : Color.TRANSPARENT, 12,
                    active ? 0 : 0, Color.TRANSPARENT));
        }
        controlBody.removeAllViews();

        switch (activeTab) {
            case 0: buildStyleTab(); break;
            case 1: buildTuneTab(); break;
            case 2: buildShapeTab(); break;
            default: buildExportTab(); break;
        }
    }

    private void buildStyleTab() {
        controlBody.addView(sectionLabel("PATTERN STYLE"));
        controlBody.addView(chipRow(
                new String[]{"Dot Matrix", "Line Art", "Halftone", "Scanline"},
                config.style,
                idx -> {
                    config.style = idx;
                    renderActiveTab();
                    scheduleRefresh();
                }));

        controlBody.addView(sectionLabel("COLOR MODE"));
        controlBody.addView(chipRow(
                new String[]{"Original Colors", "Brand Color", "Brand + White"},
                config.colorMode,
                idx -> {
                    config.colorMode = idx;
                    renderActiveTab();
                    scheduleRefresh();
                }));

        controlBody.addView(toggleRow("Unlit matrix background grid", config.showUnlitGrid, val -> {
            config.showUnlitGrid = val;
            scheduleRefresh();
        }));

        controlBody.addView(toggleRow("LED / neon glow halo", config.glowEffect, val -> {
            config.glowEffect = val;
            scheduleRefresh();
        }));
    }

    private void buildTuneTab() {
        controlBody.addView(sliderRow("Grid Density", config.gridSize + "×" + config.gridSize,
                7, 25, config.gridSize, val -> {
                    config.gridSize = val;
                    scheduleRefresh();
                    return val + "×" + val;
                }));

        if (config.style == StyleConfig.STYLE_LINE) {
            int init = Math.round(config.lineThickness * 10f);
            controlBody.addView(sliderRow("Line Thickness", String.format(Locale.US, "%.1f px", config.lineThickness),
                    6, 36, init, val -> {
                        config.lineThickness = val / 10f;
                        scheduleRefresh();
                        return String.format(Locale.US, "%.1f px", config.lineThickness);
                    }));
        } else {
            int init = Math.round(config.dotScale * 100f);
            controlBody.addView(sliderRow("Dot / Line Fill", init + "%",
                    35, 98, init, val -> {
                        config.dotScale = val / 100f;
                        scheduleRefresh();
                        return val + "%";
                    }));
        }

        int thrInit = Math.round(config.threshold * 100f);
        controlBody.addView(sliderRow("Cutoff / Edge Threshold", thrInit + "%",
                5, 65, thrInit, val -> {
                    config.threshold = val / 100f;
                    scheduleRefresh();
                    return val + "%";
                }));

        int satInit = Math.round(config.saturation * 100f);
        controlBody.addView(sliderRow("Color Vibrance", satInit + "%",
                50, 200, satInit, val -> {
                    config.saturation = val / 100f;
                    scheduleRefresh();
                    return val + "%";
                }));
    }

    private void buildShapeTab() {
        controlBody.addView(sectionLabel("ICON SHAPE"));
        controlBody.addView(chipRow(
                new String[]{"Circle", "Squircle", "Rounded", "Frameless"},
                config.shape,
                idx -> {
                    config.shape = idx;
                    if (idx == StyleConfig.SHAPE_FRAMELESS) {
                        config.bgMode = StyleConfig.BG_TRANSPARENT;
                    } else if (config.bgMode == StyleConfig.BG_TRANSPARENT) {
                        config.bgMode = StyleConfig.BG_CHARCOAL;
                    }
                    renderActiveTab();
                    scheduleRefresh();
                }));

        controlBody.addView(sectionLabel("BACKGROUND"));
        controlBody.addView(chipRow(
                new String[]{"Black", "Charcoal", "Tinted", "Clear"},
                config.bgMode,
                idx -> {
                    config.bgMode = idx;
                    renderActiveTab();
                    scheduleRefresh();
                }));

        TextView tip = new TextView(this);
        tip.setText("Tip: Tap any app icon above for a full before/after preview, Pin Shortcut (works on Pixel & One UI), or Save 512px PNG.");
        tip.setTextColor(TEXT_MUTED);
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tip.setPadding(0, dp(10), 0, 0);
        controlBody.addView(tip);
    }

    private void buildExportTab() {
        Button apkBtn = makeActionButton(
                "Build & Install Icon Pack APK (" + Math.min(allApps.size(), IconPackApkBuilder.MAX_SLOTS) + " icons)",
                ACCENT, ACCENT_DARK,
                v -> startBuildIconPackApk());
        controlBody.addView(apkBtn);

        View sp1 = new View(this);
        controlBody.addView(sp1, new LinearLayout.LayoutParams(1, dp(10)));

        Button zipBtn = makeActionButton(
                "Export PNG Pack (.zip + appfilter.xml)",
                BG_ELEVATED, TEXT_PRIMARY,
                v -> startExportZip());
        controlBody.addView(zipBtn);

        TextView info = new TextView(this);
        info.setText("Works directly in Nova, Lawnchair, Niagara, Smart Launcher, Action, Hyperion, Poco & Samsung Theme Park.\nIncludes a matching dot-matrix fallback mask for unthemed apps (501+).\nFor stock Pixel Launcher, tap any icon above and choose \"Pin Shortcut\".");
        info.setTextColor(TEXT_MUTED);
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        info.setLineSpacing(dp(2), 1f);
        info.setPadding(0, dp(12), 0, 0);
        controlBody.addView(info);
    }

    private void startBuildIconPackApk() {
        if (allApps.isEmpty()) {
            Toast.makeText(this, "No apps loaded yet", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<AppEntry> snapshot = new ArrayList<>(allApps);
        final StyleConfig cfgSnap = config.copy();
        final ProgressDialog pd = new ProgressDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
        pd.setTitle("Building Icon Pack APK");
        pd.setMessage("Preparing icons...");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setCancelable(false);
        pd.setMax(Math.min(snapshot.size(), IconPackApkBuilder.MAX_SLOTS) + 3);
        pd.show();

        bg.execute(() -> {
            try {
                File outDir = new File(getCacheDir(), "exports");
                File outApk = new File(outDir, "DotLineIconPack.apk");
                IconPackApkBuilder.buildSignedIconPackApk(this, snapshot, cfgSnap, outApk,
                        (cur, total, msg) -> handler.post(() -> {
                            pd.setMax(total);
                            pd.setProgress(cur);
                            pd.setMessage(msg);
                        }));
                handler.post(() -> {
                    pd.dismiss();
                    showApkReadyDialog(outApk);
                });
            } catch (Exception e) {
                handler.post(() -> {
                    pd.dismiss();
                    new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("Build Failed")
                            .setMessage(String.valueOf(e.getMessage()))
                            .setPositiveButton("OK", null)
                            .show();
                });
            }
        });
    }

    private void showApkReadyDialog(File apkFile) {
        String sizeMb = String.format(Locale.US, "%.1f MB", apkFile.length() / (1024f * 1024f));
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Icon Pack APK Ready (" + sizeMb + ")")
                .setMessage("Signed with APK Signature Scheme v2 using your persistent device key.\nFuture rebuilds update cleanly in place!")
                .setPositiveButton("Install Now", (d, w) -> launchApkInstaller(apkFile))
                .setNeutralButton("Share APK", (d, w) -> shareFile(apkFile, "application/vnd.android.package-archive"))
                .setNegativeButton("Close", null)
                .show();
    }

    private void launchApkInstaller(File apkFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstallApk = apkFile;
            Toast.makeText(this, "Allow DotLine Studio to install icon packs", Toast.LENGTH_LONG).show();
            Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivity(perm);
            return;
        }
        Uri uri = ExportProvider.uriForFile(apkFile.getName());
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(uri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(install);
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't open installer: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingInstallApk != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getPackageManager().canRequestPackageInstalls()) {
            File f = pendingInstallApk;
            pendingInstallApk = null;
            launchApkInstaller(f);
        }
    }

    private void startExportZip() {
        if (allApps.isEmpty()) {
            Toast.makeText(this, "No apps loaded yet", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<AppEntry> snapshot = new ArrayList<>(allApps);
        final StyleConfig cfgSnap = config.copy();
        final ProgressDialog pd = new ProgressDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
        pd.setTitle("Exporting PNG ZIP");
        pd.setMessage("Rendering icons...");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setCancelable(false);
        pd.setMax(snapshot.size() + 1);
        pd.show();

        bg.execute(() -> {
            try {
                File outDir = new File(getCacheDir(), "exports");
                File outZip = new File(outDir, "DotLineIcons.zip");
                ZipExporter.exportPngZip(this, snapshot, cfgSnap, outZip,
                        (cur, total, msg) -> handler.post(() -> {
                            pd.setMax(total);
                            pd.setProgress(cur);
                            pd.setMessage(msg);
                        }));
                handler.post(() -> {
                    pd.dismiss();
                    shareFile(outZip, "application/zip");
                });
            } catch (Exception e) {
                handler.post(() -> {
                    pd.dismiss();
                    Toast.makeText(this, "ZIP export failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void shareFile(File file, String mimeType) {
        Uri uri = ExportProvider.uriForFile(file.getName());
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType(mimeType);
        share.putExtra(Intent.EXTRA_STREAM, uri);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, "Share " + file.getName()));
    }

    // ---- UI Helper Builders ----
    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#6E7A8F"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        tv.setLetterSpacing(0.10f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(6);
        tv.setLayoutParams(lp);
        return tv;
    }

    private interface ChipCallback { void onSelect(int idx); }

    private View chipRow(String[] labels, int selectedIdx, ChipCallback cb) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean sel = (i == selectedIdx);
            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setTextColor(sel ? ACCENT_DARK : TEXT_PRIMARY);
            chip.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            chip.setPadding(dp(14), dp(8), dp(14), dp(8));
            chip.setBackground(roundedRect(
                    sel ? ACCENT : BG_ELEVATED, 999,
                    sel ? 0 : 1, STROKE_COLOR));
            chip.setOnClickListener(v -> cb.onSelect(idx));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(8);
            row.addView(chip, clp);
        }
        hsv.addView(row);
        return hsv;
    }

    private interface SliderCallback { String onChange(int val); }

    private View sliderRow(String title, String initialValue, int min, int max, int current,
                           SliderCallback cb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(4), 0, dp(4));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView lbl = new TextView(this);
        lbl.setText(title);
        lbl.setTextColor(TEXT_PRIMARY);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        top.addView(lbl, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView valTv = new TextView(this);
        valTv.setText(initialValue);
        valTv.setTextColor(ACCENT);
        valTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        valTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        top.addView(valTv);
        box.addView(top);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, Math.min(max - min, current - min)));
        sb.setProgressTintList(ColorStateList.valueOf(ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(ACCENT));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                if (fromUser) valTv.setText(cb.onChange(min + p));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        box.addView(sb);
        return box;
    }

    private interface ToggleCallback { void onToggle(boolean checked); }

    private View toggleRow(String label, boolean initial, ToggleCallback cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(2));

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        row.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((b, checked) -> cb.onToggle(checked));
        row.addView(sw);
        return row;
    }

    private Button makeActionButton(String text, int bgColor, int fgColor, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(fgColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(roundedRect(bgColor, 14, 0, Color.TRANSPARENT));
        b.setPadding(dp(16), dp(13), dp(16), dp(13));
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private GradientDrawable roundedRect(int fill, int radiusDp, int strokeDp, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) gd.setStroke(dp(strokeDp), strokeColor);
        return gd;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (adapter != null) adapter.shutdown();
        bg.shutdownNow();
    }
}
