package com.sleepguard.app.service;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;

import androidx.core.app.NotificationCompat;

import com.sleepguard.app.R;
import com.sleepguard.app.SleepGuardApp;
import com.sleepguard.app.core.ExecutionRecord;
import com.sleepguard.app.data.InstalledAppHelper;
import com.sleepguard.app.data.SleepGuardPrefs;
import com.sleepguard.app.overlay.FloatingOverlayManager;
import com.sleepguard.app.receiver.SleepGuardDeviceAdminReceiver;
import com.sleepguard.app.ui.MainActivity;
import com.sleepguard.app.util.AlarmScheduler;
import com.sleepguard.app.util.CrashLogger;
import com.sleepguard.app.util.PermissionHelper;
import com.sleepguard.app.util.RootHelper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Foreground execution service running the pre-warning countdown, media pause,
 * Accessibility force-stop sequence, background cleanup, home navigation, and screen lock.
 */
public class CloseTaskService extends Service {

    public static final String ACTION_START_TASK = "com.sleepguard.app.action.START_TASK";
    public static final String ACTION_CANCEL_TASK = "com.sleepguard.app.action.CANCEL_TASK";
    public static final String ACTION_SNOOZE_5M = "com.sleepguard.app.action.SNOOZE_5M";
    public static final String ACTION_SKIP_WAIT = "com.sleepguard.app.action.SKIP_WAIT";

    public static final String EXTRA_SOURCE = "extra_source";
    public static final String EXTRA_PACKAGES = "extra_packages";
    public static final String EXTRA_PAUSE_MEDIA = "extra_pause_media";
    public static final String EXTRA_FORCE_STOP = "extra_force_stop";
    public static final String EXTRA_GO_HOME = "extra_go_home";
    public static final String EXTRA_LOCK_SCREEN = "extra_lock_screen";
    public static final String EXTRA_ONLY_RECENT = "extra_only_recent";
    public static final String EXTRA_PRE_WARN_SECONDS = "extra_pre_warn_seconds";

