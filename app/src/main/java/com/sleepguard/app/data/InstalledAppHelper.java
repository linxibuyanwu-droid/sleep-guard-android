package com.sleepguard.app.data;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import com.sleepguard.app.core.PresetApps;

import java.text.Collator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Discovers launchable apps on the device and merges curated short-video/social presets.
 */
public final class InstalledAppHelper {

    public static final class AppEntry {
        public final String packageName;
        public final String label;
        public final String category;
        public final boolean installed;
        public final boolean preset;
        public final boolean custom;
        public final Drawable icon;

        public AppEntry(
                String packageName,
                String label,
                String category,
                boolean installed,
                boolean preset,
                boolean custom,
                Drawable icon
        ) {
            this.packageName = packageName;
            this.label = label;
            this.category = category;
            this.installed = installed;
            this.preset = preset;
            this.custom = custom;
            this.icon = icon;
        }
    }

    private InstalledAppHelper() {
    }

    public static boolean isAppInstalled(Context context, String packageName) {
        PackageManager pm = context.getPackageManager();
        try {
            pm.getApplicationInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        try {
            pm.getApplicationInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS);
            return true;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        return false;
    }

    private static Drawable loadIconSafe(PackageManager pm, String pkg, ApplicationInfo info, ResolveInfo ri) {
        if (ri != null) {
            try {
                Drawable d = ri.loadIcon(pm);
                if (d != null) {
                    return d;
                }
            } catch (Throwable ignored) {
            }
        }
        if (info != null) {
            try {
                Drawable d = pm.getApplicationIcon(info);
                if (d != null) {
                    return d;
                }
            } catch (Throwable ignored) {
            }
        }
        if (pkg != null) {
            try {
                Drawable d = pm.getApplicationIcon(pkg);
                if (d != null) {
                    return d;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    public static String resolveAppLabel(Context context, String packageName) {
        PackageManager pm = context.getPackageManager();
        try {
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            CharSequence label = pm.getApplicationLabel(info);
            if (label != null && label.length() > 0) {
                return label.toString();
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        return PresetApps.fallbackLabel(packageName);
    }

    public static List<AppEntry> loadAllApps(
            Context context,
            Set<String> selectedPackages,
            Set<String> customPackages
    ) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        Map<String, AppEntry> map = new LinkedHashMap<>();

        Intent launcherIntent = new Intent(Intent.ACTION_MAIN);
        launcherIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(launcherIntent, 0);
        for (ResolveInfo ri : resolved) {
            if (ri.activityInfo == null || ri.activityInfo.packageName == null) {
                continue;
            }
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(selfPkg) || map.containsKey(pkg)) {
                continue;
            }
            PresetApps.PresetApp preset = PresetApps.find(pkg);
            CharSequence rawLabel = ri.loadLabel(pm);
            String label = (rawLabel != null && rawLabel.length() > 0)
                    ? rawLabel.toString()
                    : (preset != null ? preset.displayName : pkg);
            ApplicationInfo appInfo = ri.activityInfo.applicationInfo;
            Drawable icon = loadIconSafe(pm, pkg, appInfo, ri);
            map.put(pkg, new AppEntry(
                    pkg,
                    label,
                    preset != null ? preset.category : "已安装",
                    true,
                    preset != null,
                    customPackages.contains(pkg),
                    icon
            ));
        }

        // Merge curated presets even when not installed so user can pre-select Douyin / XHS etc.
        for (PresetApps.PresetApp preset : PresetApps.all()) {
            if (map.containsKey(preset.packageName)) {
                continue;
            }
            boolean installed = isAppInstalled(context, preset.packageName);
            Drawable icon = null;
            String label = preset.displayName;
            if (installed) {
                try {
                    ApplicationInfo info = pm.getApplicationInfo(preset.packageName, PackageManager.MATCH_DISABLED_COMPONENTS);
                    icon = loadIconSafe(pm, preset.packageName, info, null);
                    CharSequence resolvedLabel = pm.getApplicationLabel(info);
                    if (resolvedLabel != null && resolvedLabel.length() > 0) {
                        label = resolvedLabel.toString();
                    }
                } catch (Throwable ignored) {
                    icon = loadIconSafe(pm, preset.packageName, null, null);
                }
            }
            map.put(preset.packageName, new AppEntry(
                    preset.packageName,
                    label,
                    preset.category,
                    installed,
                    true,
                    customPackages.contains(preset.packageName),
                    icon
            ));
        }

        // Merge manually added packages
        for (String pkg : customPackages) {
            if (pkg.equals(selfPkg) || map.containsKey(pkg)) {
                continue;
            }
            boolean installed = isAppInstalled(context, pkg);
            Drawable icon = null;
            String label = PresetApps.fallbackLabel(pkg);
            if (installed) {
                try {
                    ApplicationInfo info = pm.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
                    icon = loadIconSafe(pm, pkg, info, null);
                    CharSequence resolvedLabel = pm.getApplicationLabel(info);
                    if (resolvedLabel != null && resolvedLabel.length() > 0) {
                        label = resolvedLabel.toString();
                    }
                } catch (Throwable ignored) {
                    icon = loadIconSafe(pm, pkg, null, null);
                }
            }
            map.put(pkg, new AppEntry(pkg, label, "自定义", installed, false, true, icon));
        }

        List<AppEntry> result = new ArrayList<>(map.values());
        Collator collator = Collator.getInstance(Locale.CHINA);
        result.sort((a, b) -> {
            boolean aSel = selectedPackages.contains(a.packageName);
            boolean bSel = selectedPackages.contains(b.packageName);
            if (aSel != bSel) {
                return aSel ? -1 : 1;
            }
            if (a.preset != b.preset) {
                return a.preset ? -1 : 1;
            }
            if (a.installed != b.installed) {
                return a.installed ? -1 : 1;
            }
            return collator.compare(a.label, b.label);
        });
        return result;
    }
}
