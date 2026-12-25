package com.mystar.htmlshell;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Profile metadata stored as JSON in the app files directory. */
public class Profiles {
    public static final String DEFAULT_ID = "default";

    public static class Profile {
        public String id;
        public String name;   // null => use localized default name
        public String entry;  // entry html path relative to www/, null => empty
        public long updatedAt;

        public Profile(String id, String name, String entry, long updatedAt) {
            this.id = id;
            this.name = name;
            this.entry = entry;
            this.updatedAt = updatedAt;
        }
    }

    private final File metaFile;
    private final File profilesRoot;
    public final List<Profile> list = new ArrayList<>();

    public Profiles(Context ctx) {
        profilesRoot = new File(ctx.getFilesDir(), "profiles");
        //noinspection ResultOfMethodCallIgnored
        profilesRoot.mkdirs();
        metaFile = new File(ctx.getFilesDir(), "profiles.json");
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

    public Profile byId(String id) {
        for (Profile p : list) if (p.id.equals(id)) return p;
        return null;
    }

    public Profile create(String name) {
        Profile p = new Profile(UUID.randomUUID().toString().replace("-", ""),
                name, null, System.currentTimeMillis());
        list.add(p);
        save();
        return p;
    }

    public void remove(Profile p) {
        list.remove(p);
        deleteRecursive(profileDir(p.id));
        save();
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

    public void save() {
        try {
            JSONArray arr = new JSONArray();
            for (Profile p : list) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                if (p.name != null) o.put("name", p.name);
                if (p.entry != null) o.put("entry", p.entry);
                o.put("updatedAt", p.updatedAt);
                arr.put(o);
            }
            FileOutputStream out = new FileOutputStream(metaFile);
            out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            out.close();
        } catch (Exception ignored) {
        }
    }

    private void load() {
        try {
            if (!metaFile.exists()) return;
            byte[] buf = new byte[(int) metaFile.length()];
            FileInputStream in = new FileInputStream(metaFile);
            int n = in.read(buf);
            in.close();
            if (n <= 0) return;
            JSONArray arr = new JSONArray(new String(buf, 0, n, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new Profile(
                        o.getString("id"),
                        o.has("name") ? o.getString("name") : null,
                        o.has("entry") ? o.getString("entry") : null,
                        o.optLong("updatedAt", 0)));
            }
        } catch (Exception ignored) {
            list.clear();
        }
    }

    public static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursive(k);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
