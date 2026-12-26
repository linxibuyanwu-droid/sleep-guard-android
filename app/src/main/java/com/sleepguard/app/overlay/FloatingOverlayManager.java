package com.sleepguard.app.overlay;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.sleepguard.app.core.ScheduleCalculator;
import com.sleepguard.app.data.SleepGuardPrefs;

/**
 * Thread-safe WindowManager overlay controller providing:
 * 1) A compact, draggable edge-snapping floating countdown pill;
 * 2) A prominent floating reminder popup card with live remaining time and instant actions.
 *
 * Always dismissed immediately before Accessibility opens Settings to force-stop target apps.
 */
public final class FloatingOverlayManager {

    public interface PopupActionListener {
        void onExtend5Min();

        void onRunNow();

        void onCancelTimer();

        void onDismissPopup();
    }

    private static final FloatingOverlayManager INSTANCE = new FloatingOverlayManager();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private View pillView;
    private TextView pillTimeText;
    private View pillDot;
    private WindowManager.LayoutParams pillParams;

    private View popupView;
    private TextView popupTitleText;
    private TextView popupTimeText;
    private TextView popupSubtitleText;
    private WindowManager.LayoutParams popupParams;

    private PopupActionListener listener;

    private FloatingOverlayManager() {
    }

    public static FloatingOverlayManager get() {
        return INSTANCE;
    }

    public void setListener(PopupActionListener listener) {
        this.listener = listener;
    }

    public void showOrUpdatePill(Context context, long remainingMillis, boolean clickableToExpand) {
        Context appCtx = context.getApplicationContext();
        mainHandler.post(() -> {
            if (!Settings.canDrawOverlays(appCtx)) {
                removePillInternal(appCtx);
                return;
            }
            WindowManager wm = appCtx.getSystemService(WindowManager.class);
            if (wm == null) {
                return;
            }
            if (pillView == null) {
                createPillView(appCtx, wm, clickableToExpand);
            }
            if (pillTimeText != null) {
                pillTimeText.setText(ScheduleCalculator.formatCountdown(remainingMillis));
                if (pillDot != null) {
                    int color;
                    if (remainingMillis <= 60_000L) {
                        color = Color.parseColor("#F87171"); // red under 1m
                    } else if (remainingMillis <= 300_000L) {
                        color = Color.parseColor("#FBBF24"); // amber under 5m
                    } else {
                        color = Color.parseColor("#818CF8"); // calm indigo
                    }
                    GradientDrawable dotBg = new GradientDrawable();
                    dotBg.setShape(GradientDrawable.OVAL);
                    dotBg.setColor(color);
                    pillDot.setBackground(dotBg);
                }
            }
        });
    }

    public void hidePill(Context context) {
        Context appCtx = context.getApplicationContext();
        mainHandler.post(() -> removePillInternal(appCtx));
    }

    public void showOrUpdatePopup(
            Context context,
            String title,
            long remainingMillis,
            String subtitle,
            boolean isFinalCountdown,
            boolean showRunNow,
            boolean showCancel
    ) {
        Context appCtx = context.getApplicationContext();
        mainHandler.post(() -> {
            if (!Settings.canDrawOverlays(appCtx)) {
                removePopupInternal(appCtx);
                return;
            }
            WindowManager wm = appCtx.getSystemService(WindowManager.class);
            if (wm == null) {
                return;
            }
            if (popupView == null) {
                createPopupView(appCtx, wm, showRunNow, showCancel);
            }
            if (popupTitleText != null) {
                popupTitleText.setText(title);
            }
            if (popupTimeText != null) {
                popupTimeText.setText(ScheduleCalculator.formatCountdown(remainingMillis));
                popupTimeText.setTextColor(isFinalCountdown
                        ? Color.parseColor("#FCA5A5")
                        : Color.parseColor("#E0E7FF"));
            }
            if (popupSubtitleText != null) {
                popupSubtitleText.setText(subtitle);
            }
        });
    }

    public void updatePopupCountdownOnly(Context context, long remainingMillis, boolean isFinalCountdown) {
        mainHandler.post(() -> {
            if (popupView == null || popupTimeText == null) {
                return;
            }
            popupTimeText.setText(ScheduleCalculator.formatCountdown(remainingMillis));
            popupTimeText.setTextColor(isFinalCountdown
                    ? Color.parseColor("#FCA5A5")
                    : Color.parseColor("#E0E7FF"));
        });
    }

    public boolean isPopupShowing() {
        return popupView != null;
    }

    public void hidePopup(Context context) {
        Context appCtx = context.getApplicationContext();
        mainHandler.post(() -> removePopupInternal(appCtx));
    }

