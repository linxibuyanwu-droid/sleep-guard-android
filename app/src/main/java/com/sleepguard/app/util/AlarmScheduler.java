package com.sleepguard.app.util;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.content.ContextCompat;

import com.sleepguard.app.core.ScheduleCalculator;
import com.sleepguard.app.core.ScheduleRule;
import com.sleepguard.app.data.SleepGuardPrefs;
import com.sleepguard.app.receiver.AlarmReceiver;
import com.sleepguard.app.service.CountdownOverlayService;
import com.sleepguard.app.ui.MainActivity;

import java.util.List;

/**
 * Schedules and cancels countdown alarms, recurring rule alarms, and milestone reminder alarms.
 */
public final class AlarmScheduler {

    public static final int REQUEST_COUNTDOWN = 1001;
    public static final String EXTRA_KIND = "extra_kind";
    public static final String EXTRA_RULE_ID = "extra_rule_id";
    public static final String EXTRA_IS_TRIAL = "extra_is_trial";
    public static final String EXTRA_REMINDER_SECONDS = "extra_reminder_seconds";
    public static final String KIND_COUNTDOWN = "countdown";
    public static final String KIND_SCHEDULE = "schedule";
    public static final String KIND_SCHEDULE_REMINDER = "schedule_reminder";

    private AlarmScheduler() {
    }

    public static long scheduleCountdown(Context context, long durationMillis, boolean isTrial) {
        return scheduleCountdown(context, durationMillis, isTrial, true);
    }

    public static long scheduleCountdown(Context context, long durationMillis, boolean isTrial, boolean startMonitorService) {
        long now = System.currentTimeMillis();
        long safeDuration = Math.max(1000L, durationMillis);
        long triggerAt = now + safeDuration;
        SleepGuardPrefs prefs = new SleepGuardPrefs(context);
        prefs.saveCountdown(triggerAt, safeDuration, isTrial);

        Intent intent = new Intent(context, AlarmReceiver.class)
                .setAction(AlarmReceiver.ACTION_TRIGGER_COUNTDOWN)
                .putExtra(EXTRA_KIND, KIND_COUNTDOWN)
                .putExtra(EXTRA_IS_TRIAL, isTrial);
        PendingIntent pi = PendingIntent.getBroadcast(
                context,
                REQUEST_COUNTDOWN,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        scheduleExactOrFallback(context, triggerAt, pi);

        if (startMonitorService && !isTrial && (prefs.isOverlayPillEnabled() || prefs.isPopupReminderEnabled() || PermissionHelper.areNotificationsEnabled(context))) {
            try {
                ContextCompat.startForegroundService(
                        context,
                        new Intent(context, CountdownOverlayService.class).setAction(CountdownOverlayService.ACTION_START)
                );
            } catch (Throwable t) {
                CrashLogger.recordNonFatal(context, "startCountdownOverlayService", t);
            }
        }
        return triggerAt;
    }

    public static void cancelCountdown(Context context) {
        SleepGuardPrefs prefs = new SleepGuardPrefs(context);
        prefs.clearCountdown();
        try {
            Intent intent = new Intent(context, AlarmReceiver.class)
                    .setAction(AlarmReceiver.ACTION_TRIGGER_COUNTDOWN);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context,
                    REQUEST_COUNTDOWN,
                    intent,
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE
            );
            AlarmManager am = context.getSystemService(AlarmManager.class);
            if (am != null && pi != null) {
                am.cancel(pi);
                pi.cancel();
            }
        } catch (Throwable ignored) {
        }
        try {
            context.startService(new Intent(context, CountdownOverlayService.class).setAction(CountdownOverlayService.ACTION_STOP));
        } catch (Throwable ignored) {
        }
    }

    public static long extendCountdown(Context context, long extraMillis) {
        return extendCountdown(context, extraMillis, true);
    }

    public static long extendCountdown(Context context, long extraMillis, boolean startMonitorService) {
        SleepGuardPrefs prefs = new SleepGuardPrefs(context);
        long now = System.currentTimeMillis();
        long currentEnd = prefs.getCountdownEndMillis();
        long base = currentEnd > now ? currentEnd : now;
        long newDuration = (base - now) + extraMillis;
        return scheduleCountdown(context, newDuration, false, startMonitorService);
    }

