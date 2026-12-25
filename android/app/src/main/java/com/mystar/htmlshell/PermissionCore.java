/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.ArrayList;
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

    static boolean isKnown(String perm) {
        if (perm == null) return false;
        for (String p : PERMISSIONS) if (p.equals(perm)) return true;
        return false;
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
     *  legacy migration; explicit false = revoked). */
    static Set<String> effective(Set<String> declared,
                                 Map<String, Boolean> granted) {
        Set<String> out = new LinkedHashSet<>();
        if (declared == null) {
            for (String p : BASELINE) out.add(p);
            return out;
        }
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
        return isKnown(perm) && effective(declared, granted).contains(perm);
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
            if (!host.matches("(\\*\\.)?[a-z0-9]([a-z0-9-]*[a-z0-9])?"
                    + "(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+")) continue;
            if (!out.contains(host)) out.add(host);
            if (out.size() >= 64) break;
        }
        return out;
    }

    static boolean hostMatches(String host, List<String> allowlist) {
        if (allowlist == null) return true;
        if (host == null || host.isEmpty()) return false;
        String h = host.toLowerCase(Locale.ROOT);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        for (String rule : allowlist) {
            if (rule.startsWith("*.")) {
                if (h.endsWith(rule.substring(1))
                        && h.split("\\.").length
                        == rule.split("\\.").length) return true;
            } else if (h.equals(rule)) return true;
        }
        return false;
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
                : detail.toLowerCase(Locale.ROOT)
                        .replaceAll("[^a-z _-]", "").trim();
        if (cleanDetail.length() > 80) {
            cleanDetail = cleanDetail.substring(0, 80);
        }
        String cleanHost = host != null
                && host.matches("[A-Za-z0-9.-]{1,253}")
                ? host.toLowerCase(Locale.ROOT) : "";
        return t + "|" + type + "|" + (isKnown(perm) ? perm : "")
                + "|" + cleanHost + "|"
                + ("allow".equals(result) || "deny".equals(result)
                        ? result : "")
                + "|" + cleanDetail;
    }

    static List<String> appendLog(List<String> log, String entry,
                                  long now) {
        List<String> out = new ArrayList<>();
        if (log != null) out.addAll(log);
        if (entry != null) out.add(entry);
        return pruneLog(out, now);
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
