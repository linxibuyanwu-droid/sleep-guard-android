package com.sleepguard.app.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Built-in catalog of popular short-video, long-video, livestream, social, and audio Android apps.
 */
public final class PresetApps {

    public static final class PresetApp {
        public final String packageName;
        public final String displayName;
        public final String category;
        public final boolean recommendedDefault;

        public PresetApp(String packageName, String displayName, String category, boolean recommendedDefault) {
            this.packageName = packageName;
            this.displayName = displayName;
            this.category = category;
            this.recommendedDefault = recommendedDefault;
        }

        public boolean isVideoOrLive() {
            return "短视频".equals(category) || "视频".equals(category) || "直播".equals(category);
        }
    }

    private static final Pattern PACKAGE_PATTERN =
            Pattern.compile("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$");

    private static final List<PresetApp> ALL = Collections.unmodifiableList(Arrays.asList(
            // Short video & social feeds
            new PresetApp("com.ss.android.ugc.aweme", "抖音", "短视频", true),
            new PresetApp("com.ss.android.yumme.video", "抖音精选", "短视频", true),
            new PresetApp("com.ss.android.ugc.aweme.lite", "抖音极速版", "短视频", true),
            new PresetApp("com.ss.android.ugc.live", "抖音火山版", "短视频", true),
            new PresetApp("com.xingin.xhs", "小红书", "图文社区", true),
            new PresetApp("com.smile.gifmaker", "快手", "短视频", true),
            new PresetApp("com.kuaishou.nebula", "快手极速版", "短视频", true),
            new PresetApp("com.tencent.weishi", "腾讯微视", "短视频", false),

            // Long video platforms
            new PresetApp("tv.danmaku.bili", "哔哩哔哩", "视频", true),
            new PresetApp("com.bilibili.app.in", "哔哩哔哩（国际版）", "视频", false),
            new PresetApp("com.ss.android.article.video", "西瓜视频", "视频", true),
            new PresetApp("com.tencent.qqlive", "腾讯视频", "视频", false),
            new PresetApp("com.qiyi.video", "爱奇艺", "视频", false),
            new PresetApp("com.youku.phone", "优酷视频", "视频", false),
            new PresetApp("com.hunantv.imgo.activity.inter", "芒果TV", "视频", false),
            new PresetApp("com.cctv.yangshipin.app.androidp", "央视频", "视频", false),
            new PresetApp("cn.miguvideo", "咪咕视频", "视频", false),
            new PresetApp("com.sohu.sohuvideo", "搜狐视频", "视频", false),

            // Livestream platforms
            new PresetApp("air.tv.douyu.android", "斗鱼", "直播", true),
            new PresetApp("com.duowan.kiwi", "虎牙直播", "直播", true),
            new PresetApp("com.meelive.ingkee", "映客直播", "直播", false),
            new PresetApp("com.huajiao", "花椒直播", "直播", false),
            new PresetApp("com.netease.cc", "CC直播", "直播", false),
            new PresetApp("com.taobao.live", "淘宝直播", "直播", false),

            // News / Community / Audio
            new PresetApp("com.ss.android.article.news", "今日头条", "资讯", false),
            new PresetApp("com.sina.weibo", "微博", "社区", false),
            new PresetApp("com.zhihu.android", "知乎", "社区", false),
            new PresetApp("com.netease.cloudmusic", "网易云音乐", "音乐", false),
            new PresetApp("com.tencent.qqmusic", "QQ音乐", "音乐", false),
            new PresetApp("com.kugou.android", "酷狗音乐", "音乐", false),
            new PresetApp("com.ximalaya.ting.android", "喜马拉雅", "音频", false)
    ));

    private static final Map<String, PresetApp> BY_PACKAGE;

    static {
        Map<String, PresetApp> map = new LinkedHashMap<>();
        for (PresetApp app : ALL) {
            map.put(app.packageName, app);
        }
        BY_PACKAGE = Collections.unmodifiableMap(map);
    }

    private PresetApps() {
    }

    public static List<PresetApp> all() {
        return ALL;
    }

    public static PresetApp find(String packageName) {
        if (packageName == null) {
            return null;
        }
        return BY_PACKAGE.get(packageName.trim());
    }

    public static boolean isPreset(String packageName) {
        return find(packageName) != null;
    }

    public static Set<String> initialDefaultSelection() {
        Set<String> defaults = new LinkedHashSet<>();
        defaults.add("com.ss.android.ugc.aweme");
        defaults.add("com.ss.android.yumme.video");
        defaults.add("com.xingin.xhs");
        defaults.add("com.smile.gifmaker");
        defaults.add("tv.danmaku.bili");
        defaults.add("air.tv.douyu.android");
        defaults.add("com.duowan.kiwi");
        return defaults;
    }

    public static List<String> recommendedPackages() {
        List<String> list = new ArrayList<>();
        for (PresetApp app : ALL) {
            if (app.recommendedDefault) {
                list.add(app.packageName);
            }
        }
        return list;
    }

    public static List<String> videoAndLivePackages() {
        List<String> list = new ArrayList<>();
        for (PresetApp app : ALL) {
            if (app.isVideoOrLive()) {
                list.add(app.packageName);
            }
        }
        return list;
    }

    public static String fallbackLabel(String packageName) {
        PresetApp app = find(packageName);
        return app != null ? app.displayName : packageName;
    }

    public static boolean isValidPackageName(String pkg) {
        if (pkg == null) {
            return false;
        }
        String trimmed = pkg.trim();
        return !trimmed.isEmpty() && trimmed.length() <= 160 && PACKAGE_PATTERN.matcher(trimmed).matches();
    }
}
