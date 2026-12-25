/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Skill 中心 pure logic (see docs/skill-center.md): the built-in
 * skill list, install/share text, stardock://skill/<id> deep-link
 * parsing and .stardock-skill manifest parsing. No Android types on
 * purpose so the desktop-JVM tests can pin it; MainActivity owns the
 * dialogs, clipboard, share sheet and ZIP reading. Nothing here
 * executes package code or installs anything silently.
 */
final class SkillCenter {

    static final String REPO =
            "https://github.com/xiaoyuzhou21/htmlshell-ios";
    static final int MAX_ENTRIES = 200;
    static final long MAX_TOTAL_BYTES = 10L * 1024 * 1024;
    static final int MAX_MANIFEST_BYTES = 64 * 1024;
    static final int MAX_MARKDOWN_BYTES = 512 * 1024;

    static final class Skill {
        final String id;
        final String platform; // mobile | desktop
        final String nameZh;
        final String nameEn;
        final String descZh;
        final String descEn;
        final String triggerZh;
        final String triggerEn;

        Skill(String id, String platform, String nameZh, String nameEn,
              String descZh, String descEn,
              String triggerZh, String triggerEn) {
            this.id = id;
            this.platform = platform;
            this.nameZh = nameZh;
            this.nameEn = nameEn;
            this.descZh = descZh;
            this.descEn = descEn;
            this.triggerZh = triggerZh;
            this.triggerEn = triggerEn;
        }

        String name(boolean english) {
            return english ? nameEn : nameZh;
        }

        String desc(boolean english) {
            return english ? descEn : descZh;
        }
    }

    static final Skill[] BUILTIN = {
            new Skill("stardock-mobile", "mobile",
                    "星坞手机端 Skill", "StarDock Mobile Skill",
                    "在手机上跟 AI 说一句话，写好 HTML 并导入星坞验收（iOS / Android）。",
                    "Write HTML with your AI on the phone and import it "
                            + "into StarDock (iOS / Android).",
                    "星坞 / 在手机上写 HTML",
                    "StarDock / writing HTML on my phone"),
            new Skill("stardock-desktop", "desktop",
                    "星坞电脑端 Skill", "StarDock Desktop Skill",
                    "电脑版安装、开发预览、发送到手机与局域网联机（Mac / Windows）。",
                    "Desktop install, dev preview, send-to-phone and LAN "
                            + "multiplayer (Mac / Windows).",
                    "星坞电脑版 / 把页面推到手机",
                    "StarDock desktop / pushing a page to my phone"),
    };

    static Skill builtinById(String id) {
        if (id == null) return null;
        for (Skill s : BUILTIN) {
            if (s.id.equals(id)) return s;
        }
        return null;
    }

    static String repoSkillUrl(String id) {
        return REPO + "/blob/main/skills/" + id + "/SKILL.md";
    }

    static String deepLink(String id) {
        return "stardock://skill/" + id;
    }

    /** One-tap install instruction: paste it to the AI assistant. */
    static String installText(Skill skill, boolean english) {
        String url = repoSkillUrl(skill.id);
        if (english) {
            return "Please install the " + skill.nameEn + " (" + skill.id
                    + ") for me: open " + url
                    + " , save its contents as a skill named " + skill.id
                    + " (SKILL.md), and follow it whenever I mention "
                    + skill.triggerEn + ". Deep link: " + deepLink(skill.id);
        }
        return "请帮我安装" + skill.nameZh + "（" + skill.id + "）：打开 "
                + url + " ，把内容保存为名为 " + skill.id
                + " 的 Skill（SKILL.md），之后我提到" + skill.triggerZh
                + "时按它执行。深链：" + deepLink(skill.id);
    }

    /** One-tap share text (system share sheet). */
    static String shareText(Skill skill, boolean english) {
        if (english) {
            return skill.nameEn + " (" + skill.id + "): " + skill.descEn
                    + "\nSkill page: " + repoSkillUrl(skill.id)
                    + "\nOpen in StarDock: " + deepLink(skill.id)
                    + "\nInstall: " + installText(skill, true);
        }
        return skill.nameZh + "（" + skill.id + "）：" + skill.descZh
                + "\nSkill 页：" + repoSkillUrl(skill.id)
                + "\n在星坞中打开：" + deepLink(skill.id)
                + "\n安装指令：" + installText(skill, false);
    }

    static String platformLabel(String platform, boolean english) {
        String p = platform == null ? "all"
                : platform.toLowerCase(Locale.ROOT);
        if (english) {
            return "mobile".equals(p) ? "Mobile (iOS / Android)"
                    : "desktop".equals(p) ? "Desktop (Mac / Windows)"
                    : "All platforms";
        }
        return "mobile".equals(p) ? "手机（iOS / Android）"
                : "desktop".equals(p) ? "电脑（Mac / Windows）" : "全平台";
    }

    static boolean isSkillFileName(String name) {
        return name != null && name.trim().toLowerCase(Locale.ROOT)
                .endsWith(".stardock-skill");
    }

