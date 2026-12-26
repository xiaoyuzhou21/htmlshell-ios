/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Desktop-JVM tests for the kernel pipeline modules: KernelCache
 * (entry/byte budgets, trim, counters), IoCoalescer (write
 * batching), the PerfPolicy capture/cache/trim budgets, the
 * compiled HostMatcher + PackageManifest decision caches
 * (equivalence with the uncached PermissionCore decisions, and
 * invalidation on mutation), and LocalSite mime/charset helpers.
 *
 * Run: javac -encoding UTF-8 -cp <android.jar> -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/*.java \
 *        tests/KernelPipelineTest.java   (minus R-bound activities)
 *      java -cp /tmp/t:<android.jar> \
 *        com.mystar.htmlshell.KernelPipelineTest
 */
public class KernelPipelineTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    public static void main(String[] args) {
        // ---- KernelCache: entry + byte budgets ----
        KernelCache<String, String> c =
                new KernelCache<>(3, 10, String::length);
        c.put("a", "12345");
        c.put("b", "12345");
        check(c.size() == 2 && c.bytes() == 10, "cache bytes tracked");
        c.put("c", "12345"); // over byte budget -> evict coldest
        check(c.bytes() <= 10 && c.evictions() >= 1,
                "byte budget evicts");
        check(c.get("c") != null && c.hits() == 1, "hit counted");
        check(c.get("missing") == null && c.misses() == 1,
                "miss counted");
        c.put("huge", "12345678901"); // > whole budget: not retained
        check(c.peek("huge") == null, "oversize not retained");
        c.put("a", "xy"); // replace re-accounts bytes
        check(c.peek("a").equals("xy"), "replace value");
        long before = c.bytes();
        c.remove("a");
        check(c.bytes() == before - 2, "remove re-accounts");
        c.setBudgets(1, 100);
        check(c.size() <= 1, "shrink evicts immediately");
        KernelCache<String, String> t =
                new KernelCache<>(100, 100000, String::length);
        for (int i = 0; i < 10; i++) t.put("k" + i, "v");
        t.trimToFraction(0.5);
        check(t.size() == 5, "trim half");
        t.trimToFraction(0);
        check(t.size() == 0 && t.bytes() == 0, "trim all");
        t.put("x", "v");
        t.trimToFraction(1.0);
        check(t.size() == 1, "trim keep-all is no-op");

        // ---- IoCoalescer ----
        IoCoalescer io = new IoCoalescer();
        check(io.markDirty(1000, 1500) == 1500, "first mark arms");
        check(io.markDirty(1100, 1500) == -1, "second absorbed");
        check(io.markDirty(1200, 1500) == -1
                && io.absorbedCount() == 2, "absorbed counted");
        check(!io.consumeDue(2000), "not due yet");
        check(io.consumeDue(2500), "due flushes once");
        check(!io.consumeDue(2600), "arming consumed");
        check(io.markDirty(3000, 1500) == 1500, "re-arm");
        check(io.consumePending(), "pause flush pending");
        check(!io.consumePending(), "clean flush skipped");

        // ---- PerfPolicy pipeline budgets ----
        check(PerfPolicy.glassCaptureMaxPixels(
                PerfPolicy.MODE_ECO, 0) == 0, "eco no capture");
        float big = PerfPolicy.glassCaptureScaleForPanel(
                2, PerfPolicy.MODE_BALANCED, 0, 1200, 2400);
        double px = 1200.0 * 2400 * big * big;
        check(px <= PerfPolicy.glassCaptureMaxPixels(
                PerfPolicy.MODE_BALANCED, 0) + 1,
                "capture pixel budget caps large panel");
        float small = PerfPolicy.glassCaptureScaleForPanel(
                2, PerfPolicy.MODE_BALANCED, 0, 300, 400);
        check(small == PerfPolicy.backdropCaptureScale(
                2, PerfPolicy.MODE_BALANCED, 0),
                "small panel keeps ladder scale");
        check(PerfPolicy.glassCaptureMinIntervalMs(
                PerfPolicy.MODE_BALANCED,
                PerfPolicy.THERMAL_LIGHT)
                > PerfPolicy.glassCaptureMinIntervalMs(
                        PerfPolicy.MODE_BALANCED,
                        PerfPolicy.THERMAL_NONE),
                "light thermal stretches capture gap");
        check(PerfPolicy.localSiteByteCacheBytes(
                PerfPolicy.MODE_ECO)
                < PerfPolicy.localSiteByteCacheBytes(
                        PerfPolicy.MODE_BALANCED)
                && PerfPolicy.localSiteByteCacheBytes(
                        PerfPolicy.MODE_BALANCED)
                < PerfPolicy.localSiteByteCacheBytes(
                        PerfPolicy.MODE_PERFORMANCE),
                "byte cache ladder");
        check(PerfPolicy.trimKeepFraction(5) == 0.5
                && PerfPolicy.trimKeepFraction(10) == 0.25
                && PerfPolicy.trimKeepFraction(15) == 0.0
                && PerfPolicy.trimKeepFraction(0) == 1.0,
                "graded trim fractions");
        check(PerfPolicy.deferredSaveWindowMs(
                PerfPolicy.MODE_ECO)
                > PerfPolicy.deferredSaveWindowMs(
                        PerfPolicy.MODE_PERFORMANCE),
                "eco batches log writes longer");
        check(PerfPolicy.luminanceSampleStride(64, 64) >= 1
                && PerfPolicy.luminanceSampleStride(4000, 4000)
                        <= 16,
                "luminance stride bounded");

