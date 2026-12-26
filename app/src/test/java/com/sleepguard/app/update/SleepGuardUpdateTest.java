package com.sleepguard.app.update;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SleepGuardUpdateTest {

    private static final String VALID_SHA = "220041f8e7ebd13f1f8998d32b1cd9cff225364530d18a30b5089ef66a476644";

    @Test
    public void versionComparisonWorksNumerically() {
        assertTrue(SleepGuardUpdateChecker.compareVersions("v1.0.2", "1.0.1") > 0);
        assertTrue(SleepGuardUpdateChecker.compareVersions("v1.10.0", "1.2.99") > 0);
        assertEquals(0, SleepGuardUpdateChecker.compareVersions("v1.0.1", "1.0.1"));
        assertTrue(SleepGuardUpdateChecker.compareVersions("1.0.0", "1.0.1") < 0);
        assertNull(SleepGuardUpdateChecker.parseVersionSegments("invalid"));
    }

    @Test
    public void allowlistRejectsHttpAndUnknownHosts() {
        assertTrue(UpdateMirror.isAllowedRequestUrl("https://gh-proxy.org/https://github.com/linxibuyanwu-droid/sleep-guard-android/releases/download/v1.0.1/SleepGuard-v1.0.1.apk"));
        assertTrue(UpdateMirror.isAllowedCanonicalSourceUrl("https://github.com/linxibuyanwu-droid/sleep-guard-android/releases/download/v1.0.1/SleepGuard-v1.0.1.apk", ".apk"));
        assertFalse(UpdateMirror.isAllowedCanonicalSourceUrl("https://gh-proxy.org/https://github.com/a/b.apk", ".apk"));
        assertFalse(UpdateMirror.isAllowedRequestUrl("http://github.com/a/b.apk"));
        assertFalse(UpdateMirror.isAllowedRequestUrl("https://evil.example.com/a.apk"));
        assertFalse(UpdateMirror.isAllowedRequestUrl("https://user:pass@github.com/a.apk"));
    }

    @Test
    public void parseManifestSupportsBothStaticLatestAndGithubApiSchemas() {
        String staticJson = "{ \"repos\": [ { \"name\": \"sleep-guard-android\", \"latest_release\": {"
                + "\"tag_name\": \"v1.0.2\", \"body\": \"fix\", \"assets\": [{\"name\": \"SleepGuard-v1.0.2.apk\","
                + "\"browser_download_url\": \"https://github.com/linxibuyanwu-droid/sleep-guard-android/releases/download/v1.0.2/SleepGuard-v1.0.2.apk\","
                + "\"size\": 5900000, \"digest\": \"sha256:" + VALID_SHA + "\"}] } } ] }";
        SleepGuardUpdateChecker.UpdateInfo info = SleepGuardUpdateChecker.parseReleaseJson(staticJson, "application/json");
        assertNotNull(info);
        assertEquals("v1.0.2", info.tagName);
        assertEquals(VALID_SHA, info.sha256);
        assertEquals(5900000L, info.sizeBytes);

        String apiJson = "{\"tag_name\":\"v1.0.3\",\"body\":\"notes\",\"assets\":[{\"name\":\"SleepGuard-v1.0.3.apk\","
                + "\"browser_download_url\":\"https://github.com/linxibuyanwu-droid/sleep-guard-android/releases/download/v1.0.3/SleepGuard-v1.0.3.apk\","
                + "\"size\":6000000,\"digest\":\"sha256:" + VALID_SHA + "\"}]}";
        SleepGuardUpdateChecker.UpdateInfo apiInfo = SleepGuardUpdateChecker.parseReleaseJson(apiJson, "application/json");
        assertNotNull(apiInfo);
        assertEquals("v1.0.3", apiInfo.tagName);

        assertNull(SleepGuardUpdateChecker.parseReleaseJson("<html>login</html>", "text/html"));
        assertNull(SleepGuardUpdateChecker.parseReleaseJson("<html>login</html>", "application/json"));
    }

    @Test
    public void fetchLatestFallsBackToMirrorAndApi() {
        AtomicInteger calls = new AtomicInteger(0);
        SleepGuardUpdateChecker.UpdateInfo res = SleepGuardUpdateChecker.fetchLatestWithFallback((url, timeout) -> {
            int n = calls.incrementAndGet();
            if (n <= 2) {
                throw new IOException("timeout");
            }
            return new SleepGuardUpdateChecker.HttpResult(200, "application/json",
                    "{\"tag_name\":\"v1.0.2\",\"body\":\"ok\",\"assets\":[]}");
        });
        assertNotNull(res);
        assertEquals("v1.0.2", res.tagName);
        assertEquals(3, calls.get());
    }

    @Test
    public void verifyApkIdentityBlocksMismatchDowngradeAndBadSigner() throws Exception {
        SleepGuardUpdateChecker.verifyApkIdentity("com.sleepguard.app", 1, VALID_SHA,
                "com.sleepguard.app", 2, VALID_SHA, false);
        try {
            SleepGuardUpdateChecker.verifyApkIdentity("com.sleepguard.app", 2, VALID_SHA,
                    "com.sleepguard.app", 2, VALID_SHA, false);
            fail("expected downgrade block");
        } catch (IOException expected) {
        }
        try {
            SleepGuardUpdateChecker.verifyApkIdentity("com.sleepguard.app", 1, VALID_SHA,
                    "com.other.app", 2, VALID_SHA, false);
            fail("expected package mismatch block");
        } catch (IOException expected) {
        }
        try {
            SleepGuardUpdateChecker.verifyApkIdentity("com.sleepguard.app", 1, VALID_SHA,
                    "com.sleepguard.app", 2, "0000000000000000000000000000000000000000000000000000000000000000", false);
            fail("expected signer mismatch block");
        } catch (IOException expected) {
        }
    }

    @Test
    public void cooldownAndIgnoreRulesMatchNikonFlow() {
        SleepGuardUpdateChecker.UpdateInfo info = new SleepGuardUpdateChecker.UpdateInfo(
                "v1.0.2", "", "a.apk", "https://github.com/a/b.apk", 100L, VALID_SHA);
        assertFalse(SleepGuardUpdateChecker.shouldAutoCheck(1000L, 1000L + 60_000L, false));
        assertTrue(SleepGuardUpdateChecker.shouldAutoCheck(1000L, 1000L + SleepGuardUpdateChecker.COOLDOWN_MS, false));
        assertTrue(SleepGuardUpdateChecker.shouldAutoCheck(1000L, 1000L + 100L, true));
        assertTrue(SleepGuardUpdateChecker.computeHasUpdate("1.0.1", info, ""));
        assertFalse(SleepGuardUpdateChecker.computeHasUpdate("1.0.1", info, "v1.0.2"));
        assertTrue(SleepGuardUpdateChecker.shouldPromptOnce("1.0.1", info, "", ""));
        assertFalse(SleepGuardUpdateChecker.shouldPromptOnce("1.0.1", info, "", "v1.0.2"));
    }
}
