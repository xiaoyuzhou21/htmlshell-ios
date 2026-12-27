/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fine-grained permission pure logic (docs/permission-audit.md),
 * same semantics as api/permission-core.js (single source of truth;
 * keep the three ports in sync) and the iOS HS* helpers in main.m.
 *
 * effective = declared (manifest snapshot) ∩ granted (user toggles);
 * tier always/session/once decides per-call host confirmation;
 * networkAllowlist narrows network to hosts; access log entries are
 * metadata only (time/type/perm-or-host/result), 90-day retention.
 */
final class PermissionCore {

    static final String[] PERMISSIONS = {
            "network", "lan", "storage", "camera", "microphone",
            "location", "clipboard", "downloads", "notifications",
            "sensors", "bluetooth", "nfc", "secureStore",
            "backgroundSync", "files", "photos",
    };
    static final String[] BASELINE = {"network", "storage"};
    static final long LOG_RETENTION_MS = 90L * 24 * 3600 * 1000;
    static final int LOG_MAX_ENTRIES = 1000;

    private PermissionCore() {
    }

    // Permission pipeline: this class sits on the per-subresource
    // intercept path (networkAllowed for every remote fetch) and
    // the per-bridge-call tier gate, so lookups are hash-based and
    // allocation-free instead of 16-entry linear scans, effective-
    // set rebuilds and String.split/regex work per call. Semantics
    // are unchanged (pinned by PermissionCoreTest + the JS/iOS
    // ports); only the cost of reaching the same answer changed.
    private static final Set<String> KNOWN =
            new HashSet<>(java.util.Arrays.asList(PERMISSIONS));
    private static final java.util.regex.Pattern HOST_RULE =
            java.util.regex.Pattern.compile(
                    "(\\*\\.)?[a-z0-9]([a-z0-9-]*[a-z0-9])?"
                            + "(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+");
    private static final java.util.regex.Pattern LOG_DETAIL_BAD =
            java.util.regex.Pattern.compile("[^a-z _-]");
    private static final java.util.regex.Pattern LOG_HOST_OK =
            java.util.regex.Pattern.compile("[A-Za-z0-9.-]{1,253}");

    static boolean isKnown(String perm) {
        return perm != null && KNOWN.contains(perm);
    }

    /** Case-insensitive canonical name (secureStore/backgroundSync
     *  are camelCase; authors may write any case), or null. */
    static String canonical(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        for (String p : PERMISSIONS) {
            if (p.equalsIgnoreCase(trimmed)) return p;
        }
        return null;
    }

    static boolean isSensitive(String perm) {
        return isKnown(perm) && !"network".equals(perm)
                && !"storage".equals(perm);
    }

    static String defaultTier(String perm) {
        if (perm == null) return "always";
        switch (perm) {
            case "camera":
            case "microphone":
            case "location":
            case "bluetooth":
            case "nfc":
                return "once";
            case "clipboard":
            case "notifications":
            case "sensors":
            case "files":
            case "photos":
            case "secureStore":
                return "session";
            default:
                return "always";
        }
    }

    static Map<String, String> defaultTiers(Set<String> declared) {
        Map<String, String> out = new LinkedHashMap<>();
        if (declared != null) {
            for (String p : PERMISSIONS) {
                if (declared.contains(p)) out.put(p, defaultTier(p));
            }
        }
        return out;
    }

    /** Effective set: declared ∩ granted (granted missing = on,
     *  legacy migration; explicit false = revoked). A null
     *  declared set means the permission record is missing or
     *  corrupt: zero permissions, never a silent baseline grant.
     *  Callers for genuinely undeclared content pass the explicit
     *  UNDECLARED_DEFAULTS set instead of null. */
    static Set<String> effective(Set<String> declared,
                                 Map<String, Boolean> granted) {
        Set<String> out = new LinkedHashSet<>();
        if (declared == null) return out;
        for (String p : PERMISSIONS) {
            if (!declared.contains(p)) continue;
            if (granted != null && Boolean.FALSE.equals(granted.get(p))) {
                continue;
            }
            out.add(p);
        }
        return out;
    }

    static boolean allows(Set<String> declared,
                          Map<String, Boolean> granted, String perm) {
        // Direct form of effective().contains(perm): building the
        // whole effective set (16 scans + a LinkedHashSet) to
        // answer one membership question was the hot-path cost.
        if (!isKnown(perm)) return false;
        if (declared == null) return false; // missing/corrupt: zero
        if (!declared.contains(perm)) return false;
        return granted == null
                || !Boolean.FALSE.equals(granted.get(perm));
    }

    static String tierOf(Map<String, String> tiers, String perm) {
        if (tiers == null) return "always"; // legacy migration
        String t = tiers.get(perm);
        if ("always".equals(t) || "session".equals(t)
                || "once".equals(t)) return t;
        return defaultTier(perm);
    }

