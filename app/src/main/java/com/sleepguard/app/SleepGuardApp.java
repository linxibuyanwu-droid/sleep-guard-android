package com.sleepguard.app;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;

import com.sleepguard.app.util.CrashLogger;

public class SleepGuardApp extends Application {

    public static final String CHANNEL_TIMER = "sleepguard_timer";
    public static final String CHANNEL_RESULT = "sleepguard_result";

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLogger.install(this);
        try {
            createNotificationChannels();
        } catch (Throwable t) {
            CrashLogger.recordNonFatal(this, "createNotificationChannels", t);
        }
    }

    private void createNotificationChannels() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        NotificationChannel timerChannel = new NotificationChannel(
                CHANNEL_TIMER,
                "倒计时与执行提醒",
                NotificationManager.IMPORTANCE_HIGH
        );
        timerChannel.setDescription("在即将关闭应用并锁屏前显示倒计时及取消/延时操作按钮");
        timerChannel.enableVibration(true);
        timerChannel.setSound(null, null);

        NotificationChannel resultChannel = new NotificationChannel(
                CHANNEL_RESULT,
                "执行结果记录",
                NotificationManager.IMPORTANCE_DEFAULT
        );
        resultChannel.setDescription("每次自动关闭应用与锁屏完成后的简短结果通知");
        resultChannel.setSound(null, null);

        nm.createNotificationChannel(timerChannel);
        nm.createNotificationChannel(resultChannel);
    }
}
