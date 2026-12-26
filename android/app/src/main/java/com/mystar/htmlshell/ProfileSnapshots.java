/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * 每应用版本快照 / 回滚 / 数据导出（Android，与桌面
 * desktop/profile-snapshots.js 同语义）。
 *
 * 布局（profileDir 下，与 www/ 平级）：
 *   versions/<snapshotId>/www/...   快照站点副本
 *   versions/<snapshotId>/meta.txt  id/createdAt/label/entry/files/bytes
 *
 * 可靠性：快照先写 .tmp-<id>，入口校验后 rename 落位，崩溃只留
 * 临时目录（list 时清理）；回滚是交换——当前 www 先存为新快照，
 * 再换入目标快照，回滚本身可再回滚；保留上限 5，超限删最旧；
 * 符号链接不跟随。导出为标准 ZIP：profile.json + www/。
 * 旧 exportZip 只含站点（storageExported=false 如实标注）；完整备份
 * exportFullBackup 含 localStorage/IndexedDB/Cookie 转储，见
 * docs/full-backup.md。纯文件逻辑，JVM 可测。
 */
final class ProfileSnapshots {
    static final int MAX_SNAPSHOTS = 5;
    static final int MAX_FILES = 20000;
    static final long MAX_BYTES = 1024L * 1024 * 1024;

    static final class Meta {
        String id;
        long createdAt;
        String label;
        String entry;
        int files;
        long bytes;
    }

    private ProfileSnapshots() {}

    private static File versionsDir(File profileDir) {
        return new File(profileDir, "versions");
    }

    private static String newId(long now) {
        return String.format("%013d-%s", now,
                Long.toString((long) (Math.random() * 0xffffff), 36));
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[0-9]{13}-[a-z0-9]{4,8}");
    }

    private static long[] copyTree(File src, File dst) throws IOException {
        long[] count = {0, 0};
        copyTree(src, dst, count);
        return count;
    }

    private static void copyTree(File src, File dst, long[] count)
            throws IOException {
        // 源不存在绝不静默返回空树：回滚目标被 prune 删掉时旧实现
        // 复制出空 staging 再换成空站（审计 P1）。源必须是目录，
        // listFiles 失败（权限/竞态删除）同样抛错。
        if (src == null || !src.isDirectory()) {
            throw new IOException("复制源不存在: " + src);
        }
        if (!dst.mkdirs() && !dst.isDirectory()) {
            throw new IOException("cannot create " + dst);
        }
        File[] kids = src.listFiles();
        if (kids == null) {
            throw new IOException("无法读取复制源: " + src);
        }
        for (File kid : kids) {
            if (Files.isSymbolicLink(kid.toPath())) continue;
            File out = new File(dst, kid.getName());
            if (kid.isDirectory()) {
                copyTree(kid, out, count);
            } else if (kid.isFile()) {
                count[0]++;
                count[1] += kid.length();
                if (count[0] > MAX_FILES) {
                    throw new IOException("站点文件数超过快照上限 "
                            + MAX_FILES);
                }
                if (count[1] > MAX_BYTES) {
                    throw new IOException("站点体积超过快照上限 1024MB");
                }
                try (InputStream in = new FileInputStream(kid);
                     FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                }
            }
        }
    }

    /** 递归删除并回报是否真删净（调用方据此报错，不假报成功）。 */
    static boolean deleteTree(File f) {
        if (f == null || !f.exists()) return true;
        boolean ok = true;
        if (f.isDirectory() && !Files.isSymbolicLink(f.toPath())) {
            File[] kids = f.listFiles();
            if (kids == null) {
                ok = false;
            } else {
                for (File k : kids) ok = deleteTree(k) && ok;
            }
        }
        if (f.exists() && !f.delete()) ok = false;
        return ok && !f.exists();
    }

