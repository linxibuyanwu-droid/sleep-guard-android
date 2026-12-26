package com.sleepguard.app.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent rule for scheduled app closing and screen locking.
 */
public final class ScheduleRule {

    public static final int ALL_DAYS_MASK = 0b1111111; // Mon(bit0)..Sun(bit6)
    public static final int WEEKDAYS_MASK = 0b0011111; // Mon..Fri
    public static final int WEEKENDS_MASK = 0b1100000; // Sat..Sun

    public String id;
    public String name;
    public int hour;
    public int minute;
    public int daysMask; // 0 = one-shot, bits 0..6 = Mon..Sun
    public boolean enabled;
    public boolean useGlobalApps;
    public List<String> customPackages;
    public boolean pauseMedia;
    public boolean forceStopApps;
    public boolean goHome;
    public boolean lockScreen;
    public boolean onlyRecentApps;
    public int preWarnSeconds; // 0, 10, 30

    public ScheduleRule() {
        this.id = UUID.randomUUID().toString();
        this.name = "夜间定时锁屏";
        this.hour = 23;
        this.minute = 30;
        this.daysMask = ALL_DAYS_MASK;
        this.enabled = true;
        this.useGlobalApps = true;
        this.customPackages = new ArrayList<>();
        this.pauseMedia = true;
        this.forceStopApps = true;
        this.goHome = true;
        this.lockScreen = true;
        this.onlyRecentApps = false;
        this.preWarnSeconds = 10;
    }

    public ScheduleRule copy() {
        ScheduleRule c = new ScheduleRule();
        c.id = this.id;
        c.name = this.name;
        c.hour = this.hour;
        c.minute = this.minute;
        c.daysMask = this.daysMask;
        c.enabled = this.enabled;
        c.useGlobalApps = this.useGlobalApps;
        c.customPackages = new ArrayList<>(this.customPackages);
        c.pauseMedia = this.pauseMedia;
        c.forceStopApps = this.forceStopApps;
        c.goHome = this.goHome;
        c.lockScreen = this.lockScreen;
        c.onlyRecentApps = this.onlyRecentApps;
        c.preWarnSeconds = this.preWarnSeconds;
        return c;
    }

    public Set<String> resolvePackages(Set<String> globalPackages) {
        if (useGlobalApps) {
            return new LinkedHashSet<>(globalPackages);
        }
        return new LinkedHashSet<>(customPackages);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("hour", hour);
        o.put("minute", minute);
        o.put("daysMask", daysMask);
        o.put("enabled", enabled);
        o.put("useGlobalApps", useGlobalApps);
        JSONArray arr = new JSONArray();
        for (String pkg : customPackages) {
            arr.put(pkg);
        }
        o.put("customPackages", arr);
        o.put("pauseMedia", pauseMedia);
        o.put("forceStopApps", forceStopApps);
        o.put("goHome", goHome);
        o.put("lockScreen", lockScreen);
        o.put("onlyRecentApps", onlyRecentApps);
        o.put("preWarnSeconds", preWarnSeconds);
        return o;
    }

    public static ScheduleRule fromJson(JSONObject o) {
        ScheduleRule r = new ScheduleRule();
        r.id = o.optString("id", UUID.randomUUID().toString());
        r.name = o.optString("name", "定时任务");
        r.hour = clamp(o.optInt("hour", 23), 0, 23);
        r.minute = clamp(o.optInt("minute", 30), 0, 59);
        r.daysMask = o.optInt("daysMask", ALL_DAYS_MASK) & ALL_DAYS_MASK;
        r.enabled = o.optBoolean("enabled", true);
        r.useGlobalApps = o.optBoolean("useGlobalApps", true);
        r.customPackages = new ArrayList<>();
        JSONArray arr = o.optJSONArray("customPackages");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String pkg = arr.optString(i, "").trim();
                if (PresetApps.isValidPackageName(pkg) && !r.customPackages.contains(pkg)) {
                    r.customPackages.add(pkg);
                }
            }
        }
        r.pauseMedia = o.optBoolean("pauseMedia", true);
        r.forceStopApps = o.optBoolean("forceStopApps", true);
        r.goHome = o.optBoolean("goHome", true);
        r.lockScreen = o.optBoolean("lockScreen", true);
        r.onlyRecentApps = o.optBoolean("onlyRecentApps", false);
        r.preWarnSeconds = ReminderConfig.clampPreWarnSeconds(o.optInt("preWarnSeconds", 10));
        return r;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
