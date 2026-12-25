package com.fastmusic.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 主界面当前歌单队列持久化：启动后主界面可直接显示上次播放/选中的歌单列表。 */
final class MainQueueStore {
    static final class Snapshot {
        String name = "";
        int index = 0;
        List<Song> songs = new ArrayList<>();
    }

    private MainQueueStore() {
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), "main_queue.json");
    }

    static void save(Context c, String name, int index, List<Song> songs) {
        if (c == null) return;
        try {
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("name", Wording.clean(name == null ? "" : name));
            root.put("index", index);
            org.json.JSONArray arr = new org.json.JSONArray();
            if (songs != null) {
                for (Song s : songs) {
                    if (s == null) continue;
                    try {
                        arr.put(PlaylistStore.toJson(s));
                    } catch (Throwable ignored) {
                    }
                }
            }
            root.put("songs", arr);
            File f = file(c);
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            FileOutputStream out = new FileOutputStream(f);
            out.write(root.toString().getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
        }
    }

    static Snapshot load(Context c) {
        if (c == null) return null;
        try {
            File f = file(c);
            if (!f.exists()) return null;
            byte[] buf = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(buf);
            in.close();
            if (n <= 0) return null;
            org.json.JSONObject root = new org.json.JSONObject(new String(buf, 0, n, "UTF-8"));
            Snapshot sn = new Snapshot();
            sn.name = Wording.clean(root.optString("name", ""));
            sn.index = root.optInt("index", 0);
            org.json.JSONArray arr = root.optJSONArray("songs");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    Song s = PlaylistStore.fromJson(arr.optJSONObject(i));
                    if (s != null) sn.songs.add(s);
                }
            }
            if (sn.index < 0 || sn.index >= sn.songs.size()) sn.index = 0;
            return sn;
        } catch (Throwable ignored) {
            return null;
        }
    }
}