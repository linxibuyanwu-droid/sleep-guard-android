package com.sleepguard.app.service;

import android.accessibilityservice.AccessibilityService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import com.sleepguard.app.core.ForceStopNodeMatcher;

import java.util.ArrayList;
import java.util.List;

/**
 * AccessibilityService used strictly for:
 * 1) Clicking "Force stop" + confirm inside Android App Info screens during an active timer task;
 * 2) Returning home (GLOBAL_ACTION_HOME) and locking screen (GLOBAL_ACTION_LOCK_SCREEN, API 28+).
 *
 * Completely idle when no scheduled/countdown task is actively running.
 */
public class SleepGuardAccessibilityService extends AccessibilityService {

    private static volatile SleepGuardAccessibilityService instance;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable inspectRunnable = this::inspectActiveWindows;

    public static SleepGuardAccessibilityService getInstance() {
        return instance;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (instance == this) {
            instance = null;
        }
        ForceStopCoordinator.get().cancelSession();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        // No continuous speech or overlay state to clean up.
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        try {
            if (!ForceStopCoordinator.get().isActive()) {
                return;
            }
            inspectActiveWindows();
        } catch (Throwable ignored) {
        }
    }

    public void scheduleInspectBurst() {
        try {
            mainHandler.removeCallbacks(inspectRunnable);
            long[] delays = {250L, 650L, 1200L, 1900L, 2700L, 3500L};
            for (long d : delays) {
                mainHandler.postDelayed(() -> {
                    try {
                        inspectActiveWindows();
                    } catch (Throwable ignored) {
                    }
                }, d);
            }
        } catch (Throwable ignored) {
        }
    }

