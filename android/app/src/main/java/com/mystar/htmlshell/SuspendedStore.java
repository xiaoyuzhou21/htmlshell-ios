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
import java.util.List;
import java.util.UUID;

/**
 * Suspended-page previews (1.3): metadata + thumbnail snapshots for
 * pages the user suspended, across all profiles.
 *
 * Privacy / size contract:
 *  - Snapshots live only in the app-private files dir
 *    (files/suspended/), are excluded from Android backup
 *    (res/xml/backup_rules.xml + data_extraction_rules.xml), and are
 *    never uploaded or shared.
 *  - One entry per (profile, URL): re-suspending the same page
 *    refreshes its entry instead of piling up copies.
 *  - The list is capped (MAX_ENTRIES, oldest evicted first) and each
 *    JPEG is byte-capped by the caller (PerfPolicy), so worst-case
 *    disk use is MAX_ENTRIES * snapshotMaxBytes (~1.5 MB).
 *  - Closing an entry, directly exiting a page, importing over a
 *    profile, clearing web data or deleting a profile all delete the
 *    matching snapshots.
 *
 * The pre-1.3 single boolean marker (suspended_<profile> in prefs)
 * is kept in sync by MainActivity for the guide button semantics;
 * this store is the list/preview layer on top of it. Only the most
 * recent entry of the *current* profile can resume with exact live
 * WebView state; older entries and other profiles restore by URL
 * (site data such as localStorage/cookies is untouched either way).
 */
final class SuspendedStore {

    static final int MAX_ENTRIES = 12;
    static final int MAX_TITLE_LENGTH = 120;

    static final class Entry {
        String id;
        String profileId;
        String url;
        String title;
        long suspendedAt;
        /** Snapshot file name inside the snapshot dir, or null. */
        String snapshot;

        Entry(String id, String profileId, String url, String title,
              long suspendedAt, String snapshot) {
            this.id = id;
            this.profileId = profileId;
            this.url = url;
            this.title = title;
            this.suspendedAt = suspendedAt;
            this.snapshot = snapshot;
        }
    }

    private final File metaFile;
    private final File snapshotDir;
    final List<Entry> entries = new ArrayList<>();
    /** (profileId + '\0' + url) -> entry index: upsert/has/newest
     *  were linear scans; the list stays the ordered source of
     *  truth (newest first), the index only accelerates lookup
     *  and is rebuilt whenever entries are bulk-removed. */
    private final java.util.Map<String, Entry> byKey =
            new java.util.HashMap<>();
    private byte[] lastSavedBytes;

    private static String keyOf(String profileId, String url) {
        return profileId + "\0" + url;
    }

    private void rebuildIndex() {
        byKey.clear();
        for (Entry e : entries) {
            if (e.profileId != null && e.url != null) {
                byKey.put(keyOf(e.profileId, e.url), e);
            }
        }
    }

    SuspendedStore(Context ctx) {
        metaFile = new File(ctx.getFilesDir(), "suspended.json");
        snapshotDir = new File(ctx.getFilesDir(), "suspended");
        load();
    }

    File snapshotDir() {
        //noinspection ResultOfMethodCallIgnored
        snapshotDir.mkdirs();
        return snapshotDir;
    }

    File snapshotFile(Entry e) {
        if (e == null || e.snapshot == null) return null;
        // Same path guard as deleteSnapshotFile: a corrupt meta
        // file must not point the thumbnail decoder outside the
        // snapshot dir.
        String name = e.snapshot;
        if (name.contains("/") || name.contains("\\")
                || name.contains("..")) {
            return null;
        }
        return new File(snapshotDir, name);
    }

    /** Newest first. Synchronized snapshot: writers run on bg
     *  threads (setSnapshot) while the UI reads. */
    synchronized List<Entry> all() {
        return new ArrayList<>(entries);
    }

    synchronized boolean hasForProfile(String profileId) {
        if (profileId == null) return false;
        String prefix = profileId + "\0";
        for (String k : byKey.keySet()) {
            if (k.startsWith(prefix)) return true;
        }
        return false;
    }

    synchronized Entry newestForProfile(String profileId) {
        for (Entry e : entries) {
            if (e.profileId != null && e.profileId.equals(profileId)) {
                return e;
            }
        }
        return null;
    }

    /**
     * Insert or refresh the (profile, URL) entry at the head of the
     * list. Returns the entry plus any evicted entries whose snapshot
     * files the caller should delete (already deleted here).
     */
    synchronized Entry upsert(String profileId, String url, String title,
                              long now) {
        Entry found = profileId == null || url == null ? null
                : byKey.get(keyOf(profileId, url));
        if (found == null) {
            found = new Entry(UUID.randomUUID().toString()
                    .replace("-", ""), profileId, url,
                    normalizeTitle(title), now, null);
        } else {
            entries.remove(found);
            found.title = normalizeTitle(title);
            found.suspendedAt = now;
        }
        entries.add(0, found);
        if (found.profileId != null && found.url != null) {
            byKey.put(keyOf(found.profileId, found.url), found);
        }
        evictOverflow();
        save();
        return found;
    }

    synchronized void setSnapshot(Entry e, String fileName) {
        if (e == null) return;
        String old = e.snapshot;
        e.snapshot = fileName;
        if (old != null && !old.equals(fileName)) {
            deleteSnapshotFile(old);
        }
        save();
    }

    /** Remove one entry and its snapshot. Returns true if it existed. */
    synchronized boolean remove(Entry e) {
        if (e == null || !entries.remove(e)) return false;
        rebuildIndex();
        deleteSnapshotFile(e.snapshot);
        save();
        return true;
    }

