/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipFile;

/** Desktop-JVM tests for ProfileSnapshots.
 *  Run: javac -encoding UTF-8 -d /tmp/t \
 *         app/src/main/java/com/mystar/htmlshell/ProfileSnapshots.java \
 *         tests/ProfileSnapshotsTest.java
 *       java -cp /tmp/t com.mystar.htmlshell.ProfileSnapshotsTest */
public class ProfileSnapshotsTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static void write(File f, String text) throws Exception {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()),
                StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        File root = Files.createTempDirectory("snap-test").toFile();
        File profile = new File(root, "p1");
        File www = new File(profile, "www");
        write(new File(www, "index.html"), "v1");
        write(new File(www, "assets/a.txt"), "A");

        ProfileSnapshots.Meta s1 = ProfileSnapshots.snapshot(
                profile, "index.html", "第一版");
        check(s1.files == 2, "snapshot counts files");
        check(ProfileSnapshots.list(profile).size() == 1, "list 1");

        write(new File(www, "index.html"), "v2");
        ProfileSnapshots.Meta backup = ProfileSnapshots.rollback(
                profile, s1.id, "index.html");
        check("v1".equals(read(new File(www, "index.html"))),
                "rollback restores v1");
        check(backup != null, "rollback keeps pre-rollback snapshot");
        // 回滚本身可再回滚（交换语义）
        ProfileSnapshots.rollback(profile, backup.id, "index.html");
        check("v2".equals(read(new File(www, "index.html"))),
                "rollback of rollback restores v2");

        // 保留上限 5
        for (int i = 0; i < 8; i++) {
            Thread.sleep(2);
            ProfileSnapshots.snapshot(profile, "index.html", "s" + i);
        }
        check(ProfileSnapshots.list(profile).size()
                == ProfileSnapshots.MAX_SNAPSHOTS, "prune to 5");

        // 入口缺失拒绝快照
        boolean threw = false;
        try {
            ProfileSnapshots.snapshot(profile, "nope.html", "x");
        } catch (Exception e) {
            threw = true;
        }
        check(threw, "missing entry refused");

        // 导出 zip：profile.json 如实标注 storageExported=false
        File out = new File(root, "export.zip");
        ProfileSnapshots.exportZip(profile, out, "测试应用",
                "index.html", "{\"name\":\"测试应用\"}");
        try (ZipFile zip = new ZipFile(out)) {
            check(zip.getEntry("www/index.html") != null, "export has www");
            String meta = new String(zip.getInputStream(
                    zip.getEntry("profile.json")).readAllBytes(),
                    StandardCharsets.UTF_8);
            check(meta.contains("\"storageExported\": false"),
                    "export labels web storage not exported");
        }

        String id = ProfileSnapshots.list(profile).get(0).id;
        check(ProfileSnapshots.delete(profile, id), "delete snapshot");
        check(!ProfileSnapshots.delete(profile, "../evil"),
                "path traversal id refused");
        System.out.println("ProfileSnapshotsTest: " + passed + " passed");
    }
}
