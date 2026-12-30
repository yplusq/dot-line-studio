package com.dotline.studio.core;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;

import com.dotline.studio.model.AppEntry;
import com.dotline.studio.model.IconPackInfo;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Discovers installed apps and installed third-party icon packs, parses their appfilter.xml,
 * and loads original drawables for live sampling/conversion.
 */
public class SourceLoader {
    private static final String[] ICON_PACK_ACTIONS = new String[]{
            "org.adw.launcher.THEMES",
            "org.adw.launcher.icons.ACTION_PICK_ICON",
            "com.novalauncher.THEME",
            "com.teslacoilsw.launcher.THEME",
            "com.anddoes.launcher.THEME",
            "com.anddoes.launcher.SET_THEME",
            "com.gau.go.launcherex.theme",
            "ginlemon.smartlauncher.THEMES",
            "com.fede.launcher.THEME_ICONPACK",
            "org.adw.ActivityStarter.THEMES"
    };

    public static List<IconPackInfo> discoverIconPacks(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        List<IconPackInfo> list = new ArrayList<>();
        list.add(new IconPackInfo("Installed Apps (Original Icons)", null));

        Set<String> seen = new HashSet<>();
        seen.add(ctx.getPackageName());

        for (String action : ICON_PACK_ACTIONS) {
            Intent intent = new Intent(action);
            List<ResolveInfo> infos = pm.queryIntentActivities(intent, 0);
            if (infos == null) continue;
            for (ResolveInfo ri : infos) {
                String pkg = ri.activityInfo.packageName;
                if (seen.add(pkg)) {
                    CharSequence label = ri.loadLabel(pm);
                    String name = label != null ? label.toString() : pkg;
                    list.add(new IconPackInfo("Pack: " + name, pkg));
                }
            }
        }
        String[] categories = new String[]{
                "com.anddoes.launcher.THEME",
                "com.fede.launcher.THEME_ICONPACK",
                "com.teslacoilsw.launcher.THEME"
        };
        for (String cat : categories) {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            List<ResolveInfo> infos = pm.queryIntentActivities(intent, 0);
            if (infos == null) continue;
            for (ResolveInfo ri : infos) {
                String pkg = ri.activityInfo.packageName;
                if (seen.add(pkg)) {
                    CharSequence label = ri.loadLabel(pm);
                    String name = label != null ? label.toString() : pkg;
                    list.add(new IconPackInfo("Pack: " + name, pkg));
                }
            }
        }
        if (list.size() > 2) {
            Collections.sort(list.subList(1, list.size()),
                    Comparator.comparing(a -> a.label.toLowerCase()));
        }
        return list;
    }

    public static List<AppEntry> loadApps(Context ctx, String sourcePackPkg) {
        PackageManager pm = ctx.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolves = pm.queryIntentActivities(main, 0);

        Map<String, String> packMap = sourcePackPkg != null
                ? parseAppFilter(ctx, sourcePackPkg)
                : Collections.emptyMap();

        List<AppEntry> entries = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : resolves) {
            String pkg = ri.activityInfo.packageName;
            String cls = ri.activityInfo.name;
            if (pkg.equals(ctx.getPackageName())) continue;
            String comp = "ComponentInfo{" + pkg + "/" + cls + "}";
            if (!seen.add(comp)) continue;

            CharSequence lbl = ri.loadLabel(pm);
            String label = lbl != null ? lbl.toString() : pkg;
            String drawableName = packMap.get(comp);
            if (drawableName == null) {
                // Fallback match by package prefix if activity changed
                drawableName = packMap.get("PKG:" + pkg);
            }
            entries.add(new AppEntry(label, pkg, cls,
                    drawableName != null ? sourcePackPkg : null,
                    drawableName));
        }
        Collections.sort(entries, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return entries;
    }

    public static Drawable loadOriginalDrawable(Context ctx, AppEntry entry) {
        PackageManager pm = ctx.getPackageManager();
        // Prefer sampled icon-pack drawable when configured
        if (entry.sourcePackPkg != null && entry.sourceDrawableName != null) {
            try {
                Context packCtx = ctx.createPackageContext(entry.sourcePackPkg, 0);
                Resources res = packCtx.getResources();
                int id = res.getIdentifier(entry.sourceDrawableName, "drawable", entry.sourcePackPkg);
                if (id == 0) {
                    id = res.getIdentifier(entry.sourceDrawableName, "mipmap", entry.sourcePackPkg);
                }
                if (id != 0) {
                    Drawable d = res.getDrawable(id, null);
                    if (d != null) return d;
                }
            } catch (Exception ignored) {
            }
        }
        try {
            return pm.getActivityIcon(new ComponentName(entry.packageName, entry.activityName));
        } catch (Exception ignored) {
        }
        try {
            return pm.getApplicationIcon(entry.packageName);
        } catch (Exception ignored) {
            return pm.getDefaultActivityIcon();
        }
    }

    private static Map<String, String> parseAppFilter(Context ctx, String packPkg) {
        Map<String, String> map = new HashMap<>();
        try {
            Context packCtx = ctx.createPackageContext(packPkg, 0);
            Resources res = packCtx.getResources();
            int xmlId = res.getIdentifier("appfilter", "xml", packPkg);
            if (xmlId != 0) {
                XmlResourceParser parser = res.getXml(xmlId);
                readXmlPull(parser, map);
                parser.close();
            } else {
                // Some icon packs place appfilter.xml inside assets/
                try (InputStream is = packCtx.getAssets().open("appfilter.xml")) {
                    XmlPullParserFactory f = XmlPullParserFactory.newInstance();
                    XmlPullParser parser = f.newPullParser();
                    parser.setInput(is, "utf-8");
                    readXmlPull(parser, map);
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    private static void readXmlPull(XmlPullParser parser, Map<String, String> map) throws Exception {
        int event = parser.getEventType();
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && "item".equals(parser.getName())) {
                String comp = parser.getAttributeValue(null, "component");
                String draw = parser.getAttributeValue(null, "drawable");
                if (comp != null && draw != null && !draw.isEmpty()) {
                    map.put(comp, draw);
                    int brace = comp.indexOf('{');
                    int slash = comp.indexOf('/');
                    if (brace >= 0 && slash > brace) {
                        String pkgKey = "PKG:" + comp.substring(brace + 1, slash);
                        if (!map.containsKey(pkgKey)) {
                            map.put(pkgKey, draw);
                        }
                    }
                }
            }
            event = parser.next();
        }
    }
}
