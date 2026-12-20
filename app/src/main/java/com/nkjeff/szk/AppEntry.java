package com.nkjeff.szk;

import android.graphics.drawable.Drawable;

public final class AppEntry {
    public final String label;
    public final String packageName;
    public final Drawable icon;
    public final boolean frozen;
    public final boolean system;

    public AppEntry(String label, String packageName, Drawable icon, boolean frozen, boolean system) {
        this.label = label;
        this.packageName = packageName;
        this.icon = icon;
        this.frozen = frozen;
        this.system = system;
    }
}