    private static void writeMeta(File dir, Meta m) throws IOException {
        String text = "id=" + m.id + "\ncreatedAt=" + m.createdAt
                + "\nlabel=" + (m.label == null ? "" : m.label
                        .replace("\n", " "))
                + "\nentry=" + (m.entry == null ? "" : m.entry)
                + "\nfiles=" + m.files + "\nbytes=" + m.bytes + "\n";
        Files.write(new File(dir, "meta.txt").toPath(),
                text.getBytes(StandardCharsets.UTF_8));
    }

    private static Meta readMeta(File dir) {
        try {
            String text = new String(Files.readAllBytes(
                    new File(dir, "meta.txt").toPath()),
                    StandardCharsets.UTF_8);
            Meta m = new Meta();
            for (String line : text.split("\n")) {
                int eq = line.indexOf('=');
                if (eq < 0) continue;
                String k = line.substring(0, eq);
                String v = line.substring(eq + 1);
                switch (k) {
                    case "id": m.id = v; break;
                    case "createdAt": m.createdAt = Long.parseLong(v); break;
                    case "label": m.label = v; break;
                    case "entry": m.entry = v.isEmpty() ? null : v; break;
                    case "files": m.files = Integer.parseInt(v); break;
                    case "bytes": m.bytes = Long.parseLong(v); break;
                    default: break;
                }
            }
            return validId(m.id) ? m : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 列出快照（新→旧），顺带清理崩溃残留临时目录。 */
    static List<Meta> list(File profileDir) {
        List<Meta> out = new ArrayList<>();
        File vd = versionsDir(profileDir);
        File[] kids = vd.listFiles();
        if (kids == null) return out;
        for (File kid : kids) {
            String name = kid.getName();
            if (name.startsWith(".tmp-") || name.startsWith(".rollback-")) {
                deleteTree(kid);
                continue;
            }
            if (!validId(name)) continue;
            Meta m = readMeta(kid);
            if (m != null && new File(kid, "www").isDirectory()) out.add(m);
        }
        out.sort(Comparator.comparingLong((Meta m) -> m.createdAt).reversed());
        return out;
    }

    /**
     * 超限删最旧，但永不删 protectId（回滚目标）。桌面端
     * profile-snapshots.js 用 keep+1 保护目标；这里双保险：
     * keep 抬高一格 + protectId 显式跳过，即使目标是最旧、
     * 且列表里还有更旧的残缺条目也不会误删目标。
     */
    private static void prune(File profileDir, int keep,
                              String protectId) {
        List<Meta> all = list(profileDir);
        int kept = 0;
        for (Meta m : all) {
            if (m.id != null && m.id.equals(protectId)) {
                kept++;
                continue;
            }
            if (kept < keep) {
                kept++;
                continue;
            }
            deleteTree(new File(versionsDir(profileDir), m.id));
        }
    }

    /** 给当前 www 打快照；入口文件不存在时拒绝（不存空站）。 */
    static Meta snapshot(File profileDir, String entry, String label)
            throws IOException {
        return snapshot(profileDir, entry, label, MAX_SNAPSHOTS, null);
    }

    static Meta snapshot(File profileDir, String entry, String label,
                         int keep, String protectId)
            throws IOException {
        File www = new File(profileDir, "www");
        if (!www.isDirectory()) throw new IOException("站点目录不存在");
        if (entry != null && !new File(www, entry).isFile()) {
            throw new IOException("入口文件不存在: " + entry);
        }
        long now = System.currentTimeMillis();
        Meta m = new Meta();
        m.id = newId(now);
        m.createdAt = now;
        m.label = label;
        m.entry = entry;
        File vd = versionsDir(profileDir);
        vd.mkdirs();
        File tmp = new File(vd, ".tmp-" + m.id);
        deleteTree(tmp);
        try {
            long[] count = copyTree(www, new File(tmp, "www"));
            m.files = (int) count[0];
            m.bytes = count[1];
            writeMeta(tmp, m);
            File dst = new File(vd, m.id);
            if (!tmp.renameTo(dst)) {
                throw new IOException("快照落位失败");
            }
        } catch (IOException e) {
            deleteTree(tmp);
            throw e;
        }
        prune(profileDir, Math.max(1, keep), protectId);
        return m;
    }

    /**
     * 回滚到指定快照（交换语义）：当前 www 先存为新快照，
     * 再把目标快照换入 www。任一步失败尽量恢复原站。
     */
    static Meta rollback(File profileDir, String snapshotId, String entry)
            throws IOException {
        if (!validId(snapshotId)) throw new IOException("快照 id 无效");
        File snapWww = new File(new File(versionsDir(profileDir),
                snapshotId), "www");
        if (!snapWww.isDirectory()) throw new IOException("快照不存在");
        // keep+1 且显式保护目标：目标是最旧快照时，回滚前自动
        // 快照的 prune 曾把目标删掉，随后复制空目录换成空站
        // （审计 P1；与桌面 restoreSnapshot 同口径）。
        Meta backup = snapshot(profileDir, entry, "回滚前自动快照",
                MAX_SNAPSHOTS + 1, snapshotId);
        if (!snapWww.isDirectory()) {
            throw new IOException("回滚目标快照已不存在，已取消回滚");
        }
        File www = new File(profileDir, "www");
        File staging = new File(profileDir, ".rollback-staging");
        deleteTree(staging);
        try {
            copyTree(snapWww, staging);
        } catch (IOException e) {
            deleteTree(staging);
            throw e;
        }
        Meta targetMeta = readMeta(new File(
                versionsDir(profileDir), snapshotId));
        String targetEntry = targetMeta != null
                && targetMeta.entry != null
                ? targetMeta.entry : entry;
        if (targetEntry != null
                && !new File(staging, targetEntry).isFile()) {
            deleteTree(staging);
            throw new IOException("快照入口缺失，已取消回滚");
        }
        File old = new File(profileDir, ".rollback-old");
        deleteTree(old);
        if (www.exists() && !www.renameTo(old)) {
            deleteTree(staging);
            throw new IOException("回滚失败：当前站点无法挪开");
        }
        if (!staging.renameTo(www)) {
            old.renameTo(www);  // 恢复原站，不留无站状态
            throw new IOException("回滚失败：快照无法换入");
        }
        deleteTree(old);
        // 回滚完成后再收回上限（此时目标已换入 www，不再需要
        // 保护；自动快照是最新的，不会被 prune）。
        prune(profileDir, MAX_SNAPSHOTS, null);
        return backup;
    }

    static boolean delete(File profileDir, String snapshotId) {
        if (!validId(snapshotId)) return false;
        File dir = new File(versionsDir(profileDir), snapshotId);
        if (!dir.isDirectory()) return false;
        deleteTree(dir);
        return !dir.exists();
    }

    /**
     * 导出 ZIP：profile.json（元数据+如实标注 Web 存储未导出）
     * + www/ 当前站点。返回写出的文件。
     */
    static File exportZip(File profileDir, File outFile, String name,
                          String entry, String manifestJson)
            throws IOException {
        File www = new File(profileDir, "www");
        if (!www.isDirectory()) throw new IOException("站点目录不存在");
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"name\": ").append(jsonString(name))
          .append(",\n  \"entry\": ").append(jsonString(entry))
          .append(",\n  \"exportedAt\": ").append(System.currentTimeMillis())
          .append(",\n  \"storageExported\": false")
          .append(",\n  \"storageNote\": \"localStorage/IndexedDB 本体在 "
                  + "WebView 数据目录内，无可移植导出格式，未包含在本包\"")
          .append(",\n  \"snapshots\": ").append(list(profileDir).size())
          .append(",\n  \"manifest\": ")
          .append(manifestJson == null || manifestJson.isEmpty()
                  ? "null" : manifestJson)
          .append("\n}\n");
        // Buffered: ZipOutputStream emits small deflate chunks;
        // writing them straight to FileOutputStream is a syscall
        // per chunk. 128KiB matches the iOS/desktop writers.
        try (ZipOutputStream zip = new ZipOutputStream(
                new BufferedOutputStream(
                        new FileOutputStream(outFile), 128 * 1024))) {
            zip.putNextEntry(new ZipEntry("profile.json"));
            zip.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zipTree(zip, www, "www");
        }
        return outFile;
    }

    private static void zipTree(ZipOutputStream zip, File dir, String prefix)
            throws IOException {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File kid : kids) {
            if (Files.isSymbolicLink(kid.toPath())) continue;
            String path = prefix + "/" + kid.getName();
            if (kid.isDirectory()) {
                zipTree(zip, kid, path);
            } else if (kid.isFile()) {
                zip.putNextEntry(new ZipEntry(path));
                // 128KiB copy buffer (Files.copy uses 8KiB, feeding
                // the deflater in small slices).
                try (InputStream in = new FileInputStream(kid)) {
                    byte[] buf = new byte[128 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) zip.write(buf, 0, n);
                }
                zip.closeEntry();
            }
        }
    }


