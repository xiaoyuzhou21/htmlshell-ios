/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Desktop-JVM regression tests for the corrupt-registry data-loss
 * chain: profiles.json AND profiles.json.bak both unparseable (or
 * the registry unreadable while profiles/ still holds real
 * profile directories) must NOT lead to save() overwriting the
 * .bak evidence with a lone default profile, nor to
 * orphanProfileDirs() cleanup deleting every real profile
 * directory. A genuine first install must behave as before.
 *
 * Note: android.jar's org.json is a stub on the desktop JVM, so a
 * VALID registry cannot be parsed here (parseFile returns null,
 * exactly like unparseable content). That is enough to drive the
 * corrupt paths end-to-end; the readable-registry branches are
 * pinned by the isRegistryCorrupt truth table below and by the
 * on-device checklist. For the same reason save() cannot succeed
 * here -- the assertions check that in the corrupt state it does
 * not even create/overwrite the registry files.
 *
 * Run: javac -encoding UTF-8 -cp <android.jar> \
 *        -sourcepath app/src/main/java -d /tmp/t \
 *        tests/ProfilesCorruptTest.java
 *      java -cp /tmp/t:<android.jar> \
 *        com.mystar.htmlshell.ProfilesCorruptTest
 */
public class ProfilesCorruptTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        passed++;
        System.out.println("ok - " + name);
    }

    private static void write(File f, String content) throws Exception {
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()),
                StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        // ---- isRegistryCorrupt truth table ----
        // (metaReadable, bakReadable, metaContent, bakContent, dirs)
        check(!Profiles.isRegistryCorrupt(false, false,
                        false, false, false),
                "first install is not corrupt");
        check(!Profiles.isRegistryCorrupt(false, false,
                        true, false, false),
                "single corrupt main, no dirs: not corrupt");
        check(!Profiles.isRegistryCorrupt(false, false,
                        false, true, false),
                "single corrupt bak, no dirs: not corrupt");
        check(Profiles.isRegistryCorrupt(false, false,
                        true, true, false),
                "double corrupt is corrupt even without dirs");
        check(Profiles.isRegistryCorrupt(false, false,
                        false, false, true),
                "registry missing but profile dirs exist: corrupt");
        check(Profiles.isRegistryCorrupt(false, false,
                        true, false, true),
                "corrupt main + profile dirs: corrupt");
        check(!Profiles.isRegistryCorrupt(true, false,
                        true, true, true),
                "readable main is never corrupt");
        check(!Profiles.isRegistryCorrupt(false, true,
                        true, true, true),
                "readable bak is never corrupt");

        // ---- hasProfileDirs / preserveAsCorrupt primitives ----
        File prim = Files.createTempDirectory("hs-corrupt-prim").toFile();
        check(!Profiles.hasProfileDirs(new File(prim, "nope")),
                "missing profiles root: no dirs");
        File root = new File(prim, "profiles");
        //noinspection ResultOfMethodCallIgnored
        root.mkdirs();
        check(!Profiles.hasProfileDirs(root), "empty root: no dirs");
        write(new File(root, "stray.txt"), "x");
        check(!Profiles.hasProfileDirs(root),
                "stray file is not a profile dir");
        //noinspection ResultOfMethodCallIgnored
        new File(root, "real1").mkdirs();
        check(Profiles.hasProfileDirs(root), "real dir detected");

        File meta = new File(prim, "profiles.json");
        write(meta, "GARBAGE-1");
        File kept = Profiles.preserveAsCorrupt(meta);
        check(kept != null && "profiles.json.corrupt".equals(
                        kept.getName()) && !meta.exists()
                        && "GARBAGE-1".equals(read(kept)),
                "preserve renames to .corrupt, content intact");
        write(meta, "GARBAGE-2");
        File kept2 = Profiles.preserveAsCorrupt(meta);
        check(kept2 != null && "profiles.json.corrupt.1".equals(
                        kept2.getName())
                        && "GARBAGE-1".equals(read(kept))
                        && "GARBAGE-2".equals(read(kept2)),
                "second preserve never overwrites earlier evidence");
        check(Profiles.preserveAsCorrupt(meta) == null,
                "missing file: nothing to preserve");
        write(meta, "");
        check(Profiles.preserveAsCorrupt(meta) == null,
                "empty file: nothing to preserve");

        // ---- End-to-end: double corrupt + real profile dir ----
        File dir = Files.createTempDirectory("hs-corrupt-e2e").toFile();
        write(new File(dir, "profiles.json"), "GARBAGE-META");
        write(new File(dir, "profiles.json.bak"), "GARBAGE-BAK");
        File realWww = new File(dir, "profiles/real1/www");
        write(new File(realWww, "index.html"), "<html>real</html>");

        Profiles p = new Profiles(dir);
        check(p.registryCorrupt, "double corrupt sets corrupt flag");
        check(p.list.size() == 1
                        && Profiles.DEFAULT_ID.equals(p.list.get(0).id),
                "in-memory default keeps app usable");
        check("GARBAGE-META".equals(
                        read(new File(dir, "profiles.json.corrupt"))),
                "main evidence preserved as .corrupt");
        check("GARBAGE-BAK".equals(
                        read(new File(dir, "profiles.json.bak.corrupt"))),
                "bak evidence preserved as .bak.corrupt");
        check(!new File(dir, "profiles.json").exists()
                        && !new File(dir, "profiles.json.bak").exists(),
                "constructor did not save over the evidence");
        check(!p.save(), "save() refuses while corrupt");
        check(!new File(dir, "profiles.json").exists()
                        && !new File(dir, "profiles.json.bak").exists(),
                "refused save created no registry files");
        check(p.orphanProfileDirs().isEmpty(),
                "orphan cleanup skipped while corrupt");
        check(new File(realWww, "index.html").isFile(),
                "real profile directory untouched");

        // Next launch: registry files are gone (renamed), but the
        // real dirs remain, so the guard must re-engage and the
        // evidence must survive untouched.
        Profiles p2 = new Profiles(dir);
        check(p2.registryCorrupt,
                "next launch still corrupt (dirs remain)");
        check(p2.orphanProfileDirs().isEmpty()
                        && new File(realWww, "index.html").isFile()
                        && "GARBAGE-BAK".equals(read(
                                new File(dir, "profiles.json.bak.corrupt"))),
                "next launch: dirs and evidence still intact");

        // ---- Registry missing entirely, real dirs present ----
        File dir2 = Files.createTempDirectory("hs-corrupt-missing")
                .toFile();
        write(new File(dir2, "profiles/real9/www/index.html"), "x");
        Profiles p3 = new Profiles(dir2);
        check(p3.registryCorrupt && !p3.save()
                        && p3.orphanProfileDirs().isEmpty()
                        && new File(dir2,
                                "profiles/real9/www/index.html").isFile(),
                "missing registry + real dirs: guarded, nothing deleted");

        // ---- Double corrupt, no dirs: guard, then self-heal ----
        File dir3 = Files.createTempDirectory("hs-corrupt-nodirs")
                .toFile();
        write(new File(dir3, "profiles.json"), "BAD-META");
        write(new File(dir3, "profiles.json.bak"), "BAD-BAK");
        Profiles p4 = new Profiles(dir3);
        check(p4.registryCorrupt && !p4.save(),
                "double corrupt without dirs still guarded");
        Profiles p5 = new Profiles(dir3);
        check(!p5.registryCorrupt,
                "next launch self-heals when nothing is at risk");
        check("BAD-META".equals(
                        read(new File(dir3, "profiles.json.corrupt")))
                        && "BAD-BAK".equals(read(
                                new File(dir3, "profiles.json.bak.corrupt"))),
                "evidence survives self-heal");

        // ---- Single corrupt main, no bak, no dirs: fresh start ----
        File dir4 = Files.createTempDirectory("hs-corrupt-single")
                .toFile();
        write(new File(dir4, "profiles.json"), "BAD-ONLY");
        Profiles p6 = new Profiles(dir4);
        check(!p6.registryCorrupt
                        && p6.list.size() == 1
                        && Profiles.DEFAULT_ID.equals(p6.list.get(0).id),
                "single corrupt file, no dirs: fresh default, not corrupt");
        check("BAD-ONLY".equals(
                        read(new File(dir4, "profiles.json.corrupt"))),
                "single corrupt file still preserved as evidence");

        // ---- Genuine first install: unchanged behaviour ----
        File dir5 = Files.createTempDirectory("hs-first-install")
                .toFile();
        Profiles p7 = new Profiles(dir5);
        check(!p7.registryCorrupt
                        && p7.list.size() == 1
                        && Profiles.DEFAULT_ID.equals(p7.list.get(0).id)
                        && p7.orphanProfileDirs().isEmpty(),
                "first install: default profile, not corrupt");
        // (save() persistence itself needs real org.json; see header.)

        System.out.println("ProfilesCorruptTest: " + passed
                + " checks passed");
    }
}
