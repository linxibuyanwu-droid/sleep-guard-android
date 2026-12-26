package com.sleepguard.app.util;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.AlarmManager;
import android.app.AppOpsManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityManager;
import android.widget.Toast;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.sleepguard.app.receiver.SleepGuardDeviceAdminReceiver;
import com.sleepguard.app.service.SleepGuardAccessibilityService;

import java.util.List;

/**
 * Checks and opens system settings for Accessibility, notifications, exact alarms,
 * battery optimization exemption, UsageStats, and optional Device Admin lock fallback.
 */
public final class PermissionHelper {

    private PermissionHelper() {
    }

    public static boolean isAccessibilityEnabled(Context context) {
        try {
            if (SleepGuardAccessibilityService.getInstance() != null) {
                return true;
            }
            String expected = new ComponentName(context, SleepGuardAccessibilityService.class).flattenToString();
            String expectedShort = context.getPackageName() + "/" + SleepGuardAccessibilityService.class.getName();
            String enabled = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            );
            if (!TextUtils.isEmpty(enabled)) {
                TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
                splitter.setString(enabled);
                while (splitter.hasNext()) {
                    String service = splitter.next();
                    if (service.equalsIgnoreCase(expected) || service.equalsIgnoreCase(expectedShort)) {
                        return true;
                    }
                }
            }
            AccessibilityManager am = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null) {
                List<AccessibilityServiceInfo> list =
                        am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                if (list != null) {
                    for (AccessibilityServiceInfo info : list) {
                        if (info != null
                                && info.getResolveInfo() != null
                                && info.getResolveInfo().serviceInfo != null
                                && context.getPackageName().equals(info.getResolveInfo().serviceInfo.packageName)) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    public static boolean isDeviceAdminActive(Context context) {
        try {
            DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
            if (dpm == null) {
                return false;
            }
            ComponentName cn = new ComponentName(context, SleepGuardDeviceAdminReceiver.class);
            return dpm.isAdminActive(cn);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean areNotificationsEnabled(Context context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                boolean granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                        == PackageManager.PERMISSION_GRANTED;
                return granted && NotificationManagerCompat.from(context).areNotificationsEnabled();
            }
            return NotificationManagerCompat.from(context).areNotificationsEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean canScheduleExactAlarms(Context context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AlarmManager am = context.getSystemService(AlarmManager.class);
                return am != null && am.canScheduleExactAlarms();
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isIgnoringBatteryOptimizations(Context context) {
        try {
            PowerManager pm = context.getSystemService(PowerManager.class);
            return pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean canDrawOverlays(Context context) {
        try {
            return Settings.canDrawOverlays(context);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean hasUsageStatsAccess(Context context) {
        try {
            AppOpsManager appOps = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
            if (appOps == null) {
                return false;
            }
            int mode;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                mode = appOps.unsafeCheckOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.getPackageName()
                );
            } else {
                //noinspection deprecation
                mode = appOps.checkOpNoThrow(
                        AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(),
                        context.getPackageName()
                );
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void openAccessibilitySettings(Context context) {
        launchSafe(context, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    public static void openNotificationSettings(Context context) {
        Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
        if (!launchSafe(context, intent)) {
            openAppDetailsSettings(context);
        }
    }

    public static void openExactAlarmSettings(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    .setData(Uri.parse("package:" + context.getPackageName()));
            if (launchSafe(context, intent)) {
                return;
            }
        }
        openAppDetailsSettings(context);
    }

    public static void openBatteryOptimizationSettings(Context context) {
        Intent request = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:" + context.getPackageName()));
        if (!launchSafe(context, request)) {
            if (!launchSafe(context, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) {
                openAppDetailsSettings(context);
            }
        }
    }

    public static void openOverlaySettings(Context context) {
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                .setData(Uri.parse("package:" + context.getPackageName()));
        if (!launchSafe(context, intent)) {
            openAppDetailsSettings(context);
        }
    }

    public static boolean isXiaomiDevice() {
        String brand = (Build.BRAND == null ? "" : Build.BRAND).toLowerCase(java.util.Locale.ROOT);
        String manufacturer = (Build.MANUFACTURER == null ? "" : Build.MANUFACTURER).toLowerCase(java.util.Locale.ROOT);
        return brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco")
                || manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco");
    }

    public static void openXiaomiPowerKeeper(Context context) {
        String pkg = context.getPackageName();
        Intent direct = new Intent()
                .setComponent(new ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
                .putExtra("package_name", pkg)
                .putExtra("package_label", "息屏管家")
                .putExtra("package_uid", context.getApplicationInfo().uid);
        if (tryLaunchSilent(context, direct)) {
            return;
        }
        Intent container = new Intent()
                .setComponent(new ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsContainerManagementActivity"));
        if (tryLaunchSilent(context, container)) {
            return;
        }
        openBatteryOptimizationSettings(context);
    }

    public static void openXiaomiPermEditor(Context context) {
        String pkg = context.getPackageName();
        Intent permEditor = new Intent("miui.intent.action.APP_PERM_EDITOR")
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                .putExtra("extra_pkgname", pkg);
        if (tryLaunchSilent(context, permEditor)) {
            return;
        }
        Intent permEditorAlt = new Intent("miui.intent.action.APP_PERM_EDITOR")
                .putExtra("extra_pkgname", pkg);
        if (tryLaunchSilent(context, permEditorAlt)) {
            return;
        }
        openAppDetailsSettings(context);
    }

    public static void openXiaomiAutostart(Context context) {
        Intent autostart = new Intent()
                .setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity");
        if (tryLaunchSilent(context, autostart)) {
            return;
        }
        openAppDetailsSettings(context);
    }

    public static void openOemAutostartSettings(Context context) {
        String pkg = context.getPackageName();
        Intent[] candidates = new Intent[]{
                new Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                new Intent().setClassName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                        .putExtra("package_name", pkg)
                        .putExtra("package_label", "息屏管家")
                        .putExtra("package_uid", context.getApplicationInfo().uid),
                new Intent().setClassName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                new Intent().setClassName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"),
                new Intent().setClassName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                new Intent().setClassName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
                new Intent().setClassName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                new Intent().setClassName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                new Intent().setClassName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")
        };
        for (Intent intent : candidates) {
            if (tryLaunchSilent(context, intent)) {
                return;
            }
        }
        openAppDetailsSettings(context);
    }

    private static boolean tryLaunchSilent(Context context, Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void openUsageAccessSettings(Context context) {
        if (!launchSafe(context, new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))) {
            openAppDetailsSettings(context);
        }
    }

    public static void requestDeviceAdmin(Context context) {
        if (isDeviceAdminActive(context)) {
            launchSafe(context, new Intent(Settings.ACTION_SECURITY_SETTINGS));
            return;
        }
        ComponentName cn = new ComponentName(context, SleepGuardDeviceAdminReceiver.class);
        Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, cn)
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "仅用于在未开启无障碍服务或 Android 8.x 设备上执行锁屏，不会修改密码或清除数据。");
        launchSafe(context, intent);
    }

    public static void openAppDetailsSettings(Context context) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", context.getPackageName(), null));
        launchSafe(context, intent);
    }

    private static boolean launchSafe(Context context, Intent intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            Toast.makeText(context, "无法自动打开系统设置页面，请手动前往设置开启", Toast.LENGTH_SHORT).show();
            return false;
        }
    }
}
