package com.sleepguard.app.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-JVM shell command builder for Root mode with strict package validation
 * to eliminate command injection risk.
 */
public final class RootCommandBuilder {

    public static final int KEYCODE_HOME = 3;
    public static final int KEYCODE_MEDIA_PAUSE = 127;
    public static final int KEYCODE_SLEEP = 223;

    private RootCommandBuilder() {
    }

    public static boolean isRootIdOutput(String output) {
        if (output == null || output.isEmpty()) {
            return false;
        }
        return output.contains("uid=0(") || output.trim().startsWith("uid=0 ") || output.trim().equals("uid=0");
    }

    public static String forceStopCommand(String packageName) {
        String pkg = requireValidPackage(packageName);
        return "am force-stop " + pkg;
    }

    public static String goHomeCommand() {
        return "input keyevent " + KEYCODE_HOME;
    }

    public static String sleepScreenCommand() {
        return "input keyevent " + KEYCODE_SLEEP;
    }

    public static String pauseMediaCommand() {
        return "input keyevent " + KEYCODE_MEDIA_PAUSE;
    }

    public static List<GrantStep> buildSelfGrantSteps(String selfPackage, int sdkInt) {
        String pkg = requireValidPackage(selfPackage);
        List<GrantStep> steps = new ArrayList<>();
        steps.add(new GrantStep("电源无限制（Doze 白名单）", "dumpsys deviceidle whitelist +" + pkg));
        steps.add(new GrantStep("悬浮窗权限", "appops set " + pkg + " SYSTEM_ALERT_WINDOW allow"));
        steps.add(new GrantStep("后台运行允许", "appops set " + pkg + " RUN_IN_BACKGROUND allow"));
        steps.add(new GrantStep("无限制后台活动", "appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow"));
        if (sdkInt >= 31) {
            steps.add(new GrantStep("精确闹钟权限", "appops set " + pkg + " SCHEDULE_EXACT_ALARM allow"));
        }
        if (sdkInt >= 33) {
            steps.add(new GrantStep("通知权限", "pm grant " + pkg + " android.permission.POST_NOTIFICATIONS"));
        }
        steps.add(new GrantStep("使用情况访问", "appops set " + pkg + " GET_USAGE_STATS allow"));
        return steps;
    }

    public static String requireValidPackage(String packageName) {
        if (!PresetApps.isValidPackageName(packageName)) {
            throw new IllegalArgumentException("Invalid package name: " + packageName);
        }
        return packageName.trim();
    }

    public static final class GrantStep {
        public final String label;
        public final String command;

        public GrantStep(String label, String command) {
            this.label = label;
            this.command = command;
        }
    }
}
