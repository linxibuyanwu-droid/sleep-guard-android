package com.sleepguard.app.ui;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.sleepguard.app.R;
import com.sleepguard.app.core.ExecutionRecord;
import com.sleepguard.app.core.PresetApps;
import com.sleepguard.app.core.ReminderConfig;
import com.sleepguard.app.core.ScheduleCalculator;
import com.sleepguard.app.core.ScheduleRule;
import com.sleepguard.app.data.InstalledAppHelper;
import com.sleepguard.app.data.SleepGuardPrefs;
import com.sleepguard.app.service.CountdownOverlayService;
import com.sleepguard.app.util.AlarmScheduler;
import com.sleepguard.app.util.PermissionHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final int[] DURATION_PRESET_MINUTES = {10, 15, 30, 45, 60, 90, 120};
    private static final String[] DAY_NAMES = {"一", "二", "三", "四", "五", "六", "日"};

    private SleepGuardPrefs prefs;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService appLoader = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);
    private final SimpleDateFormat logTimeFmt = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);

    private View pageTimer;
    private View pageSchedules;
    private View pageApps;
    private View pageSettings;
    private BottomNavigationView bottomNav;
    private TextView tvHeaderTitle;
    private TextView tvHeaderSubtitle;

    // Timer page
    private MaterialCardView cardPermBanner;
    private TextView tvPermBannerTitle;
    private TextView tvPermBannerDesc;
    private CountdownRingView countdownRing;
    private TextView tvCountdownState;
    private TextView tvCountdownClock;
    private TextView tvCountdownEta;
    private ChipGroup chipGroupDurations;
    private View layoutTimerIdleActions;
    private View layoutTimerRunningActions;
    private TextView tvHomeReminderSummary;
    private TextView tvNextScheduleText;
    private TextView tvHomeAppsTitle;
    private TextView tvHomeAppsSummary;

    // Schedules page
    private View layoutScheduleEmpty;
    private ScheduleAdapter scheduleAdapter;

    // Apps page
    private TextInputEditText etAppSearch;
    private Chip chipFilterSelected;
    private TextView tvAppsCount;
    private AppListAdapter appListAdapter;
    private List<InstalledAppHelper.AppEntry> allLoadedApps = new ArrayList<>();
    private String searchQuery = "";
    private boolean onlyShowSelected = false;

    // Settings page
    private LinearLayout containerPermissions;
    private TextView tvOemCardTitle;
    private MaterialSwitch swOverlayPill;
    private MaterialSwitch swPopupReminder;
    private ChipGroup chipGroupMilestones;
    private MaterialButton btnPreWarnSetting;
    private MaterialSwitch swPauseMedia;
    private MaterialSwitch swForceStop;
    private MaterialSwitch swOnlyRecent;
    private MaterialSwitch swGoHome;
    private MaterialSwitch swLockScreen;
    private LinearLayout containerLogs;

    private long selectedDurationMillis = 30L * 60_000L;

    private final ActivityResultLauncher<String> notificationPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                refreshPermissionsUi();
                refreshTimerUi();
            });

    private final Runnable uiTicker = new Runnable() {
        @Override
        public void run() {
            refreshTimerUi();
            uiHandler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = new SleepGuardPrefs(this);
        selectedDurationMillis = prefs.getLastPresetMinutes() * 60_000L;

        bindViews();
        setupNavigation();
        setupTimerPage();
        setupSchedulesPage();
        setupAppsPage();
        setupSettingsPage();
        loadInstalledAppsAsync();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshPermissionsUi();
        refreshTimerUi();
        refreshSchedulesUi();
        refreshMilestonesUi();
        refreshLogsUi();
        uiHandler.removeCallbacks(uiTicker);
        uiHandler.post(uiTicker);
    }

    @Override
    protected void onPause() {
        uiHandler.removeCallbacks(uiTicker);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        appLoader.shutdownNow();
        super.onDestroy();
    }

    private void bindViews() {
        tvHeaderTitle = findViewById(R.id.tv_header_title);
        tvHeaderSubtitle = findViewById(R.id.tv_header_subtitle);
        bottomNav = findViewById(R.id.bottom_nav);
        pageTimer = findViewById(R.id.page_timer);
        pageSchedules = findViewById(R.id.page_schedules);
        pageApps = findViewById(R.id.page_apps);
        pageSettings = findViewById(R.id.page_settings);

        cardPermBanner = findViewById(R.id.card_perm_banner);
        tvPermBannerTitle = findViewById(R.id.tv_perm_banner_title);
        tvPermBannerDesc = findViewById(R.id.tv_perm_banner_desc);
        countdownRing = findViewById(R.id.countdown_ring);
        tvCountdownState = findViewById(R.id.tv_countdown_state);
        tvCountdownClock = findViewById(R.id.tv_countdown_clock);
        tvCountdownEta = findViewById(R.id.tv_countdown_eta);
        chipGroupDurations = findViewById(R.id.chip_group_durations);
        layoutTimerIdleActions = findViewById(R.id.layout_timer_idle_actions);
        layoutTimerRunningActions = findViewById(R.id.layout_timer_running_actions);
        tvHomeReminderSummary = findViewById(R.id.tv_home_reminder_summary);
        tvNextScheduleText = findViewById(R.id.tv_next_schedule_text);
        tvHomeAppsTitle = findViewById(R.id.tv_home_apps_title);
        tvHomeAppsSummary = findViewById(R.id.tv_home_apps_summary);

        layoutScheduleEmpty = findViewById(R.id.layout_schedule_empty);

        etAppSearch = findViewById(R.id.et_app_search);
        chipFilterSelected = findViewById(R.id.chip_filter_selected);
        tvAppsCount = findViewById(R.id.tv_apps_count);

        containerPermissions = findViewById(R.id.container_permissions);
        tvOemCardTitle = findViewById(R.id.tv_oem_card_title);
        swOverlayPill = findViewById(R.id.sw_overlay_pill);
        swPopupReminder = findViewById(R.id.sw_popup_reminder);
        chipGroupMilestones = findViewById(R.id.chip_group_milestones);
        btnPreWarnSetting = findViewById(R.id.btn_pre_warn_setting);
        swPauseMedia = findViewById(R.id.sw_pause_media);
        swForceStop = findViewById(R.id.sw_force_stop);
        swOnlyRecent = findViewById(R.id.sw_only_recent);
        swGoHome = findViewById(R.id.sw_go_home);
        swLockScreen = findViewById(R.id.sw_lock_screen);
        containerLogs = findViewById(R.id.container_logs);
    }

    private void setupNavigation() {
        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            pageTimer.setVisibility(id == R.id.nav_timer ? View.VISIBLE : View.GONE);
            pageSchedules.setVisibility(id == R.id.nav_schedule ? View.VISIBLE : View.GONE);
            pageApps.setVisibility(id == R.id.nav_apps ? View.VISIBLE : View.GONE);
            pageSettings.setVisibility(id == R.id.nav_settings ? View.VISIBLE : View.GONE);

            if (id == R.id.nav_timer) {
                tvHeaderTitle.setText("息屏管家");
                tvHeaderSubtitle.setText("定时关闭视频/直播软件并自动锁屏");
                refreshTimerUi();
            } else if (id == R.id.nav_schedule) {
                tvHeaderTitle.setText("定时计划");
                tvHeaderSubtitle.setText("每日或工作日固定时间自动提醒并锁屏");
                refreshSchedulesUi();
            } else if (id == R.id.nav_apps) {
                tvHeaderTitle.setText("目标应用");
                tvHeaderSubtitle.setText("勾选到期后需要关闭的软件");
                loadInstalledAppsAsync();
            } else {
                tvHeaderTitle.setText("权限与设置");
                tvHeaderSubtitle.setText("悬浮窗、电源无限制、提醒节点与日志");
                refreshPermissionsUi();
                refreshMilestonesUi();
                refreshLogsUi();
            }
            return true;
        });
    }

    private void setupTimerPage() {
        for (int min : DURATION_PRESET_MINUTES) {
            Chip chip = new Chip(this);
            chip.setText(min >= 60 && min % 60 == 0 ? (min / 60) + " 小时" : min + " 分钟");
            chip.setCheckable(true);
            chip.setChecked(selectedDurationMillis == min * 60_000L);
            chip.setOnClickListener(v -> {
                selectedDurationMillis = min * 60_000L;
                prefs.setLastPresetMinutes(min);
                updateDurationChipStates();
                refreshTimerUi();
            });
            chipGroupDurations.addView(chip);
        }

        findViewById(R.id.btn_perm_banner_fix).setOnClickListener(v -> showPermissionGuideDialog());
        findViewById(R.id.btn_start_timer).setOnClickListener(v -> {
            if (selectedDurationMillis < 5000L) {
                selectedDurationMillis = 15L * 60_000L;
            }
            AlarmScheduler.scheduleCountdown(this, selectedDurationMillis, false);
            Toast.makeText(this, "倒计时已开始，可切换至其他应用", Toast.LENGTH_SHORT).show();
            refreshTimerUi();
        });
        findViewById(R.id.btn_custom_timer).setOnClickListener(v -> showCustomDurationDialog());
        findViewById(R.id.btn_extend_5m).setOnClickListener(v -> {
            AlarmScheduler.extendCountdown(this, 5L * 60_000L);
            Toast.makeText(this, "已延长 5 分钟", Toast.LENGTH_SHORT).show();
            refreshTimerUi();
        });
        findViewById(R.id.btn_extend_15m).setOnClickListener(v -> {
            AlarmScheduler.extendCountdown(this, 15L * 60_000L);
            Toast.makeText(this, "已延长 15 分钟", Toast.LENGTH_SHORT).show();
            refreshTimerUi();
        });
        findViewById(R.id.btn_cancel_timer).setOnClickListener(v -> {
            AlarmScheduler.cancelCountdown(this);
            Toast.makeText(this, "已取消当前倒计时", Toast.LENGTH_SHORT).show();
            refreshTimerUi();
        });
        findViewById(R.id.btn_preview_overlay).setOnClickListener(v -> previewOverlayPopup());
        findViewById(R.id.btn_trial_run).setOnClickListener(v -> startTrialRun());
        findViewById(R.id.btn_edit_reminders).setOnClickListener(v -> bottomNav.setSelectedItemId(R.id.nav_settings));
        findViewById(R.id.btn_go_schedules).setOnClickListener(v -> bottomNav.setSelectedItemId(R.id.nav_schedule));
        findViewById(R.id.btn_go_apps).setOnClickListener(v -> bottomNav.setSelectedItemId(R.id.nav_apps));
    }

    private void updateDurationChipStates() {
        for (int i = 0; i < chipGroupDurations.getChildCount(); i++) {
            Chip chip = (Chip) chipGroupDurations.getChildAt(i);
            long chipMs = DURATION_PRESET_MINUTES[i] * 60_000L;
            chip.setChecked(selectedDurationMillis == chipMs);
        }
    }

    private void showCustomDurationDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_custom_duration, null, false);
        NumberPicker npH = view.findViewById(R.id.np_hours);
        NumberPicker npM = view.findViewById(R.id.np_minutes);
        NumberPicker npS = view.findViewById(R.id.np_seconds);

        npH.setMinValue(0);
        npH.setMaxValue(23);
        npM.setMinValue(0);
        npM.setMaxValue(59);
        npS.setMinValue(0);
        npS.setMaxValue(59);

        long totalSec = selectedDurationMillis / 1000L;
        npH.setValue((int) Math.min(23, totalSec / 3600L));
        npM.setValue((int) ((totalSec % 3600L) / 60L));
        npS.setValue((int) (totalSec % 60L));

        new MaterialAlertDialogBuilder(this)
                .setTitle("自定义倒计时时长")
                .setView(view)
                .setNegativeButton("取消", null)
                .setNeutralButton("仅设为时长", (d, w) -> {
                    long ms = ReminderConfig.computeCustomDurationMillis(npH.getValue(), npM.getValue(), npS.getValue());
                    if (ms < 5000L) {
                        Toast.makeText(this, "请至少设置 5 秒", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    selectedDurationMillis = ms;
                    updateDurationChipStates();
                    refreshTimerUi();
                })
                .setPositiveButton("立即开始", (d, w) -> {
                    long ms = ReminderConfig.computeCustomDurationMillis(npH.getValue(), npM.getValue(), npS.getValue());
                    if (ms < 5000L) {
                        Toast.makeText(this, "请至少设置 5 秒", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    selectedDurationMillis = ms;
                    updateDurationChipStates();
                    AlarmScheduler.scheduleCountdown(this, ms, false);
                    Toast.makeText(this, "已开始自定义倒计时", Toast.LENGTH_SHORT).show();
                    refreshTimerUi();
                })
                .show();
    }

    private void previewOverlayPopup() {
        if (!PermissionHelper.canDrawOverlays(this)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("需要悬浮窗权限")
                    .setMessage("开启「显示在其他应用上层」后，刷抖音、小红书、直播等软件时才能显示剩余时间小胶囊和弹窗提醒。")
                    .setNegativeButton("稍后再说", null)
                    .setPositiveButton("去开启", (d, w) -> PermissionHelper.openOverlaySettings(this))
                    .show();
            return;
        }
        ContextCompat.startForegroundService(
                this,
                new Intent(this, CountdownOverlayService.class)
                        .setAction(CountdownOverlayService.ACTION_PREVIEW_POPUP)
        );
        Toast.makeText(this, "已显示悬浮窗预览，可拖动小胶囊或点「收起」关闭", Toast.LENGTH_SHORT).show();
    }

    private void startTrialRun() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("立即试运行（5 秒）")
                .setMessage("点击确定后，5 秒后将自动尝试：暂停媒体播放 → 强行停止已勾选应用 → 返回桌面 → 锁屏。\n\n建议现在切到抖音或小红书观察效果。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开始试运行", (d, w) -> {
                    AlarmScheduler.scheduleCountdown(this, 5000L, true);
                    refreshTimerUi();
                    Toast.makeText(this, "5 秒后执行试运行，请切换到目标应用测试", Toast.LENGTH_LONG).show();
                })
                .show();
    }

    private void refreshTimerUi() {
        long now = System.currentTimeMillis();
        long endMillis = prefs.getCountdownEndMillis();
        long totalMillis = prefs.getCountdownTotalMillis();
        boolean running = endMillis > now;

        if (running) {
            long remain = endMillis - now;
            float fraction = totalMillis > 0L ? (float) remain / (float) totalMillis : 0f;
            countdownRing.setProgress(fraction);
            tvCountdownState.setText(prefs.isCountdownTrial() ? "试运行即将执行" : "倒计时运行中");
            tvCountdownClock.setText(ScheduleCalculator.formatCountdown(remain));
            tvCountdownEta.setText("将于 " + clockFmt.format(new Date(endMillis)) + " 关闭并锁屏");
            layoutTimerIdleActions.setVisibility(View.GONE);
            layoutTimerRunningActions.setVisibility(View.VISIBLE);
        } else {
            countdownRing.setProgress(1f);
            tvCountdownState.setText("准备就绪");
            tvCountdownClock.setText(ScheduleCalculator.formatCountdown(selectedDurationMillis));
            tvCountdownEta.setText("预计 " + clockFmt.format(new Date(now + selectedDurationMillis)) + " 执行");
            layoutTimerIdleActions.setVisibility(View.VISIBLE);
            layoutTimerRunningActions.setVisibility(View.GONE);
        }

        // Reminder summary
        List<Integer> milestones = prefs.getReminderMilestones();
        String pillPart = prefs.isOverlayPillEnabled() ? "常驻胶囊开启" : "常驻胶囊关闭";
        String milePart;
        if (!prefs.isPopupReminderEnabled()) {
            milePart = "弹窗提醒关闭";
        } else if (milestones.isEmpty()) {
            milePart = "未设中途弹窗";
        } else {
            List<String> labels = new ArrayList<>();
            for (int sec : milestones) {
                labels.add(ReminderConfig.formatMilestoneLabel(sec));
            }
            milePart = "剩 " + String.join("、", labels) + " 弹窗";
        }
        int preWarn = prefs.getPreWarnSeconds();
        String finalPart = preWarn > 0 ? ("锁前 " + preWarn + " 秒倒计时") : "无锁前倒计时";
        tvHomeReminderSummary.setText(pillPart + " · " + milePart + " · " + finalPart);

        // Next schedule
        AlarmScheduler.NextScheduleInfo next = AlarmScheduler.findNextEnabledSchedule(this, now);
        if (next != null) {
            tvNextScheduleText.setText(
                    next.rule.name + " · " + ScheduleCalculator.formatTime(next.rule.hour, next.rule.minute)
                            + "（" + ScheduleCalculator.formatRelativeEta(next.triggerMillis, now) + "）"
            );
        } else {
            tvNextScheduleText.setText("暂无启用的定时计划，可前往「计划」添加");
        }

        // Selected apps summary
        Set<String> selected = prefs.getSelectedApps();
        tvHomeAppsTitle.setText("将关闭的目标应用（" + selected.size() + "）");
        if (selected.isEmpty()) {
            tvHomeAppsSummary.setText("尚未勾选应用，到期后仅执行暂停媒体与锁屏");
        } else {
            List<String> names = new ArrayList<>();
            int i = 0;
            for (String pkg : selected) {
                if (i < 6) {
                    names.add(InstalledAppHelper.resolveAppLabel(this, pkg));
                }
                i++;
            }
            String joined = String.join("、", names);
            tvHomeAppsSummary.setText(i > 6 ? joined + " 等 " + i + " 个应用" : joined);
        }

        // Missing core permissions banner
        List<String> missing = getMissingCorePermissions();
        if (missing.isEmpty()) {
            cardPermBanner.setVisibility(View.GONE);
        } else {
            cardPermBanner.setVisibility(View.VISIBLE);
            tvPermBannerTitle.setText("还有 " + missing.size() + " 项必要权限未开启");
            tvPermBannerDesc.setText("缺失：" + String.join("、", missing));
        }
    }

    private List<String> getMissingCorePermissions() {
        List<String> missing = new ArrayList<>();
        if (!PermissionHelper.isAccessibilityEnabled(this)) {
            missing.add("无障碍");
        }
        if (!PermissionHelper.canDrawOverlays(this)) {
            missing.add("悬浮窗");
        }
        if (!PermissionHelper.isIgnoringBatteryOptimizations(this)) {
            missing.add("电源无限制");
        }
        if (!PermissionHelper.canScheduleExactAlarms(this)) {
            missing.add("精确闹钟");
        }
        if (!PermissionHelper.areNotificationsEnabled(this)) {
            missing.add("通知");
        }
        return missing;
    }

    private void showPermissionGuideDialog() {
        if (!PermissionHelper.isAccessibilityEnabled(this)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("1. 开启无障碍服务")
                    .setMessage("用于自动强行停止勾选的应用并执行保留指纹/面容解锁的锁屏。\n\n若在小米澎湃 OS 4 上提示“受限制的设置”，请先点「应用信息」右上角 ⋮ → 允许受限制的设置。")
                    .setNegativeButton("取消", null)
                    .setNeutralButton("应用信息", (d, w) -> PermissionHelper.openAppDetailsSettings(this))
                    .setPositiveButton("去开启", (d, w) -> PermissionHelper.openAccessibilitySettings(this))
                    .show();
            return;
        }
        if (!PermissionHelper.canDrawOverlays(this)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("2. 开启悬浮窗权限")
                    .setMessage("用于在其他应用（如抖音、小红书、直播软件）上方显示剩余时间小胶囊与提醒弹窗。")
                    .setNegativeButton("跳过", null)
                    .setPositiveButton("去开启", (d, w) -> PermissionHelper.openOverlaySettings(this))
                    .show();
            return;
        }
        if (!PermissionHelper.isIgnoringBatteryOptimizations(this)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("3. 开启后台电源无限制")
                    .setMessage("请先允许忽略电池优化（Doze 白名单），之后在「省电策略」选择【无限制】才不会被澎湃 OS 自动撤回。")
                    .setNegativeButton("跳过", null)
                    .setPositiveButton("去开启", (d, w) -> PermissionHelper.openBatteryOptimizationSettings(this))
                    .show();
            return;
        }
        if (!PermissionHelper.canScheduleExactAlarms(this)) {
            PermissionHelper.openExactAlarmSettings(this);
            return;
        }
        if (!PermissionHelper.areNotificationsEnabled(this)) {
            requestNotificationPermission();
            return;
        }
        Toast.makeText(this, "所有核心权限均已开启！", Toast.LENGTH_SHORT).show();
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            PermissionHelper.openNotificationSettings(this);
        }
    }

    private void setupSchedulesPage() {
        RecyclerView rv = findViewById(R.id.rv_schedules);
        rv.setLayoutManager(new LinearLayoutManager(this));
        scheduleAdapter = new ScheduleAdapter(new ScheduleAdapter.Listener() {
            @Override
            public void onToggle(ScheduleRule rule, boolean enabled) {
                rule.enabled = enabled;
                prefs.upsertSchedule(rule);
                if (enabled) {
                    AlarmScheduler.scheduleRule(MainActivity.this, rule);
                } else {
                    AlarmScheduler.cancelRule(MainActivity.this, rule.id);
                }
                refreshSchedulesUi();
                refreshTimerUi();
            }

            @Override
            public void onEdit(ScheduleRule rule) {
                showScheduleEditor(rule.copy());
            }

            @Override
            public void onDelete(ScheduleRule rule) {
                new MaterialAlertDialogBuilder(MainActivity.this)
                        .setTitle("删除计划")
                        .setMessage("确认删除「" + rule.name + "」？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (d, w) -> {
                            AlarmScheduler.cancelRule(MainActivity.this, rule.id);
                            prefs.deleteSchedule(rule.id);
                            refreshSchedulesUi();
                            refreshTimerUi();
                        })
                        .show();
            }
        });
        rv.setAdapter(scheduleAdapter);

        View.OnClickListener addListener = v -> showScheduleEditor(new ScheduleRule());
        findViewById(R.id.btn_add_schedule).setOnClickListener(addListener);
        findViewById(R.id.btn_add_schedule_empty).setOnClickListener(addListener);
    }

    private void refreshSchedulesUi() {
        List<ScheduleRule> rules = prefs.getSchedules();
        scheduleAdapter.submitList(rules);
        layoutScheduleEmpty.setVisibility(rules.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showScheduleEditor(ScheduleRule editing) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_schedule_editor, null, false);
        TextInputEditText etName = view.findViewById(R.id.et_sched_name);
        TimePicker tp = view.findViewById(R.id.tp_sched_time);
        ChipGroup cgDays = view.findViewById(R.id.cg_sched_days);
        MaterialButton btnPickApps = view.findViewById(R.id.btn_sched_pick_apps);
        EditText etPreWarn = view.findViewById(R.id.et_sched_prewarn);
        MaterialSwitch swPause = view.findViewById(R.id.sw_sched_pause);
        MaterialSwitch swForceStop = view.findViewById(R.id.sw_sched_forcestop);
        MaterialSwitch swRecent = view.findViewById(R.id.sw_sched_recent);
        MaterialSwitch swHome = view.findViewById(R.id.sw_sched_home);
        MaterialSwitch swLock = view.findViewById(R.id.sw_sched_lock);

        tp.setIs24HourView(true);
        tp.setHour(editing.hour);
        tp.setMinute(editing.minute);
        etName.setText(editing.name);
        etPreWarn.setText(String.valueOf(editing.preWarnSeconds));
        swPause.setChecked(editing.pauseMedia);
        swForceStop.setChecked(editing.forceStopApps);
        swRecent.setChecked(editing.onlyRecentApps);
        swHome.setChecked(editing.goHome);
        swLock.setChecked(editing.lockScreen);

        for (int i = 0; i < 7; i++) {
            Chip chip = new Chip(this);
            chip.setText(DAY_NAMES[i]);
            chip.setCheckable(true);
            chip.setChecked((editing.daysMask & (1 << i)) != 0);
            cgDays.addView(chip);
        }

        Runnable updateAppBtnLabel = () -> btnPickApps.setText(
                editing.useGlobalApps
                        ? "跟随全局目标"
                        : ("已选 " + editing.customPackages.size() + " 个应用")
        );
        updateAppBtnLabel.run();

        btnPickApps.setOnClickListener(v -> showRuleAppsPicker(editing, updateAppBtnLabel));

        new MaterialAlertDialogBuilder(this)
                .setTitle("编辑定时计划")
                .setView(view)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    String name = etName.getText() == null ? "" : etName.getText().toString().trim();
                    editing.name = name.isEmpty() ? "定时锁屏" : name;
                    editing.hour = tp.getHour();
                    editing.minute = tp.getMinute();
                    int mask = 0;
                    for (int i = 0; i < 7; i++) {
                        Chip c = (Chip) cgDays.getChildAt(i);
                        if (c.isChecked()) {
                            mask |= (1 << i);
                        }
                    }
                    editing.daysMask = mask;
                    int preWarn = 10;
                    try {
                        preWarn = Integer.parseInt(etPreWarn.getText().toString().trim());
                    } catch (Exception ignored) {
                    }
                    editing.preWarnSeconds = ReminderConfig.clampPreWarnSeconds(preWarn);
                    editing.pauseMedia = swPause.isChecked();
                    editing.forceStopApps = swForceStop.isChecked();
                    editing.onlyRecentApps = swRecent.isChecked();
                    editing.goHome = swHome.isChecked();
                    editing.lockScreen = swLock.isChecked();
                    editing.enabled = true;

                    prefs.upsertSchedule(editing);
                    AlarmScheduler.scheduleRule(this, editing);
                    refreshSchedulesUi();
                    refreshTimerUi();
                    Toast.makeText(this, "计划已保存并启用", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void showRuleAppsPicker(ScheduleRule editing, Runnable onUpdated) {
        List<InstalledAppHelper.AppEntry> source = allLoadedApps.isEmpty()
                ? InstalledAppHelper.loadAllApps(this, prefs.getSelectedApps(), prefs.getCustomApps())
                : allLoadedApps;
        String[] labels = new String[source.size()];
        boolean[] checked = new boolean[source.size()];
        Set<String> current = editing.useGlobalApps
                ? prefs.getSelectedApps()
                : new LinkedHashSet<>(editing.customPackages);

        for (int i = 0; i < source.size(); i++) {
            InstalledAppHelper.AppEntry e = source.get(i);
            labels[i] = e.label + (e.installed ? "" : "（未安装）");
            checked[i] = current.contains(e.packageName);
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle("选择该计划关闭的应用")
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setNeutralButton("跟随全局目标", (d, w) -> {
                    editing.useGlobalApps = true;
                    editing.customPackages.clear();
                    onUpdated.run();
                })
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    editing.useGlobalApps = false;
                    editing.customPackages.clear();
                    for (int i = 0; i < source.size(); i++) {
                        if (checked[i]) {
                            editing.customPackages.add(source.get(i).packageName);
                        }
                    }
                    onUpdated.run();
                })
                .show();
    }

    private void setupAppsPage() {
        RecyclerView rv = findViewById(R.id.rv_apps);
        rv.setLayoutManager(new LinearLayoutManager(this));
        appListAdapter = new AppListAdapter(new AppListAdapter.Listener() {
            @Override
            public void onToggleApp(InstalledAppHelper.AppEntry entry, boolean selected) {
                prefs.setAppSelected(entry.packageName, selected);
                updateAppsCountLabel();
                refreshTimerUi();
            }

            @Override
            public void onLongPressApp(InstalledAppHelper.AppEntry entry) {
                if (!entry.custom) {
                    return;
                }
                new MaterialAlertDialogBuilder(MainActivity.this)
                        .setTitle("移除手动添加的包名")
                        .setMessage("确认移除 " + entry.packageName + " ？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("移除", (d, w) -> {
                            prefs.removeCustomApp(entry.packageName);
                            loadInstalledAppsAsync();
                            refreshTimerUi();
                        })
                        .show();
            }
        });
        rv.setAdapter(appListAdapter);

        etAppSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                applyAppFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        findViewById(R.id.chip_select_short_video).setOnClickListener(v -> {
            Set<String> selected = prefs.getSelectedApps();
            int added = 0;
            for (String pkg : PresetApps.recommendedPackages()) {
                if (InstalledAppHelper.isAppInstalled(this, pkg) && selected.add(pkg)) {
                    added++;
                }
            }
            prefs.setSelectedApps(selected);
            applyAppFilter();
            refreshTimerUi();
            Toast.makeText(this, added > 0 ? ("已追加 " + added + " 个已装常用视频/直播应用") : "已装常用应用已在列表中", Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.chip_select_video_live).setOnClickListener(v -> {
            Set<String> selected = prefs.getSelectedApps();
            int added = 0;
            for (String pkg : PresetApps.videoAndLivePackages()) {
                if (InstalledAppHelper.isAppInstalled(this, pkg) && selected.add(pkg)) {
                    added++;
                }
            }
            prefs.setSelectedApps(selected);
            applyAppFilter();
            refreshTimerUi();
            Toast.makeText(this, added > 0 ? ("已追加 " + added + " 个已装视频/直播应用") : "未发现更多已装视频/直播预设", Toast.LENGTH_SHORT).show();
        });

        chipFilterSelected.setOnCheckedChangeListener((buttonView, isChecked) -> {
            onlyShowSelected = isChecked;
            applyAppFilter();
        });

        findViewById(R.id.chip_add_package).setOnClickListener(v -> showAddPackageDialog());

        findViewById(R.id.tv_clear_selected_apps).setOnClickListener(v -> {
            prefs.setSelectedApps(new LinkedHashSet<>());
            applyAppFilter();
            refreshTimerUi();
        });
    }

    private void showAddPackageDialog() {
        EditText input = new EditText(this);
        input.setHint("例如 com.ss.android.ugc.aweme");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = Math.round(getResources().getDisplayMetrics().density * 20);
        input.setPadding(pad, pad / 2, pad, pad / 2);

        new MaterialAlertDialogBuilder(this)
                .setTitle("手动添加应用包名")
                .setMessage("适合双开/分身或未出现在桌面的应用。长按已添加项可移除。")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("添加", (d, w) -> {
                    String pkg = input.getText() == null ? "" : input.getText().toString().trim();
                    if (!PresetApps.isValidPackageName(pkg)) {
                        Toast.makeText(this, "包名格式不正确，例如 com.example.app", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (pkg.equals(getPackageName())) {
                        Toast.makeText(this, "不能添加息屏管家自身", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    prefs.addCustomApp(pkg);
                    loadInstalledAppsAsync();
                    refreshTimerUi();
                    Toast.makeText(this, "已添加并勾选：" + pkg, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void loadInstalledAppsAsync() {
        Set<String> selected = prefs.getSelectedApps();
        Set<String> custom = prefs.getCustomApps();
        appLoader.execute(() -> {
            List<InstalledAppHelper.AppEntry> loaded = InstalledAppHelper.loadAllApps(this, selected, custom);
            uiHandler.post(() -> {
                allLoadedApps = loaded;
                applyAppFilter();
            });
        });
    }

    private void applyAppFilter() {
        Set<String> selected = prefs.getSelectedApps();
        List<InstalledAppHelper.AppEntry> filtered = new ArrayList<>();
        for (InstalledAppHelper.AppEntry entry : allLoadedApps) {
            if (onlyShowSelected && !selected.contains(entry.packageName)) {
                continue;
            }
            if (!searchQuery.isEmpty()) {
                String labelLow = entry.label.toLowerCase(Locale.ROOT);
                String pkgLow = entry.packageName.toLowerCase(Locale.ROOT);
                if (!labelLow.contains(searchQuery) && !pkgLow.contains(searchQuery)) {
                    continue;
                }
            }
            filtered.add(entry);
        }
        appListAdapter.submitList(filtered, selected);
        updateAppsCountLabel();
    }

    private void updateAppsCountLabel() {
        tvAppsCount.setText("已勾选 " + prefs.getSelectedApps().size() + " 个应用 · 长按自定义包名可移除");
    }

    private void setupSettingsPage() {
        tvOemCardTitle.setText(PermissionHelper.isXiaomiDevice()
                ? "小米澎湃 OS 4 专项保活直达"
                : "国产系统保活直达（已适配澎湃 OS 4）");

        findViewById(R.id.btn_guide_permissions).setOnClickListener(v -> showPermissionGuideDialog());
        findViewById(R.id.btn_miui_power).setOnClickListener(v -> PermissionHelper.openXiaomiPowerKeeper(this));
        findViewById(R.id.btn_miui_perm).setOnClickListener(v -> PermissionHelper.openXiaomiPermEditor(this));
        findViewById(R.id.btn_miui_autostart).setOnClickListener(v -> PermissionHelper.openOemAutostartSettings(this));

        swOverlayPill.setChecked(prefs.isOverlayPillEnabled());
        swOverlayPill.setOnCheckedChangeListener((btn, checked) -> {
            prefs.setOverlayPillEnabled(checked);
            if (checked && !PermissionHelper.canDrawOverlays(this)) {
                PermissionHelper.openOverlaySettings(this);
            }
            refreshTimerUi();
        });

        swPopupReminder.setChecked(prefs.isPopupReminderEnabled());
        swPopupReminder.setOnCheckedChangeListener((btn, checked) -> {
            prefs.setPopupReminderEnabled(checked);
            AlarmScheduler.rescheduleAll(this);
            refreshTimerUi();
        });

        findViewById(R.id.btn_add_milestone).setOnClickListener(v -> showAddMilestoneDialog());
        findViewById(R.id.btn_settings_preview_overlay).setOnClickListener(v -> previewOverlayPopup());
        findViewById(R.id.btn_pre_warn_setting).setOnClickListener(v -> showPreWarnDialog());

        swPauseMedia.setChecked(prefs.isPauseMedia());
        swPauseMedia.setOnCheckedChangeListener((btn, checked) -> prefs.setPauseMedia(checked));
        swForceStop.setChecked(prefs.isForceStopApps());
        swForceStop.setOnCheckedChangeListener((btn, checked) -> prefs.setForceStopApps(checked));
        swOnlyRecent.setChecked(prefs.isOnlyRecentApps());
        swOnlyRecent.setOnCheckedChangeListener((btn, checked) -> {
            prefs.setOnlyRecentApps(checked);
            if (checked && !PermissionHelper.hasUsageStatsAccess(this)) {
                PermissionHelper.openUsageAccessSettings(this);
            }
        });
        swGoHome.setChecked(prefs.isGoHome());
        swGoHome.setOnCheckedChangeListener((btn, checked) -> prefs.setGoHome(checked));
        swLockScreen.setChecked(prefs.isLockScreen());
        swLockScreen.setOnCheckedChangeListener((btn, checked) -> prefs.setLockScreen(checked));

        findViewById(R.id.tv_clear_logs).setOnClickListener(v -> {
            prefs.clearLogs();
            refreshLogsUi();
        });
    }

    private void refreshPermissionsUi() {
        containerPermissions.removeAllViews();
        addPermRow("无障碍服务（核心）",
                "自动强行停止目标应用并执行保留指纹/面容解锁的锁屏。侧载变灰时先去应用信息允许受限制的设置。",
                PermissionHelper.isAccessibilityEnabled(this),
                () -> PermissionHelper.openAccessibilitySettings(this));

        addPermRow("悬浮窗权限（核心）",
                "显示在其他应用上层，用于在刷视频/直播时弹窗提醒剩余时间与常驻小胶囊。",
                PermissionHelper.canDrawOverlays(this),
                () -> PermissionHelper.openOverlaySettings(this));

        addPermRow("后台电源无限制 ①（Doze 白名单）",
                "必须先加入白名单，再去澎湃 OS 省电策略设为「无限制」，避免被系统自动撤回。",
                PermissionHelper.isIgnoringBatteryOptimizations(this),
                () -> PermissionHelper.openBatteryOptimizationSettings(this));

        addPermRow("闹钟与提醒权限（核心）",
                "确保倒计时与定时计划在息屏休眠下也能准点触发。",
                PermissionHelper.canScheduleExactAlarms(this),
                () -> PermissionHelper.openExactAlarmSettings(this));

        addPermRow("通知权限（核心）",
                "显示倒计时通知及「+5 分钟 / 取消」操作按钮，无悬浮窗时作兜底提醒。",
                PermissionHelper.areNotificationsEnabled(this),
                this::requestNotificationPermission);

        addPermRow("使用情况访问（可选）",
                "开启后可勾选「仅检查近 12 小时用过的应用」，大幅加快多软件关闭速度。",
                PermissionHelper.hasUsageStatsAccess(this),
                () -> PermissionHelper.openUsageAccessSettings(this));

        addPermRow("设备管理器（可选备用）",
                "仅申请锁屏权限，供 Android 8.x 或未开启无障碍时兜底锁屏。",
                PermissionHelper.isDeviceAdminActive(this),
                () -> PermissionHelper.requestDeviceAdmin(this));
    }

    private void addPermRow(String title, String desc, boolean granted, Runnable action) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_permission, containerPermissions, false);
        TextView tvTitle = row.findViewById(R.id.tv_perm_title);
        TextView tvStatus = row.findViewById(R.id.tv_perm_status);
        TextView tvDesc = row.findViewById(R.id.tv_perm_desc);
        MaterialButton btn = row.findViewById(R.id.btn_perm_action);

        tvTitle.setText(title);
        tvDesc.setText(desc);
        if (granted) {
            tvStatus.setText("已开启");
            tvStatus.setBackgroundResource(R.drawable.bg_status_ok);
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.sg_success));
            btn.setText("查看");
        } else {
            tvStatus.setText("未开启");
            tvStatus.setBackgroundResource(R.drawable.bg_status_warn);
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.sg_warning));
            btn.setText("去开启");
        }
        btn.setOnClickListener(v -> action.run());
        containerPermissions.addView(row);
    }

    private void refreshMilestonesUi() {
        chipGroupMilestones.removeAllViews();
        List<Integer> milestones = prefs.getReminderMilestones();
        for (int sec : milestones) {
            Chip chip = new Chip(this);
            chip.setText("剩 " + ReminderConfig.formatMilestoneLabel(sec));
            chip.setCloseIconVisible(true);
            chip.setOnCloseIconClickListener(v -> updateMilestones(ReminderConfig.removeMilestone(milestones, sec)));
            chipGroupMilestones.addView(chip);
        }
        int preWarn = prefs.getPreWarnSeconds();
        btnPreWarnSetting.setText(preWarn > 0 ? (preWarn + " 秒") : "已关闭");
    }

    private void updateMilestones(List<Integer> next) {
        // Cancel existing reminder alarms before overwriting the milestone list
        List<ScheduleRule> rules = prefs.getSchedules();
        for (ScheduleRule r : rules) {
            AlarmScheduler.cancelRule(this, r.id);
        }
        prefs.setReminderMilestones(next);
        AlarmScheduler.rescheduleAll(this);
        refreshMilestonesUi();
        refreshTimerUi();
    }

    private void showAddMilestoneDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        int pad = Math.round(getResources().getDisplayMetrics().density * 20);
        box.setPadding(pad, pad / 2, pad, pad / 2);

        NumberPicker npMin = new NumberPicker(this);
        npMin.setMinValue(0);
        npMin.setMaxValue(180);
        npMin.setValue(3);
        npMin.setFormatter(val -> val + " 分");

        NumberPicker npSec = new NumberPicker(this);
        npSec.setMinValue(0);
        npSec.setMaxValue(59);
        npSec.setValue(0);
        npSec.setFormatter(val -> val + " 秒");

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        box.addView(npMin, lp);
        box.addView(npSec, lp);

        new MaterialAlertDialogBuilder(this)
                .setTitle("添加剩余时间提醒节点")
                .setMessage("例如设为 3 分 0 秒，则在到期前剩 3 分钟时弹出悬浮窗提醒。")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("添加", (d, w) -> {
                    int totalSec = npMin.getValue() * 60 + npSec.getValue();
                    if (totalSec < ReminderConfig.MIN_MILESTONE_SECONDS) {
                        Toast.makeText(this, "请至少设置 5 秒", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    updateMilestones(ReminderConfig.addMilestone(prefs.getReminderMilestones(), totalSec));
                    Toast.makeText(this, "已添加提醒：" + ReminderConfig.formatMilestoneLabel(totalSec), Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void showPreWarnDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(prefs.getPreWarnSeconds()));
        input.setHint("0 表示关闭，最大 300 秒");
        int pad = Math.round(getResources().getDisplayMetrics().density * 20);
        input.setPadding(pad, pad / 2, pad, pad / 2);

        new MaterialAlertDialogBuilder(this)
                .setTitle("锁屏前最终弹窗倒计时（秒）")
                .setMessage("到期时先弹出持续倒计时的悬浮卡片，方便临时点「+5 分钟」或「取消」。设 0 可直接执行。")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    int sec = 10;
                    try {
                        sec = Integer.parseInt(input.getText().toString().trim());
                    } catch (Exception ignored) {
                    }
                    prefs.setPreWarnSeconds(sec);
                    refreshMilestonesUi();
                    refreshTimerUi();
                })
                .show();
    }

    private void refreshLogsUi() {
        containerLogs.removeAllViews();
        List<ExecutionRecord> logs = prefs.getLogs();
        if (logs.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("暂无执行记录。可回到首页点「试运行（5 秒）」验证关闭与锁屏效果。");
            empty.setTextColor(ContextCompat.getColor(this, R.color.sg_text_muted));
            empty.setTextSize(12f);
            containerLogs.addView(empty);
            return;
        }
        int limit = Math.min(logs.size(), 15);
        for (int i = 0; i < limit; i++) {
            ExecutionRecord r = logs.get(i);
            View row = LayoutInflater.from(this).inflate(R.layout.item_log, containerLogs, false);
            TextView tvTime = row.findViewById(R.id.tv_log_time);
            TextView tvLock = row.findViewById(R.id.tv_log_lock);
            TextView tvDetail = row.findViewById(R.id.tv_log_detail);
            tvTime.setText(logTimeFmt.format(new Date(r.timestampMillis)) + " · " + r.triggerSource);
            tvLock.setText(r.lockResult);
            String stats = "目标 " + r.targetCount + " 个 · 强行停止 " + r.forceStoppedCount + " · 原已停止 " + r.alreadyStoppedCount;
            tvDetail.setText(r.detail.isEmpty() ? stats : (stats + "\n" + r.detail));
            containerLogs.addView(row);
        }
    }
}
