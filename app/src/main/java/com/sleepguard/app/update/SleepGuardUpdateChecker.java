package com.sleepguard.app.update;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.sleepguard.app.BuildConfig;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * In-app update checker and verified APK installer aligned with NikonFlow Android's
 * AppUpdateChecker logic:
 * - Static latest.json primary (+ gh-proxy.org mirror + GitHub Releases API fallback)
 * - 6h silent cooldown, strict semantic version comparison, ignore/prompt-once tracking
 * - Mirror selector with automatic fallback across NikonFlow's 7 trusted routes
 * - Size + SHA-256 + packageName + versionCode + signer certificate verification
 * - FileProvider + REQUEST_INSTALL_PACKAGES guided installation
 */
public final class SleepGuardUpdateChecker {

    public static final String PRIMARY_MANIFEST_URL = "https://linxibuyanwu-droid.github.io/sleepguard/latest.json";
    public static final String GITHUB_LATEST_API_URL = "https://api.github.com/repos/linxibuyanwu-droid/sleep-guard-android/releases/latest";
    public static final String DOWNLOAD_PORTAL_URL = "https://linxibuyanwu-droid.github.io/sleepguard/";
    public static final String REPO_NAME = "sleep-guard-android";
    public static final long COOLDOWN_MS = 6L * 60L * 60L * 1000L;
    public static final int CONNECT_TIMEOUT_MS = 5_000;
    public static final int READ_TIMEOUT_MS = 30_000;
    public static final long MAX_APK_BYTES = 60L * 1024L * 1024L;
    private static final int MAX_MANIFEST_BYTES = 512 * 1024;
    private static final int MAX_REDIRECTS = 5;

    private static final String PREFS = "sleepguard_update_checker_v1";
    private static final String KEY_LAST_CHECKED_MS = "last_checked_ms";
    private static final String KEY_LAST_PROMPTED_TAG = "last_prompted_tag";
    private static final String KEY_IGNORED_TAG = "ignored_tag";
    private static final String KEY_LATEST_TAG = "latest_tag";
    private static final String KEY_LATEST_BODY = "latest_body";
    private static final String KEY_LATEST_ASSET_NAME = "latest_asset_name";
    private static final String KEY_LATEST_ASSET_URL = "latest_asset_url";
    private static final String KEY_LATEST_ASSET_SIZE = "latest_asset_size";
    private static final String KEY_LATEST_ASSET_SHA256 = "latest_asset_sha256";
    private static final String KEY_SELECTED_MIRROR = "selected_mirror_id";

    private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean(false);
    private static final AtomicBoolean DOWNLOAD_ACTIVE = new AtomicBoolean(false);

    public static final class UpdateInfo {
        public final String tagName;
        public final String body;
        public final String assetName;
        public final String downloadUrl;
        public final long sizeBytes;
        public final String sha256;

        public UpdateInfo(String tagName, String body, String assetName,
                          String downloadUrl, long sizeBytes, String sha256) {
            this.tagName = tagName == null ? "" : tagName.trim();
            this.body = body == null ? "" : body.trim();
            this.assetName = assetName == null ? "" : assetName.trim();
            this.downloadUrl = downloadUrl == null ? "" : downloadUrl.trim();
            this.sizeBytes = Math.max(0L, sizeBytes);
            this.sha256 = normalizeDigest(sha256);
        }
    }

    public static final class CheckResult {
        public final boolean fetched;
        public final boolean hasUpdate;
        public final UpdateInfo info;

        public CheckResult(boolean fetched, boolean hasUpdate, UpdateInfo info) {
            this.fetched = fetched;
            this.hasUpdate = hasUpdate;
            this.info = info;
        }
    }

    public interface HttpFetcher {
        HttpResult get(String url, int timeoutMs) throws Exception;
    }

    public static final class HttpResult {
        public final int statusCode;
        public final String contentType;
        public final String body;

        public HttpResult(int statusCode, String contentType, String body) {
            this.statusCode = statusCode;
            this.contentType = contentType == null ? "" : contentType;
            this.body = body == null ? "" : body;
        }
    }

    private SleepGuardUpdateChecker() {
    }

    public static String normalizeTag(String tag) {
        if (tag == null) {
            return "";
        }
        String t = tag.trim();
        while (t.startsWith("v") || t.startsWith("V")) {
            t = t.substring(1).trim();
        }
        return t;
    }