    public boolean performHome() {
        try {
            return performGlobalAction(GLOBAL_ACTION_HOME);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean performLockScreen() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void inspectActiveWindows() {
        ForceStopCoordinator coordinator = ForceStopCoordinator.get();
        if (!coordinator.isActive() || coordinator.isSessionCancelled()) {
            return;
        }

        ForceStopCoordinator.State state = coordinator.getState();
        String targetPkg = coordinator.getTargetPackage();
        String selfPkg = getPackageName();
        if (targetPkg == null) {
            return;
        }

        if (state == ForceStopCoordinator.State.WAIT_SETTLE) {
            if (coordinator.getMillisSinceLastClick() >= 260L) {
                coordinator.finishCurrent(ForceStopCoordinator.Result.FORCE_STOPPED);
            }
            return;
        }

        List<AccessibilityNodeInfo> roots = collectCandidateRoots();
        if (roots.isEmpty()) {
            return;
        }

        for (AccessibilityNodeInfo root : roots) {
            CharSequence pkgCs = root.getPackageName();
            String windowPkg = pkgCs == null ? "" : pkgCs.toString();
            boolean allowDialogPkg = state == ForceStopCoordinator.State.WAIT_CONFIRM && "android".equals(windowPkg);
            if (!allowDialogPkg && !ForceStopNodeMatcher.shouldConsiderWindow(windowPkg, targetPkg, selfPkg)) {
                continue;
            }

            if (state == ForceStopCoordinator.State.WAIT_APP_INFO) {
                handleAppInfoRoot(root, coordinator);
                if (!coordinator.isActive() || coordinator.getState() != ForceStopCoordinator.State.WAIT_APP_INFO) {
                    return;
                }
            } else if (state == ForceStopCoordinator.State.WAIT_CONFIRM) {
                if (handleConfirmRoot(root, coordinator)) {
                    return;
                }
            }
        }
    }

    private void handleAppInfoRoot(AccessibilityNodeInfo root, ForceStopCoordinator coordinator) {
        NodeMatch match = findForceStopNode(root);
        if (match == null) {
            return;
        }
        if (!match.enabled) {
            // Avoid premature short-circuit before page finishes populating; wait briefly if just opened.
            if (coordinator.getStateElapsedMillis() >= 450L) {
                coordinator.finishCurrent(ForceStopCoordinator.Result.ALREADY_STOPPED);
            }
            return;
        }
        if (clickNodeOrParent(match.node)) {
            coordinator.markStopButtonClicked();
            scheduleInspectBurst();
        }
    }

    private boolean handleConfirmRoot(AccessibilityNodeInfo root, ForceStopCoordinator coordinator) {
        if (coordinator.getMillisSinceLastClick() < 150L) {
            return false;
        }
        boolean hasCancelButton = treeContainsCancelButton(root);

        // First priority: standard positive dialog button ID (e.g. android:id/button1)
        List<AccessibilityNodeInfo> allNodes = new ArrayList<>();
        flattenNodes(root, allNodes, 250);

        for (AccessibilityNodeInfo node : allNodes) {
            String viewId = node.getViewIdResourceName();
            if (!ForceStopNodeMatcher.isPositiveButtonViewId(viewId)) {
                continue;
            }
            String text = extractText(node);
            if (ForceStopNodeMatcher.isCancelOrDangerousLabel(text)) {
                continue;
            }
            if (node.isEnabled() && clickNodeOrParent(node)) {
                coordinator.markConfirmButtonClicked();
                mainHandler.postDelayed(inspectRunnable, 300L);
                return true;
            }
        }

        // Second priority: localized confirm label inside a confirmation dialog
        for (AccessibilityNodeInfo node : allNodes) {
            String text = extractText(node);
            if (!ForceStopNodeMatcher.isConfirmLabel(text)) {
                continue;
            }
            // Prevent clicking the App Info page's own Force Stop button a second time:
            // require either a distinct confirm word ("确定/确认/OK") or presence of a Cancel button.
            boolean isSameAsForceStop = ForceStopNodeMatcher.isForceStopLabel(text);
            if (isSameAsForceStop && !hasCancelButton) {
                continue;
            }
            if (isEffectivelyEnabled(node) && clickNodeOrParent(node)) {
                coordinator.markConfirmButtonClicked();
                mainHandler.postDelayed(inspectRunnable, 300L);
                return true;
            }
        }

        return false;
    }

    private NodeMatch findForceStopNode(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> allNodes = new ArrayList<>();
        flattenNodes(root, allNodes, 300);

        // Priority 1: explicit text / contentDescription match
        for (AccessibilityNodeInfo node : allNodes) {
            String label = extractText(node);
            if (ForceStopNodeMatcher.isForceStopLabel(label)) {
                return new NodeMatch(node, isEffectivelyEnabled(node));
            }
        }

        // Priority 2: explicit force-stop resource viewId
        for (AccessibilityNodeInfo node : allNodes) {
            String viewId = node.getViewIdResourceName();
            if (ForceStopNodeMatcher.isForceStopButtonViewId(viewId)) {
                String label = extractText(node);
                if (!ForceStopNodeMatcher.isCancelOrDangerousLabel(label)) {
                    return new NodeMatch(node, isEffectivelyEnabled(node));
                }
            }
        }
        return null;
    }

    private boolean treeContainsCancelButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> allNodes = new ArrayList<>();
        flattenNodes(root, allNodes, 250);
        for (AccessibilityNodeInfo node : allNodes) {
            String text = ForceStopNodeMatcher.normalize(extractText(node));
            if (text.equals("取消") || text.equals("cancel") || text.equals("否")) {
                return true;
            }
        }
        return false;
    }

    private List<AccessibilityNodeInfo> collectCandidateRoots() {
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        try {
            AccessibilityNodeInfo active = getRootInActiveWindow();
            if (active != null) {
                roots.add(active);
            }
        } catch (Throwable ignored) {
        }
        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo win : windows) {
                    if (win == null) {
                        continue;
                    }
                    try {
                        AccessibilityNodeInfo r = win.getRoot();
                        if (r != null && !containsSameRoot(roots, r)) {
                            roots.add(r);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return roots;
    }

    private boolean containsSameRoot(List<AccessibilityNodeInfo> list, AccessibilityNodeInfo candidate) {
        for (AccessibilityNodeInfo item : list) {
            try {
                if (item.equals(candidate)) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private void flattenNodes(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> out, int limit) {
        if (node == null || out.size() >= limit) {
            return;
        }
        out.add(node);
        try {
            int childCount = node.getChildCount();
            for (int i = 0; i < childCount && out.size() < limit; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    flattenNodes(child, out, limit);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private String extractText(AccessibilityNodeInfo node) {
        try {
            CharSequence t = node.getText();
            if (t != null && t.length() > 0) {
                return t.toString();
            }
            CharSequence d = node.getContentDescription();
            return d != null ? d.toString() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private boolean isEffectivelyEnabled(AccessibilityNodeInfo node) {
        try {
            AccessibilityNodeInfo current = node;
            for (int depth = 0; depth < 3 && current != null; depth++) {
                if (!current.isEnabled()) {
                    return false;
                }
                if (current.isClickable()) {
                    return true;
                }
                current = current.getParent();
            }
            return node.isEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean clickNodeOrParent(AccessibilityNodeInfo node) {
        try {
            AccessibilityNodeInfo current = node;
            for (int depth = 0; depth < 4 && current != null; depth++) {
                if (current.isClickable() && current.isEnabled()) {
                    if (current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return true;
                    }
                }
                current = current.getParent();
            }
            return node.isEnabled() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static final class NodeMatch {
        final AccessibilityNodeInfo node;
        final boolean enabled;

        NodeMatch(AccessibilityNodeInfo node, boolean enabled) {
            this.node = node;
            this.enabled = enabled;
        }
    }
}
