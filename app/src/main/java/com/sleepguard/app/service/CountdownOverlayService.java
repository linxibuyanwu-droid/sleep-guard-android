package com.sleepguard.app.service;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.sleepguard.app.R;
import com.sleepguard.app.SleepGuardApp;
import com.sleepguard.app.core.ReminderConfig;
import com.sleepguard.app.core.ScheduleCalculator;
import com.sleepguard.app.data.InstalledAppHelper;
import com.sleepguard.app.data.SleepGuardPrefs;
import com.sleepguard.app.overlay.FloatingOverlayManager;
import com.sleepguard.app.ui.MainActivity;
import com.sleepguard.app.util.AlarmScheduler;
import com.sleepguard.app.util.CrashLogger;
import com.sleepguard.app.util.PermissionHelper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lightweight foreground monitor service displaying:
 * - Native chronometer countdown notification with +5m / Cancel actions;
 * - Draggable floating countdown pill (when SYSTEM_ALERT_WINDOW is granted);
 * - Customizable milestone reminder popups (e.g., 5m / 1m / custom remaining time).
 */
public class CountdownOverlayService extends Service {

    public static final String ACTION_START = "com.sleepguard.app.overlay.START";
    public static final String ACTION_STOP = "com.sleepguard.app.overlay.STOP";
    public static final String ACTION_EXTEND_5M = "com.sleepguard.app.overlay.EXTEND_5M";
    public static final String ACTION_CANCEL_TIMER = "com.sleepguard.app.overlay.CANCEL_TIMER";
    public static final String ACTION_RUN_NOW = "com.sleepguard.app.overlay.RUN_NOW";
    public static final String ACTION_PREVIEW_POPUP = "com.sleepguard.app.overlay.PREVIEW_POPUP";
    public static final String ACTION_SCHEDULE_REMINDER = "com.sleepguard.app.overlay.SCHEDULE_REMINDER";

    public static final String EXTRA_TITLE = "extra_title";
    public static final String EXTRA_REMAINING_MS = "extra_remaining_ms";
    public static final String EXTRA_SUBTITLE = "extra_subtitle";

    private static final int NOTIF_MONITOR_ID = 4101;
    private static final int NOTIF_MILESTONE_ID = 4102;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<Integer> firedMilestones = new HashSet<>();
    private long trackedEndMillis = 0L;
    private boolean previewMode = false;
    private boolean foregroundStarted = false;
    private boolean pillClickBound = false;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (previewMode) {
                return;
            }
            onTick();
            handler.postDelayed(this, 1000L);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        bindOverlayListener();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            safeStopAndSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        bindOverlayListener();

        if (ACTION_STOP.equals(action)) {
            handler.removeCallbacksAndMessages(null);
            FloatingOverlayManager.get().dismissAll(this);
            safeStopAndSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_CANCEL_TIMER.equals(action)) {
            AlarmScheduler.cancelCountdown(this);
            handler.removeCallbacksAndMessages(null);
            FloatingOverlayManager.get().dismissAll(this);
            safeStopAndSelf();
            return START_NOT_STICKY;
        }

        if (ACTION_EXTEND_5M.equals(action)) {
            previewMode = false;
            AlarmScheduler.extendCountdown(this, 5L * 60_000L, false);
            firedMilestones.clear();
            FloatingOverlayManager.get().hidePopup(this);
            startCountdownMonitor();
            return START_NOT_STICKY;
        }

        if (ACTION_RUN_NOW.equals(action)) {
            previewMode = false;
            AlarmScheduler.cancelCountdown(this);
            handler.removeCallbacksAndMessages(null);
            FloatingOverlayManager.get().dismissAll(this);
            safeStopAndSelf();
            triggerImmediateClose();
            return START_NOT_STICKY;
        }

