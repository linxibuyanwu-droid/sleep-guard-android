package com.sleepguard.app.core;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Pure-Java date/time calculator for one-shot and weekly recurring rules.
 */
public final class ScheduleCalculator {

    private static final String[] DAY_LABELS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};

    private ScheduleCalculator() {
    }

    /**
     * Converts Calendar.DAY_OF_WEEK (Sunday=1..Saturday=7) to bit index (Monday=0..Sunday=6).
     */
    public static int calendarDayToBitIndex(int calendarDayOfWeek) {
        switch (calendarDayOfWeek) {
            case Calendar.MONDAY:
                return 0;
            case Calendar.TUESDAY:
                return 1;
            case Calendar.WEDNESDAY:
                return 2;
            case Calendar.THURSDAY:
                return 3;
            case Calendar.FRIDAY:
                return 4;
            case Calendar.SATURDAY:
                return 5;
            case Calendar.SUNDAY:
                return 6;
            default:
                throw new IllegalArgumentException("Invalid day of week: " + calendarDayOfWeek);
        }
    }

    /**
     * Computes the next trigger wall-clock timestamp strictly after {@code nowMillis}.
     */
    public static long nextTriggerMillis(int hour, int minute, int daysMask, long nowMillis, TimeZone timeZone) {
        if (hour < 0 || hour > 23) {
            throw new IllegalArgumentException("hour out of range: " + hour);
        }
        if (minute < 0 || minute > 59) {
            throw new IllegalArgumentException("minute out of range: " + minute);
        }

        Calendar candidate = Calendar.getInstance(timeZone);
        candidate.setTimeInMillis(nowMillis);
        candidate.set(Calendar.HOUR_OF_DAY, hour);
        candidate.set(Calendar.MINUTE, minute);
        candidate.set(Calendar.SECOND, 0);
        candidate.set(Calendar.MILLISECOND, 0);

        int masked = daysMask & ScheduleRule.ALL_DAYS_MASK;
        if (masked == 0) {
            if (candidate.getTimeInMillis() <= nowMillis) {
                candidate.add(Calendar.DAY_OF_MONTH, 1);
            }
            return candidate.getTimeInMillis();
        }

        for (int offset = 0; offset <= 7; offset++) {
            int bitIndex = calendarDayToBitIndex(candidate.get(Calendar.DAY_OF_WEEK));
            boolean dayMatches = (masked & (1 << bitIndex)) != 0;
            if (dayMatches && candidate.getTimeInMillis() > nowMillis) {
                return candidate.getTimeInMillis();
            }
            candidate.add(Calendar.DAY_OF_MONTH, 1);
            // Re-pin hour/minute after DST transition
            candidate.set(Calendar.HOUR_OF_DAY, hour);
            candidate.set(Calendar.MINUTE, minute);
            candidate.set(Calendar.SECOND, 0);
            candidate.set(Calendar.MILLISECOND, 0);
        }

        return candidate.getTimeInMillis();
    }

    public static long nextTriggerMillis(ScheduleRule rule, long nowMillis) {
        return nextTriggerMillis(rule.hour, rule.minute, rule.daysMask, nowMillis, TimeZone.getDefault());
    }

    public static String formatTime(int hour, int minute) {
        return String.format(Locale.getDefault(), "%02d:%02d", hour, minute);
    }

    public static String formatDaysSummary(int daysMask) {
        int masked = daysMask & ScheduleRule.ALL_DAYS_MASK;
        if (masked == 0) {
            return "仅一次";
        }
        if (masked == ScheduleRule.ALL_DAYS_MASK) {
            return "每天";
        }
        if (masked == ScheduleRule.WEEKDAYS_MASK) {
            return "工作日";
        }
        if (masked == ScheduleRule.WEEKENDS_MASK) {
            return "周末";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if ((masked & (1 << i)) != 0) {
                if (sb.length() > 0) {
                    sb.append("、");
                }
                sb.append(DAY_LABELS[i]);
            }
        }
        return sb.toString();
    }

    public static String formatCountdown(long remainingMillis) {
        if (remainingMillis <= 0L) {
            return "00:00";
        }
        long totalSeconds = (remainingMillis + 999L) / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds);
    }

    public static String formatRelativeEta(long targetMillis, long nowMillis) {
        long diffMs = targetMillis - nowMillis;
        if (diffMs <= 0L) {
            return "即将执行";
        }
        long totalMinutes = (diffMs + 59_999L) / 60_000L;
        long hours = totalMinutes / 60L;
        long minutes = totalMinutes % 60L;
        if (hours >= 24L) {
            long days = hours / 24L;
            long remHours = hours % 24L;
            return days + " 天 " + remHours + " 小时后";
        }
        if (hours > 0L) {
            return hours + " 小时 " + minutes + " 分钟后";
        }
        return Math.max(1L, minutes) + " 分钟后";
    }
}