    /** Remove every entry of a profile (direct exit / import / clear
     *  data / profile delete). Returns how many were removed. */
    synchronized int removeForProfile(String profileId) {
        int removed = 0;
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry e = entries.get(i);
            if (e.profileId != null && e.profileId.equals(profileId)) {
                entries.remove(i);
                deleteSnapshotFile(e.snapshot);
                removed++;
            }
        }
        if (removed > 0) {
            rebuildIndex();
            save();
        }
        return removed;
    }

    /** Drop entries whose profile no longer exists. */
    synchronized void pruneProfiles(List<String> liveProfileIds) {
        boolean changed = false;
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry e = entries.get(i);
            if (e.profileId == null || !liveProfileIds.contains(e.profileId)) {
                entries.remove(i);
                deleteSnapshotFile(e.snapshot);
                changed = true;
            }
        }
        if (changed) {
            rebuildIndex();
            save();
        }
    }

    private void evictOverflow() {
        while (entries.size() > MAX_ENTRIES) {
            Entry evicted = entries.remove(entries.size() - 1);
            if (evicted.profileId != null && evicted.url != null) {
                byKey.remove(keyOf(evicted.profileId, evicted.url),
                        evicted);
            }
            deleteSnapshotFile(evicted.snapshot);
        }
    }

    private void deleteSnapshotFile(String name) {
        if (name == null) return;
        // Snapshot names are generated by us (id + ".jpg"); refuse
        // anything path-like so a corrupt meta file cannot point the
        // deleter outside the snapshot dir.
        if (name.contains("/") || name.contains("\\")
                || name.contains("..")) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        new File(snapshotDir, name).delete();
    }

    static String normalizeTitle(String title) {
        if (title == null) return null;
        String s = title.trim().replaceAll("\\s+", " ");
        if (s.isEmpty()) return null;
        if (s.length() > MAX_TITLE_LENGTH) {
            s = s.substring(0, MAX_TITLE_LENGTH).trim();
        }
        return s.isEmpty() ? null : s;
    }

    /** Snapshot file name for an entry id (pure, unit-tested). */
    static String snapshotNameFor(String entryId) {
        String safe = entryId == null ? "entry"
                : entryId.replaceAll("[^A-Za-z0-9_]", "_");
        if (safe.isEmpty()) safe = "entry";
        return safe + ".jpg";
    }

    /**
     * Pure list policy used by upsert, extracted for tests: given
     * entry keys newest-first and a cap, which tail keys are evicted.
     */
    static int evictionCount(int size, int cap) {
        return Math.max(0, size - Math.max(0, cap));
    }

    // ------------------------------------------------------------ io

    /** suspended.json size cap: 12 entries are a few KB; anything
     *  larger is corruption and must not be read whole at startup. */
    private static final long MAX_META_BYTES = 1024 * 1024;

    private void load() {
        try {
            if (!metaFile.isFile() || metaFile.length() == 0
                    || metaFile.length() > MAX_META_BYTES) {
                return;
            }
            byte[] buf;
            try (FileInputStream in = new FileInputStream(metaFile)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int n;
                while ((n = in.read(chunk)) > 0) bos.write(chunk, 0, n);
                buf = bos.toByteArray();
            }
            JSONArray arr = new JSONArray(
                    new String(buf, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length() && entries.size() < MAX_ENTRIES; i++) {
                try {
                    JSONObject o = arr.getJSONObject(i);
                    String profileId = o.optString("profileId", null);
                    String url = o.optString("url", null);
                    if (profileId == null || url == null) continue;
                    entries.add(new Entry(
                            o.optString("id", UUID.randomUUID().toString()
                                    .replace("-", "")),
                            profileId, url,
                            normalizeTitle(o.optString("title", null)),
                            o.optLong("at", 0),
                            o.has("snapshot") && !o.isNull("snapshot")
                                    ? o.optString("snapshot", null) : null));
                } catch (Exception ignored) {
                    // Skip a broken entry, keep the rest of the list.
                }
            }
            rebuildIndex();
        } catch (Throwable ignored) {
            // A corrupt suspended.json must never block startup; the
            // boolean markers + last-URL records still restore pages.
            entries.clear();
            byKey.clear();
        }
    }

    private void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Entry e : entries) {
                JSONObject o = new JSONObject();
                o.put("id", e.id);
                o.put("profileId", e.profileId);
                o.put("url", e.url);
                if (e.title != null) o.put("title", e.title);
                o.put("at", e.suspendedAt);
                if (e.snapshot != null) o.put("snapshot", e.snapshot);
                arr.put(o);
            }
            byte[] bytes = arr.toString()
                    .getBytes(StandardCharsets.UTF_8);
            if (java.util.Arrays.equals(bytes, lastSavedBytes)
                    && metaFile.isFile()) {
                return; // unchanged: skip the fsync'd rewrite
            }
            if (Profiles.writeAtomically(metaFile, bytes)) {
                lastSavedBytes = bytes;
            }
        } catch (Exception ignored) {
            // Best-effort: previews are a convenience layer, never a
            // reason to crash or lose the underlying page/data.
        }
    }

    /** Write JPEG bytes via tmp + rename so a kill mid-write cannot
     *  leave a torn thumbnail that decoders choke on. */
    static boolean writeSnapshot(File target, byte[] jpeg) throws IOException {
        if (target == null || jpeg == null) return false;
        File parent = target.getParentFile();
        if (parent != null) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        File tmp = new File(parent, target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(jpeg);
            out.flush();
        }
        if (tmp.renameTo(target)) return true;
        //noinspection ResultOfMethodCallIgnored
        target.delete();
        return tmp.renameTo(target);
    }
}
