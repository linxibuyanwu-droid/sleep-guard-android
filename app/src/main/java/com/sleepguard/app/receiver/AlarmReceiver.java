package com.sleepguard.app.receiver;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.sleepguard.app.R;
import com.sleepguard.app.SleepGuardApp;
import com.sleepguard.app.core.ReminderConfig;
import com.sleepguard.app.core.ScheduleRule;
import com.sleepguard.app.data.InstalledAppHelper;
import com.sleepguard.app.data.SleepGuardPrefs;
import com.sleepguard.app.service.CloseTaskService;
import com.sleepguard.app.service.CountdownOverlayService;
import com.sleepguard.app.util.AlarmScheduler;
import com.sleepguard.app.util.CrashLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Receives exact alarm callbacks for countdown timers, recurring schedule rules, and reminders.
 */
public class AlarmReceiver extends BroadcastReceiver {

    public static final String ACTION_TRIGGER_COUNTDOWN = "com.sleepguard.app.TRIGGER_COUNTDOWN";
    public static final String ACTION_TRIGGER_SCHEDULE = "com.sleepguard.app.TRIGGER_SCHEDULE";
    public static final String ACTION_TRIGGER_SCHEDULE_REMINDER = "com.sleepguard.app.TRIGGER_SCHEDULE_REMINDER";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        SleepGuardPrefs prefs = new SleepGuardPrefs(context);
        String kind = intent.getStringExtra(AlarmScheduler.EXTRA_KIND);

        if (AlarmScheduler.KIND_SCHEDULE_REMINDER.equals(kind)) {
            String ruleId = intent.getStringExtra(AlarmScheduler.EXTRA_RULE_ID);
            ScheduleRule rule = prefs.findSchedule(ruleId);
            if (rule == null || !rule.enabled) {
                return;
            }
            int sec = intent.getIntExtra(AlarmScheduler.EXTRA_REMINDER_SECONDS, 60);
            Set<String> targets = rule.resolvePackages(prefs.getSelectedApps());
            String summary = summarizeTargets(context, targets);
            Intent overlayIntent = new Intent(context, CountdownOverlayService.class)
                    .setAction(CountdownOverlayService.ACTION_SCHEDULE_REMINDER)
                    .putExtra(CountdownOverlayService.EXTRA_TITLE,
                            "计划「" + rule.name + "」还剩 " + ReminderConfig.formatMilestoneLabel(sec))
                    .putExtra(CountdownOverlayService.EXTRA_REMAINING_MS, sec * 1000L)
                    .putExtra(CountdownOverlayService.EXTRA_SUBTITLE, "将关闭：" + summary);
            try {
                ContextCompat.startForegroundService(context, overlayIntent);
            } catch (Throwable t) {
                CrashLogger.recordNonFatal(context, "alarmStartReminderOverlay", t);
                postFallbackNotification(context,
                        "计划「" + rule.name + "」还剩 " + ReminderConfig.formatMilestoneLabel(sec),
                        "将关闭：" + summary);
            }
            return;
        }

        // Stop overlay monitor cleanly before CloseTaskService takes over
        try {
            context.startService(new Intent(context, CountdownOverlayService.class).setAction(CountdownOverlayService.ACTION_STOP));
        } catch (Throwable ignored) {
        }

        Intent serviceIntent = new Intent(context, CloseTaskService.class)
                .setAction(CloseTaskService.ACTION_START_TASK);

        if (AlarmScheduler.KIND_SCHEDULE.equals(kind)) {
            String ruleId = intent.getStringExtra(AlarmScheduler.EXTRA_RULE_ID);
            ScheduleRule rule = prefs.findSchedule(ruleId);
            if (rule == null || !rule.enabled) {
                return;
            }
            Set<String> targets = rule.resolvePackages(prefs.getSelectedApps());
            serviceIntent.putExtra(CloseTaskService.EXTRA_SOURCE, "计划：" + rule.name);
            serviceIntent.putStringArrayListExtra(CloseTaskService.EXTRA_PACKAGES, new ArrayList<>(targets));
            serviceIntent.putExtra(CloseTaskService.EXTRA_PAUSE_MEDIA, rule.pauseMedia);
            serviceIntent.putExtra(CloseTaskService.EXTRA_FORCE_STOP, rule.forceStopApps);
            serviceIntent.putExtra(CloseTaskService.EXTRA_GO_HOME, rule.goHome);
            serviceIntent.putExtra(CloseTaskService.EXTRA_LOCK_SCREEN, rule.lockScreen);
            serviceIntent.putExtra(CloseTaskService.EXTRA_ONLY_RECENT, rule.onlyRecentApps);
            serviceIntent.putExtra(CloseTaskService.EXTRA_PRE_WARN_SECONDS, rule.preWarnSeconds);

            if (rule.daysMask == 0) {
                rule.enabled = false;
                prefs.upsertSchedule(rule);
            } else {
                AlarmScheduler.scheduleRule(context, rule);
            }
        } else {
            boolean isTrial = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_TRIAL, false);
            prefs.clearCountdown();
            serviceIntent.putExtra(CloseTaskService.EXTRA_SOURCE, isTrial ? "试运行" : "倒计时");
            serviceIntent.putStringArrayListExtra(
                    CloseTaskService.EXTRA_PACKAGES,
                    new ArrayList<>(prefs.getSelectedApps())
            );
            serviceIntent.putExtra(CloseTaskService.EXTRA_PAUSE_MEDIA, prefs.isPauseMedia());
            serviceIntent.putExtra(CloseTaskService.EXTRA_FORCE_STOP, prefs.isForceStopApps());
            serviceIntent.putExtra(CloseTaskService.EXTRA_GO_HOME, prefs.isGoHome());
            serviceIntent.putExtra(CloseTaskService.EXTRA_LOCK_SCREEN, prefs.isLockScreen());
            serviceIntent.putExtra(CloseTaskService.EXTRA_ONLY_RECENT, prefs.isOnlyRecentApps());
            serviceIntent.putExtra(CloseTaskService.EXTRA_PRE_WARN_SECONDS, isTrial ? 0 : prefs.getPreWarnSeconds());
        }

        try {
            ContextCompat.startForegroundService(context, serviceIntent);
        } catch (Throwable t) {
            CrashLogger.recordNonFatal(context, "alarmStartCloseTask", t);
            postFallbackNotification(context, "息屏管家", "后台启动服务受限，请在设置中允许「后台电源无限制」和「自启动」");
        }
    }

    private static void postFallbackNotification(Context context, String title, String content) {
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null) {
                return;
            }
            nm.notify(4201, new NotificationCompat.Builder(context, SleepGuardApp.CHANNEL_TIMER)
                    .setSmallIcon(R.drawable.ic_notif_moon)
                    .setContentTitle(title)
                    .setContentText(content)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .build());
        } catch (Throwable ignored) {
        }
    }

    private static String summarizeTargets(Context context, Set<String> pkgs) {
        if (pkgs == null || pkgs.isEmpty()) {
            return "未勾选应用（仅锁屏）";
        }
        List<String> names = new ArrayList<>();
        int total = 0;
        for (String pkg : pkgs) {
            if (total < 3) {
                names.add(InstalledAppHelper.resolveAppLabel(context, pkg));
            }
            total++;
        }
        String joined = String.join("、", names);
        return total > 3 ? joined + " 等 " + total + " 个应用" : joined;
    }
}
