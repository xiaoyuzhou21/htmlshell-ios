/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Developer-convenience pure logic (desktop-JVM testable, no Android
 * types): clipboard HTML/URL classification for the one-tap import
 * hint, the recent-imports list codec, and the dev-log report that
 * the user copies/shares back to an AI for debugging.
 *
 * Nothing here imports anything or grants a permission: classifying
 * clipboard text only decides whether to SHOW a hint. The import
 * itself still goes through the normal confirmation flow
 * (undeclared-permission confirm / .stardock permission dialog /
 * overwrite confirm), which this class cannot bypass.
 */
public final class DevConvenience {
    public static final int CLIP_NONE = 0;
    public static final int CLIP_HTML = 1;
    public static final int CLIP_URL = 2;

    /** Clipboard text longer than this is never auto-hinted (the
     *  manual paste/clipboard entries keep their own limits). */
    public static final int MAX_HINT_CHARS = 2_000_000;
    /** Only the head is scanned for HTML markers/title. */
    private static final int SCAN_CHARS = 65_536;
    public static final int MAX_RECENT = 8;
    /** Dev report caps: small enough to paste into any chat AI. */
    public static final int MAX_REPORT_LOG_LINES = 120;
    public static final int MAX_REPORT_CHARS = 24_000;

    private DevConvenience() {
    }

    public static final class ClipHint {
        public int kind = CLIP_NONE;
        /** Extracted <title> for HTML, host for URL, else "". */
        public String title = "";
        public int chars = 0;
        /** Stable fingerprint so "ignore" sticks to this content. */
        public String fingerprint = "";
    }

    /**
     * Classify clipboard text. URL = a single http(s) token (a link
     * buried in prose is not auto-hinted). HTML = a doctype/html/
     * head/body marker, or a matched pair of block tags, so a stray
     * "&lt;div&gt;" in a chat message does not trigger the hint.
     */
    public static ClipHint classifyClipboard(String text) {
        ClipHint hint = new ClipHint();
        if (text == null) return hint;
        String trimmed = text.trim();
        hint.chars = trimmed.length();
        if (trimmed.isEmpty() || trimmed.length() > MAX_HINT_CHARS) {
            return hint;
        }
        hint.fingerprint = fingerprint(trimmed);
        if (trimmed.length() <= 4096
                && !containsWhitespace(trimmed)
                && (startsWithIgnoreCase(trimmed, "http://")
                || startsWithIgnoreCase(trimmed, "https://"))) {
            hint.kind = CLIP_URL;
            hint.title = urlHost(trimmed);
            return hint;
        }
        String head = trimmed.length() > SCAN_CHARS
                ? trimmed.substring(0, SCAN_CHARS) : trimmed;
        String lower = head.toLowerCase(Locale.ROOT);
        boolean strong = lower.contains("<!doctype html")
                || lower.contains("<html")
                || lower.contains("<head")
                || lower.contains("<body");
        boolean paired = (lower.contains("<div")
                && lower.contains("</div>"))
                || (lower.contains("<script")
                && lower.contains("</script>"))
                || (lower.contains("<style")
                && lower.contains("</style>"))
                || (lower.contains("<section")
                && lower.contains("</section>"))
                || (lower.contains("<main")
                && lower.contains("</main>"));
        if (strong || paired) {
            hint.kind = CLIP_HTML;
            hint.title = extractTitle(head);
        }
        return hint;
    }

    /** First <title>…</title> text, entity-light, capped. */
    public static String extractTitle(String html) {
        if (html == null) return "";
        String lower = html.toLowerCase(Locale.ROOT);
        int open = lower.indexOf("<title");
        if (open < 0) return "";
        int gt = lower.indexOf('>', open);
        int close = lower.indexOf("</title>", open);
        if (gt < 0 || close <= gt) return "";
        String raw = html.substring(gt + 1, close)
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&amp;", "&");
        String title = raw.replaceAll("\\s+", " ").trim();
        return title.length() > 60 ? title.substring(0, 60) : title;
    }

    /** FNV-1a over length + head/tail sample: cheap, stable. */
    public static String fingerprint(String text) {
        if (text == null) return "";
        long hash = 0xcbf29ce484222325L;
        int n = text.length();
        int head = Math.min(n, 4096);
        for (int i = 0; i < head; i++) {
            hash ^= text.charAt(i);
            hash *= 0x100000001b3L;
        }
        for (int i = Math.max(head, n - 1024); i < n; i++) {
            hash ^= text.charAt(i);
            hash *= 0x100000001b3L;
        }
        return n + ":" + Long.toHexString(hash);
    }

