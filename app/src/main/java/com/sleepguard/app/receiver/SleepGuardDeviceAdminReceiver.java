package com.sleepguard.app.receiver;

import android.app.admin.DeviceAdminReceiver;

/**
 * Optional Device Admin receiver declaring only force-lock as a fallback for Android 8.x
 * or when Accessibility Service is not enabled.
 */
public class SleepGuardDeviceAdminReceiver extends DeviceAdminReceiver {
}
