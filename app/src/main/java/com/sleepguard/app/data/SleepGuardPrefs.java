package com.sleepguard.app.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.sleepguard.app.core.ExecutionRecord;
import com.sleepguard.app.core.PresetApps;
import com.sleepguard.app.core.ReminderConfig;
import com.sleepguard.app.core.ScheduleRule;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Local SharedPreferences storage for target apps, timer settings, schedules, and execution logs.
 */
public final class SleepGuardPrefs {

    private static final String PREF_NAME = "sleep_guard_prefs";
    private static final String KEY_INITIALIZED = "initialized_v1";
    private static final String KEY_SELECTED_APPS = "selected_apps";
    private static final String KEY_CUSTOM_APPS = "custom_apps";
    private static final String KEY_SCHEDULES = "schedules_json";
    private static final String KEY_LOGS = "logs_json";

    private static final String KEY_COUNTDOWN_END = "countdown_end_ms";
    private static final String KEY_COUNTDOWN_TOTAL = "countdown_total_ms";
    private static final String KEY_COUNTDOWN_TRIAL = "countdown_is_trial";
    private static final String KEY_LAST_PRESET_MINUTES = "last_preset_minutes";

    private static final String KEY_PAUSE_MEDIA = "opt_pause_media";
    private static final String KEY_FORCE_STOP = "opt_force_stop";
    private static final String KEY_GO_HOME = "opt_go_home";
    private static final String KEY_LOCK_SCREEN = "opt_lock_screen";
    private static final String KEY_ONLY_RECENT = "opt_only_recent";
    private static final String KEY_PRE_WARN_SECONDS = "opt_pre_warn_seconds";
    private static final String KEY_OVERLAY_PILL = "opt_overlay_pill";
    private static final String KEY_POPUP_REMINDER = "opt_popup_reminder";
    private static final String KEY_MILESTONES_CSV = "opt_milestones_csv";
    private static final String KEY_OVERLAY_X = "overlay_pos_x";
    private static final String KEY_OVERLAY_Y = "overlay_pos_y";
    private static final String KEY_ROOT_MODE = "opt_root_mode";
    private static final String KEY_MODE_SELECTED = "opt_mode_selected";
    private static final String KEY_ROOT_AUTO_FALLBACK = "opt_root_auto_fallback";

    private static final int MAX_LOGS = 50;

    private final SharedPreferences prefs;

    public SleepGuardPrefs(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        ensureInitialized();
    }

    private void ensureInitialized() {
        if (prefs.getBoolean(KEY_INITIALIZED, false)) {
            return;
        }
        prefs.edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putStringSet(KEY_SELECTED_APPS, new LinkedHashSet<>(PresetApps.initialDefaultSelection()))
                .putInt(KEY_LAST_PRESET_MINUTES, 30)
                .putBoolean(KEY_PAUSE_MEDIA, true)
                .putBoolean(KEY_FORCE_STOP, true)
                .putBoolean(KEY_GO_HOME, true)
                .putBoolean(KEY_LOCK_SCREEN, true)
                .putBoolean(KEY_ONLY_RECENT, false)
                .putInt(KEY_PRE_WARN_SECONDS, 10)
                .putBoolean(KEY_OVERLAY_PILL, true)
                .putBoolean(KEY_POPUP_REMINDER, true)
                .putString(KEY_MILESTONES_CSV, ReminderConfig.serializeMilestones(ReminderConfig.DEFAULT_MILESTONES))
                .apply();
    }

    public Set<String> getSelectedApps() {
        Set<String> stored = prefs.getStringSet(KEY_SELECTED_APPS, null);
        if (stored == null) {
            return new LinkedHashSet<>(PresetApps.initialDefaultSelection());
        }
        return new LinkedHashSet<>(stored);
    }

    public void setSelectedApps(Set<String> packages) {
        prefs.edit().putStringSet(KEY_SELECTED_APPS, new LinkedHashSet<>(packages)).apply();
    }

    public void setAppSelected(String packageName, boolean selected) {
        Set<String> current = getSelectedApps();
        if (selected) {
            current.add(packageName);
        } else {
            current.remove(packageName);
        }
        setSelectedApps(current);
    }