    public static long scheduleRule(Context context, ScheduleRule rule) {
        cancelRule(context, rule.id);
        if (!rule.enabled) {
            return 0L;
        }
        long now = System.currentTimeMillis();
        long triggerAt = ScheduleCalculator.nextTriggerMillis(rule, now);
        Intent intent = new Intent(context, AlarmReceiver.class)
                .setAction(AlarmReceiver.ACTION_TRIGGER_SCHEDULE + "." + rule.id)
                .putExtra(EXTRA_KIND, KIND_SCHEDULE)
                .putExtra(EXTRA_RULE_ID, rule.id);
        PendingIntent pi = PendingIntent.getBroadcast(
                context,
                requestCodeForRule(rule.id),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        scheduleExactOrFallback(context, triggerAt, pi);

        // Schedule reminder popup alarms for enabled milestones before recurring rule trigger
        SleepGuardPrefs prefs = new SleepGuardPrefs(context);
        if (prefs.isPopupReminderEnabled()) {
            for (Integer sec : prefs.getReminderMilestones()) {
                if (sec == null || sec <= 0) {
                    continue;
                }
                long remindAt = triggerAt - (sec * 1000L);
                if (remindAt <= now + 3000L) {
                    continue;
                }
                Intent remindIntent = new Intent(context, AlarmReceiver.class)
                        .setAction(AlarmReceiver.ACTION_TRIGGER_SCHEDULE_REMINDER + "." + rule.id + "." + sec)
                        .putExtra(EXTRA_KIND, KIND_SCHEDULE_REMINDER)
                        .putExtra(EXTRA_RULE_ID, rule.id)
                        .putExtra(EXTRA_REMINDER_SECONDS, sec);
                PendingIntent rPi = PendingIntent.getBroadcast(
                        context,
                        requestCodeForRuleReminder(rule.id, sec),
                        remindIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                );
                scheduleExactOrFallback(context, remindAt, rPi);
            }
        }
        return triggerAt;
    }

    public static void cancelRule(Context context, String ruleId) {
        AlarmManager am = context.getSystemService(AlarmManager.class);
        Intent intent = new Intent(context, AlarmReceiver.class)
                .setAction(AlarmReceiver.ACTION_TRIGGER_SCHEDULE + "." + ruleId);
        PendingIntent pi = PendingIntent.getBroadcast(
                context,
                requestCodeForRule(ruleId),
                intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE
        );
        if (am != null && pi != null) {
            am.cancel(pi);
            pi.cancel();
        }
        SleepGuardPrefs prefs = new SleepGuardPrefs(context);
        for (Integer sec : prefs.getReminderMilestones()) {
            if (sec == null) {
                continue;
            }
            cancelRuleReminder(context, am, ruleId, sec);
        }
    }

    private static void cancelRuleReminder(Context context, AlarmManager am, String ruleId, int sec) {
        Intent rIntent = new Intent(context, AlarmReceiver.class)
                .setAction(AlarmReceiver.ACTION_TRIGGER_SCHEDULE_REMINDER + "." + ruleId + "." + sec);
        PendingIntent rPi = PendingIntent.getBroadcast(
                context,
                requestCodeForRuleReminder(ruleId, sec),
                rIntent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE
        );
        if (am != null && rPi != null) {
            am.cancel(rPi);
            rPi.cancel();
        }
    }

    private static int requestCodeForRuleReminder(String ruleId, int seconds) {
        int hash = ((ruleId == null ? "" : ruleId) + ":" + seconds).hashCode();
        return 1_200_000 + Math.abs(hash % 500_000);
    }

    public static void rescheduleAll(Context context) {
        SleepGuardPrefs prefs = new SleepGuardPrefs(context);
        long now = System.currentTimeMillis();
        long countdownEnd = prefs.getCountdownEndMillis();
        if (countdownEnd > now) {
            scheduleCountdown(context, countdownEnd - now, prefs.isCountdownTrial());
        } else if (countdownEnd > 0L) {
            prefs.clearCountdown();
        }
        List<ScheduleRule> rules = prefs.getSchedules();
        for (ScheduleRule rule : rules) {
            if (rule.enabled) {
                scheduleRule(context, rule);
            }
        }
    }

    public static NextScheduleInfo findNextEnabledSchedule(Context context, long nowMillis) {
        SleepGuardPrefs prefs = new SleepGuardPrefs(context);
        ScheduleRule bestRule = null;
        long bestMillis = Long.MAX_VALUE;
        for (ScheduleRule rule : prefs.getSchedules()) {
            if (!rule.enabled) {
                continue;
            }
            long next = ScheduleCalculator.nextTriggerMillis(rule, nowMillis);
            if (next < bestMillis) {
                bestMillis = next;
                bestRule = rule;
            }
        }
        return bestRule == null ? null : new NextScheduleInfo(bestRule, bestMillis);
    }

    public static final class NextScheduleInfo {
        public final ScheduleRule rule;
        public final long triggerMillis;

        public NextScheduleInfo(ScheduleRule rule, long triggerMillis) {
            this.rule = rule;
            this.triggerMillis = triggerMillis;
        }
    }

    private static int requestCodeForRule(String ruleId) {
        int hash = ruleId == null ? 0 : ruleId.hashCode();
        return 20000 + Math.abs(hash % 1_000_000);
    }

    private static void scheduleExactOrFallback(Context context, long triggerAtMillis, PendingIntent operation) {
        AlarmManager am = context.getSystemService(AlarmManager.class);
        if (am == null) {
            return;
        }
        Intent showIntent = new Intent(context, MainActivity.class);
        PendingIntent showPi = PendingIntent.getActivity(
                context,
                0,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        boolean canExact = false;
        try {
            canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms();
        } catch (Throwable ignored) {
        }
        try {
            if (canExact) {
                AlarmManager.AlarmClockInfo info = new AlarmManager.AlarmClockInfo(triggerAtMillis, showPi);
                am.setAlarmClock(info, operation);
                return;
            }
        } catch (Throwable t) {
            CrashLogger.recordNonFatal(context, "setAlarmClock", t);
        }
        try {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, operation);
        } catch (Throwable t) {
            CrashLogger.recordNonFatal(context, "setAndAllowWhileIdle", t);
        }
    }
}
