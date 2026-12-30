package com.dotline.studio.model;

/**
 * Discovered third-party icon pack installed on the device.
 */
public class IconPackInfo {
    public final String label;
    public final String packageName; // null represents "Installed Apps (System)"

    public IconPackInfo(String label, String packageName) {
        this.label = label;
        this.packageName = packageName;
    }

    @Override
    public String toString() {
        return label;
    }
}