    /* ---------------- 完整备份（docs/full-backup.md） ----------------
     * 包 = ZIP：backup.json 清单 + www/ 站点 + data/storage.json
     * （localStorage/IndexedDB 转储，backup-core.js 在页面源内采集）
     * + data/cookies.json。纯文件逻辑，JVM 可测。 */

    static final class FullBackup {
        String manifestJson;
        String storageJson;
        String cookiesJson;
        int fileCount;
        String entry;
    }

    /** 导出完整备份 ZIP。manifest/storage/cookies 由调用方组装。 */
    static File exportFullBackup(File profileDir, File outFile,
                                 String manifestJson, String storageJson,
                                 String cookiesJson) throws IOException {
        File www = new File(profileDir, "www");
        if (!www.isDirectory()) throw new IOException("站点目录不存在");
        try (ZipOutputStream zip = new ZipOutputStream(
                new BufferedOutputStream(
                        new FileOutputStream(outFile), 128 * 1024))) {
            putEntry(zip, "backup.json", manifestJson);
            putEntry(zip, "data/storage.json",
                    storageJson == null ? "{}" : storageJson);
            putEntry(zip, "data/cookies.json",
                    cookiesJson == null ? "[]" : cookiesJson);
            zipTree(zip, www, "www");
        }
        return outFile;
    }