    public void dismissAll(Context context) {
        Context appCtx = context.getApplicationContext();
        mainHandler.post(() -> {
            removePopupInternal(appCtx);
            removePillInternal(appCtx);
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void createPillView(Context ctx, WindowManager wm, boolean clickableToExpand) {
        SleepGuardPrefs prefs = new SleepGuardPrefs(ctx);
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.HORIZONTAL);
        container.setGravity(Gravity.CENTER_VERTICAL);
        int padH = dp(ctx, 12);
        int padV = dp(ctx, 7);
        container.setPadding(padH, padV, padH, padV);

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 20));
        bg.setColor(Color.parseColor("#E6141B30"));
        bg.setStroke(dp(ctx, 1), Color.parseColor("#66818CF8"));
        container.setBackground(bg);
        container.setElevation(dp(ctx, 6));

        View dot = new View(ctx);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(ctx, 8), dp(ctx, 8));
        dotLp.setMarginEnd(dp(ctx, 7));
        dot.setLayoutParams(dotLp);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor("#818CF8"));
        dot.setBackground(dotBg);
        container.addView(dot);

        TextView tv = new TextView(ctx);
        tv.setTextColor(Color.parseColor("#F1F5F9"));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.getPaint().setFakeBoldText(true);
        tv.setText("00:00");
        container.addView(tv);

            int defaultX = dm.widthPixels - dp(ctx, 96);
            int defaultY = Math.max(dp(ctx, 80), dm.heightPixels / 5);
            int savedX = prefs.getOverlayX(defaultX);
            int savedY = prefs.getOverlayY(defaultY);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = Math.max(0, Math.min(savedX, Math.max(0, dm.widthPixels - dp(ctx, 80))));
        lp.y = Math.max(dp(ctx, 32), Math.min(savedY, Math.max(dp(ctx, 60), dm.heightPixels - dp(ctx, 96))));

        final int touchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        container.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX;
            private float downRawY;
            private int startX;
            private int startY;
            private boolean dragged;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (pillParams == null) {
                    return false;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        startX = pillParams.x;
                        startY = pillParams.y;
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        if (Math.hypot(dx, dy) > touchSlop) {
                            dragged = true;
                        }
                        if (dragged) {
                            int vw = Math.max(v.getWidth(), dp(ctx, 64));
                            int vh = Math.max(v.getHeight(), dp(ctx, 32));
                            pillParams.x = Math.max(0, Math.min(startX + (int) dx, Math.max(0, dm.widthPixels - vw)));
                            pillParams.y = Math.max(dp(ctx, 28), Math.min(startY + (int) dy, Math.max(dp(ctx, 28), dm.heightPixels - vh - dp(ctx, 28))));
                            try {
                                if (v.isAttachedToWindow()) {
                                    wm.updateViewLayout(v, pillParams);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (dragged) {
                            int snapMargin = dp(ctx, 8);
                            int vw = Math.max(v.getWidth(), dp(ctx, 64));
                            int center = pillParams.x + vw / 2;
                            pillParams.x = center < dm.widthPixels / 2
                                    ? snapMargin
                                    : Math.max(snapMargin, dm.widthPixels - vw - snapMargin);
                            try {
                                if (v.isAttachedToWindow()) {
                                    wm.updateViewLayout(v, pillParams);
                                }
                            } catch (Throwable ignored) {
                            }
                            prefs.saveOverlayPosition(pillParams.x, pillParams.y);
                        } else if (clickableToExpand) {
                            v.performClick();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        try {
            wm.addView(container, lp);
            pillView = container;
            pillTimeText = tv;
            pillDot = dot;
            pillParams = lp;
        } catch (Throwable ignored) {
            pillView = null;
            pillTimeText = null;
            pillDot = null;
            pillParams = null;
        }
    }

    public void setPillClickListener(Runnable onClick) {
        mainHandler.post(() -> {
            if (pillView != null) {
                pillView.setOnClickListener(v -> {
                    if (onClick != null) {
                        onClick.run();
                    }
                });
            }
        });
    }

    private void createPopupView(Context ctx, WindowManager wm, boolean showRunNow, boolean showCancel) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int cardWidth = Math.min(dm.widthPixels - dp(ctx, 36), dp(ctx, 340));

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(ctx, 20), dp(ctx, 18), dp(ctx, 20), dp(ctx, 16));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 22));
        bg.setColor(Color.parseColor("#F5121A2F"));
        bg.setStroke(dp(ctx, 1), Color.parseColor("#88818CF8"));
        card.setBackground(bg);
        card.setElevation(dp(ctx, 14));

        // Header row
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setTextColor(Color.parseColor("#F8FAFC"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, titleLp);

        TextView hideBtn = makeTextButton(ctx, "收起", "#94A3B8", "#00000000", false);
        hideBtn.setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 6), dp(ctx, 4));
        hideBtn.setOnClickListener(v -> {
            removePopupInternal(ctx);
            if (listener != null) {
                listener.onDismissPopup();
            }
        });
        header.addView(hideBtn);
        card.addView(header);

        // Big countdown
        TextView bigTime = new TextView(ctx);
        bigTime.setTextColor(Color.parseColor("#E0E7FF"));
        bigTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40);
        bigTime.getPaint().setFakeBoldText(true);
        bigTime.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        timeLp.topMargin = dp(ctx, 8);
        timeLp.bottomMargin = dp(ctx, 4);
        card.addView(bigTime, timeLp);

        // Subtitle
        TextView subtitle = new TextView(ctx);
        subtitle.setTextColor(Color.parseColor("#CBD5E1"));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        subLp.bottomMargin = dp(ctx, 16);
        card.addView(subtitle, subLp);

        // Actions row
        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);

        TextView snoozeBtn = makeTextButton(ctx, "+5 分钟", "#0B1020", "#818CF8", true);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, dp(ctx, 40), 1f);
        btnLp.setMarginEnd(dp(ctx, 8));
        snoozeBtn.setOnClickListener(v -> {
            removePopupInternal(ctx);
            if (listener != null) {
                listener.onExtend5Min();
            }
        });
        actions.addView(snoozeBtn, btnLp);

        if (showRunNow) {
            TextView runBtn = makeTextButton(ctx, "立即关闭", "#F8FAFC", "#334155", true);
            LinearLayout.LayoutParams runLp = new LinearLayout.LayoutParams(0, dp(ctx, 40), 1f);
            if (showCancel) {
                runLp.setMarginEnd(dp(ctx, 8));
            }
            runBtn.setOnClickListener(v -> {
                removePopupInternal(ctx);
                if (listener != null) {
                    listener.onRunNow();
                }
            });
            actions.addView(runBtn, runLp);
        }

        if (showCancel) {
            TextView cancelBtn = makeTextButton(ctx, "取消", "#FCA5A5", "#3A1D24", true);
            LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, dp(ctx, 40), 1f);
            cancelBtn.setOnClickListener(v -> {
                removePopupInternal(ctx);
                if (listener != null) {
                    listener.onCancelTimer();
                }
            });
            actions.addView(cancelBtn, cancelLp);
        }

        card.addView(actions);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                cardWidth,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(ctx, 96);

        try {
            wm.addView(card, lp);
            popupView = card;
            popupTitleText = title;
            popupTimeText = bigTime;
            popupSubtitleText = subtitle;
            popupParams = lp;
        } catch (Throwable ignored) {
            popupView = null;
            popupTitleText = null;
            popupTimeText = null;
            popupSubtitleText = null;
            popupParams = null;
        }
    }

    private TextView makeTextButton(Context ctx, String label, String textColor, String bgColor, boolean bold) {
        TextView btn = new TextView(ctx);
        btn.setText(label);
        btn.setTextColor(Color.parseColor(textColor));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setGravity(Gravity.CENTER);
        btn.getPaint().setFakeBoldText(bold);
        if (!"#00000000".equalsIgnoreCase(bgColor)) {
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(ctx, 12));
            d.setColor(Color.parseColor(bgColor));
            btn.setBackground(d);
        }
        return btn;
    }

    private void removePillInternal(Context ctx) {
        if (pillView == null) {
            return;
        }
        WindowManager wm = ctx.getSystemService(WindowManager.class);
        if (wm != null && pillView.isAttachedToWindow()) {
            try {
                wm.removeViewImmediate(pillView);
            } catch (Throwable ignored) {
            }
        }
        pillView = null;
        pillTimeText = null;
        pillDot = null;
        pillParams = null;
    }

    private void removePopupInternal(Context ctx) {
        if (popupView == null) {
            return;
        }
        WindowManager wm = ctx.getSystemService(WindowManager.class);
        if (wm != null && popupView.isAttachedToWindow()) {
            try {
                wm.removeViewImmediate(popupView);
            } catch (Throwable ignored) {
            }
        }
        popupView = null;
        popupTitleText = null;
        popupTimeText = null;
        popupSubtitleText = null;
        popupParams = null;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                ctx.getResources().getDisplayMetrics()
        ));
    }
}
