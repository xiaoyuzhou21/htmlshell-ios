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

        // 完整备份往返：打包 -> 窥视 -> 解包到新配置
        File backupZip = new File(root, "full.sdbackup.zip");
        String manifest = "{\"format\":\"stardock-full-backup\","
                + "\"formatVersion\":1,\"profile\":{\"name\":\"测试应用\","
                + "\"entry\":\"index.html\"}}";
        String storage = "{\"localStorage\":[[\"save\",\"{\\\"level\\\":7}\"]],"
                + "\"indexedDB\":[],\"cookies\":[]}";
        String cookies = "[{\"name\":\"sid\",\"value\":\"x\","
                + "\"httpOnly\":true}]";
        ProfileSnapshots.exportFullBackup(profile, backupZip,
                manifest, storage, cookies);
        check(ProfileSnapshots.peekFullBackup(backupZip) != null,
                "peek full backup");
        check(ProfileSnapshots.peekFullBackup(out) == null,
                "plain export is not full backup");
        File profile2 = new File(root, "p2");
        write(new File(profile2, "www/index.html"), "old");
        ProfileSnapshots.FullBackup fb =
                ProfileSnapshots.unpackFullBackup(backupZip, profile2,
                        "index.html");
        check("v2".equals(read(new File(profile2, "www/index.html"))),
                "full backup restores site");
        check(fb.fileCount == 2, "full backup file count");
        String pending = read(new File(profile2,
                "pending-restore.json"));
        check(pending.contains("localStorage")
                && pending.contains("sid"),
                "pending restore carries storage+cookies");

        // 备份 entry 安全相对路径（同桌面/tools 口径）
        check("a/b.html".equals(
                ProfileSnapshots.safeBackupEntry("a/./b.html")),
                "safe entry normalized");
        check(ProfileSnapshots.safeBackupEntry(null) == null
                && ProfileSnapshots.safeBackupEntry("") == null,
                "absent entry -> null");
        for (String evil : new String[]{"../../etc/passwd",
                "/etc/passwd", "a\\..\\b.html", "C:/evil.html",
                ".. /outside.html", "index.html:ads", "CON.html"}) {
            check(ProfileSnapshots.safeBackupEntry(evil) == null,
                    "evil entry refused: " + evil);
        }
        // entryHint 穿越/声明入口缺失：unpack 整包拒绝且不动旧站
        for (String evilHint : new String[]{"../../outside.html",
                "nope.html"}) {
            boolean refused = false;
            try {
                ProfileSnapshots.unpackFullBackup(backupZip, profile2,
                        evilHint);
            } catch (java.io.IOException e) {
                refused = true;
            }
            check(refused, "unpack refuses entryHint " + evilHint);
            check("v2".equals(read(new File(profile2,
                    "www/index.html"))), "old site intact");
        }

        // 回归（审计 P1）：快照已满 5 个时回滚到最旧快照，
        // 回滚前自动快照的 prune 不得删掉目标，更不得换入空站。
        File profile3 = new File(root, "p3");
        File www3 = new File(profile3, "www");
        write(new File(www3, "index.html"), "oldest");
        ProfileSnapshots.Meta oldest = ProfileSnapshots.snapshot(
                profile3, "index.html", "最旧");
        for (int i = 0; i < 4; i++) {
            Thread.sleep(2);
            write(new File(www3, "index.html"), "v" + i);
            ProfileSnapshots.snapshot(profile3, "index.html",
                    "s" + i);
        }
        check(ProfileSnapshots.list(profile3).size()
                == ProfileSnapshots.MAX_SNAPSHOTS,
                "at snapshot cap before rollback");
        write(new File(www3, "index.html"), "current");
        ProfileSnapshots.rollback(profile3, oldest.id,
                "index.html");
        check("oldest".equals(read(new File(www3, "index.html"))),
                "rollback to oldest at cap restores target, "
                        + "not an empty site");
        check(ProfileSnapshots.list(profile3).size()
                <= ProfileSnapshots.MAX_SNAPSHOTS,
                "prune back to cap after rollback");

        String id = ProfileSnapshots.list(profile).get(0).id;
        check(ProfileSnapshots.delete(profile, id), "delete snapshot");
        check(!ProfileSnapshots.delete(profile, "../evil"),
                "path traversal id refused");
        System.out.println("ProfileSnapshotsTest: " + passed + " passed");
    }
}
