package com.dotline.studio.model;

/**
 * Represents a launchable app or an entry sampled from an installed icon pack.
 */
public class AppEntry {
    public final String label;
    public final String packageName;
    public final String activityName;
    public final String componentInfo; // "ComponentInfo{pkg/cls}"
    public final String sourcePackPkg; // null = installed app icon; non-null = sampled from icon pack
    public final String sourceDrawableName;

    public AppEntry(String label, String packageName, String activityName,
                    String sourcePackPkg, String sourceDrawableName) {
        this.label = label != null && !label.isEmpty() ? label : packageName;
        this.packageName = packageName;
        this.activityName = activityName;
        this.componentInfo = "ComponentInfo{" + packageName + "/" + activityName + "}";
        this.sourcePackPkg = sourcePackPkg;
        this.sourceDrawableName = sourceDrawableName;
    }

    public String uniqueKey() {
        return componentInfo + "|" + (sourcePackPkg == null ? "sys" : sourcePackPkg)
                + "|" + (sourceDrawableName == null ? "" : sourceDrawableName);
    }
}
