package com.sleepguard.app.core;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SleepGuardCoreTest {

    @Test
    public void presetAppsContainCoreVideoAndLivePackages() {
        assertNotNull(PresetApps.find("com.ss.android.ugc.aweme"));
        assertEquals("抖音精选", PresetApps.find("com.ss.android.yumme.video").displayName);
        assertEquals("小红书", PresetApps.find("com.xingin.xhs").displayName);
        assertNotNull(PresetApps.find("tv.danmaku.bili"));
        assertNotNull(PresetApps.find("air.tv.douyu.android"));
        assertNotNull(PresetApps.find("com.duowan.kiwi"));
        assertTrue(PresetApps.initialDefaultSelection().contains("com.ss.android.ugc.aweme"));
        assertTrue(PresetApps.initialDefaultSelection().contains("com.ss.android.yumme.video"));
        assertTrue(PresetApps.initialDefaultSelection().contains("com.xingin.xhs"));
        assertTrue(PresetApps.videoAndLivePackages().size() >= 15);
    }

    @Test
    public void packageValidationRejectsInvalidInputs() {
        assertTrue(PresetApps.isValidPackageName("com.ss.android.ugc.aweme"));
        assertTrue(PresetApps.isValidPackageName("air.tv.douyu.android"));
        assertFalse(PresetApps.isValidPackageName(""));
        assertFalse(PresetApps.isValidPackageName("notapackage"));
        assertFalse(PresetApps.isValidPackageName("com.bad..pkg"));
        assertFalse(PresetApps.isValidPackageName("123.invalid.pkg"));
    }

    @Test
    public void scheduleCalculatorHandlesOneShotAndWeeklyRollover() {
        TimeZone tz = TimeZone.getTimeZone("Asia/Shanghai");
        Calendar now = Calendar.getInstance(tz);
        now.set(2026, Calendar.DECEMBER, 27, 23, 0, 0); // Sunday 23:00
        now.set(Calendar.MILLISECOND, 0);

        // Same day future one-shot
        long sameDay = ScheduleCalculator.nextTriggerMillis(23, 30, 0, now.getTimeInMillis(), tz);
        Calendar c1 = Calendar.getInstance(tz);
        c1.setTimeInMillis(sameDay);
        assertEquals(27, c1.get(Calendar.DAY_OF_MONTH));
        assertEquals(23, c1.get(Calendar.HOUR_OF_DAY));
        assertEquals(30, c1.get(Calendar.MINUTE));

        // Past today one-shot -> tomorrow
        long nextDay = ScheduleCalculator.nextTriggerMillis(22, 0, 0, now.getTimeInMillis(), tz);
        Calendar c2 = Calendar.getInstance(tz);
        c2.setTimeInMillis(nextDay);
        assertEquals(28, c2.get(Calendar.DAY_OF_MONTH));
        assertEquals(22, c2.get(Calendar.HOUR_OF_DAY));

        // Weekdays mask (Mon..Fri) from Sunday 23:00 -> Monday (28th)
        long monTrigger = ScheduleCalculator.nextTriggerMillis(23, 30, ScheduleRule.WEEKDAYS_MASK, now.getTimeInMillis(), tz);
        Calendar c3 = Calendar.getInstance(tz);
        c3.setTimeInMillis(monTrigger);
        assertEquals(Calendar.MONDAY, c3.get(Calendar.DAY_OF_WEEK));
        assertEquals(28, c3.get(Calendar.DAY_OF_MONTH));
    }

    @Test
    public void countdownAndDaysFormatting() {
        assertEquals("每天", ScheduleCalculator.formatDaysSummary(ScheduleRule.ALL_DAYS_MASK));
        assertEquals("工作日", ScheduleCalculator.formatDaysSummary(ScheduleRule.WEEKDAYS_MASK));
        assertEquals("周末", ScheduleCalculator.formatDaysSummary(ScheduleRule.WEEKENDS_MASK));
        assertEquals("仅一次", ScheduleCalculator.formatDaysSummary(0));
        assertEquals("05:00", ScheduleCalculator.formatCountdown(300_000L));
        assertEquals("01:02:03", ScheduleCalculator.formatCountdown(3_723_000L));
        assertEquals("00:00", ScheduleCalculator.formatCountdown(0L));
    }

    @Test
    public void reminderConfigParsesSortsAndDetectsDueMilestones() {
        List<Integer> parsed = ReminderConfig.parseMilestones("60, 300, 180, 60, invalid, 2");
        assertEquals(Arrays.asList(300, 180, 60), parsed);
        assertEquals("300,180,60", ReminderConfig.serializeMilestones(parsed));

        List<Integer> added = ReminderConfig.addMilestone(parsed, 45);
        assertEquals(Arrays.asList(300, 180, 60, 45), added);
        assertEquals(Arrays.asList(300, 180, 45), ReminderConfig.removeMilestone(added, 60));

        Set<Integer> fired = new HashSet<>();
        // 10-minute timer at 5:00 remaining -> fires 300s
        assertEquals(Integer.valueOf(300), ReminderConfig.findDueMilestone(parsed, 300_000L, 600_000L, fired));
        fired.add(300);
        // Same window already fired -> null
        assertNull(ReminderConfig.findDueMilestone(parsed, 299_000L, 600_000L, fired));
        // 2-minute timer skips 300s & 180s milestones because >= total duration
        assertNull(ReminderConfig.findDueMilestone(parsed, 119_000L, 120_000L, Collections.emptySet()));
        assertEquals("5 分钟", ReminderConfig.formatMilestoneLabel(300));
        assertEquals("1 分 30 秒", ReminderConfig.formatMilestoneLabel(90));
        assertEquals("45 秒", ReminderConfig.formatMilestoneLabel(45));
        assertEquals(90_000L, ReminderConfig.computeCustomDurationMillis(0, 1, 30));
    }

    @Test
    public void forceStopMatcherHandlesHyperOsAndRejectsDangerousLabels() {
        assertTrue(ForceStopNodeMatcher.isForceStopLabel("强行停止"));
        assertTrue(ForceStopNodeMatcher.isForceStopLabel("结束运行"));
        assertTrue(ForceStopNodeMatcher.isForceStopLabel("Force stop"));
        assertFalse(ForceStopNodeMatcher.isForceStopLabel("卸载"));
        assertFalse(ForceStopNodeMatcher.isForceStopLabel("取消"));
        assertFalse(ForceStopNodeMatcher.isForceStopLabel("清除数据"));

        assertTrue(ForceStopNodeMatcher.isConfirmLabel("确定"));
        assertTrue(ForceStopNodeMatcher.isConfirmLabel("强行停止"));
        assertTrue(ForceStopNodeMatcher.isConfirmLabel("OK"));
        assertFalse(ForceStopNodeMatcher.isConfirmLabel("取消"));
        assertFalse(ForceStopNodeMatcher.isConfirmLabel("Cancel"));

        assertTrue(ForceStopNodeMatcher.isKnownSettingsPackage("com.miui.securitycenter"));
        assertTrue(ForceStopNodeMatcher.isKnownSettingsPackage("com.android.settings"));
        assertTrue(ForceStopNodeMatcher.isKnownSettingsPackage("com.oplus.safecenter"));
        assertTrue(ForceStopNodeMatcher.shouldConsiderWindow("com.miui.securitycenter", "com.ss.android.ugc.aweme", "com.sleepguard.app"));
        assertFalse(ForceStopNodeMatcher.shouldConsiderWindow("com.sleepguard.app", "com.ss.android.ugc.aweme", "com.sleepguard.app"));
        assertFalse(ForceStopNodeMatcher.shouldConsiderWindow("com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme", "com.sleepguard.app"));
        assertFalse(ForceStopNodeMatcher.isForceStopButtonViewId("com.android.settings:id/left_button"));
        assertTrue(ForceStopNodeMatcher.isForceStopButtonViewId("com.android.settings:id/force_stop_button"));
    }

    @Test
    public void scheduleRuleAndExecutionRecordJsonRoundTrip() throws Exception {
        ScheduleRule rule = new ScheduleRule();
        rule.name = "午休锁屏";
        rule.hour = 13;
        rule.minute = 25;
        rule.daysMask = ScheduleRule.WEEKDAYS_MASK;
        rule.useGlobalApps = false;
        rule.customPackages = Arrays.asList("com.ss.android.ugc.aweme", "com.xingin.xhs");
        rule.preWarnSeconds = 45;

        JSONObject json = rule.toJson();
        ScheduleRule restored = ScheduleRule.fromJson(json);
        assertEquals("午休锁屏", restored.name);
        assertEquals(13, restored.hour);
        assertEquals(25, restored.minute);
        assertEquals(ScheduleRule.WEEKDAYS_MASK, restored.daysMask);
        assertFalse(restored.useGlobalApps);
        assertEquals(45, restored.preWarnSeconds);
        assertEquals(2, restored.customPackages.size());

        ExecutionRecord rec = new ExecutionRecord(1700000000000L, "倒计时", 3, 2, 1, 3, "已无障碍锁屏", "抖音: 已强行停止");
        ExecutionRecord recBack = ExecutionRecord.fromJson(rec.toJson());
        assertEquals("倒计时", recBack.triggerSource);
        assertEquals(2, recBack.forceStoppedCount);
        assertEquals("已无障碍锁屏", recBack.lockResult);
    }

    @Test
    public void rootCommandBuilderValidatesPackagesAndOutputs() {
        assertTrue(RootCommandBuilder.isRootIdOutput("uid=0(root) gid=0(root) groups=0(root)"));
        assertTrue(RootCommandBuilder.isRootIdOutput("uid=0"));
        assertFalse(RootCommandBuilder.isRootIdOutput("uid=2000(shell) gid=2000(shell)"));
        assertFalse(RootCommandBuilder.isRootIdOutput(""));
        assertFalse(RootCommandBuilder.isRootIdOutput(null));

        assertEquals("am force-stop com.ss.android.ugc.aweme",
                RootCommandBuilder.forceStopCommand("com.ss.android.ugc.aweme"));
        assertEquals("input keyevent 223", RootCommandBuilder.sleepScreenCommand());
        assertEquals("input keyevent 3", RootCommandBuilder.goHomeCommand());

        List<RootCommandBuilder.GrantStep> steps35 = RootCommandBuilder.buildSelfGrantSteps("com.sleepguard.app", 35);
        assertTrue(steps35.size() >= 7);
        assertTrue(steps35.stream().anyMatch(s -> s.command.contains("deviceidle whitelist +com.sleepguard.app")));
        assertTrue(steps35.stream().anyMatch(s -> s.command.contains("POST_NOTIFICATIONS")));
        assertTrue(steps35.stream().anyMatch(s -> s.command.contains("SCHEDULE_EXACT_ALARM")));

        List<RootCommandBuilder.GrantStep> steps28 = RootCommandBuilder.buildSelfGrantSteps("com.sleepguard.app", 28);
        assertFalse(steps28.stream().anyMatch(s -> s.command.contains("POST_NOTIFICATIONS")));
        assertFalse(steps28.stream().anyMatch(s -> s.command.contains("SCHEDULE_EXACT_ALARM")));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rootCommandBuilderRejectsShellInjection() {
        RootCommandBuilder.forceStopCommand("com.ss.android.ugc.aweme; rm -rf /");
    }
}
