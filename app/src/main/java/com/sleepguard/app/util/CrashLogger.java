package com.sleepguard.app.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.sleepguard.app.BuildConfig;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 100% local offline crash recorder capturing uncaught exception stack traces
 * so device-specific OEM crashes (e.g. HyperOS 4) can be viewed and copied in-app.
 */
public final class CrashLogger {

    private static final String PREF_NAME = "sleep_guard_crash_log";
    private static final String KEY_LATEST_CRASH = "latest_crash";
    private static final String KEY_UNREAD = "latest_crash_unread";
    private static final int MAX_LEN = 6000;

    private static volatile boolean installed = false;

    private CrashLogger() {
    }

    public static void install(Context context) {
        if (installed) {
            return;
        }
        installed = true;
        final Context appCtx = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                recordCrash(appCtx, thread, throwable);
            } catch (Throwable ignored) {
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            }
        });
    }

    public static void recordNonFatal(Context context, String tag, Throwable throwable) {
        try {
            recordCrashInternal(context.getApplicationContext(), "nonfatal:" + tag, throwable, false);
        } catch (Throwable ignored) {
        }
    }

    private static void recordCrash(Context context, Thread thread, Throwable throwable) {
        String threadName = thread == null ? "unknown" : thread.getName();
        recordCrashInternal(context, "thread:" + threadName, throwable, true);
    }

    private static void recordCrashInternal(Context context, String origin, Throwable throwable, boolean markUnread) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        if (throwable != null) {
            throwable.printStackTrace(pw);
        } else {
            pw.println("null throwable");
        }
        pw.flush();

        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        String header = "Time: " + time
                + "\nOrigin: " + origin
                + "\nApp: SleepGuard " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"
                + "\nDevice: " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nAndroid: " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")"
                + "\nFingerprint: " + Build.FINGERPRINT
                + "\n---\n";
        String body = header + sw;
        if (body.length() > MAX_LEN) {
            body = body.substring(0, MAX_LEN) + "\n...(truncated)";
        }

        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = prefs.edit().putString(KEY_LATEST_CRASH, body);
        if (markUnread) {
            editor.putBoolean(KEY_UNREAD, true);
        }
        editor.commit(); // Synchronous write before process dies
    }

    public static String getLatestCrash(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LATEST_CRASH, "");
    }

    public static boolean hasUnreadCrash(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_UNREAD, false);
    }

    public static void markRead(Context context) {
        context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_UNREAD, false)
                .apply();
    }

    public static void clear(Context context) {
        context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_LATEST_CRASH)
                .putBoolean(KEY_UNREAD, false)
                .apply();
    }
}
