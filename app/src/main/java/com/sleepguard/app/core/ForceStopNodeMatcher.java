package com.sleepguard.app.core;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Matching rules for localized Android App Info force-stop buttons and confirmation dialogs.
 */
public final class ForceStopNodeMatcher {

    private static final Set<String> FORCE_STOP_TEXTS = new HashSet<>(Arrays.asList(
            "强行停止",
            "强制停止",
            "强行结束",
            "结束运行",
            "停止运行",
            "停止应用",
            "force stop",
            "forcestop",
            "end task",
            "stop app"
    ));

    private static final Set<String> CONFIRM_TEXTS = new HashSet<>(Arrays.asList(
            "确定",
            "确认",
            "强行停止",
            "强制停止",
            "强行结束",
            "结束运行",
            "停止",
            "停止运行",
            "好的",
            "ok",
            "confirm",
            "force stop",
            "stop"
    ));

    private static final Set<String> CANCEL_TOKENS = new HashSet<>(Arrays.asList(
            "取消",
            "返回",
            "不用了",
            "暂不",
            "否",
            "卸载",
            "清除",
            "停用",
            "禁用",
            "cancel",
            "dismiss",
            "uninstall",
            "disable",
            "clear"
    ));

    private static final Set<String> KNOWN_SETTINGS_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.settings",
            "com.miui.securitycenter",
            "com.huawei.systemmanager",
            "com.hihonor.systemmanager",
            "com.coloros.safecenter",
            "com.oplus.safecenter",
            "com.oplus.appmanager",
            "com.vivo.permissionmanager",
            "com.iqoo.secure",
            "com.samsung.android.lool",
            "com.meizu.safe",
            "com.oneplus.security",
            "com.zte.heartyservice",
            "com.google.android.settings.intelligence"
    ));

    private ForceStopNodeMatcher() {
    }

    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.trim()
                .replace('\u00A0', ' ')
                .replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
    }

    public static boolean isCancelOrDangerousLabel(String text) {
        String norm = normalize(text);
        if (norm.isEmpty()) {
            return false;
        }
        for (String token : CANCEL_TOKENS) {
            if (norm.equals(token) || norm.contains(token)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isForceStopLabel(String text) {
        String norm = normalize(text);
        if (norm.isEmpty() || isCancelOrDangerousLabel(norm)) {
            return false;
        }
        if (FORCE_STOP_TEXTS.contains(norm)) {
            return true;
        }
        // Handle slight OEM wording like "强行停止应用" or "结束运行(1)"
        return norm.startsWith("强行停止")
                || norm.startsWith("强制停止")
                || norm.startsWith("结束运行")
                || norm.equals("force stop");
    }

    public static boolean isConfirmLabel(String text) {
        String norm = normalize(text);
        if (norm.isEmpty() || isCancelOrDangerousLabel(norm)) {
            return false;
        }
        if (CONFIRM_TEXTS.contains(norm)) {
            return true;
        }
        return norm.startsWith("确定")
                || norm.startsWith("确认")
                || norm.startsWith("强行停止")
                || norm.startsWith("强制停止")
                || norm.startsWith("结束运行");
    }

    public static boolean isPositiveButtonViewId(String viewId) {
        if (viewId == null) {
            return false;
        }
        String norm = viewId.trim().toLowerCase(Locale.ROOT);
        return norm.equals("android:id/button1")
                || norm.endsWith(":id/positive_button")
                || norm.endsWith(":id/btn_positive")
                || norm.endsWith(":id/ok_button")
                || norm.endsWith(":id/confirm_button");
    }

    public static boolean isForceStopButtonViewId(String viewId) {
        if (viewId == null) {
            return false;
        }
        String norm = viewId.trim().toLowerCase(Locale.ROOT);
        return norm.endsWith(":id/force_stop_button")
                || norm.endsWith(":id/button_force_stop")
                || norm.endsWith(":id/action_force_stop");
    }

    public static boolean isKnownSettingsPackage(String packageName) {
        if (packageName == null) {
            return false;
        }
        String norm = packageName.trim().toLowerCase(Locale.ROOT);
        return KNOWN_SETTINGS_PACKAGES.contains(norm)
                || norm.endsWith(".settings")
                || norm.contains("securitycenter")
                || norm.contains("systemmanager")
                || norm.contains("safecenter");
    }

    public static boolean shouldConsiderWindow(String windowPackage, String targetPackage, String selfPackage) {
        if (windowPackage == null || windowPackage.isEmpty()) {
            return false;
        }
        if (windowPackage.equals(selfPackage) || windowPackage.equals(targetPackage)) {
            return false;
        }
        return isKnownSettingsPackage(windowPackage);
    }
}