    private static final int NOTIF_PROGRESS_ID = 4001;
    private static final int NOTIF_RESULT_ID = 4002;
    private static final long PER_APP_TIMEOUT_MS = 4_500L;
    private static final long TOTAL_FORCE_STOP_CAP_MS = 35_000L;
    private static final long RECENT_WINDOW_MS = 12L * 60L * 60L * 1000L;

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicBoolean skipWait = new AtomicBoolean(false);
    private volatile Thread workerThread;
    private PowerManager.WakeLock wakeLock;
    private volatile boolean foregroundStarted = false;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            safeStopAndSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_CANCEL_TASK.equals(action)) {
            cancelled.set(true);
            ForceStopCoordinator.get().cancelSession();
            Thread t = workerThread;
            if (t != null) {
                t.interrupt();
            }
            cancelProgressAndStop("已取消本次自动关闭与锁屏");
            return START_NOT_STICKY;
        }
        if (ACTION_SNOOZE_5M.equals(action)) {
            cancelled.set(true);
            ForceStopCoordinator.get().cancelSession();
            Thread t = workerThread;
            if (t != null) {
                t.interrupt();
            }
            AlarmScheduler.scheduleCountdown(this, 5L * 60_000L, false);
            cancelProgressAndStop("已顺延 5 分钟后再次执行");
            return START_NOT_STICKY;
        }
        if (ACTION_SKIP_WAIT.equals(action)) {
            skipWait.set(true);
            return START_NOT_STICKY;
        }

        if (ACTION_START_TASK.equals(action)) {
            if (workerThread != null && workerThread.isAlive()) {
                return START_NOT_STICKY;
            }
            cancelled.set(false);
            skipWait.set(false);
            ForceStopCoordinator.get().resetSession();

            TaskSpec spec = TaskSpec.fromIntent(this, intent);
            startForegroundCompat(buildProgressNotification("准备关闭目标应用并锁屏…", true, true));
            acquireWakeLock();

            workerThread = new Thread(() -> runTask(spec), "SleepGuard-Task");
            workerThread.start();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        cancelled.set(true);
        ForceStopCoordinator.get().cancelSession();
        releaseWakeLock();
        super.onDestroy();
    }

    private void runTask(TaskSpec spec) {
        try {
            // Ensure monitor pill doesn't overlap our final modal or Settings
            FloatingOverlayManager.get().hidePill(this);

            // 1. Optional cancellable pre-warning countdown (with floating overlay popup when granted!)
            if (spec.preWarnSeconds > 0) {
                boolean canOverlay = PermissionHelper.canDrawOverlays(this);
                String targetSummary = buildTargetSummary(spec.packages);
                FloatingOverlayManager.get().setListener(new FloatingOverlayManager.PopupActionListener() {
                    @Override
                    public void onExtend5Min() {
                        cancelled.set(true);
                        ForceStopCoordinator.get().cancelSession();
                        AlarmScheduler.scheduleCountdown(CloseTaskService.this, 5L * 60_000L, false);
                        postResultNotification("息屏管家", "已顺延 5 分钟后再次执行");
                        Thread t = workerThread;
                        if (t != null) {
                            t.interrupt();
                        }
                    }

                    @Override
                    public void onRunNow() {
                        skipWait.set(true);
                        Thread t = workerThread;
                        if (t != null) {
                            t.interrupt();
                        }
                    }

                    @Override
                    public void onCancelTimer() {
                        cancelled.set(true);
                        ForceStopCoordinator.get().cancelSession();
                        postResultNotification("息屏管家", "已取消本次自动关闭与锁屏");
                        Thread t = workerThread;
                        if (t != null) {
                            t.interrupt();
                        }
                    }

                    @Override
                    public void onDismissPopup() {
                        // Dismissing just hides the card; execution continues silently with notification.
                    }
                });

                if (canOverlay) {
                    FloatingOverlayManager.get().showOrUpdatePopup(
                            this,
                            "即将关闭应用并锁屏",
                            spec.preWarnSeconds * 1000L,
                            "将关闭：" + targetSummary,
                            true,
                            true,
                            true
                    );
                }

                for (int remain = spec.preWarnSeconds; remain > 0; remain--) {
                    if (cancelled.get()) {
                        return;
                    }
                    if (skipWait.get()) {
                        break;
                    }
                    if (canOverlay) {
                        FloatingOverlayManager.get().updatePopupCountdownOnly(this, remain * 1000L, true);
                    }
                    updateProgressNotification(
                            remain + " 秒后关闭目标应用并锁屏（可点取消或 +5 分钟）",
                            true,
                            true
                    );
                    sleepQuietly(1000L);
                }
            }
            if (cancelled.get()) {
                return;
            }

            // CRITICAL: always remove our overlay BEFORE opening App Info so it never blocks Force Stop clicks!
            FloatingOverlayManager.get().dismissAll(this);
            updateProgressNotification("正在执行关闭与锁屏…", false, false);

            // 2. Pause media playback cleanly first
            if (spec.pauseMedia) {
                pauseMediaPlayback();
            }

            // Determine installed target packages
            List<String> installedTargets = new ArrayList<>();
            int missingCount = 0;
            for (String pkg : spec.packages) {
                if (pkg.equals(getPackageName())) {
                    continue;
                }
                if (InstalledAppHelper.isAppInstalled(this, pkg)) {
                    installedTargets.add(pkg);
                } else {
                    missingCount++;
                }
            }

            Set<String> recentPackages = null;
            if (spec.onlyRecentApps && PermissionHelper.hasUsageStatsAccess(this)) {
                recentPackages = queryRecentPackages();
            }

            KeyguardManager km = getSystemService(KeyguardManager.class);
            boolean screenLocked = km != null && km.isKeyguardLocked();
            SleepGuardAccessibilityService a11y = SleepGuardAccessibilityService.getInstance();
            SleepGuardPrefs prefs = new SleepGuardPrefs(this);
            boolean wantRoot = prefs.isRootMode();
            boolean rootActive = wantRoot && RootHelper.isRootGranted(RootHelper.DEFAULT_CHECK_TIMEOUT_MS);

            int forceStoppedCount = 0;
            int alreadyStoppedCount = 0;
            int fallbackKilledCount = 0;
            int skippedNotRecent = 0;
            int timeoutCount = 0;
            StringBuilder detail = new StringBuilder();

            if (wantRoot && !rootActive) {
                appendDetail(detail, prefs.isRootAutoFallback()
                        ? "Root 授权不可用，已回退免 Root 方式"
                        : "Root 授权不可用");
            }

            // 3. Return home once before force-stopping if target app is on screen
            if (spec.goHome && !screenLocked) {
                if (rootActive) {
                    RootHelper.goHome();
                    sleepQuietly(180L);
                } else if (a11y != null) {
                    a11y.performHome();
                    sleepQuietly(250L);
                }
            }

            // 4. Force-Stop loop: Root path (`am force-stop`) OR Accessibility path
            long loopStart = SystemClock.elapsedRealtime();
            ActivityManager am = getSystemService(ActivityManager.class);

            if (spec.forceStopApps && !installedTargets.isEmpty()) {
                if (rootActive) {
                    for (String pkg : installedTargets) {
                        if (cancelled.get()) {
                            return;
                        }
                        if (recentPackages != null && !recentPackages.contains(pkg)) {
                            skippedNotRecent++;
                            continue;
                        }
                        String label = InstalledAppHelper.resolveAppLabel(this, pkg);
                        updateProgressNotification("Root 正在停止：" + label, false, false);
                        if (RootHelper.forceStopPackage(pkg)) {
                            forceStoppedCount++;
                            appendDetail(detail, label + ": Root 已强行停止");
                        } else {
                            timeoutCount++;
                            appendDetail(detail, label + ": Root 停止失败");
                        }
                    }
                } else if (!wantRoot || prefs.isRootAutoFallback()) {
                    if (screenLocked) {
                        appendDetail(detail, "设备已锁屏，跳过无障碍强行停止点击");
                    } else if (a11y == null) {
                        appendDetail(detail, "无障碍未开启，仅尝试后台清理");
                    } else {
                        ForceStopCoordinator coordinator = ForceStopCoordinator.get();
                        for (String pkg : installedTargets) {
                            if (cancelled.get()) {
                                return;
                            }
                            if (SystemClock.elapsedRealtime() - loopStart > TOTAL_FORCE_STOP_CAP_MS) {
                                appendDetail(detail, "已达总时长上限，结束剩余检查");
                                break;
                            }
                            if (recentPackages != null && !recentPackages.contains(pkg)) {
                                skippedNotRecent++;
                                continue;
                            }
                            String label = InstalledAppHelper.resolveAppLabel(this, pkg);
                            updateProgressNotification("正在停止：" + label, false, false);

                            coordinator.beginApp(pkg, label);
                            boolean launched = openAppDetails(pkg);
                            if (!launched) {
                                coordinator.finishCurrent(ForceStopCoordinator.Result.TIMEOUT);
                                timeoutCount++;
                                appendDetail(detail, label + ": 无法打开设置页");
                                continue;
                            }
                            a11y.scheduleInspectBurst();
                            ForceStopCoordinator.Result res = coordinator.awaitCurrent(PER_APP_TIMEOUT_MS);
                            switch (res) {
                                case FORCE_STOPPED:
                                    forceStoppedCount++;
                                    appendDetail(detail, label + ": 已强行停止");
                                    break;
                                case ALREADY_STOPPED:
                                    alreadyStoppedCount++;
                                    appendDetail(detail, label + ": 已停止");
                                    break;
                                case CANCELLED:
                                    return;
                                default:
                                    timeoutCount++;
                                    appendDetail(detail, label + ": 超时跳过");
                                    break;
                            }
                            sleepQuietly(180L);
                        }
                    }
                }
            }

            // 5. Fallback background kill (skip duplicate noise when Root already stopped them cleanly)
            if (am != null && !rootActive) {
                for (String pkg : installedTargets) {
                    try {
                        am.killBackgroundProcesses(pkg);
                        fallbackKilledCount++;
                    } catch (Exception ignored) {
                    }
                }
            }

            // 6. Return Home
            if (spec.goHome && !screenLocked) {
                if (rootActive) {
                    RootHelper.goHome();
                } else if (a11y != null) {
                    a11y.performHome();
                } else {
                    Intent home = new Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(home);
                    } catch (Exception ignored) {
                    }
                }
                sleepQuietly(320L);
            }

            // 7. Lock Screen
            String lockResult;
            if (!spec.lockScreen) {
                lockResult = "未启用锁屏";
            } else if (screenLocked) {
                lockResult = "已处于锁屏";
            } else if (rootActive && RootHelper.sleepScreen()) {
                lockResult = "已 Root 锁屏";
            } else if (a11y != null && a11y.performLockScreen()) {
                lockResult = "已无障碍锁屏";
            } else if (lockWithDeviceAdmin()) {
                lockResult = "已设备管理器锁屏";
            } else {
                lockResult = "未授权锁屏";
                appendDetail(detail, wantRoot ? "请检查 Root 授权或开启无障碍备用" : "请开启无障碍服务以支持锁屏");
            }

            if (skippedNotRecent > 0) {
                appendDetail(detail, "跳过近期未用 " + skippedNotRecent + " 个");
            }
            if (missingCount > 0) {
                appendDetail(detail, "未安装 " + missingCount + " 个");
            }
            if (timeoutCount > 0 && forceStoppedCount == 0 && alreadyStoppedCount == 0) {
                appendDetail(detail, "若部分系统设置界面不同，请尝试保留设备前台或查看保活贴士");
            }

            // Record execution result
            ExecutionRecord record = new ExecutionRecord(
                    System.currentTimeMillis(),
                    spec.source,
                    installedTargets.size(),
                    forceStoppedCount,
                    alreadyStoppedCount,
                    fallbackKilledCount,
                    lockResult,
                    detail.toString()
            );
            new SleepGuardPrefs(this).appendLog(record);

            String summary = buildSummary(record);
            postResultNotification(summary, detail.toString());
        } catch (Throwable t) {
            CrashLogger.recordNonFatal(this, "closeTaskRun", t);
            postResultNotification("息屏管家执行异常", "已安全中止，可在「设置 → 异常诊断日志」查看原因");
        } finally {
            FloatingOverlayManager.get().dismissAll(this);
            releaseWakeLock();
            safeStopAndSelf();
        }
    }

    private String buildTargetSummary(List<String> packages) {
        if (packages == null || packages.isEmpty()) {
            return "未勾选应用（仅锁屏）";
        }
        List<String> names = new ArrayList<>();
        int count = 0;
        for (String pkg : packages) {
            if (pkg.equals(getPackageName())) {
                continue;
            }
            if (count < 3) {
                names.add(InstalledAppHelper.resolveAppLabel(this, pkg));
            }
            count++;
        }
        if (count == 0) {
            return "未勾选应用（仅锁屏）";
        }
        String joined = String.join("、", names);
        return count > 3 ? joined + " 等 " + count + " 个应用" : joined;
    }

    private void pauseMediaPlayback() {
        AudioManager audioManager = getSystemService(AudioManager.class);
        if (audioManager == null) {
            return;
        }
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioFocusRequest focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(focusChange -> {
                })
                .build();
        try {
            audioManager.requestAudioFocus(focusRequest);
        } catch (Exception ignored) {
        }

        long now = SystemClock.uptimeMillis();
        dispatchMediaKey(audioManager, KeyEvent.KEYCODE_MEDIA_PAUSE, now);
        sleepQuietly(180L);
        try {
            audioManager.abandonAudioFocusRequest(focusRequest);
        } catch (Exception ignored) {
        }
    }

    private void dispatchMediaKey(AudioManager audioManager, int keyCode, long time) {
        try {
            audioManager.dispatchMediaKeyEvent(new KeyEvent(time, time, KeyEvent.ACTION_DOWN, keyCode, 0));
            audioManager.dispatchMediaKeyEvent(new KeyEvent(time, time + 20L, KeyEvent.ACTION_UP, keyCode, 0));
        } catch (Exception ignored) {
        }
    }

    private boolean openAppDetails(String packageName) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean lockWithDeviceAdmin() {
        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        if (dpm == null) {
            return false;
        }
        ComponentName cn = new ComponentName(this, SleepGuardDeviceAdminReceiver.class);
        if (!dpm.isAdminActive(cn)) {
            return false;
        }
        try {
            dpm.lockNow();
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    private Set<String> queryRecentPackages() {
        UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        List<UsageStats> stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                now - RECENT_WINDOW_MS,
                now
        );
        if (stats == null || stats.isEmpty()) {
            return null;
        }
        Set<String> recent = new HashSet<>();
        for (UsageStats s : stats) {
            if (s.getLastTimeUsed() >= now - RECENT_WINDOW_MS) {
                recent.add(s.getPackageName());
            }
        }
        return recent;
    }

    private String buildSummary(ExecutionRecord record) {
        if (record.forceStoppedCount > 0) {
            return "已强行停止 " + record.forceStoppedCount + " 个应用 · " + record.lockResult;
        }
        if (record.alreadyStoppedCount > 0) {
            return record.alreadyStoppedCount + " 个应用本已停止 · " + record.lockResult;
        }
        return "已处理 " + record.targetCount + " 个目标 · " + record.lockResult;
    }

    private void appendDetail(StringBuilder sb, String segment) {
        if (sb.length() > 0) {
            sb.append("；");
        }
        sb.append(segment);
    }

    private void startForegroundCompat(Notification notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_PROGRESS_ID, notification);
            }
            foregroundStarted = true;
        } catch (Throwable t) {
            foregroundStarted = false;
            CrashLogger.recordNonFatal(this, "closeTaskStartForeground", t);
        }
    }

    private void safeStopAndSelf() {
        try {
            if (foregroundStarted) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                foregroundStarted = false;
            }
        } catch (Throwable ignored) {
        }
        stopSelf();
    }

    private void updateProgressNotification(String text, boolean showSkip, boolean showSnooze) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIF_PROGRESS_ID, buildProgressNotification(text, showSkip, showSnooze));
        }
    }

    private Notification buildProgressNotification(String text, boolean showSkip, boolean showSnooze) {
        PendingIntent openPi = PendingIntent.getActivity(
                this,
                0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        PendingIntent cancelPi = PendingIntent.getService(
                this,
                1,
                new Intent(this, CloseTaskService.class).setAction(ACTION_CANCEL_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, SleepGuardApp.CHANNEL_TIMER)
                .setSmallIcon(R.drawable.ic_notif_moon)
                .setContentTitle("息屏管家")
                .setContentText(text)
                .setContentIntent(openPi)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .addAction(0, "取消本次", cancelPi);

        if (showSnooze) {
            PendingIntent snoozePi = PendingIntent.getService(
                    this,
                    2,
                    new Intent(this, CloseTaskService.class).setAction(ACTION_SNOOZE_5M),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            b.addAction(0, "+5 分钟", snoozePi);
        }
        if (showSkip) {
            PendingIntent skipPi = PendingIntent.getService(
                    this,
                    3,
                    new Intent(this, CloseTaskService.class).setAction(ACTION_SKIP_WAIT),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            b.addAction(0, "立即执行", skipPi);
        }
        return b.build();
    }

    private void postResultNotification(String title, String detail) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        PendingIntent openPi = PendingIntent.getActivity(
                this,
                10,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, SleepGuardApp.CHANNEL_RESULT)
                .setSmallIcon(R.drawable.ic_notif_moon)
                .setContentTitle(title)
                .setContentText(detail.isEmpty() ? "执行已完成，点击查看详情" : detail)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(
                        detail.isEmpty() ? "执行已完成。" : detail
                ))
                .setContentIntent(openPi)
                .setAutoCancel(true);
        nm.notify(NOTIF_RESULT_ID, b.build());
    }

    private void cancelProgressAndStop(String message) {
        postResultNotification("息屏管家", message);
        safeStopAndSelf();
    }

    private void acquireWakeLock() {
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm == null) {
            return;
        }
        if (wakeLock == null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SleepGuard:CloseTask");
            wakeLock.setReferenceCounted(false);
        }
        if (!wakeLock.isHeld()) {
            wakeLock.acquire(90_000L);
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class TaskSpec {
        final String source;
        final List<String> packages;
        final boolean pauseMedia;
        final boolean forceStopApps;
        final boolean goHome;
        final boolean lockScreen;
        final boolean onlyRecentApps;
        final int preWarnSeconds;

        TaskSpec(
                String source,
                List<String> packages,
                boolean pauseMedia,
                boolean forceStopApps,
                boolean goHome,
                boolean lockScreen,
                boolean onlyRecentApps,
                int preWarnSeconds
        ) {
            this.source = source;
            this.packages = packages;
            this.pauseMedia = pauseMedia;
            this.forceStopApps = forceStopApps;
            this.goHome = goHome;
            this.lockScreen = lockScreen;
            this.onlyRecentApps = onlyRecentApps;
            this.preWarnSeconds = preWarnSeconds;
        }

        static TaskSpec fromIntent(Context context, Intent intent) {
            SleepGuardPrefs prefs = new SleepGuardPrefs(context);
            String source = intent.getStringExtra(EXTRA_SOURCE);
            if (source == null || source.isEmpty()) {
                source = "倒计时";
            }
            ArrayList<String> pkgs = intent.getStringArrayListExtra(EXTRA_PACKAGES);
            if (pkgs == null) {
                pkgs = new ArrayList<>(prefs.getSelectedApps());
            }
            return new TaskSpec(
                    source,
                    pkgs,
                    intent.getBooleanExtra(EXTRA_PAUSE_MEDIA, prefs.isPauseMedia()),
                    intent.getBooleanExtra(EXTRA_FORCE_STOP, prefs.isForceStopApps()),
                    intent.getBooleanExtra(EXTRA_GO_HOME, prefs.isGoHome()),
                    intent.getBooleanExtra(EXTRA_LOCK_SCREEN, prefs.isLockScreen()),
                    intent.getBooleanExtra(EXTRA_ONLY_RECENT, prefs.isOnlyRecentApps()),
                    intent.getIntExtra(EXTRA_PRE_WARN_SECONDS, prefs.getPreWarnSeconds())
            );
        }
    }
}