    /**
     * Parse stardock://skill/<id> or stardock://skill?id=<id>.
     * Returns the id (possibly "" for a bare link, possibly unknown —
     * the caller opens the list and says so), or null when the link
     * is not a skill deep link at all.
     */
    static String parseSkillDeepLink(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        int ws = -1;
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) { ws = i; break; }
        }
        if (ws >= 0) s = s.substring(0, ws);
        String lower = s.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("stardock://")) return null;
        String rest = s.substring("stardock://".length());
        String query = "";
        int q = rest.indexOf('?');
        if (q >= 0) {
            query = rest.substring(q + 1);
            rest = rest.substring(0, q);
        }
        int hash = rest.indexOf('#');
        if (hash >= 0) rest = rest.substring(0, hash);
        while (rest.startsWith("/")) rest = rest.substring(1);
        int slash = rest.indexOf('/');
        String action = (slash >= 0 ? rest.substring(0, slash) : rest)
                .toLowerCase(Locale.ROOT);
        if (!"skill".equals(action)) return null;
        String id = slash >= 0 ? rest.substring(slash + 1) : "";
        int nextSlash = id.indexOf('/');
        if (nextSlash >= 0) id = id.substring(0, nextSlash);
        if (id.isEmpty() && !query.isEmpty()) {
            for (String pair : query.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0 && pair.substring(0, eq)
                        .equalsIgnoreCase("id")) {
                    id = pair.substring(eq + 1);
                    break;
                }
            }
        }
        return decode(id).toLowerCase(Locale.ROOT);
    }

    private static String decode(String s) {
        try {
            return java.net.URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    /** Parsed .stardock-skill manifest.json. */
    static final class Manifest {
        String id = "";
        String name = "";
        String version = "";
        String platform = "all"; // mobile | desktop | all
        String author = "";
        String description = "";
    }

    /**
     * Parse + validate manifest.json. Throws IllegalArgumentException
     * with a user-facing (Chinese) reason on any problem.
     */
    static Manifest parseManifest(String json) {
        if (json == null) {
            throw new IllegalArgumentException("manifest.json 是空的");
        }
        String format = jsonString(json, "format");
        if (!"stardock-skill".equals(format)) {
            throw new IllegalArgumentException(
                    "不是 .stardock-skill 包（manifest.format 应为 stardock-skill）");
        }
        Integer formatVersion = jsonInt(json, "formatVersion");
        if (formatVersion == null || formatVersion != 1) {
            throw new IllegalArgumentException(
                    "不支持的 Skill 包格式版本（formatVersion="
                            + formatVersion + "），请升级星坞后重试");
        }
        Manifest m = new Manifest();
        m.name = trimTo(jsonString(json, "name"), 80);
        if (m.name.isEmpty()) {
            throw new IllegalArgumentException("manifest.json 缺少 name");
        }
        m.id = trimTo(jsonString(json, "id"), 80);
        m.version = trimTo(jsonString(json, "version"), 40);
        m.author = trimTo(jsonString(json, "author"), 80);
        m.description = trimTo(jsonString(json, "description"), 300);
        String platform = jsonString(json, "platform");
        if (platform == null || platform.trim().isEmpty()) {
            List<String> platforms = jsonStringArray(json, "platforms");
            if (platforms.contains("mobile")
                    && platforms.contains("desktop")) {
                platform = "all";
            } else if (!platforms.isEmpty()) {
                platform = platforms.get(0);
            } else {
                platform = "all";
            }
        }
        platform = platform.trim().toLowerCase(Locale.ROOT);
        if (!"mobile".equals(platform) && !"desktop".equals(platform)
                && !"all".equals(platform)) {
            throw new IllegalArgumentException(
                    "manifest.json 的 platform 不认识：" + platform);
        }
        m.platform = platform;
        return m;
    }

    private static String trimTo(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    /*
     * Tiny JSON field readers (top-level object only, string / int /
     * string-array values with standard escapes). Enough for the
     * flat manifest; anything malformed reads as missing and the
     * validation above rejects the package.
     */
    private static int valueStart(String json, String key) {
        String needle = "\"" + key + "\"";
        int at = json.indexOf(needle);
        while (at >= 0) {
            int i = at + needle.length();
            while (i < json.length()
                    && Character.isWhitespace(json.charAt(i))) i++;
            if (i < json.length() && json.charAt(i) == ':') {
                i++;
                while (i < json.length()
                        && Character.isWhitespace(json.charAt(i))) i++;
                return i;
            }
            at = json.indexOf(needle, at + 1);
        }
        return -1;
    }

    static String jsonString(String json, String key) {
        int i = valueStart(json, key);
        if (i < 0 || i >= json.length() || json.charAt(i) != '"') {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        i++;
        while (i < json.length()) {
            char c = json.charAt(i++);
            if (c == '"') return sb.toString();
            if (c == '\\' && i < json.length()) {
                char e = json.charAt(i++);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (i + 4 <= json.length()) {
                            try {
                                sb.append((char) Integer.parseInt(
                                        json.substring(i, i + 4), 16));
                            } catch (NumberFormatException ignored) {
                                // keep going; validation decides
                            }
                            i += 4;
                        }
                        break;
                    default: sb.append(e); break;
                }
            } else {
                sb.append(c);
            }
        }
        return null; // unterminated
    }

    static Integer jsonInt(String json, String key) {
        int i = valueStart(json, key);
        if (i < 0) return null;
        int start = i;
        if (i < json.length() && json.charAt(i) == '-') i++;
        while (i < json.length()
                && Character.isDigit(json.charAt(i))) i++;
        if (i == start) return null;
        try {
            return Integer.parseInt(json.substring(start, i));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static List<String> jsonStringArray(String json, String key) {
        List<String> out = new ArrayList<>();
        int i = valueStart(json, key);
        if (i < 0 || i >= json.length() || json.charAt(i) != '[') {
            return out;
        }
        int end = json.indexOf(']', i);
        if (end < 0) return out;
        String body = json.substring(i, end + 1);
        int at = 0;
        while (true) {
            int open = body.indexOf('"', at);
            if (open < 0) break;
            // Reuse jsonString on a synthetic object for escapes.
            String v = jsonString("{\"v\":" + body.substring(open) + "}", "v");
            if (v == null) break;
            out.add(v.toLowerCase(Locale.ROOT));
            at = open + v.length() + 2;
            if (at >= body.length()) break;
        }
        return out;
    }
}