    public static String normalizeDigest(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.toLowerCase(Locale.ROOT).startsWith("sha256:")) {
            s = s.substring(7).trim();
        }
        return s.toLowerCase(Locale.ROOT);
    }

    public static boolean isValidSha256Hex(String raw) {
        String s = normalizeDigest(raw);
        if (s.length() != 64) {
            return false;
        }
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    public static int[] parseVersionSegments(String raw) {
        String clean = normalizeTag(raw);
        if (clean.isEmpty()) {
            return null;
        }
        int dash = clean.indexOf('-');
        if (dash >= 0) {
            clean = clean.substring(0, dash);
        }
        int plus = clean.indexOf('+');
        if (plus >= 0) {
            clean = clean.substring(0, plus);
        }
        if (clean.isEmpty()) {
            return null;
        }
        String[] parts = clean.split("\\.");
        if (parts.length == 0) {
            return null;
        }
        int[] nums = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String seg = parts[i].trim();
            if (seg.isEmpty()) {
                return null;
            }
            for (int c = 0; c < seg.length(); c++) {
                char ch = seg.charAt(c);
                if (ch < '0' || ch > '9') {
                    return null;
                }
            }
            try {
                nums[i] = Integer.parseInt(seg);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return nums;
    }

    public static int compareVersions(String remote, String local) {
        int[] r = parseVersionSegments(remote);
        int[] l = parseVersionSegments(local);
        if (r == null || l == null) {
            return 0;
        }
        int max = Math.max(r.length, l.length);
        for (int i = 0; i < max; i++) {
            int rv = i < r.length ? r[i] : 0;
            int lv = i < l.length ? l[i] : 0;
            if (rv != lv) {
                return Integer.compare(rv, lv);
            }
        }
        return 0;
    }

    public static boolean shouldAutoCheck(long lastCheckedMs, long nowMs, boolean force) {
        if (force) {
            return true;
        }
        if (lastCheckedMs <= 0L || nowMs < lastCheckedMs) {
            return true;
        }
        return (nowMs - lastCheckedMs) >= COOLDOWN_MS;
    }

    public static boolean computeHasUpdate(String localVersion, UpdateInfo info, String ignoredTag) {
        if (info == null) {
            return false;
        }
        if (compareVersions(info.tagName, localVersion) <= 0) {
            return false;
        }
        String ignored = normalizeTag(ignoredTag);
        return ignored.isEmpty() || !normalizeTag(info.tagName).equals(ignored);
    }

    public static boolean shouldPromptOnce(String localVersion, UpdateInfo info,
                                           String ignoredTag, String lastPromptedTag) {
        if (!computeHasUpdate(localVersion, info, ignoredTag)) {
            return false;
        }
        String prompted = normalizeTag(lastPromptedTag);
        return prompted.isEmpty() || !normalizeTag(info.tagName).equals(prompted);
    }

    /** Parses either static latest.json (same schema as NikonFlow) or GitHub Releases API JSON. */
    public static UpdateInfo parseReleaseJson(String body, String contentType) {
        if (contentType != null && contentType.toLowerCase(Locale.ROOT).contains("text/html")) {
            return null;
        }
        if (body == null) {
            return null;
        }
        String trimmed = body.trim();
        if (trimmed.isEmpty() || !trimmed.startsWith("{")) {
            return null;
        }
        String head = trimmed.length() > 32 ? trimmed.substring(0, 32).toLowerCase(Locale.ROOT)
                : trimmed.toLowerCase(Locale.ROOT);
        if (head.startsWith("<!doctype") || head.startsWith("<html") || head.startsWith("<")) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(trimmed);
            // Schema 1: static latest.json with repos[].latest_release
            JSONArray repos = root.optJSONArray("repos");
            if (repos != null) {
                for (int i = 0; i < repos.length(); i++) {
                    JSONObject repo = repos.optJSONObject(i);
                    if (repo == null) {
                        continue;
                    }
                    if (!REPO_NAME.equals(repo.optString("name", ""))) {
                        continue;
                    }
                    JSONObject rel = repo.optJSONObject("latest_release");
                    return extractFromReleaseObject(rel);
                }
                return null;
            }
            // Schema 2: direct single latest_release object
            JSONObject rel = root.optJSONObject("latest_release");
            if (rel != null) {
                return extractFromReleaseObject(rel);
            }
            // Schema 3: direct GitHub Releases API /releases/latest object
            return extractFromReleaseObject(root);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static UpdateInfo extractFromReleaseObject(JSONObject rel) {
        if (rel == null) {
            return null;
        }
        String tag = rel.optString("tag_name", "").trim();
        if (tag.isEmpty() || parseVersionSegments(tag) == null) {
            return null;
        }
        String notes = rel.optString("body", "");
        String assetName = "";
        String downloadUrl = "";
        long size = 0L;
        String digest = "";
        JSONArray assets = rel.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject item = assets.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String name = item.optString("name", "").trim();
                if (name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    assetName = name;
                    downloadUrl = item.optString("browser_download_url", "");
                    size = Math.max(0L, item.optLong("size", 0L));
                    digest = item.optString("digest", "");
                    break;
                }
            }
        }
        return new UpdateInfo(tag, notes, assetName, downloadUrl, size, digest);
    }

    public static UpdateInfo fetchLatestWithFallback(HttpFetcher fetcher) {
        String[] urls = {
                PRIMARY_MANIFEST_URL,
                UpdateMirror.GHPROXY_ORG.wrap(PRIMARY_MANIFEST_URL),
                GITHUB_LATEST_API_URL
        };
        for (String url : urls) {
            try {
                HttpResult res = fetcher.get(url, CONNECT_TIMEOUT_MS);
                if (res != null && res.statusCode == 200) {
                    UpdateInfo info = parseReleaseJson(res.body, res.contentType);
                    if (info != null) {
                        return info;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    public static void verifyApkIdentity(String expectedPackageName, long currentVersionCode,
                                         String installedSignerSha256,
                                         String archivePackageName, long archiveVersionCode,
                                         String archiveSignerSha256, boolean archiveHasMultipleSigners) throws IOException {
        if (archivePackageName == null || !expectedPackageName.equals(archivePackageName)) {
            throw new IOException("安装包应用标识不匹配，已拒绝安装");
        }
        if (archiveVersionCode <= currentVersionCode) {
            throw new IOException("安装包版本号不高于当前版本，已阻止降级安装");
        }
        if (archiveHasMultipleSigners) {
            throw new IOException("安装包包含多个签名证书，已拒绝安装");
        }
        String installedClean = normalizeDigest(installedSignerSha256);
        String archiveClean = normalizeDigest(archiveSignerSha256);
        if (installedClean.isEmpty() || archiveClean.isEmpty()
                || !MessageDigest.isEqual(installedClean.getBytes(StandardCharsets.UTF_8),
                archiveClean.getBytes(StandardCharsets.UTF_8))) {
            throw new IOException("安装包签名证书与当前版本不一致，已拒绝安装");
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getSelectedMirrorId(Context context) {
        return prefs(context).getString(KEY_SELECTED_MIRROR, UpdateMirror.MODE_AUTO);
    }

    public static void setSelectedMirrorId(Context context, String id) {
        String value = (id == null || id.trim().isEmpty()) ? UpdateMirror.MODE_AUTO : id.trim();
        prefs(context).edit().putString(KEY_SELECTED_MIRROR, value).apply();
    }

    public static String describeSelectedMirror(Context context) {
        String id = getSelectedMirrorId(context);
        if (UpdateMirror.MODE_AUTO.equals(id)) {
            return "自动择优（推荐）";
        }
        UpdateMirror m = UpdateMirror.findById(id);
        return m == null ? "自动择优（推荐）" : m.displayName;
    }

    public static boolean hasUpdate(Context context) {
        if (context == null) {
            return false;
        }
        SharedPreferences sp = prefs(context);
        return computeHasUpdate(BuildConfig.VERSION_NAME, loadCachedInfo(sp), sp.getString(KEY_IGNORED_TAG, ""));
    }

    public static UpdateInfo cachedUpdateInfo(Context context) {
        if (context == null) {
            return null;
        }
        return loadCachedInfo(prefs(context));
    }

    private static void persistInfo(SharedPreferences sp, UpdateInfo info) {
        if (info == null) {
            return;
        }
        sp.edit()
                .putString(KEY_LATEST_TAG, info.tagName)
                .putString(KEY_LATEST_BODY, info.body)
                .putString(KEY_LATEST_ASSET_NAME, info.assetName)
                .putString(KEY_LATEST_ASSET_URL, info.downloadUrl)
                .putLong(KEY_LATEST_ASSET_SIZE, info.sizeBytes)
                .putString(KEY_LATEST_ASSET_SHA256, info.sha256)
                .apply();
    }

    private static UpdateInfo loadCachedInfo(SharedPreferences sp) {
        String tag = sp.getString(KEY_LATEST_TAG, "");
        if (tag == null || tag.trim().isEmpty() || parseVersionSegments(tag) == null) {
            return null;
        }
        return new UpdateInfo(
                tag,
                sp.getString(KEY_LATEST_BODY, ""),
                sp.getString(KEY_LATEST_ASSET_NAME, ""),
                sp.getString(KEY_LATEST_ASSET_URL, ""),
                sp.getLong(KEY_LATEST_ASSET_SIZE, 0L),
                sp.getString(KEY_LATEST_ASSET_SHA256, "")
        );
    }

    public static void checkInBackground(Activity activity, boolean manual, Consumer<CheckResult> callback) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        final Context appCtx = activity.getApplicationContext();
        final SharedPreferences sp = prefs(appCtx);
        long now = System.currentTimeMillis();
        if (!manual && !shouldAutoCheck(sp.getLong(KEY_LAST_CHECKED_MS, 0L), now, false)) {
            UpdateInfo cached = loadCachedInfo(sp);
            boolean hasUp = computeHasUpdate(BuildConfig.VERSION_NAME, cached, sp.getString(KEY_IGNORED_TAG, ""));
            if (callback != null) {
                callback.accept(new CheckResult(false, hasUp, cached));
            }
            return;
        }
        if (!IN_FLIGHT.compareAndSet(false, true)) {
            return;
        }
        Thread t = new Thread(() -> {
            CheckResult result;
            try {
                sp.edit().putLong(KEY_LAST_CHECKED_MS, System.currentTimeMillis()).apply();
                UpdateInfo info = fetchLatestWithFallback(SleepGuardUpdateChecker::defaultHttpGet);
                if (info == null) {
                    UpdateInfo cached = loadCachedInfo(sp);
                    boolean hasUp = computeHasUpdate(BuildConfig.VERSION_NAME, cached, sp.getString(KEY_IGNORED_TAG, ""));
                    result = new CheckResult(false, hasUp, cached);
                } else {
                    persistInfo(sp, info);
                    boolean hasUp = computeHasUpdate(BuildConfig.VERSION_NAME, info, sp.getString(KEY_IGNORED_TAG, ""));
                    result = new CheckResult(true, hasUp, info);
                }
            } catch (Throwable ignored) {
                result = new CheckResult(false, false, null);
            } finally {
                IN_FLIGHT.set(false);
            }
            final CheckResult finalRes = result;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                if (callback != null) {
                    callback.accept(finalRes);
                }
                if (!manual && finalRes.hasUpdate && finalRes.info != null
                        && shouldPromptOnce(BuildConfig.VERSION_NAME, finalRes.info,
                        sp.getString(KEY_IGNORED_TAG, ""),
                        sp.getString(KEY_LAST_PROMPTED_TAG, ""))) {
                    sp.edit().putString(KEY_LAST_PROMPTED_TAG, finalRes.info.tagName).apply();
                    showUpdateDialog(activity, finalRes.info, () -> {
                        if (callback != null) {
                            callback.accept(new CheckResult(true,
                                    computeHasUpdate(BuildConfig.VERSION_NAME, finalRes.info,
                                            sp.getString(KEY_IGNORED_TAG, "")),
                                    finalRes.info));
                        }
                    });
                }
            });
        }, "sg-update-check");
        t.setDaemon(true);
        t.start();
    }

    public static void showRouteSelectorDialog(Activity activity, Runnable onChanged) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        List<String> ids = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        ids.add(UpdateMirror.MODE_AUTO);
        labels.add("自动择优（推荐 · 依次尝试加速节点与直连）");
        for (UpdateMirror m : UpdateMirror.CANDIDATES) {
            ids.add(m.id);
            labels.add(m.displayName);
        }
        String current = getSelectedMirrorId(activity);
        int checked = Math.max(0, ids.indexOf(current));
        new MaterialAlertDialogBuilder(activity)
                .setTitle("选择更新下载线路")
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (dialog, which) -> {
                    setSelectedMirrorId(activity, ids.get(which));
                    dialog.dismiss();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                    Toast.makeText(activity, "已切换为：" + describeSelectedMirror(activity), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    public static void showHistoryDialog(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        UpdateInfo cached = cachedUpdateInfo(activity);
        StringBuilder msg = new StringBuilder();
        msg.append("当前版本：v").append(BuildConfig.VERSION_NAME)
                .append("（build ").append(BuildConfig.VERSION_CODE).append("）\n\n");
        if (cached != null) {
            msg.append("最近检测版本：").append(cached.tagName).append("\n");
            if (cached.sizeBytes > 0L) {
                msg.append("安装包大小：").append(formatBytes(cached.sizeBytes)).append("\n");
            }
            if (!cached.sha256.isEmpty()) {
                msg.append("SHA-256：").append(cached.sha256).append("\n");
            }
            if (!cached.body.isEmpty()) {
                msg.append("\n更新说明：\n").append(cached.body).append("\n");
            }
            msg.append("\n");
        }
        msg.append("完整历史版本与校验信息请前往下载页：\n").append(DOWNLOAD_PORTAL_URL);
        new MaterialAlertDialogBuilder(activity)
                .setTitle("版本信息与下载页")
                .setMessage(msg.toString())
                .setPositiveButton("打开下载页", (d, w) -> openDownloadPortal(activity))
                .setNegativeButton("关闭", null)
                .show();
    }

    public static void openDownloadPortal(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD_PORTAL_URL)));
        } catch (Exception e) {
            Toast.makeText(activity, "未找到可用浏览器，请访问 " + DOWNLOAD_PORTAL_URL, Toast.LENGTH_LONG).show();
        }
    }

    public static void showUpdateDialog(Activity activity, UpdateInfo info, Runnable onStateChanged) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || info == null) {
            return;
        }
        SharedPreferences sp = prefs(activity);
        StringBuilder msg = new StringBuilder();
        msg.append("当前版本：v").append(BuildConfig.VERSION_NAME).append("\n");
        msg.append("最新版本：").append(info.tagName).append("\n");
        if (!info.assetName.isEmpty()) {
            msg.append("安装包：").append(info.assetName).append("\n");
        }
        if (info.sizeBytes > 0L) {
            msg.append("文件大小：").append(formatBytes(info.sizeBytes)).append("\n");
        }
        if (!info.sha256.isEmpty()) {
            msg.append("SHA-256：").append(info.sha256).append("\n");
        }
        msg.append("下载线路：").append(describeSelectedMirror(activity)).append("\n");
        if (!info.body.isEmpty()) {
            msg.append("\n更新说明：\n").append(info.body);
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle("发现新版本 " + info.tagName)
                .setMessage(msg.toString())
                .setPositiveButton("下载并安装", (d, w) -> startInAppUpdate(activity, info))
                .setNeutralButton("稍后提醒", null)
                .setNegativeButton("忽略此版本", (d, w) -> {
                    sp.edit().putString(KEY_IGNORED_TAG, info.tagName).apply();
                    if (onStateChanged != null) {
                        onStateChanged.run();
                    }
                })
                .show();
    }

    public static void startInAppUpdate(Activity activity, UpdateInfo info) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || info == null) {
            return;
        }
        if (!UpdateMirror.isAllowedCanonicalSourceUrl(info.downloadUrl, ".apk")
                || info.sizeBytes <= 0L
                || info.sizeBytes > MAX_APK_BYTES
                || !isValidSha256Hex(info.sha256)) {
            new MaterialAlertDialogBuilder(activity)
                    .setTitle("暂无法直连下载")
                    .setMessage("当前更新清单缺少受信任的官方 APK 地址或 SHA-256 校验值，可前往下载页手动下载。")
                    .setPositiveButton("打开下载页", (d, w) -> openDownloadPortal(activity))
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }
        if (!DOWNLOAD_ACTIVE.compareAndSet(false, true)) {
            Toast.makeText(activity, "正在下载新版本安装包，请稍候…", Toast.LENGTH_SHORT).show();
            return;
        }

        AtomicBoolean cancelled = new AtomicBoolean(false);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 20, activity.getResources().getDisplayMetrics()));
        box.setPadding(pad, pad / 2, pad, pad / 2);

        TextView tvStatus = new TextView(activity);
        tvStatus.setText("正在连接下载源…");
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.addView(tvStatus);

        ProgressBar progressBar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setIndeterminate(true);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = pad / 2;
        box.addView(progressBar, pbLp);

        AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle("正在下载更新 " + info.tagName)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("取消下载", (d, w) -> cancelled.set(true))
                .show();

        File updateDir = new File(activity.getCacheDir(), "app-updates");
        String safeName = info.assetName.isEmpty()
                ? ("SleepGuard-" + normalizeTag(info.tagName) + ".apk")
                : info.assetName.replaceAll("[^A-Za-z0-9._-]", "_");
        File apkFile = new File(updateDir, safeName);
        cleanOldUpdateApks(updateDir);
        Context appCtx = activity.getApplicationContext();

        Thread t = new Thread(() -> {
            try {
                List<UpdateMirror> routeOrder = buildRouteOrder(getSelectedMirrorId(appCtx));
                downloadApkWithMirrors(info, apkFile, routeOrder, cancelled, (downloaded, total, status) ->
                        activity.runOnUiThread(() -> {
                            if (activity.isFinishing() || activity.isDestroyed()) {
                                return;
                            }
                            tvStatus.setText(status + "（" + formatBytes(downloaded) + " / " + formatBytes(total) + "）");
                            if (total > 0L) {
                                progressBar.setIndeterminate(false);
                                progressBar.setProgress((int) Math.min(100L, downloaded * 100L / total));
                            }
                        }));
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        tvStatus.setText("SHA-256 校验通过，正在核验签名…");
                        progressBar.setIndeterminate(true);
                    }
                });
                verifyDownloadedApkMatchesApp(appCtx, apkFile);
                activity.runOnUiThread(() -> {
                    dismissQuietly(dialog);
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        installDownloadedApk(activity, apkFile);
                    }
                });
            } catch (Throwable ex) {
                try {
                    apkFile.delete();
                } catch (Throwable ignored) {
                }
                String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                activity.runOnUiThread(() -> {
                    dismissQuietly(dialog);
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        return;
                    }
                    if (cancelled.get() || msg.contains("已取消")) {
                        Toast.makeText(activity, "已取消下载更新", Toast.LENGTH_SHORT).show();
                    } else {
                        new MaterialAlertDialogBuilder(activity)
                                .setTitle("下载或校验失败")
                                .setMessage(msg + "\n\n可重试、切换下载线路，或打开下载页手动安装。")
                                .setPositiveButton("重试", (dlg, which) -> startInAppUpdate(activity, info))
                                .setNeutralButton("切换线路", (dlg, which) -> showRouteSelectorDialog(activity, null))
                                .setNegativeButton("打开下载页", (dlg, which) -> openDownloadPortal(activity))
                                .show();
                    }
                });
            } finally {
                DOWNLOAD_ACTIVE.set(false);
            }
        }, "sg-apk-update");
        t.setDaemon(true);
        t.start();
    }

    private static List<UpdateMirror> buildRouteOrder(String preferredId) {
        List<UpdateMirror> order = new ArrayList<>();
        UpdateMirror preferred = UpdateMirror.findById(preferredId);
        if (preferred != null) {
            order.add(preferred);
        }
        for (UpdateMirror m : UpdateMirror.CANDIDATES) {
            if (!order.contains(m)) {
                order.add(m);
            }
        }
        return order;
    }

    private interface DownloadProgress {
        void onProgress(long downloaded, long total, String status);
    }

    private static void downloadApkWithMirrors(UpdateInfo info, File target, List<UpdateMirror> routes,
                                               AtomicBoolean cancelled, DownloadProgress progress) throws IOException {
        IOException lastError = null;
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("无法创建更新缓存目录");
        }
        for (UpdateMirror route : routes) {
            if (cancelled.get()) {
                throw new IOException("已取消下载");
            }
            String reqUrl = route.wrap(info.downloadUrl);
            progress.onProgress(0L, info.sizeBytes, "正在连接 " + route.displayName);
            HttpURLConnection conn = null;
            try {
                conn = openCheckedHttpsGet(reqUrl, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS, null,
                        "SleepGuard-Android/" + BuildConfig.VERSION_NAME);
                int code = conn.getResponseCode();
                if (code != 200) {
                    throw new IOException(route.displayName + " 返回 HTTP " + code);
                }
                String ctype = conn.getContentType();
                if (ctype != null && ctype.toLowerCase(Locale.ROOT).contains("text/html")) {
                    throw new IOException(route.displayName + " 返回了 HTML 页面");
                }
                long clen = conn.getContentLengthLong();
                if (clen > MAX_APK_BYTES) {
                    throw new IOException("远程安装包超出安全上限（60 MiB）");
                }
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                long downloaded = 0L;
                long lastNotify = 0L;
                try (InputStream in = conn.getInputStream();
                     OutputStream out = new FileOutputStream(target, false)) {
                    byte[] buf = new byte[65536];
                    for (int n; (n = in.read(buf)) != -1; ) {
                        if (cancelled.get()) {
                            throw new IOException("已取消下载");
                        }
                        downloaded += n;
                        if (downloaded > MAX_APK_BYTES) {
                            throw new IOException("下载体积超出安全上限（60 MiB）");
                        }
                        digest.update(buf, 0, n);
                        out.write(buf, 0, n);
                        long now = System.currentTimeMillis();
                        if (now - lastNotify >= 150L || downloaded == info.sizeBytes) {
                            lastNotify = now;
                            progress.onProgress(downloaded, info.sizeBytes, "下载中 · " + route.displayName);
                        }
                    }
                }
                if (downloaded != info.sizeBytes) {
                    throw new IOException("安装包大小不匹配（期望 " + info.sizeBytes + " B，实际 " + downloaded + " B）");
                }
                String actualSha = bytesToHex(digest.digest());
                if (!actualSha.equalsIgnoreCase(info.sha256)) {
                    throw new IOException("SHA-256 校验失败，已拒绝安装");
                }
                return;
            } catch (IOException ioEx) {
                target.delete();
                if (cancelled.get()) {
                    throw ioEx;
                }
                lastError = ioEx;
            } catch (Exception ex) {
                target.delete();
                if (cancelled.get()) {
                    throw new IOException("已取消下载", ex);
                }
                lastError = new IOException(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage(), ex);
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        throw lastError != null ? lastError : new IOException("所有下载线路均失败");
    }

    private static HttpURLConnection openCheckedHttpsGet(String urlStr, int connectTimeoutMs, int readTimeoutMs,
                                                        String acceptHeader, String userAgent) throws Exception {
        String current = urlStr;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!UpdateMirror.isAllowedRequestUrl(current)) {
                throw new IOException("已拒绝非官方 HTTPS 域名或重定向");
            }
            URL parsed = new URL(current);
            HttpURLConnection conn = (HttpURLConnection) parsed.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(connectTimeoutMs);
            conn.setReadTimeout(readTimeoutMs);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            if (acceptHeader != null) {
                conn.setRequestProperty("Accept", acceptHeader);
            }
            if (userAgent != null) {
                conn.setRequestProperty("User-Agent", userAgent);
            }
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.trim().isEmpty()) {
                    throw new IOException("重定向缺少 Location 头");
                }
                current = new URL(parsed, loc.trim()).toString();
                if (!UpdateMirror.isAllowedRequestUrl(current)) {
                    throw new IOException("已拒绝重定向到未授权域名");
                }
                continue;
            }
            return conn;
        }
        throw new IOException("重定向次数超过安全上限");
    }

    private static HttpResult defaultHttpGet(String urlStr, int timeoutMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = openCheckedHttpsGet(urlStr, timeoutMs, timeoutMs,
                    "application/json", "SleepGuard-Android/" + BuildConfig.VERSION_NAME);
            int code = conn.getResponseCode();
            String ctype = conn.getContentType();
            if (code != 200) {
                return new HttpResult(code, ctype, "");
            }
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int total = 0;
                for (int n; (n = in.read(buf)) != -1; ) {
                    total += n;
                    if (total > MAX_MANIFEST_BYTES) {
                        return new HttpResult(code, "overflow", "");
                    }
                    out.write(buf, 0, n);
                }
                return new HttpResult(code, ctype, out.toString(StandardCharsets.UTF_8.name()));
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static void verifyDownloadedApkMatchesApp(Context context, File apkFile) throws IOException {
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo archive = pm.getPackageArchiveInfo(apkFile.getAbsolutePath(), flags);
        if (archive == null) {
            throw new IOException("安装包损坏或无法解析");
        }
        long archiveCode = Build.VERSION.SDK_INT >= 28 ? archive.getLongVersionCode() : archive.versionCode;
        boolean archiveMulti = hasMultipleSigners(archive);
        try {
            PackageInfo installed = pm.getPackageInfo(context.getPackageName(), flags);
            String installedSig = primarySignerSha256(installed);
            String archiveSig = primarySignerSha256(archive);
            verifyApkIdentity(context.getPackageName(), BuildConfig.VERSION_CODE, installedSig,
                    archive.packageName, archiveCode, archiveSig, archiveMulti);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException("无法核验当前应用签名", e);
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean hasMultipleSigners(PackageInfo info) {
        if (info == null) {
            return true;
        }
        if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
            if (info.signingInfo.hasMultipleSigners()) {
                return true;
            }
            Signature[] sigs = info.signingInfo.getApkContentsSigners();
            return sigs == null || sigs.length != 1;
        }
        return info.signatures == null || info.signatures.length != 1;
    }

    @SuppressWarnings("deprecation")
    private static String primarySignerSha256(PackageInfo info) throws IOException {
        Signature[] sigs;
        if (Build.VERSION.SDK_INT >= 28 && info.signingInfo != null) {
            sigs = info.signingInfo.getApkContentsSigners();
            if (sigs == null || sigs.length == 0) {
                sigs = info.signingInfo.getSigningCertificateHistory();
            }
        } else {
            sigs = info.signatures;
        }
        if (sigs == null || sigs.length == 0) {
            return "";
        }
        try {
            return bytesToHex(MessageDigest.getInstance("SHA-256").digest(sigs[0].toByteArray()));
        } catch (Exception e) {
            throw new IOException("无法计算签名摘要", e);
        }
    }

    private static void installDownloadedApk(Activity activity, File apkFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.getPackageManager().canRequestPackageInstalls()) {
            new MaterialAlertDialogBuilder(activity)
                    .setTitle("需要授予安装权限")
                    .setMessage("新版本安装包已下载并通过 SHA-256 与签名校验。\n\n请在系统设置中开启“允许安装来自此来源的应用”，返回后点击“立即安装”。")
                    .setPositiveButton("去授权", (d, w) -> {
                        try {
                            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName())));
                        } catch (Exception ignored) {
                            Toast.makeText(activity, "请在系统设置中开启“安装未知应用”权限", Toast.LENGTH_LONG).show();
                        }
                        showPendingInstallPrompt(activity, apkFile);
                    })
                    .setNegativeButton("稍后", null)
                    .show();
            return;
        }
        launchPackageInstaller(activity, apkFile);
    }

    private static void showPendingInstallPrompt(Activity activity, File apkFile) {
        if (activity.isFinishing() || activity.isDestroyed() || !apkFile.isFile()) {
            return;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle("安装包已就绪")
                .setMessage("完成授权后，点击下方“立即安装”即可启动系统安装器。")
                .setPositiveButton("立即安装", (d, w) -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.getPackageManager().canRequestPackageInstalls()) {
                        Toast.makeText(activity, "尚未开启安装未知应用权限", Toast.LENGTH_SHORT).show();
                        showPendingInstallPrompt(activity, apkFile);
                    } else {
                        launchPackageInstaller(activity, apkFile);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void launchPackageInstaller(Activity activity, File apkFile) {
        try {
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".files", apkFile);
            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(uri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(install);
        } catch (Exception e) {
            new MaterialAlertDialogBuilder(activity)
                    .setTitle("无法启动系统安装器")
                    .setMessage((e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())
                            + "\n\n你也可以打开下载页手动安装。")
                    .setPositiveButton("打开下载页", (d, w) -> openDownloadPortal(activity))
                    .setNegativeButton("关闭", null)
                    .show();
        }
    }

    private static void cleanOldUpdateApks(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            try {
                f.delete();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void dismissQuietly(AlertDialog dialog) {
        try {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Throwable ignored) {
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            int v = b & 0xFF;
            sb.append(Character.forDigit(v >>> 4, 16));
            sb.append(Character.forDigit(v & 0x0F, 16));
        }
        return sb.toString();
    }

    private static String formatBytes(long bytes) {
        if (bytes >= 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
        }
        if (bytes >= 1024L) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        return bytes + " B";
    }
}
