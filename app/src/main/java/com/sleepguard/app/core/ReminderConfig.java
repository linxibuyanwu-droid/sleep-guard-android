package com.sleepguard.app.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pure-Java helper for customizable countdown durations and reminder milestone lists.
 */
public final class ReminderConfig {

    public static final int MIN_MILESTONE_SECONDS = 5;
    public static final int MAX_MILESTONE_SECONDS = 6 * 3600;
    public static final int MAX_PRE_WARN_SECONDS = 300;
    public static final List<Integer> DEFAULT_MILESTONES = Collections.unmodifiableList(Arrays.asList(300, 60));

    private ReminderConfig() {
    }

    /**
     * Parses a comma-separated string of reminder offsets in seconds into a strictly sorted
     * descending unique list (e.g. "60,300,30" -> [300, 60, 30]).
     */
    public static List<Integer> parseMilestones(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return new ArrayList<>();
        }
        Set<Integer> sortedDesc = new TreeSet<>(Collections.reverseOrder());
        String[] parts = raw.split(",");
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                int sec = Integer.parseInt(trimmed);
                if (sec >= MIN_MILESTONE_SECONDS && sec <= MAX_MILESTONE_SECONDS) {
                    sortedDesc.add(sec);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return new ArrayList<>(sortedDesc);
    }

    public static String serializeMilestones(List<Integer> milestones) {
        if (milestones == null || milestones.isEmpty()) {
            return "";
        }
        Set<Integer> sortedDesc = new TreeSet<>(Collections.reverseOrder());
        for (Integer sec : milestones) {
            if (sec != null && sec >= MIN_MILESTONE_SECONDS && sec <= MAX_MILESTONE_SECONDS) {
                sortedDesc.add(sec);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Integer sec : sortedDesc) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(sec);
        }
        return sb.toString();
    }

    public static List<Integer> addMilestone(List<Integer> current, int seconds) {
        if (seconds < MIN_MILESTONE_SECONDS || seconds > MAX_MILESTONE_SECONDS) {
            throw new IllegalArgumentException("Reminder offset out of range: " + seconds);
        }
        Set<Integer> sortedDesc = new TreeSet<>(Collections.reverseOrder());
        if (current != null) {
            sortedDesc.addAll(current);
        }
        sortedDesc.add(seconds);
        return new ArrayList<>(sortedDesc);
    }

    public static List<Integer> removeMilestone(List<Integer> current, int seconds) {
        List<Integer> result = new ArrayList<>();
        if (current != null) {
            for (Integer s : current) {
                if (s != null && s != seconds) {
                    result.add(s);
                }
            }
        }
        return result;
    }

    public static int clampPreWarnSeconds(int seconds) {
        if (seconds <= 0) {
            return 0;
        }
        return Math.min(seconds, MAX_PRE_WARN_SECONDS);
    }

    public static long computeCustomDurationMillis(int hours, int minutes, int seconds) {
        int h = Math.max(0, Math.min(23, hours));
        int m = Math.max(0, Math.min(59, minutes));
        int s = Math.max(0, Math.min(59, seconds));
        return ((h * 3600L) + (m * 60L) + s) * 1000L;
    }

    public static String formatMilestoneLabel(int seconds) {
        if (seconds >= 3600 && seconds % 3600 == 0) {
            return (seconds / 3600) + " 小时";
        }
        if (seconds >= 60 && seconds % 60 == 0) {
            return (seconds / 60) + " 分钟";
        }
        if (seconds > 60) {
            return (seconds / 60) + " 分 " + (seconds % 60) + " 秒";
        }
        return seconds + " 秒";
    }

    /**
     * Checks whether a reminder milestone should fire right now for a running countdown.
     * Fires once per milestone when remainingSeconds enters [milestone - 3, milestone].
     */
    public static Integer findDueMilestone(
            List<Integer> milestonesDesc,
            long remainingMillis,
            long totalDurationMillis,
            Set<Integer> alreadyFired
    ) {
        if (milestonesDesc == null || milestonesDesc.isEmpty() || remainingMillis <= 0L) {
            return null;
        }
        long remainingSec = (remainingMillis + 999L) / 1000L;
        long totalSec = totalDurationMillis / 1000L;
        for (Integer milestone : milestonesDesc) {
            if (milestone == null || alreadyFired.contains(milestone)) {
                continue;
            }
            // Skip reminders that are >= the initial timer length (would fire instantly at start).
            if (totalSec > 0L && milestone >= totalSec) {
                continue;
            }
            if (remainingSec <= milestone && remainingSec >= Math.max(1L, milestone - 3L)) {
                return milestone;
            }
        }
        return null;
    }
}
