package com.sleepguard.app.core;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Persisted summary record for a single execution run.
 */
public final class ExecutionRecord {

    public final long timestampMillis;
    public final String triggerSource;
    public final int targetCount;
    public final int forceStoppedCount;
    public final int alreadyStoppedCount;
    public final int fallbackKilledCount;
    public final String lockResult;
    public final String detail;

    public ExecutionRecord(
            long timestampMillis,
            String triggerSource,
            int targetCount,
            int forceStoppedCount,
            int alreadyStoppedCount,
            int fallbackKilledCount,
            String lockResult,
            String detail
    ) {
        this.timestampMillis = timestampMillis;
        this.triggerSource = triggerSource;
        this.targetCount = targetCount;
        this.forceStoppedCount = forceStoppedCount;
        this.alreadyStoppedCount = alreadyStoppedCount;
        this.fallbackKilledCount = fallbackKilledCount;
        this.lockResult = lockResult;
        this.detail = detail;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("ts", timestampMillis);
        o.put("src", triggerSource);
        o.put("targets", targetCount);
        o.put("stopped", forceStoppedCount);
        o.put("already", alreadyStoppedCount);
        o.put("killed", fallbackKilledCount);
        o.put("lock", lockResult);
        o.put("detail", detail);
        return o;
    }

    public static ExecutionRecord fromJson(JSONObject o) {
        return new ExecutionRecord(
                o.optLong("ts", 0L),
                o.optString("src", "定时任务"),
                o.optInt("targets", 0),
                o.optInt("stopped", 0),
                o.optInt("already", 0),
                o.optInt("killed", 0),
                o.optString("lock", "未知"),
                o.optString("detail", "")
        );
    }
}