    private static void putEntry(ZipOutputStream zip, String name,
                                 String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String readEntry(ZipFile zip, String name,
                                    long maxBytes) throws IOException {
        ZipEntry e = zip.getEntry(name);
        if (e == null) return null;
        if (e.getSize() > maxBytes) {
            throw new IOException("备份条目过大: " + name);
        }
        try (InputStream in = zip.getInputStream(e)) {
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) {
                    throw new IOException("备份条目过大: " + name);
                }
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /**
     * 备份 profile.entry 安全相对路径校验（与桌面
     * full-backup.js safeBackupEntry / tools full-backup.py
     * safe_entry 同口径）：缺省/空 -> null（调用方用默认
     * index.html）；非法（穿越/绝对路径/盘符/反斜杠/冒号 ADS/
     * 控制符/分段尾点尾空格/保留设备名/非规范分段）-> null 且
     * 由调用方按「声明了却非法」整包拒绝，绝不把原样 entry 交给
     * new File(www, entry) 拼路径。合法返回规范化相对路径。
     * 注意：与「缺省」同为 null，调用方须先判原值是否为空。
     */
    static String safeBackupEntry(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        if (raw.indexOf('\\') >= 0 || raw.startsWith("/")
                || raw.matches("^[A-Za-z]:.*")) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        for (String seg : raw.split("/", -1)) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..") || seg.endsWith(".")
                    || seg.endsWith(" ")
                    || seg.matches("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?")) {
                return null;
            }
            for (int i = 0; i < seg.length(); i++) {
                char c = seg.charAt(i);
                if (c < 0x20 || c == 0x7f || c == ':') return null;
            }
            if (out.length() > 0) out.append('/');
            out.append(seg);
        }
        return out.length() == 0 ? null : out.toString();
    }