    public Set<String> getCustomApps() {
        Set<String> stored = prefs.getStringSet(KEY_CUSTOM_APPS, null);
        return stored == null ? new LinkedHashSet<>() : new LinkedHashSet<>(stored);
    }

    public void addCustomApp(String packageName) {
        String clean = packageName.trim();
        Set<String> custom = getCustomApps();
        custom.add(clean);
        Set<String> selected = getSelectedApps();
        selected.add(clean);
        prefs.edit()
                .putStringSet(KEY_CUSTOM_APPS, custom)
                .putStringSet(KEY_SELECTED_APPS, selected)
                .apply();
    }

    public void removeCustomApp(String packageName) {
        Set<String> custom = getCustomApps();
        custom.remove(packageName);
        Set<String> selected = getSelectedApps();
        selected.remove(packageName);
        prefs.edit()
                .putStringSet(KEY_CUSTOM_APPS, custom)
                .putStringSet(KEY_SELECTED_APPS, selected)
                .apply();
    }

    public boolean isPauseMedia() {
        return prefs.getBoolean(KEY_PAUSE_MEDIA, true);
    }

    public void setPauseMedia(boolean value) {
        prefs.edit().putBoolean(KEY_PAUSE_MEDIA, value).apply();
    }

    public boolean isForceStopApps() {
        return prefs.getBoolean(KEY_FORCE_STOP, true);
    }

    public void setForceStopApps(boolean value) {
        prefs.edit().putBoolean(KEY_FORCE_STOP, value).apply();
    }

    public boolean isGoHome() {
        return prefs.getBoolean(KEY_GO_HOME, true);
    }

    public void setGoHome(boolean value) {
        prefs.edit().putBoolean(KEY_GO_HOME, value).apply();
    }

    public boolean isLockScreen() {
        return prefs.getBoolean(KEY_LOCK_SCREEN, true);
    }

    public void setLockScreen(boolean value) {
        prefs.edit().putBoolean(KEY_LOCK_SCREEN, value).apply();
    }

    public boolean isOnlyRecentApps() {
        return prefs.getBoolean(KEY_ONLY_RECENT, false);
    }

    public void setOnlyRecentApps(boolean value) {
        prefs.edit().putBoolean(KEY_ONLY_RECENT, value).apply();
    }

    public int getPreWarnSeconds() {
        return ReminderConfig.clampPreWarnSeconds(prefs.getInt(KEY_PRE_WARN_SECONDS, 10));
    }

    public void setPreWarnSeconds(int seconds) {
        prefs.edit().putInt(KEY_PRE_WARN_SECONDS, ReminderConfig.clampPreWarnSeconds(seconds)).apply();
    }

    public boolean isOverlayPillEnabled() {
        return prefs.getBoolean(KEY_OVERLAY_PILL, true);
    }

    public void setOverlayPillEnabled(boolean value) {
        prefs.edit().putBoolean(KEY_OVERLAY_PILL, value).apply();
    }

    public boolean isPopupReminderEnabled() {
        return prefs.getBoolean(KEY_POPUP_REMINDER, true);
    }

    public void setPopupReminderEnabled(boolean value) {
        prefs.edit().putBoolean(KEY_POPUP_REMINDER, value).apply();
    }

    public List<Integer> getReminderMilestones() {
        String raw = prefs.getString(
                KEY_MILESTONES_CSV,
                ReminderConfig.serializeMilestones(ReminderConfig.DEFAULT_MILESTONES)
        );
        return ReminderConfig.parseMilestones(raw);
    }

    public void setReminderMilestones(List<Integer> milestones) {
        prefs.edit().putString(KEY_MILESTONES_CSV, ReminderConfig.serializeMilestones(milestones)).apply();
    }

    public int getOverlayX(int defaultX) {
        return prefs.getInt(KEY_OVERLAY_X, defaultX);
    }

    public int getOverlayY(int defaultY) {
        return prefs.getInt(KEY_OVERLAY_Y, defaultY);
    }

    public void saveOverlayPosition(int x, int y) {
        prefs.edit().putInt(KEY_OVERLAY_X, x).putInt(KEY_OVERLAY_Y, y).apply();
    }

