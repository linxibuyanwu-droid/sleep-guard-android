package com.sleepguard.app.update;

import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Trusted HTTPS mirror allowlist aligned with NikonFlow Android (DownloadMirror).
 */
public final class UpdateMirror {

    public static final String MODE_AUTO = "auto";
    public static final String ID_GHPROXY_ORG = "ghproxyorg";
    public static final String ID_GHPROXY_HK = "ghproxyhk";
    public static final String ID_GHPROXY_EDGEONE = "ghproxyeo";
    public static final String ID_GHPROXY_CDN = "ghproxycdn";
    public static final String ID_GHFAST = "ghfast";
    public static final String ID_GHPROXY_NET = "ghproxynet";
    public static final String ID_DIRECT = "direct";

    public static final UpdateMirror GHPROXY_ORG = new UpdateMirror(
            ID_GHPROXY_ORG, "主加速节点（gh-proxy.org）", "https://gh-proxy.org/", "gh-proxy.org");
    public static final UpdateMirror GHPROXY_HK = new UpdateMirror(
            ID_GHPROXY_HK, "香港加速节点", "https://hk.gh-proxy.org/", "hk.gh-proxy.org");
    public static final UpdateMirror GHPROXY_EDGEONE = new UpdateMirror(
            ID_GHPROXY_EDGEONE, "EdgeOne 加速节点", "https://edgeone.gh-proxy.org/", "edgeone.gh-proxy.org");
    public static final UpdateMirror GHPROXY_CDN = new UpdateMirror(
            ID_GHPROXY_CDN, "CDN 加速节点", "https://cdn.gh-proxy.org/", "cdn.gh-proxy.org");
    public static final UpdateMirror GHFAST = new UpdateMirror(
            ID_GHFAST, "极速镜像节点（ghfast.top）", "https://ghfast.top/", "ghfast.top");
    public static final UpdateMirror GHPROXY_NET = new UpdateMirror(
            ID_GHPROXY_NET, "备用镜像节点（ghproxy.net）", "https://ghproxy.net/", "ghproxy.net");
    public static final UpdateMirror DIRECT = new UpdateMirror(
            ID_DIRECT, "GitHub 官方直连", "", "github.com");

    public static final List<UpdateMirror> CANDIDATES = Collections.unmodifiableList(Arrays.asList(
            GHPROXY_ORG,
            GHPROXY_HK,
            GHPROXY_EDGEONE,
            GHPROXY_CDN,
            GHFAST,
            GHPROXY_NET,
            DIRECT
    ));

    private static final Set<String> OFFICIAL_SOURCE_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "github.com",
            "api.github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "github-releases.githubusercontent.com",
            "linxibuyanwu-droid.github.io"
    )));

    private static final Set<String> MIRROR_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "gh-proxy.org",
            "hk.gh-proxy.org",
            "edgeone.gh-proxy.org",
            "cdn.gh-proxy.org",
            "ghfast.top",
            "ghproxy.net"
    )));

    private static final Set<String> ALLOWED_HOSTS;

    static {
        Set<String> all = new HashSet<>();
        all.addAll(OFFICIAL_SOURCE_HOSTS);
        all.addAll(MIRROR_HOSTS);
        ALLOWED_HOSTS = Collections.unmodifiableSet(all);
    }

    public final String id;
    public final String displayName;
    public final String prefix;
    public final String host;

    private UpdateMirror(String id, String displayName, String prefix, String host) {
        this.id = id;
        this.displayName = displayName;
        this.prefix = prefix;
        this.host = host;
    }

    public String wrap(String canonicalUrl) {
        return prefix.isEmpty() ? canonicalUrl : (prefix + canonicalUrl);
    }

    public static UpdateMirror findById(String id) {
        if (id == null) {
            return null;
        }
        String clean = id.trim().toLowerCase(Locale.ROOT);
        for (UpdateMirror m : CANDIDATES) {
            if (m.id.equals(clean)) {
                return m;
            }
        }
        return null;
    }

    public static boolean isAllowedHost(String host) {
        if (host == null) {
            return false;
        }
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        return ALLOWED_HOSTS.contains(h);
    }

    public static boolean isOfficialSourceHost(String host) {
        if (host == null) {
            return false;
        }
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.endsWith(".")) {
            h = h.substring(0, h.length() - 1);
        }
        return OFFICIAL_SOURCE_HOSTS.contains(h);
    }

    public static boolean isAllowedRequestUrl(String rawUrl) {
        if (rawUrl == null) {
            return false;
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (ch <= 0x20 || ch == 0x7F) {
                return false;
            }
        }
        try {
            URI uri = URI.create(trimmed);
            if (!"https".equalsIgnoreCase(uri.getScheme())) {
                return false;
            }
            if (uri.getRawUserInfo() != null) {
                return false;
            }
            int port = uri.getPort();
            if (port != -1 && port != 443) {
                return false;
            }
            return isAllowedHost(uri.getHost());
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static boolean isAllowedCanonicalSourceUrl(String rawUrl, String requiredSuffix) {
        if (!isAllowedRequestUrl(rawUrl)) {
            return false;
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            if (!isOfficialSourceHost(uri.getHost())) {
                return false;
            }
            if (requiredSuffix != null && !requiredSuffix.isEmpty()) {
                String path = uri.getPath();
                return path != null && path.toLowerCase(Locale.ROOT).endsWith(requiredSuffix.toLowerCase(Locale.ROOT));
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