    /** 窥视完整备份清单；不是完整备份返回 null。 */
    static String peekFullBackup(File archive) {
        try (ZipFile zip = new ZipFile(archive)) {
            String manifest = readEntry(zip, "backup.json", 1024 * 1024);
            if (manifest == null
                    || !manifest.contains("\"stardock-full-backup\"")) {
                return null;
            }
            return manifest;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 解包完整备份：www/ 原子换入 profileDir/www（先暂存校验入口），
     * storage/cookies 写 pending-restore.json 待页面源内恢复。
     * 路径穿越/符号链接条目整包拒绝。
     */
    static FullBackup unpackFullBackup(File archive, File profileDir,
                                       String entryHint)
            throws IOException {
        // entry 先验后解：声明了却非法（穿越/绝对/反斜杠等）整包
        // 拒绝，不静默回退 index.html 把非法声明洗白。
        String safeEntry = safeBackupEntry(entryHint);
        if (entryHint != null && !entryHint.isEmpty()
                && safeEntry == null) {
            throw new IOException("完整备份包的入口页路径不安全，已拒绝恢复");
        }
        FullBackup out = new FullBackup();
        File staging = new File(profileDir, ".backup-restore-staging");
        deleteTree(staging);
        File stagingWww = new File(staging, "www");
        if (!stagingWww.mkdirs()) {
            throw new IOException("无法创建恢复暂存目录");
        }
        try (ZipFile zip = new ZipFile(archive)) {
            out.manifestJson = readEntry(zip, "backup.json", 1024 * 1024);
            if (out.manifestJson == null
                    || !out.manifestJson.contains(
                            "\"stardock-full-backup\"")) {
                throw new IOException("不是星坞完整备份包");
            }
            out.storageJson = readEntry(zip, "data/storage.json",
                    256L * 1024 * 1024);
            out.cookiesJson = readEntry(zip, "data/cookies.json",
                    16L * 1024 * 1024);
            java.util.Enumeration<? extends ZipEntry> entries =
                    zip.entries();
            long total = 0;
            long actualTotal = 0;
            java.util.Set<String> seenKeys = new java.util.HashSet<>();
            String stagingCanon = stagingWww.getCanonicalPath();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                String name = e.getName().replace('\\', '/');
                if (e.isDirectory() || !name.startsWith("www/")) continue;
                String rel = name.substring(4);
                if (rel.isEmpty() || rel.contains("../")
                        || rel.startsWith("/") || rel.contains("\0")) {
                    throw new IOException("备份包含非法路径: " + name);
                }
                // 条目名同口径规范化校验：'.. '/冒号/尾点等在
                // Windows 恢复端会穿越或写 ADS；重复/大小写·
                // NFC 碰撞条目后写覆盖先写，内容不确定，整包拒绝。
                String safeRel = safeBackupEntry(rel);
                if (safeRel == null) {
                    throw new IOException("备份包含非法路径: " + name);
                }
                String key = java.text.Normalizer.normalize(safeRel,
                        java.text.Normalizer.Form.NFC)
                        .toLowerCase(java.util.Locale.ROOT);
                if (!seenKeys.add(key)) {
                    throw new IOException("备份包含重复/碰撞条目: " + name);
                }
                File dest = new File(stagingWww, safeRel);
                if (!dest.getCanonicalPath().startsWith(
                        stagingCanon + File.separator)) {
                    throw new IOException("备份包路径穿越: " + name);
                }
                out.fileCount++;
                if (out.fileCount > MAX_FILES) {
                    throw new IOException("备份站点文件过多");
                }
                total += Math.max(0, e.getSize());
                if (total > MAX_BYTES) {
                    throw new IOException("备份站点体积过大");
                }
                dest.getParentFile().mkdirs();
                try (InputStream in = zip.getInputStream(e);
                     FileOutputStream fos =
                             new FileOutputStream(dest)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        // 实际解压量累计封顶：声明 size 可撒谎，
                        // 只查单文件实际量会被多条目绕过总量上限。
                        actualTotal += n;
                        if (actualTotal > MAX_BYTES) {
                            throw new IOException("备份站点体积过大");
                        }
                        fos.write(buf, 0, n);
                    }
                }
            }
        } catch (IOException e) {
            deleteTree(staging);
            throw e;
        }
        // 生效入口（声明 entry 或默认 index.html）必须真实存在
        // 于 www/ 内；声明入口缺失不回退默认（目录真实性同桌面/
        // tools verify 口径），落盘后 canonical containment 复核。
        String entry = safeEntry != null ? safeEntry : "index.html";
        File entryFile = new File(stagingWww, entry);
        if (!entryFile.isFile()
                || !entryFile.getCanonicalPath().startsWith(
                        stagingWww.getCanonicalPath()
                                + File.separator)) {
            deleteTree(staging);
            throw new IOException("备份包缺入口文件: " + entry);
        }
        out.entry = entry;
        if (entryFile.length() == 0) {
            deleteTree(staging);
            throw new IOException("备份包入口文件为空，已拒绝恢复");
        }
        // 待恢复存储先于站点 swap 原子落盘（审计 P1）：旧实现
        // swap 后才写 pending，写失败/被杀就站点已换、存储没
        // 恢复还报成功。storage/cookies 存在却不是 JSON 对象/
        // 数组形态时整包拒绝，不顶替空值洗白。
        String storage = out.storageJson == null
                ? "{}" : out.storageJson.trim();
        String cookies = out.cookiesJson == null
                ? "[]" : out.cookiesJson.trim();
        if (!storage.startsWith("{") || !storage.endsWith("}")
                || !cookies.startsWith("[")
                || !cookies.endsWith("]")) {
            deleteTree(staging);
            throw new IOException(
                    "完整备份包的存储数据损坏，已拒绝恢复");
        }
        String pending = "{\"storage\":" + storage
                + ",\"cookies\":" + cookies + "}";
        File pendingFile = new File(profileDir,
                "pending-restore.json");
        File pendingTmp = new File(profileDir,
                ".pending-restore.tmp");
        try {
            Files.write(pendingTmp.toPath(),
                    pending.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(pendingTmp.toPath(),
                        pendingFile.toPath(),
                        java.nio.file.StandardCopyOption
                                .REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption
                                .ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(pendingTmp.toPath(),
                        pendingFile.toPath(),
                        java.nio.file.StandardCopyOption
                                .REPLACE_EXISTING);
            }
        } catch (IOException e) {
            deleteTree(pendingTmp);
            deleteTree(staging);
            throw new IOException("恢复失败：待恢复存储无法落盘，"
                    + "原站点未动");
        }
        File www = new File(profileDir, "www");
        File old = new File(profileDir, ".backup-restore-old");
        deleteTree(old);
        if (www.exists() && !www.renameTo(old)) {
            // swap 没发生：pending 不能留给旧站误用。
            deleteTree(pendingFile);
            deleteTree(staging);
            throw new IOException("恢复失败：当前站点无法挪开");
        }
        if (!stagingWww.renameTo(www)) {
            old.renameTo(www);
            deleteTree(pendingFile);
            deleteTree(staging);
            throw new IOException("恢复失败：备份站点无法换入");
        }
        deleteTree(old);
        deleteTree(staging);
        return out;
    }

    private static String jsonString(String s) {
        if (s == null) return "null";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n") + "\"";
    }
}