    public boolean isRootMode() {
        return prefs.getBoolean(KEY_ROOT_MODE, false);
    }

    public void setRootMode(boolean enabled) {
        prefs.edit()
                .putBoolean(KEY_ROOT_MODE, enabled)
                .putBoolean(KEY_MODE_SELECTED, true)
                .apply();
    }

    public boolean isModeSelected() {
        return prefs.getBoolean(KEY_MODE_SELECTED, false);
    }

    public boolean isRootAutoFallback() {
        return prefs.getBoolean(KEY_ROOT_AUTO_FALLBACK, true);
    }

    public void setRootAutoFallback(boolean enabled) {
        prefs.edit().putBoolean(KEY_ROOT_AUTO_FALLBACK, enabled).apply();
    }

    public int getLastPresetMinutes() {
        return Math.max(1, prefs.getInt(KEY_LAST_PRESET_MINUTES, 30));
    }

    public void setLastPresetMinutes(int minutes) {
        prefs.edit().putInt(KEY_LAST_PRESET_MINUTES, Math.max(1, minutes)).apply();
    }

    public long getCountdownEndMillis() {
        return prefs.getLong(KEY_COUNTDOWN_END, 0L);
    }

    public long getCountdownTotalMillis() {
        return prefs.getLong(KEY_COUNTDOWN_TOTAL, 0L);
    }

    public boolean isCountdownTrial() {
        return prefs.getBoolean(KEY_COUNTDOWN_TRIAL, false);
    }

    public void saveCountdown(long endMillis, long totalMillis, boolean isTrial) {
        prefs.edit()
                .putLong(KEY_COUNTDOWN_END, endMillis)
                .putLong(KEY_COUNTDOWN_TOTAL, totalMillis)
                .putBoolean(KEY_COUNTDOWN_TRIAL, isTrial)
                .apply();
    }

    public void clearCountdown() {
        prefs.edit()
                .putLong(KEY_COUNTDOWN_END, 0L)
                .putLong(KEY_COUNTDOWN_TOTAL, 0L)
                .putBoolean(KEY_COUNTDOWN_TRIAL, false)
                .apply();
    }

    public List<ScheduleRule> getSchedules() {
        String raw = prefs.getString(KEY_SCHEDULES, "[]");
        List<ScheduleRule> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    list.add(ScheduleRule.fromJson(o));
                }
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    public ScheduleRule findSchedule(String id) {
        if (id == null) {
            return null;
        }
        for (ScheduleRule r : getSchedules()) {
            if (id.equals(r.id)) {
                return r;
            }
        }
        return null;
    }

    public void saveSchedules(List<ScheduleRule> rules) {
        JSONArray arr = new JSONArray();
        for (ScheduleRule r : rules) {
            try {
                arr.put(r.toJson());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(KEY_SCHEDULES, arr.toString()).apply();
    }

    public void upsertSchedule(ScheduleRule rule) {
        List<ScheduleRule> rules = getSchedules();
        boolean replaced = false;
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).id.equals(rule.id)) {
                rules.set(i, rule);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            rules.add(rule);
        }
        saveSchedules(rules);
    }

    public void deleteSchedule(String id) {
        List<ScheduleRule> rules = getSchedules();
        rules.removeIf(r -> r.id.equals(id));
        saveSchedules(rules);
    }

    public List<ExecutionRecord> getLogs() {
        String raw = prefs.getString(KEY_LOGS, "[]");
        List<ExecutionRecord> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    list.add(ExecutionRecord.fromJson(o));
                }
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    public void appendLog(ExecutionRecord record) {
        List<ExecutionRecord> logs = getLogs();
        logs.add(0, record);
        while (logs.size() > MAX_LOGS) {
            logs.remove(logs.size() - 1);
        }
        JSONArray arr = new JSONArray();
        for (ExecutionRecord r : logs) {
            try {
                arr.put(r.toJson());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(KEY_LOGS, arr.toString()).apply();
    }

    public void clearLogs() {
        prefs.edit().putString(KEY_LOGS, "[]").apply();
    }
}