    /** "allow" | "prompt" | "deny" for one call. */
    static String decide(Set<String> declared,
                         Map<String, Boolean> granted,
                         Map<String, String> tiers, String perm,
                         Set<String> sessionApproved) {
        if (!allows(declared, granted, perm)) return "deny";
        String tier = tierOf(tiers, perm);
        if ("always".equals(tier)) return "allow";
        if ("session".equals(tier) && sessionApproved != null
                && sessionApproved.contains(perm)) return "allow";
        return "prompt";
    }

    // ---- per-host network allowlist ----

    static List<String> normalizeAllowlist(List<?> raw) {
        if (raw == null) return null;
        List<String> out = new ArrayList<>();
        for (Object item : raw) {
            if (!(item instanceof String)) continue;
            String host = ((String) item).trim()
                    .toLowerCase(Locale.ROOT);
            if (host.endsWith(".")) {
                host = host.substring(0, host.length() - 1);
            }
            if (!HOST_RULE.matcher(host).matches()) continue;
            if (!out.contains(host)) out.add(host);
            if (out.size() >= 64) break;
        }
        return out;
    }

    static boolean hostMatches(String host, List<String> allowlist) {
        if (allowlist == null) return true;
        if (host == null || host.isEmpty()) return false;
        String h = lowerIfNeeded(host);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        for (String rule : allowlist) {
            if (rule.startsWith("*.")) {
                // "*.example.com" matches exactly one extra label:
                // suffix + equal dot count. Counted in place — the
                // old form allocated two String[] via split() and a
                // substring per rule, per subresource request.
                if (h.length() > rule.length() - 1
                        && h.regionMatches(
                                h.length() - (rule.length() - 1),
                                rule, 1, rule.length() - 1)
                        && countDots(h) == countDots(rule)) {
                    return true;
                }
            } else if (h.equals(rule)) return true;
        }
        return false;
    }

