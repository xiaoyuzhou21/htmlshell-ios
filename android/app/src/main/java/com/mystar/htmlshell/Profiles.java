/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Profile metadata stored as JSON in the app files directory.
 *
 * 1.1.1 hardening (create-profile flash-exit fix):
 *  - save() is atomic (write tmp file + fsync + rename, plus a .bak copy)
 *    and reports success/failure instead of silently swallowing errors.
 *    The old save() truncated profiles.json in place; a process kill
 *    landing mid-write (exactly what profile switching does) could leave
 *    a torn file, and the old load() then cleared the list and the
 *    constructor overwrote the file with a single default profile --
 *    every other profile silently gone.
 *  - load() reads the file fully (the old single read() could return a
 *    partial buffer), skips individually broken entries instead of
 *    dropping the whole list, falls back to profiles.json.bak, and
 *    preserves an unparseable file as profiles.json.corrupt instead of
 *    overwriting it.
 *  - create()/remove()/rename() roll back in-memory state when saving
 *    fails, so a failure is reported to the user and existing profiles
 *    and their data are never lost.
 */
public class Profiles {
    public static final String DEFAULT_ID = "default";
    public static final int MAX_NAME_LENGTH = 60;

    public static class Profile {
        public String id;
        public String name;   // null => use localized default name
        public String entry;  // entry html path relative to www/, null => empty
        public long updatedAt;
        /** .stardock package manifest when the imported site came
         *  from a package (1.6); the synthetic undeclared-defaults
         *  record for plain HTML/ZIP/paste/share imports (network+
         *  storage only, sensitive permissions denied). Null only
         *  for legacy profiles, which pkgAllows also treats as
         *  undeclared defaults. Stored as normalized manifest JSON
         *  in profiles.json ("package"). */
        public PackageManifest pkg;

        public Profile(String id, String name, String entry, long updatedAt) {
            this.id = id;
            this.name = name;
            this.entry = entry;
            this.updatedAt = updatedAt;
        }
    }

    private final File metaFile;
    private final File backupFile;
    private final File profilesRoot;
    public final List<Profile> list = new ArrayList<>();

    /** profiles.json cap: metadata for a sane profile count is
     *  far below this; larger means corruption/bloat and the
     *  .bak copy gets its chance instead of an OOM at startup. */
    static final long MAX_META_BYTES = 4L * 1024 * 1024;
    static final int MAX_PROFILES = 256;

