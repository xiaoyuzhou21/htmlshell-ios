/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

/**
 * Desktop-JVM tests for Skill 中心 pure logic: built-in list,
 * install/share text, stardock://skill/<id> deep links and
 * .stardock-skill manifest parsing. Dialogs/clipboard/share/ZIP
 * reading need a device.
 *
 * Run: javac -encoding UTF-8 -d /tmp/t \
 *        app/src/main/java/com/mystar/htmlshell/SkillCenter.java \
 *        tests/SkillCenterTest.java
 *      java -cp /tmp/t com.mystar.htmlshell.SkillCenterTest
 */
public class SkillCenterTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static void checkThrows(Runnable r, String name) {
        try {
            r.run();
        } catch (IllegalArgumentException e) {
            passed++;
            System.out.println("ok - " + name);
            return;
        }
        throw new AssertionError("FAIL (no throw): " + name);
    }

    public static void main(String[] args) {
        check(SkillCenter.BUILTIN.length == 2, "two builtin skills");
        check("mobile".equals(
                SkillCenter.builtinById("stardock-mobile").platform),
                "mobile builtin");
        check("desktop".equals(
                SkillCenter.builtinById("stardock-desktop").platform),
                "desktop builtin");
        check(SkillCenter.builtinById("nope") == null, "unknown null");

        String zh = SkillCenter.installText(
                SkillCenter.builtinById("stardock-mobile"), false);
        check(zh.contains("skills/stardock-mobile/SKILL.md")
                && zh.contains("stardock://skill/stardock-mobile"),
                "zh install text");
        String en = SkillCenter.installText(
                SkillCenter.builtinById("stardock-desktop"), true);
        check(en.startsWith("Please install")
                && en.contains("stardock-desktop"), "en install text");
        check(SkillCenter.shareText(
                SkillCenter.builtinById("stardock-mobile"), false)
                .contains("安装指令"), "zh share text");
        check(SkillCenter.repoSkillUrl("stardock-mobile").equals(
                "https://github.com/xiaoyuzhou21/htmlshell-ios/blob/main"
                        + "/skills/stardock-mobile/SKILL.md"),
                "repo skill url");

        check("stardock-mobile".equals(SkillCenter.parseSkillDeepLink(
                "stardock://skill/stardock-mobile")), "deeplink path");
        check("stardock-desktop".equals(SkillCenter.parseSkillDeepLink(
                "stardock://skill?id=stardock-desktop")), "deeplink query");
        check("".equals(SkillCenter.parseSkillDeepLink(
                "stardock://skill")), "deeplink bare");
        check("unknown-x".equals(SkillCenter.parseSkillDeepLink(
                "stardock://skill/unknown-x")), "deeplink unknown kept");
        check(SkillCenter.parseSkillDeepLink(
                "stardock://import?url=x") == null, "import not skill");
        check(SkillCenter.parseSkillDeepLink(
                "https://example.com") == null, "https not skill");

        check(SkillCenter.isSkillFileName("My.stardock-skill"),
                "skill file name");
        check(!SkillCenter.isSkillFileName("x.stardock"),
                "stardock pkg not skill file");

        SkillCenter.Manifest m = SkillCenter.parseManifest(
                "{\"format\":\"stardock-skill\",\"formatVersion\":1,"
                        + "\"id\":\"demo\",\"name\":\"演示 Skill\","
                        + "\"version\":\"0.1.0\",\"platform\":\"mobile\","
                        + "\"author\":\"tester\"}");
        check("演示 Skill".equals(m.name) && "0.1.0".equals(m.version)
                && "mobile".equals(m.platform), "manifest parsed");
        SkillCenter.Manifest both = SkillCenter.parseManifest(
                "{\"format\":\"stardock-skill\",\"formatVersion\":1,"
                        + "\"name\":\"X\",\"platforms\":[\"mobile\","
                        + "\"desktop\"]}");
        check("all".equals(both.platform), "manifest platforms[] -> all");
        checkThrows(() -> SkillCenter.parseManifest(
                "{\"format\":\"other\",\"formatVersion\":1,"
                        + "\"name\":\"x\"}"), "wrong format rejected");
        checkThrows(() -> SkillCenter.parseManifest(
                "{\"format\":\"stardock-skill\",\"formatVersion\":2,"
                        + "\"name\":\"x\"}"), "formatVersion 2 rejected");
        checkThrows(() -> SkillCenter.parseManifest(
                "{\"format\":\"stardock-skill\",\"formatVersion\":1}"),
                "missing name rejected");
        checkThrows(() -> SkillCenter.parseManifest(
                "{\"format\":\"stardock-skill\",\"formatVersion\":1,"
                        + "\"name\":\"x\",\"platform\":\"watch\"}"),
                "unknown platform rejected");

        System.out.println("SkillCenterTest: " + passed + " passed");
    }
}
