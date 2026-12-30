package com.dotline.studio.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dotline.studio.core.IconProcessor;
import com.dotline.studio.core.SourceLoader;
import com.dotline.studio.model.AppEntry;
import com.dotline.studio.model.StyleConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fast async GridView adapter with two-tier LRU caching (original 128px + styled 128px)
 * so tweaking sliders re-renders smoothly without flickering or blocking the UI thread.
 */
public class IconGridAdapter extends BaseAdapter {
    private final Context ctx;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final LruCache<String, Bitmap> sourceCache;
    private final LruCache<String, Bitmap> styledCache;

    private List<AppEntry> items = new ArrayList<>();
    private StyleConfig config;
    private int configGeneration = 0;

    public IconGridAdapter(Context ctx, StyleConfig initialConfig) {
        this.ctx = ctx;
        this.config = initialConfig.copy();
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024);
        int cacheSize = Math.min(16384, Math.max(4096, maxKb / 10));
        sourceCache = new LruCache<String, Bitmap>(cacheSize) {
            @Override protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
        styledCache = new LruCache<String, Bitmap>(cacheSize) {
            @Override protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
    }

    public void setItems(List<AppEntry> newItems) {
        this.items = newItems != null ? new ArrayList<>(newItems) : new ArrayList<>();
        notifyDataSetChanged();
    }

    public void updateStyle(StyleConfig newConfig) {
        this.config = newConfig.copy();
        this.configGeneration++;
        styledCache.evictAll();
        notifyDataSetChanged();
    }

    public void clearAllCaches() {
        sourceCache.evictAll();
        styledCache.evictAll();
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    @Override public int getCount() { return items.size(); }
    @Override public AppEntry getItem(int pos) { return items.get(pos); }
    @Override public long getItemId(int pos) { return pos; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        LinearLayout cell;
        ImageView iconView;
        TextView labelView;

        if (convertView instanceof LinearLayout) {
            cell = (LinearLayout) convertView;
            iconView = (ImageView) cell.getChildAt(0);
            labelView = (TextView) cell.getChildAt(1);
        } else {
            cell = new LinearLayout(ctx);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            int p = dp(6);
            cell.setPadding(p, dp(10), p, dp(10));

            iconView = new ImageView(ctx);
            iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(58), dp(58));
            cell.addView(iconView, ilp);

            labelView = new TextView(ctx);
            labelView.setTextColor(Color.parseColor("#CBD2DC"));
            labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            labelView.setMaxLines(1);
            labelView.setEllipsize(TextUtils.TruncateAt.END);
            labelView.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(6);
            cell.addView(labelView, tlp);
        }

        final AppEntry entry = items.get(position);
        labelView.setText(entry.label);

        final StyleConfig snap = config.copy();
        final String srcKey = entry.uniqueKey();
        final String styledKey = srcKey + "@" + snap.cacheKey();
        final int gen = configGeneration;

        iconView.setTag(styledKey);
        Bitmap cached = styledCache.get(styledKey);
        if (cached != null && !cached.isRecycled()) {
            iconView.setImageBitmap(cached);
            iconView.setAlpha(1f);
            return cell;
        }

        iconView.setImageBitmap(null);
        iconView.setAlpha(0.25f);

        executor.execute(() -> {
            if (gen != configGeneration) return;
            Bitmap src = sourceCache.get(srcKey);
            if (src == null || src.isRecycled()) {
                Drawable d = SourceLoader.loadOriginalDrawable(ctx, entry);
                src = IconProcessor.drawableToSquareBitmap(d, 144);
                sourceCache.put(srcKey, src);
            }
            if (gen != configGeneration) return;
            Bitmap result = IconProcessor.process(src, 144, snap);
            styledCache.put(styledKey, result);

            mainHandler.post(() -> {
                if (styledKey.equals(iconView.getTag())) {
                    iconView.setImageBitmap(result);
                    iconView.setAlpha(1f);
                }
            });
        });

        return cell;
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }
}