        // ---- HostMatcher equivalence with hostMatches ----
        List<String> allow = Arrays.asList(
                "*.example.com", "api.test.org", "*.foo.bar");
        PermissionCore.HostMatcher m =
                PermissionCore.HostMatcher.compile(allow);
        String[] hosts = {"api.example.com", "example.com",
                "a.b.example.com", "API.EXAMPLE.COM",
                "api.example.com.", "api.test.org", "x.foo.bar",
                "foo.bar", "evil.org", "", null};
        for (String h : hosts) {
            check(m.matches(h)
                    == PermissionCore.hostMatches(h, allow),
                    "matcher == hostMatches for " + h);
        }
        check(PermissionCore.HostMatcher.compile(null).matches("x.y"),
                "null allowlist unrestricted");
        check(!PermissionCore.HostMatcher.compile(
                new ArrayList<>()).matches("x.y"),
                "empty allowlist denies");

        // ---- PackageManifest decision cache equivalence ----
        PackageManifest pkg = PackageManifest.undeclaredDefaults();
        pkg.permissions.add("camera");
        pkg.networkAllowlist = new ArrayList<>(
                Arrays.asList("*.example.com"));
        pkg.userAllowlist = new ArrayList<>(
                Arrays.asList("user.test.org"));
        check(pkg.hasPermission("network"), "declared network");
        check(pkg.hasPermission("camera"), "declared camera");
        check(!pkg.hasPermission("location"), "undeclared denied");
        check(!pkg.hasPermission("bogus"), "unknown denied");
        check(pkg.networkHostAllowed("api.example.com"),
                "allowlist wildcard");
        check(pkg.networkHostAllowed("user.test.org"),
                "user allowlist");
        check(!pkg.networkHostAllowed("evil.org"),
                "outside allowlist denied");
        // Mutation must invalidate: revoke network -> denied at once.
        pkg.granted = new HashMap<>();
        pkg.granted.put("network", false);
        check(!pkg.networkHostAllowed("api.example.com"),
                "revoke seen immediately (no stale decision)");
        pkg.granted.put("network", true);
        // Allowlist mutation must invalidate the compiled matcher.
        pkg.networkAllowlist.add("new.test.org");
        check(pkg.networkHostAllowed("new.test.org"),
                "allowlist edit seen immediately");
        pkg.networkAllowlist.remove("*.example.com");
        check(!pkg.networkHostAllowed("api.example.com"),
                "allowlist removal seen immediately");
        // Declared-set cache: mutation visible, lan block included.
        Set<String> d1 = pkg.declaredPermissions();
        check(d1.contains("camera") && !d1.contains("lan"),
                "declared set content");
        pkg.lanSupported = true;
        check(pkg.declaredPermissions().contains("lan")
                && pkg.hasPermission("lan"),
                "lan block declaration after mutation");
        pkg.permissions.add("location");
        check(pkg.declaredPermissions().contains("location"),
                "declared mutation visible");

        // allows() direct form == effective() membership, all perms.
        Set<String> declared = new LinkedHashSet<>(Arrays.asList(
                "network", "camera", "secureStore"));
        Map<String, Boolean> granted = new HashMap<>();
        granted.put("camera", false);
        for (String perm : PermissionCore.PERMISSIONS) {
            check(PermissionCore.allows(declared, granted, perm)
                    == PermissionCore.effective(declared, granted)
                            .contains(perm),
                    "allows==effective " + perm);
            check(PermissionCore.allows(null, null, perm)
                    == PermissionCore.effective(null, null)
                            .contains(perm),
                    "allows null==effective " + perm);
        }

        // ---- BridgeGuard fast paths keep the boundary ----
        check(BridgeGuard.isLocalOrigin(
                "https://app.htmlshell.local/index.html"),
                "local url fast path");
        check(!BridgeGuard.isLocalOrigin(
                "https://app.htmlshell.local@evil.example/"),
                "userinfo is not local");
        check(!BridgeGuard.isLocalOrigin(
                "https://app.htmlshell.local.evil.example/"),
                "suffix host is not local");
        check(!BridgeGuard.isLocalOrigin(
                "https://app.htmlshell.local:8443/"),
                "non-default port is not local origin");
        check("https://sub.example.com:8443".equals(
                BridgeGuard.normalizeOrigin(
                        "HTTPS://Sub.Example.COM:8443/path?q=1")),
                "remote origin normalized");
        check(BridgeGuard.normalizeOrigin(
                "https://exa mple.com/") == null,
                "space host refused");
        check(BridgeGuard.normalizeOrigin(
                "https://-bad-.example/") == null,
                "hyphen-edge host refused");
        String tok = "0123456789abcdef0123456789abcdef01234567";
        BridgeGuard.Session sess = new BridgeGuard.Session(
                "p", BridgeGuard.LOCAL_ORIGIN, 1, tok);
        check(sess.tokenMatches(tok), "token matches");
        check(!sess.tokenMatches(
                "0123456789abcdef0123456789abcdef01234568"),
                "token mismatch");
        check(!sess.tokenMatches(null), "null token refused");
        check(!sess.tokenMatches("short"), "short token refused");

        // ---- LocalSite helpers ----
        check("text/javascript".equals(
                LocalSite.mimeOf("App.JS")), "mime upper ext");
        check("application/octet-stream".equals(
                LocalSite.mimeOf("noext")), "mime no ext");
        byte[] gbk = "<meta charset=gbk><p>hi</p>"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        check("GB18030".equals(
                LocalSite.sniffCharset(gbk, gbk.length)),
                "meta charset still sniffed");
        byte[] plain = "<html><body>hello</body></html>"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        check("UTF-8".equals(
                LocalSite.sniffCharset(plain, plain.length)),
                "plain utf8 sniff");

        System.out.println("KernelPipelineTest: " + passed
                + " checks passed");
    }
}
