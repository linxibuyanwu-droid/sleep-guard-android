package com.sleepguard.app.util;

import android.content.Context;
import android.os.Build;

import com.sleepguard.app.core.PresetApps;
import com.sleepguard.app.core.RootCommandBuilder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Executes privileged commands via {@code su} for rooted devices (Magisk / KernelSU / APatch).
 * All package names are strictly validated via {@link RootCommandBuilder}.
 */
public final class RootHelper {

    public static final long DEFAULT_CHECK_TIMEOUT_MS = 6_000L;
    public static final long DEFAULT_EXEC_TIMEOUT_MS = 8_000L;
    private static final int MAX_OUTPUT_BYTES = 16 * 1024;

    private static final String[] SU_PATHS = {
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/vendor/bin/su",
            "/system/sd/xbin/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su",
            "/data/adb/magisk/su"
    };

    private static volatile Boolean cachedGranted = null;
    private static volatile long cachedAtMs = 0L;

    public static final class CommandResult {
        public final int exitCode;
        public final String stdout;
        public final String stderr;
        public final boolean timedOut;

        public CommandResult(int exitCode, String stdout, String stderr, boolean timedOut) {
            this.exitCode = exitCode;
            this.stdout = stdout == null ? "" : stdout;
            this.stderr = stderr == null ? "" : stderr;
            this.timedOut = timedOut;
        }

        public boolean isSuccess() {
            return !timedOut && exitCode == 0;
        }
    }

    public static final class GrantSummary {
        public final boolean rootAvailable;
        public final int successCount;
        public final int totalCount;
        public final List<String> failedLabels;

        public GrantSummary(boolean rootAvailable, int successCount, int totalCount, List<String> failedLabels) {
            this.rootAvailable = rootAvailable;
            this.successCount = successCount;
            this.totalCount = totalCount;
            this.failedLabels = failedLabels;
        }
    }

    private RootHelper() {
    }

    /**
     * Lightweight, non-prompting check for common su binary paths.
     */
    public static boolean hasSuBinary() {
        for (String path : SU_PATHS) {
            try {
                File f = new File(path);
                if (f.exists()) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null && !pathEnv.isEmpty()) {
            for (String dir : pathEnv.split(":")) {
                if (dir.isEmpty()) {
                    continue;
                }
                try {
                    File f = new File(dir, "su");
                    if (f.exists()) {
                        return true;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return false;
    }

    /**
     * Returns the last cached Root authorization result without invoking {@code su}.
     */
    public static Boolean getCachedRootStatus() {
        return cachedGranted;
    }

    public static void updateCachedRootStatus(boolean granted) {
        cachedGranted = granted;
        cachedAtMs = System.currentTimeMillis();
    }

    /**
     * Checks whether Root access is granted by executing {@code su -c id}.
     * Must NOT be called on the main thread.
     */
    public static boolean isRootGranted(long timeoutMs) {
        CommandResult res = exec("id", timeoutMs);
        boolean ok = res.isSuccess() && RootCommandBuilder.isRootIdOutput(res.stdout);
        updateCachedRootStatus(ok);
        return ok;
    }

    public static boolean forceStopPackage(String packageName) {
        if (!PresetApps.isValidPackageName(packageName)) {
            return false;
        }
        CommandResult res = exec(RootCommandBuilder.forceStopCommand(packageName), DEFAULT_EXEC_TIMEOUT_MS);
        return res.isSuccess();
    }

    public static boolean goHome() {
        return exec(RootCommandBuilder.goHomeCommand(), DEFAULT_EXEC_TIMEOUT_MS).isSuccess();
    }

    public static boolean sleepScreen() {
        return exec(RootCommandBuilder.sleepScreenCommand(), DEFAULT_EXEC_TIMEOUT_MS).isSuccess();
    }

    public static boolean pauseMediaKey() {
        return exec(RootCommandBuilder.pauseMediaCommand(), DEFAULT_EXEC_TIMEOUT_MS).isSuccess();
    }

    /**
     * Uses Root to grant auxiliary permissions (Doze whitelist, overlay, exact alarm,
     * notifications, background ops) in one click. Must NOT be called on the main thread.
     */
    public static GrantSummary grantSelfPermissions(Context context) {
        if (!isRootGranted(DEFAULT_CHECK_TIMEOUT_MS)) {
            return new GrantSummary(false, 0, 0, new ArrayList<>());
        }
        String pkg = context.getPackageName();
        List<RootCommandBuilder.GrantStep> steps = RootCommandBuilder.buildSelfGrantSteps(pkg, Build.VERSION.SDK_INT);
        int ok = 0;
        List<String> failed = new ArrayList<>();
        for (RootCommandBuilder.GrantStep step : steps) {
            CommandResult res = exec(step.command, DEFAULT_EXEC_TIMEOUT_MS);
            if (res.isSuccess()) {
                ok++;
            } else {
                failed.add(step.label);
            }
        }
        return new GrantSummary(true, ok, steps.size(), failed);
    }

    public static CommandResult exec(String command, long timeoutMs) {
        if (command == null || command.trim().isEmpty()) {
            return new CommandResult(-1, "", "Empty command", false);
        }
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", command).start();
            try {
                process.getOutputStream().close();
            } catch (Throwable ignored) {
            }
            StreamCollector out = new StreamCollector(process.getInputStream());
            StreamCollector err = new StreamCollector(process.getErrorStream());
            Thread outThread = new Thread(out, "SG-RootOut");
            Thread errThread = new Thread(err, "SG-RootErr");
            outThread.setDaemon(true);
            errThread.setDaemon(true);
            outThread.start();
            errThread.start();

            boolean finished = process.waitFor(Math.max(1000L, timeoutMs), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new CommandResult(-1, out.text(), "Timed out", true);
            }
            outThread.join(500L);
            errThread.join(500L);
            return new CommandResult(process.exitValue(), out.text(), err.text(), false);
        } catch (Throwable t) {
            if (process != null) {
                try {
                    process.destroyForcibly();
                } catch (Throwable ignored) {
                }
            }
            return new CommandResult(-1, "", t.getMessage(), false);
        }
    }

    private static final class StreamCollector implements Runnable {
        private final InputStream in;
        private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

        StreamCollector(InputStream in) {
            this.in = in;
        }

        @Override
        public void run() {
            byte[] chunk = new byte[1024];
            try {
                int n;
                while ((n = in.read(chunk)) != -1) {
                    int remaining = MAX_OUTPUT_BYTES - buf.size();
                    if (remaining > 0) {
                        buf.write(chunk, 0, Math.min(n, remaining));
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }

        String text() {
            try {
                return buf.toString(StandardCharsets.UTF_8.name());
            } catch (Throwable ignored) {
                return "";
            }
        }
    }
}
