package com.sleepguard.app.service;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Coordinates sequential force-stop automation between CloseTaskService and
 * SleepGuardAccessibilityService using a strict, timeout-bounded state machine.
 */
public final class ForceStopCoordinator {

    public enum State {
        IDLE,
        WAIT_APP_INFO,
        WAIT_CONFIRM,
        WAIT_SETTLE
    }

    public enum Result {
        FORCE_STOPPED,
        ALREADY_STOPPED,
        TIMEOUT,
        CANCELLED,
        NO_SERVICE
    }

    private static final ForceStopCoordinator INSTANCE = new ForceStopCoordinator();

    private final Object lock = new Object();
    private volatile State state = State.IDLE;
    private volatile String targetPackage = null;
    private volatile String targetLabel = null;
    private volatile long stateEnteredAt = 0L;
    private volatile long lastClickAt = 0L;
    private volatile Result pendingResult = null;
    private CountDownLatch latch = null;
    private volatile boolean sessionCancelled = false;

    private ForceStopCoordinator() {
    }

    public static ForceStopCoordinator get() {
        return INSTANCE;
    }

    public void resetSession() {
        synchronized (lock) {
            sessionCancelled = false;
            clearActiveLocked();
        }
    }

    public void cancelSession() {
        synchronized (lock) {
            sessionCancelled = true;
            if (latch != null) {
                pendingResult = Result.CANCELLED;
                latch.countDown();
            }
            clearActiveLocked();
        }
    }

    public boolean isSessionCancelled() {
        return sessionCancelled;
    }

    public boolean isActive() {
        return state != State.IDLE;
    }

    public State getState() {
        return state;
    }

    public String getTargetPackage() {
        return targetPackage;
    }

    public String getTargetLabel() {
        return targetLabel;
    }

    public long getStateElapsedMillis() {
        return Math.max(0L, System.currentTimeMillis() - stateEnteredAt);
    }

    public long getMillisSinceLastClick() {
        return Math.max(0L, System.currentTimeMillis() - lastClickAt);
    }

    public void beginApp(String packageName, String label) {
        synchronized (lock) {
            this.targetPackage = packageName;
            this.targetLabel = label;
            this.pendingResult = null;
            this.latch = new CountDownLatch(1);
            this.state = State.WAIT_APP_INFO;
            this.stateEnteredAt = System.currentTimeMillis();
            this.lastClickAt = 0L;
        }
    }

    public void markStopButtonClicked() {
        synchronized (lock) {
            if (state == State.WAIT_APP_INFO) {
                state = State.WAIT_CONFIRM;
                stateEnteredAt = System.currentTimeMillis();
                lastClickAt = stateEnteredAt;
            }
        }
    }

    public void markConfirmButtonClicked() {
        synchronized (lock) {
            if (state == State.WAIT_CONFIRM) {
                state = State.WAIT_SETTLE;
                stateEnteredAt = System.currentTimeMillis();
                lastClickAt = stateEnteredAt;
            }
        }
    }

    public void finishCurrent(Result result) {
        synchronized (lock) {
            if (state == State.IDLE) {
                return;
            }
            pendingResult = result;
            state = State.IDLE;
            targetPackage = null;
            targetLabel = null;
            if (latch != null) {
                latch.countDown();
            }
        }
    }

    public Result awaitCurrent(long timeoutMillis) {
        CountDownLatch currentLatch;
        synchronized (lock) {
            if (sessionCancelled) {
                clearActiveLocked();
                return Result.CANCELLED;
            }
            currentLatch = this.latch;
        }
        if (currentLatch == null) {
            return Result.TIMEOUT;
        }
        try {
            boolean done = currentLatch.await(timeoutMillis, TimeUnit.MILLISECONDS);
            synchronized (lock) {
                Result res;
                if (sessionCancelled) {
                    res = Result.CANCELLED;
                } else if (done && pendingResult != null) {
                    res = pendingResult;
                } else if (state == State.WAIT_SETTLE) {
                    // Confirm was already clicked; treat elapsed settle as success.
                    res = Result.FORCE_STOPPED;
                } else {
                    res = Result.TIMEOUT;
                }
                clearActiveLocked();
                return res;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            synchronized (lock) {
                clearActiveLocked();
            }
            return Result.CANCELLED;
        }
    }

    private void clearActiveLocked() {
        state = State.IDLE;
        targetPackage = null;
        targetLabel = null;
        pendingResult = null;
        latch = null;
    }
}