        if (ACTION_PREVIEW_POPUP.equals(action)) {
            SleepGuardPrefs prefs = new SleepGuardPrefs(this);
            startForegroundCompat(buildMonitorNotification(System.currentTimeMillis() + 5 * 60_000L, "悬浮窗提醒预览"));
            previewMode = true;
            String summary = "将关闭：" + buildTargetSummary(prefs);
            FloatingOverlayManager.get().showOrUpdatePill(this, 5 * 60_000L, true);
            FloatingOverlayManager.get().setPillClickListener(() ->
                    FloatingOverlayManager.get().showOrUpdatePopup(
                            this,
                            "剩余时间提醒（预览）",
                            5 * 60_000L,
                            summary,
                            false,
                            false,
                            false
                    ));
            FloatingOverlayManager.get().showOrUpdatePopup(
                    this,
                    "剩余时间提醒（预览）",
                    5 * 60_000L,
                    summary,
                    false,
                    false,
                    false
            );
            return START_NOT_STICKY;
        }

        if (ACTION_SCHEDULE_REMINDER.equals(action)) {
            String title = intent.getStringExtra(EXTRA_TITLE);
            long remainMs = intent.getLongExtra(EXTRA_REMAINING_MS, 60_000L);
            String subtitle = intent.getStringExtra(EXTRA_SUBTITLE);
            if (title == null) {
                title = "定时锁屏即将到达";
            }
            if (subtitle == null) {
                subtitle = "点击 +5 分钟可顺延";
            }
            startForegroundCompat(buildMonitorNotification(System.currentTimeMillis() + remainMs, title));
            SleepGuardPrefs prefs = new SleepGuardPrefs(this);
            if (prefs.isPopupReminderEnabled() && PermissionHelper.canDrawOverlays(this)) {
                FloatingOverlayManager.get().showOrUpdatePopup(
                        this, title, remainMs, subtitle, remainMs <= 30_000L, true, false
                );
                // Keep ticking down smoothly for the reminder card, then auto-hide after 18s unless closed earlier.
                final long deadline = System.currentTimeMillis() + remainMs;
                final Runnable scheduleTick = new Runnable() {
                    int ticks = 0;

                    @Override
                    public void run() {
                        long left = deadline - System.currentTimeMillis();
                        if (left <= 1000L || !FloatingOverlayManager.get().isPopupShowing() || ticks >= 18) {
                            FloatingOverlayManager.get().hidePopup(CountdownOverlayService.this);
                            if (new SleepGuardPrefs(CountdownOverlayService.this).getCountdownEndMillis() <= System.currentTimeMillis()) {
                                safeStopAndSelf();
                            }
                            return;
                        }
                        FloatingOverlayManager.get().updatePopupCountdownOnly(
                                CountdownOverlayService.this, left, left <= 30_000L
                        );
                        ticks++;
                        handler.postDelayed(this, 1000L);
                    }
                };
                handler.postDelayed(scheduleTick, 1000L);
            } else {
                postMilestoneNotification(title, subtitle);
                handler.postDelayed(() -> {
                    if (new SleepGuardPrefs(this).getCountdownEndMillis() <= System.currentTimeMillis()) {
                        safeStopAndSelf();
                    }
                }, 1500L);
            }
            return START_NOT_STICKY;
        }