    public Profiles(Context ctx) {
        profilesRoot = new File(ctx.getFilesDir(), "profiles");
        //noinspection ResultOfMethodCallIgnored
        profilesRoot.mkdirs();
        // Interrupted import swap recovery (audit 5.1): if a kill
        // landed between www->www_prev and staging->www, restore
        // www_prev before anything mkdirs an empty www over it.
        // Rename-only here (cheap, main thread); stale staging
        // trees are dropped by the next import on its thread.
        try {
            File[] dirs = profilesRoot.listFiles();
            if (dirs != null) {
                for (File d : dirs) {
                    if (d.isDirectory()) {
                        Importer.recoverProfileDir(d);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        metaFile = new File(ctx.getFilesDir(), "profiles.json");
        backupFile = new File(ctx.getFilesDir(), "profiles.json.bak");
        load();
        if (list.isEmpty()) {
            list.add(new Profile(DEFAULT_ID, null, null, System.currentTimeMillis()));
            save();
        }
    }

    public static String sanitize(String id) {
        if (id == null) return DEFAULT_ID;
        String s = id.replaceAll("[^A-Za-z0-9_]", "_");
        return s.isEmpty() ? DEFAULT_ID : s;
    }

    /** Trim, cap length, empty -> null (localized default/unnamed label). */
    public static String normalizeName(String name) {
        if (name == null) return null;
        String s = name.trim();
        if (s.isEmpty()) return null;
        if (s.length() > MAX_NAME_LENGTH) s = s.substring(0, MAX_NAME_LENGTH).trim();
        return s.isEmpty() ? null : s;
    }

    /**
     * Restart decision for a profile switch: only restart when the target
     * is a different profile and no switch is already in flight (double
     * taps must not stack restarts). Pure function (unit-tested).
     */
    public static boolean needsRestart(String currentId, String targetId,
                                       boolean switchInFlight) {
        if (switchInFlight) return false;
        if (targetId == null || targetId.isEmpty()) return false;
        return !targetId.equals(currentId);
    }

    public Profile byId(String id) {
        if (id == null) return null;
        for (Profile p : list) if (id.equals(p.id)) return p;
        return null;
    }

    /**
     * Create a profile and persist it. Returns null on failure (nothing
     * added, existing profiles untouched) so the caller can tell the user
     * instead of crashing or switching into a profile that does not exist.
     */
    public Profile create(String name) {
        Profile p = new Profile(UUID.randomUUID().toString().replace("-", ""),
                normalizeName(name), null, System.currentTimeMillis());
        list.add(p);
        try {
            File www = wwwDir(p.id);
            if (!www.isDirectory()) throw new IOException("www dir not created");
            if (!save()) throw new IOException("profiles.json save failed");
            return p;
        } catch (Throwable e) {
            list.remove(p);
            // Brand-new UUID directory: safe to remove the partial shell.
            deleteRecursive(profileDir(p.id));
            return null;
        }
    }

    /** Rename and persist; rolls the name back if saving fails. */
    public boolean rename(Profile p, String name) {
        if (p == null) return false;
        String old = p.name;
        p.name = normalizeName(name);
        if (save()) return true;
        p.name = old;
        return false;
    }

    /**
     * Remove a profile: metadata is saved BEFORE files are deleted, and
     * the in-memory entry is restored if saving fails, so a failure never
     * loses the profile or its files.
     */
    public boolean remove(Profile p) {
        if (!removeMetadataOnly(p)) return false;
        deleteRecursive(profileDir(p.id));
        return true;
    }

    /**
     * Remove + persist metadata WITHOUT deleting files. The UI
     * delete path uses this, then deletes the (potentially GBs)
     * directory on a background thread instead of ANRing the main
     * thread (audit 3.1). If the process dies before the bg
     * delete finishes, orphanProfileDirs() cleanup on next launch
     * finishes the job.
     */
    public boolean removeMetadataOnly(Profile p) {
        if (p == null) return false;
        int index = list.indexOf(p);
        if (index < 0) return false;
        list.remove(index);
        if (!save()) {
            list.add(Math.min(index, list.size()), p);
            return false;
        }
        return true;
    }

    /** Profile directories on disk with no metadata entry
     *  (interrupted delete). Caller deletes them off-thread. */
    public List<File> orphanProfileDirs() {
        List<File> orphans = new ArrayList<>();
        try {
            Set<String> live = new HashSet<>();
            for (Profile p : list) live.add(sanitize(p.id));
            File[] dirs = profilesRoot.listFiles();
            if (dirs != null) {
                for (File d : dirs) {
                    if (d.isDirectory() && !live.contains(d.getName())) {
                        orphans.add(d);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return orphans;
    }

    public File profileDir(String id) {
        return new File(profilesRoot, sanitize(id));
    }

    public File wwwDir(String id) {
        File d = new File(profileDir(id), "www");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Bytes of the last successful save (main / backup), so an
     *  unchanged save is a no-op instead of two fsync'd atomic
     *  writes. Access-log coalescing (IoCoalescer) already cuts
     *  call frequency; this cuts the redundant writes that remain
     *  (e.g. a log flush after a grant already saved the same
     *  bytes). Compared by content, never by a hash alone. */
    private byte[] lastSavedBytes;
    private byte[] lastBackupBytes;

    /** Persist atomically; returns false instead of hiding failures. */
    public boolean save() {
        try {
            JSONArray arr = new JSONArray();
            for (Profile p : list) {
                if (p == null || p.id == null) continue;
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                if (p.name != null) o.put("name", p.name);
                if (p.entry != null) o.put("entry", p.entry);
                if (p.pkg != null) o.put("package", p.pkg.toJson());
                o.put("updatedAt", p.updatedAt);
                arr.put(o);
            }
            byte[] bytes = arr.toString().getBytes(StandardCharsets.UTF_8);
            if (java.util.Arrays.equals(bytes, lastSavedBytes)
                    && metaFile.isFile()) {
                return true; // unchanged: zero writes, zero fsyncs
            }
            if (!writeAtomically(metaFile, bytes)) return false;
            lastSavedBytes = bytes;
            // Best-effort backup for torn/corrupt main file recovery;
            // skipped when the backup already holds these bytes.
            if (!java.util.Arrays.equals(bytes, lastBackupBytes)) {
                if (writeAtomically(backupFile, bytes)) {
                    lastBackupBytes = bytes;
                }
            }
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Write via a sibling tmp file + fsync + rename, so a process kill at
     * any instant leaves either the old or the new complete file, never a
     * truncated one. Pure java.io (unit-tested on the desktop JVM).
     */
    public static boolean writeAtomically(File target, byte[] bytes) {
        if (target == null || bytes == null) return false;
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(bytes);
                out.flush();
                out.getFD().sync();
            }
            if (tmp.renameTo(target)) return true;
            // Rename failed: never delete the live target first
            // (that destroys atomicity and can lose both copies).
            // Direct overwrite is the last resort; the .bak copy
            // covers a torn write here.
            try (FileOutputStream direct =
                         new FileOutputStream(target)) {
                direct.write(bytes);
                direct.flush();
                direct.getFD().sync();
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return true;
        } catch (Throwable e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
    }

    private void load() {
        List<Profile> parsed = parseFile(metaFile);
        if (parsed == null) parsed = parseFile(backupFile);
        if (parsed != null) {
            list.addAll(parsed);
            return;
        }
        // Both unreadable: preserve the evidence instead of overwriting
        // it with a fresh default profile (old behaviour lost profiles).
        try {
            if (metaFile.exists() && metaFile.length() > 0) {
                File corrupt = new File(metaFile.getParentFile(),
                        "profiles.json.corrupt");
                //noinspection ResultOfMethodCallIgnored
                corrupt.delete();
                //noinspection ResultOfMethodCallIgnored
                metaFile.renameTo(corrupt);
            }
        } catch (Exception ignored) {
        }
    }

    /** Returns null when the file is missing/unparseable as a whole. */
    private List<Profile> parseFile(File file) {
        try {
            if (file == null || !file.exists() || file.length() == 0
                    || file.length() > MAX_META_BYTES) {
                return null;
            }
            byte[] buf;
            try (FileInputStream in = new FileInputStream(file)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int n;
                while ((n = in.read(chunk)) > 0) bos.write(chunk, 0, n);
                buf = bos.toByteArray();
            }
            if (buf.length == 0) return null;
            JSONArray arr = new JSONArray(new String(buf, StandardCharsets.UTF_8));
            List<Profile> out = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < arr.length()
                    && out.size() < MAX_PROFILES; i++) {
                try {
                    JSONObject o = arr.getJSONObject(i);
                    String id = o.optString("id", "");
                    if (id.isEmpty() || !seen.add(id)) continue; // skip broken/dup
                    Profile profile = new Profile(
                            id,
                            o.has("name") && !o.isNull("name")
                                    ? o.optString("name", null) : null,
                            o.has("entry") && !o.isNull("entry")
                                    ? o.optString("entry", null) : null,
                            o.optLong("updatedAt", 0));
                    // A broken stored manifest must not lose the
                    // profile: fall back to undeclared defaults
                    // (pkg == null is gated the same way) rather
                    // than dropping the entry or granting more.
                    if (o.has("package") && !o.isNull("package")) {
                        try {
                            profile.pkg = PackageManifest
                                    .parseStored(
                                            o.optString("package", ""));
                        } catch (Exception ignored) {
                            profile.pkg = null;
                        }
                    }
                    out.add(profile);
                } catch (Exception ignored) {
                    // One broken entry must not drop every other profile.
                }
            }
            return out.isEmpty() ? null : out;
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * Iterative recursive delete: no stack-depth limit (a deep
     * imported tree cannot StackOverflow the deleter) and
     * symlinks are deleted as links, never followed into their
     * target tree.
     */
    public static void deleteRecursive(File f) {
        if (f == null) return;
        java.util.ArrayDeque<File> stack = new java.util.ArrayDeque<>();
        java.util.ArrayDeque<File> dirs = new java.util.ArrayDeque<>();
        stack.push(f);
        while (!stack.isEmpty()) {
            File cur = stack.pop();
            boolean symlink = java.nio.file.Files.isSymbolicLink(
                    cur.toPath());
            if (!symlink && cur.isDirectory()) {
                dirs.push(cur);
                File[] kids = cur.listFiles();
                if (kids != null) {
                    for (File k : kids) stack.push(k);
                }
            } else {
                //noinspection ResultOfMethodCallIgnored
                cur.delete();
            }
        }
        while (!dirs.isEmpty()) {
            //noinspection ResultOfMethodCallIgnored
            dirs.pop().delete();
        }
    }
}