    private static boolean containsWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return true;
        }
        return false;
    }

    private static boolean startsWithIgnoreCase(String s, String p) {
        return s.length() >= p.length()
                && s.substring(0, p.length()).equalsIgnoreCase(p);
    }

    private static String urlHost(String url) {
        int scheme = url.indexOf("://");
        if (scheme < 0) return "";
        String rest = url.substring(scheme + 3);
        int end = rest.length();
        for (char c : new char[]{'/', '?', '#', ':'}) {
            int i = rest.indexOf(c);
            if (i >= 0 && i < end) end = i;
        }
        String host = rest.substring(0, end);
        return host.length() > 60 ? host.substring(0, 60) : host;
    }

    // ------------------------------------------------ recent imports

    public static final class RecentImport {
        public String profileId = "";
        public String name = "";
        /** Sanitised source label: file/clipboard/paste/url/… */
        public String source = "";
        public long atMillis = 0;
    }

    /**
     * Keep only the first token of an import source string and strip
     * anything URL/path-like: sources such as "url https://…" must
     * never persist the full link into the recent list or a report.
     */
    public static String sanitizeSource(String source) {
        if (source == null) return "";
        String token = source.trim().split("\\s+")[0]
                .toLowerCase(Locale.ROOT);
        token = token.replaceAll("[^a-z0-9_-]", "");
        return token.length() > 24 ? token.substring(0, 24) : token;
    }

    /** Newest first, deduped by profile, capped at MAX_RECENT. */
    public static List<RecentImport> pushRecent(
            List<RecentImport> existing, RecentImport item) {
        List<RecentImport> out = new ArrayList<>();
        if (item == null || item.profileId == null
                || item.profileId.isEmpty()) {
            if (existing != null) out.addAll(existing);
            return out;
        }
        RecentImport clean = new RecentImport();
        clean.profileId = item.profileId;
        clean.name = cleanField(item.name, 60);
        clean.source = sanitizeSource(item.source);
        clean.atMillis = item.atMillis;
        out.add(clean);
        if (existing != null) {
            for (RecentImport r : existing) {
                if (r == null || clean.profileId.equals(r.profileId)) {
                    continue;
                }
                out.add(r);
                if (out.size() >= MAX_RECENT) break;
            }
        }
        return out;
    }

    private static String cleanField(String s, int cap) {
        if (s == null) return "";
        String v = s.replace('\t', ' ').replace('\n', ' ')
                .replace('\r', ' ').trim();
        return v.length() > cap ? v.substring(0, cap) : v;
    }

    /** Tab-separated lines; fields are pre-cleaned of tabs/newlines. */
    public static String encodeRecent(List<RecentImport> list) {
        StringBuilder sb = new StringBuilder();
        if (list == null) return "";
        for (RecentImport r : list) {
            if (r == null || r.profileId == null
                    || r.profileId.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(cleanField(r.profileId, 128)).append('\t')
                    .append(cleanField(r.name, 60)).append('\t')
                    .append(sanitizeSource(r.source)).append('\t')
                    .append(r.atMillis);
        }
        return sb.toString();
    }

    public static List<RecentImport> decodeRecent(String encoded) {
        List<RecentImport> out = new ArrayList<>();
        if (encoded == null || encoded.isEmpty()) return out;
        for (String line : encoded.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 4 || f[0].trim().isEmpty()) continue;
            RecentImport r = new RecentImport();
            r.profileId = f[0].trim();
            r.name = cleanField(f[1], 60);
            r.source = sanitizeSource(f[2]);
            try {
                r.atMillis = Long.parseLong(f[3].trim());
            } catch (NumberFormatException ignored) {
                r.atMillis = 0;
            }
            out.add(r);
            if (out.size() >= MAX_RECENT) break;
        }
        return out;
    }

    // ------------------------------------------------- dev log report

    /** Handoff format version shared by phone/desktop/PWA/CLI/MCP
     *  so any agent can parse the block and continue seamlessly. */
    public static final int HANDOFF_VERSION = 1;

    private static String jsonEscape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.ROOT,
                                "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    /**
     * Machine-readable handoff block (fenced ```stardock-handoff):
     * one JSON object an agent on any tool (chat AI, CLI, MCP,
     * desktop, PWA) can parse to continue without re-asking the
     * environment. Contains no log body, no URLs, no device ids.
     */
    public static String handoffBlock(String kind, String platform,
                                      String appVersion,
                                      String profileName,
                                      String entry,
                                      List<RecentImport> recent) {
        StringBuilder sb = new StringBuilder();
        sb.append("```stardock-handoff\n{");
        sb.append("\"format\":\"stardock-handoff\"");
        sb.append(",\"version\":").append(HANDOFF_VERSION);
        sb.append(",\"kind\":\"").append(jsonEscape(kind)).append('"');
        sb.append(",\"platform\":\"")
                .append(jsonEscape(platform)).append('"');
        sb.append(",\"appVersion\":\"")
                .append(jsonEscape(appVersion)).append('"');
        sb.append(",\"profile\":\"")
                .append(jsonEscape(profileName)).append('"');
        sb.append(",\"entry\":\"")
                .append(jsonEscape(entry)).append('"');
        sb.append(",\"recentImports\":[");
        int shown = 0;
        if (recent != null) {
            for (RecentImport r : recent) {
                if (r == null) continue;
                if (shown > 0) sb.append(',');
                sb.append("{\"name\":\"")
                        .append(jsonEscape(r.name)).append('"');
                sb.append(",\"source\":\"")
                        .append(jsonEscape(r.source)).append('"');
                sb.append(",\"at\":").append(r.atMillis).append('}');
                if (++shown >= 3) break;
            }
        }
        sb.append("],\"nextAction\":\"fix-and-redeliver\"");
        sb.append(",\"deliver\":\"stardock-package\"");
        sb.append("}\n```");
        return sb.toString();
    }

    /**
     * One-tap copyable instruction that hands the current context
     * to the next tool/agent: paste it into any chat AI / CLI /
     * MCP client and it can continue the same job.
     */
    public static String buildHandoffInstruction(
            String platform, String appVersion, String profileName,
            String entry, List<RecentImport> recent) {
        StringBuilder sb = new StringBuilder();
        sb.append("【星坞 StarDock 交接指令 · handoff v")
                .append(HANDOFF_VERSION).append("】\n");
        sb.append(handoffBlock("handoff", platform, appVersion,
                profileName, entry, recent)).append('\n');
        sb.append("请接续上面的星坞应用继续开发：先按交接块确认平台/")
                .append("版本/配置/入口与最近导入，不要让我重复交代环境。")
                .append("我要做的事：（在这里补一句需求）\n");
        sb.append("交付要求：默认给 .stardock 包（单文件 HTML 也打包，")
                .append("我明确要 HTML 时给 HTML）；版本号递增；")
                .append("只声明真用到的权限，导入确认不绕过；")
                .append("改完说明改了什么，并附新的交接块方便下个工具接续。");
        return sb.toString();
    }

    /**
     * The paste-back-to-AI report: machine-readable handoff block
     * first (agents parse it), then what to fix, the environment,
     * recent imports, and the log tail. The caller passes an
     * already-scrubbed log (CrashLog rules); this only bounds size
     * and frames it so any chat AI can act on it in one paste.
     */
    public static String buildDevReport(String platform,
                                        String appVersion,
                                        String profileName,
                                        String entry,
                                        List<RecentImport> recent,
                                        String logTail) {
        StringBuilder sb = new StringBuilder();
        sb.append("【星坞 StarDock 开发日志回传 · handoff v")
                .append(HANDOFF_VERSION).append("】\n");
        sb.append(handoffBlock("dev-log", platform, appVersion,
                profileName, entry, recent)).append('\n');
        sb.append("请根据下面的日志定位问题，直接给出修复后的完整新版")
                .append("（.stardock 包或单文件 HTML），并说明改了什么；")
                .append("不要让我改代码或配环境。\n");
        sb.append("平台：").append(orUnknown(platform))
                .append(" · 星坞版本：").append(orUnknown(appVersion))
                .append("\n当前配置：").append(orUnknown(profileName))
                .append(" · 入口：").append(orUnknown(entry))
                .append('\n');
        if (recent != null && !recent.isEmpty()) {
            sb.append("最近导入：");
            int shown = 0;
            for (RecentImport r : recent) {
                if (r == null) continue;
                if (shown > 0) sb.append("；");
                sb.append(r.name.isEmpty() ? "(未命名)" : r.name);
                if (!r.source.isEmpty()) {
                    sb.append("（").append(r.source).append('）');
                }
                if (++shown >= 3) break;
            }
            sb.append('\n');
        }
        sb.append("我遇到的问题：（在这里补一句现象，例如点了没反应/白屏）\n");
        sb.append("---- 日志（最近在最下面）----\n");
        sb.append(tailLines(logTail, MAX_REPORT_LOG_LINES));
        String report = sb.toString();
        if (report.length() > MAX_REPORT_CHARS) {
            // Keep the framing head, cut the middle of the log.
            int keepHead = 1200;
            report = report.substring(0, keepHead)
                    + "\n…（日志过长已截断）…\n"
                    + report.substring(report.length()
                    - (MAX_REPORT_CHARS - keepHead));
        }
        return report;
    }

    private static String orUnknown(String s) {
        return s == null || s.trim().isEmpty() ? "(未知)" : s.trim();
    }

    public static String tailLines(String text, int maxLines) {
        if (text == null || text.isEmpty()) return "(暂无日志)";
        String[] lines = text.split("\n");
        if (lines.length <= maxLines) return text;
        StringBuilder sb = new StringBuilder();
        sb.append("…（更早的 ").append(lines.length - maxLines)
                .append(" 行已省略）\n");
        for (int i = lines.length - maxLines; i < lines.length; i++) {
            if (i > lines.length - maxLines) sb.append('\n');
            sb.append(lines[i]);
        }
        return sb.toString();
    }
}