        // Default: ACTION_START
        previewMode = false;
        startCountdownMonitor();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        FloatingOverlayManager.get().dismissAll(this);
        super.onDestroy();
    }

    private void startCountdownMonitor() {
        SleepGuardPrefs prefs = new SleepGuardPrefs(this);
        long endMillis = prefs.getCountdownEndMillis();
        long now = System.currentTimeMillis();
        // Always satisfy startForegroundService contract before returning/stopping.
        startForegroundCompat(buildMonitorNotification(Math.max(endMillis, now + 1000L), "倒计时运行中"));
        if (endMillis <= now) {
            FloatingOverlayManager.get().dismissAll(this);
            safeStopAndSelf();
            return;
        }
        if (trackedEndMillis != endMillis) {
            trackedEndMillis = endMillis;
            firedMilestones.clear();
        }
        pillClickBound = false;
        handler.removeCallbacks(tickRunnable);
        onTick();
        handler.postDelayed(tickRunnable, 1000L);
    }

    private void onTick() {
        try {
            SleepGuardPrefs prefs = new SleepGuardPrefs(this);
            long endMillis = prefs.getCountdownEndMillis();
            long totalMillis = prefs.getCountdownTotalMillis();
            long now = System.currentTimeMillis();
            long remainingMillis = endMillis - now;

            if (endMillis <= 0L || remainingMillis <= 0L) {
                handler.removeCallbacks(tickRunnable);
                FloatingOverlayManager.get().dismissAll(this);
                safeStopAndSelf();
                return;
            }

            if (trackedEndMillis != endMillis) {
                trackedEndMillis = endMillis;
                firedMilestones.clear();
                NotificationManager nm = getSystemService(NotificationManager.class);
                if (nm != null) {
                    nm.notify(NOTIF_MONITOR_ID, buildMonitorNotification(endMillis, "倒计时运行中"));
                }
            }

            boolean canOverlay = PermissionHelper.canDrawOverlays(this);
            if (prefs.isOverlayPillEnabled() && canOverlay) {
                FloatingOverlayManager.get().showOrUpdatePill(this, remainingMillis, true);
                if (!pillClickBound) {
                    pillClickBound = true;
                    FloatingOverlayManager.get().setPillClickListener(() -> {
                        SleepGuardPrefs p = new SleepGuardPrefs(this);
                        long left = Math.max(0L, p.getCountdownEndMillis() - System.currentTimeMillis());
                        if (FloatingOverlayManager.get().isPopupShowing()) {
                            FloatingOverlayManager.get().hidePopup(this);
                        } else {
                            FloatingOverlayManager.get().showOrUpdatePopup(
                                    this,
                                    "剩余时间提醒",
                                    left,
                                    "将关闭：" + buildTargetSummary(p),
                                    left <= 60_000L,
                                    true,
                                    true
                            );
                        }
                    });
                }
            } else {
                pillClickBound = false;
                FloatingOverlayManager.get().hidePill(this);
            }

            if (FloatingOverlayManager.get().isPopupShowing()) {
                FloatingOverlayManager.get().updatePopupCountdownOnly(
                        this, remainingMillis, remainingMillis <= 60_000L
                );
            }

            // Check customizable reminder milestones
            if (prefs.isPopupReminderEnabled()) {
                List<Integer> milestones = prefs.getReminderMilestones();
                Integer due = ReminderConfig.findDueMilestone(milestones, remainingMillis, totalMillis, firedMilestones);
                if (due != null) {
                    firedMilestones.add(due);
                    String title = "还剩 " + ReminderConfig.formatMilestoneLabel(due) + " 关闭并锁屏";
                    String subtitle = "将关闭：" + buildTargetSummary(prefs);
                    if (canOverlay) {
                        FloatingOverlayManager.get().showOrUpdatePopup(
                                this,
                                title,
                                remainingMillis,
                                subtitle,
                                due <= 60,
                                true,
                                true
                        );
                    } else {
                        postMilestoneNotification(title, subtitle);
                    }
                }
            }
        } catch (Throwable t) {
            CrashLogger.recordNonFatal(this, "overlayOnTick", t);
        }
    }

    private void bindOverlayListener() {
        FloatingOverlayManager.get().setListener(new FloatingOverlayManager.PopupActionListener() {
            @Override
            public void onExtend5Min() {
                if (previewMode) {
                    previewMode = false;
                    FloatingOverlayManager.get().dismissAll(CountdownOverlayService.this);
                    safeStopAndSelf();
                    return;
                }
                AlarmScheduler.extendCountdown(CountdownOverlayService.this, 5L * 60_000L, false);
                firedMilestones.clear();
                startCountdownMonitor();
            }

            @Override
            public void onRunNow() {
                if (previewMode) {
                    return;
                }
                AlarmScheduler.cancelCountdown(CountdownOverlayService.this);
                handler.removeCallbacksAndMessages(null);
                FloatingOverlayManager.get().dismissAll(CountdownOverlayService.this);
                safeStopAndSelf();
                triggerImmediateClose();
            }

            @Override
            public void onCancelTimer() {
                if (previewMode) {
                    previewMode = false;
                    FloatingOverlayManager.get().dismissAll(CountdownOverlayService.this);
                    safeStopAndSelf();
                    return;
                }
                AlarmScheduler.cancelCountdown(CountdownOverlayService.this);
                handler.removeCallbacksAndMessages(null);
                FloatingOverlayManager.get().dismissAll(CountdownOverlayService.this);
                safeStopAndSelf();
            }

            @Override
            public void onDismissPopup() {
                if (previewMode) {
                    previewMode = false;
                    FloatingOverlayManager.get().dismissAll(CountdownOverlayService.this);
                    safeStopAndSelf();
                }
            }
        });
    }

    private void triggerImmediateClose() {
        SleepGuardPrefs prefs = new SleepGuardPrefs(this);
        Intent serviceIntent = new Intent(this, CloseTaskService.class)
                .setAction(CloseTaskService.ACTION_START_TASK)
                .putExtra(CloseTaskService.EXTRA_SOURCE, "弹窗立即执行")
                .putStringArrayListExtra(CloseTaskService.EXTRA_PACKAGES, new ArrayList<>(prefs.getSelectedApps()))
                .putExtra(CloseTaskService.EXTRA_PAUSE_MEDIA, prefs.isPauseMedia())
                .putExtra(CloseTaskService.EXTRA_FORCE_STOP, prefs.isForceStopApps())
                .putExtra(CloseTaskService.EXTRA_GO_HOME, prefs.isGoHome())
                .putExtra(CloseTaskService.EXTRA_LOCK_SCREEN, prefs.isLockScreen())
                .putExtra(CloseTaskService.EXTRA_ONLY_RECENT, prefs.isOnlyRecentApps())
                .putExtra(CloseTaskService.EXTRA_PRE_WARN_SECONDS, 0);
        try {
            ContextCompat.startForegroundService(this, serviceIntent);
        } catch (Throwable t) {
            CrashLogger.recordNonFatal(this, "triggerImmediateClose", t);
        }
    }

    private String buildTargetSummary(SleepGuardPrefs prefs) {
        Set<String> pkgs = prefs.getSelectedApps();
        if (pkgs.isEmpty()) {
            return "未勾选应用（仅锁屏）";
        }
        List<String> names = new ArrayList<>();
        int count = 0;
        for (String pkg : pkgs) {
            if (count < 3) {
                names.add(InstalledAppHelper.resolveAppLabel(this, pkg));
            }
            count++;
        }
        String joined = String.join("、", names);
        return count > 3 ? joined + " 等 " + count + " 个应用" : joined;
    }

    private void startForegroundCompat(Notification notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_MONITOR_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_MONITOR_ID, notification);
            }
            foregroundStarted = true;
        } catch (Throwable t) {
            foregroundStarted = false;
            CrashLogger.recordNonFatal(this, "overlayStartForeground", t);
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

    private Notification buildMonitorNotification(long endMillis, String title) {
        PendingIntent openPi = PendingIntent.getActivity(
                this,
                20,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        PendingIntent extendPi = PendingIntent.getService(
                this,
                21,
                new Intent(this, CountdownOverlayService.class).setAction(ACTION_EXTEND_5M),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        PendingIntent cancelPi = PendingIntent.getService(
                this,
                22,
                new Intent(this, CountdownOverlayService.class).setAction(ACTION_CANCEL_TIMER),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, SleepGuardApp.CHANNEL_RESULT)
                .setSmallIcon(R.drawable.ic_notif_moon)
                .setContentTitle("息屏管家 · " + title)
                .setContentText("到期自动关闭选中应用并锁屏（" + ScheduleCalculator.formatCountdown(endMillis - System.currentTimeMillis()) + "）")
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(endMillis)
                .setShowWhen(true)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(openPi)
                .addAction(0, "+5 分钟", extendPi)
                .addAction(0, "取消", cancelPi)
                .build();
    }

    private void postMilestoneNotification(String title, String subtitle) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        PendingIntent openPi = PendingIntent.getActivity(
                this,
                30,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        PendingIntent extendPi = PendingIntent.getService(
                this,
                31,
                new Intent(this, CountdownOverlayService.class).setAction(ACTION_EXTEND_5M),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification n = new NotificationCompat.Builder(this, SleepGuardApp.CHANNEL_TIMER)
                .setSmallIcon(R.drawable.ic_notif_moon)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .addAction(0, "+5 分钟", extendPi)
                .build();
        nm.notify(NOTIF_MILESTONE_ID, n);
    }
}