    /** Hosts from Uri.getHost() are already lower-case; avoid the
     *  allocation when no upper-case letter is present. */
    static String lowerIfNeeded(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                return s.toLowerCase(Locale.ROOT);
            }
        }
        return s;
    }

    private static int countDots(String s) {
        int dots = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '.') dots++;
        }
        return dots;
    }

    /**
     * Compiled allowlist matcher (decision cache): exact hosts in
     * a hash set, wildcard rules as (suffix, dotCount) pairs, so a
     * lookup is one hash probe plus the wildcard scan with no
     * per-call string surgery. Immutable; PackageManifest caches
     * one per allowlist content and rebuilds when the content
     * changes (validated by exact list equality, never by hash
     * alone, so a revoke can never be masked by a stale matcher).
     */
    static final class HostMatcher {
        private final Set<String> exact;
        private final String[] wildcardSuffix;
        private final int[] wildcardDots;
        /** Null allowlist = unrestricted (no declared narrowing). */
        private final boolean unrestricted;

        private HostMatcher(List<String> allowlist) {
            unrestricted = allowlist == null;
            exact = new HashSet<>();
            List<String> suffixes = new ArrayList<>();
            List<Integer> dots = new ArrayList<>();
            if (allowlist != null) {
                for (String rule : allowlist) {
                    if (rule == null) continue;
                    if (rule.startsWith("*.")) {
                        suffixes.add(rule.substring(1));
                        dots.add(countDots(rule));
                    } else {
                        exact.add(rule);
                    }
                }
            }
            wildcardSuffix = suffixes.toArray(new String[0]);
            wildcardDots = new int[dots.size()];
            for (int i = 0; i < dots.size(); i++) {
                wildcardDots[i] = dots.get(i);
            }
        }

        static HostMatcher compile(List<String> allowlist) {
            return new HostMatcher(allowlist);
        }

        boolean matches(String host) {
            if (unrestricted) return true;
            if (host == null || host.isEmpty()) return false;
            String h = lowerIfNeeded(host);
            if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
            if (exact.contains(h)) return true;
            int hDots = -1;
            for (int i = 0; i < wildcardSuffix.length; i++) {
                String suffix = wildcardSuffix[i];
                if (h.length() > suffix.length()
                        && h.endsWith(suffix)) {
                    if (hDots < 0) hDots = countDots(h);
                    if (hDots == wildcardDots[i]) return true;
                }
            }
            return false;
        }
    }

    static boolean networkAllowed(Set<String> declared,
                                  Map<String, Boolean> granted,
                                  List<String> allowlist,
                                  List<String> userAllowlist,
                                  String host) {
        if (!allows(declared, granted, "network")) return false;
        if (allowlist == null) return true;
        if (hostMatches(host, allowlist)) return true;
        return userAllowlist != null
                && hostMatches(host, userAllowlist);
    }

    // ---- permission diff (update / re-import) ----

    static final class Diff {
        final List<String> added = new ArrayList<>();
        final List<String> removed = new ArrayList<>();
        final List<String> addedSensitive = new ArrayList<>();
        String allowlistChange = "unchanged";
    }

    static Diff diff(Set<String> oldDeclared, Set<String> newDeclared,
                     List<String> oldAllow, List<String> newAllow) {
        Diff d = new Diff();
        Set<String> o = oldDeclared == null
                ? new LinkedHashSet<>() : oldDeclared;
        Set<String> n = newDeclared == null
                ? new LinkedHashSet<>() : newDeclared;
        for (String p : PERMISSIONS) {
            if (n.contains(p) && !o.contains(p)) {
                d.added.add(p);
                if (isSensitive(p)) d.addedSensitive.add(p);
            }
            if (o.contains(p) && !n.contains(p)) d.removed.add(p);
        }
        if (oldAllow == null && newAllow != null) {
            d.allowlistChange = "tightened";
        } else if (oldAllow != null && newAllow == null) {
            d.allowlistChange = "loosened";
        } else if (oldAllow != null) {
            boolean addedHost = false;
            boolean removedHost = false;
            for (String h : newAllow) {
                if (!oldAllow.contains(h)) addedHost = true;
            }
            for (String h : oldAllow) {
                if (!newAllow.contains(h)) removedHost = true;
            }
            if (addedHost && removedHost) d.allowlistChange = "changed";
            else if (addedHost) d.allowlistChange = "loosened";
            else if (removedHost) d.allowlistChange = "tightened";
        }
        return d;
    }

    // ---- access log (metadata only, encoded "t|type|perm|host|result|detail") ----

    static String encodeLog(long t, String type, String perm,
                            String host, String result, String detail) {
        String cleanDetail = detail == null ? ""
                : LOG_DETAIL_BAD.matcher(
                        detail.toLowerCase(Locale.ROOT))
                        .replaceAll("").trim();
        if (cleanDetail.length() > 80) {
            cleanDetail = cleanDetail.substring(0, 80);
        }
        String cleanHost = host != null
                && LOG_HOST_OK.matcher(host).matches()
                ? host.toLowerCase(Locale.ROOT) : "";
        return t + "|" + type + "|" + (isKnown(perm) ? perm : "")
                + "|" + cleanHost + "|"
                + ("allow".equals(result) || "deny".equals(result)
                        ? result : "")
                + "|" + cleanDetail;
    }

    static List<String> appendLog(List<String> log, String entry,
                                  long now) {
        // Fast path: entries are appended in time order, so when
        // the oldest entry is inside retention and the cap is not
        // exceeded, nothing prunes — append in place instead of
        // copying and re-parsing up to 1000 entries per access-log
        // write. Any doubt (unparseable head, cap reached, expiry)
        // falls through to the exact prune below.
        if (log != null && entry != null
                && log.size() < LOG_MAX_ENTRIES
                && (log.isEmpty() || logTime(log.get(0)) >= 0
                        && logTime(log.get(0))
                                >= now - LOG_RETENTION_MS)) {
            log.add(entry);
            return log;
        }
        List<String> out = new ArrayList<>();
        if (log != null) out.addAll(log);
        if (entry != null) out.add(entry);
        return pruneLog(out, now);
    }

    private static long logTime(String entry) {
        if (entry == null) return -1L;
        int bar = entry.indexOf('|');
        if (bar <= 0) return -1L;
        try {
            return Long.parseLong(entry.substring(0, bar));
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    static List<String> pruneLog(List<String> log, long now) {
        List<String> out = new ArrayList<>();
        if (log == null) return out;
        long cutoff = now - LOG_RETENTION_MS;
        for (String e : log) {
            if (e == null) continue;
            int bar = e.indexOf('|');
            if (bar <= 0) continue;
            try {
                if (Long.parseLong(e.substring(0, bar)) >= cutoff) {
                    out.add(e);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (out.size() > LOG_MAX_ENTRIES) {
            return new ArrayList<>(out.subList(
                    out.size() - LOG_MAX_ENTRIES, out.size()));
        }
        return out;
    }

    // ---- one-tap revoke ----

    static Map<String, Boolean> revoke(Set<String> declared,
                                       Map<String, Boolean> granted,
                                       String scope, String perm) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        if (declared != null) {
            for (String p : PERMISSIONS) {
                if (!declared.contains(p)) continue;
                out.put(p, granted == null
                        || !Boolean.FALSE.equals(granted.get(p)));
            }
        }
        if ("one".equals(scope) && isKnown(perm)
                && out.containsKey(perm)) {
            out.put(perm, false);
        } else if ("app".equals(scope)) {
            for (String p : out.keySet()) out.put(p, false);
        } else if ("sensitive".equals(scope)) {
            for (String p : out.keySet()) {
                if (isSensitive(p)) out.put(p, false);
            }
        }
        return out;
    }
}
