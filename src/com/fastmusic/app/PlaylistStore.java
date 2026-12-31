package com.fastmusic.app;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 本地歌单持久化：filesDir/playlists.json，支持本地与在线歌曲条目。 */
final class PlaylistStore {
    static final class Playlist {
        long id;
        String name;
        final List<Song> songs = new ArrayList<>();
    }

    private PlaylistStore() {
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), "playlists.json");
    }

    static List<Playlist> load(Context c) {
        List<Playlist> out = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return out;
        try {
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            JSONArray arr = new JSONArray(new String(bo.toByteArray(), "UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Playlist p = new Playlist();
                p.id = o.optLong("id", System.currentTimeMillis() + i);
                p.name = Wording.clean(o.optString("name", "未命名歌单"));
                JSONArray sa = o.optJSONArray("songs");
                if (sa != null) {
                    for (int k = 0; k < sa.length(); k++) {
                        JSONObject so = sa.optJSONObject(k);
                        if (so == null) continue;
                        Song s = fromJson(so);
                        if (s != null) p.songs.add(s);
                    }
                }
                out.add(p);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "playlist load fail", e);
        }
        return out;
    }

    static void save(Context c, List<Playlist> ps) {
        try {
            JSONArray arr = new JSONArray();
            for (Playlist p : ps) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", Wording.clean(p.name == null ? "未命名歌单" : p.name));
                JSONArray sa = new JSONArray();
                for (Song s : p.songs) sa.put(toJson(s));
                o.put("songs", sa);
                arr.put(o);
            }
            FileOutputStream fo = new FileOutputStream(file(c));
            fo.write(arr.toString().getBytes("UTF-8"));
            fo.flush();
            fo.close();
        } catch (Throwable e) {
            Log.w("FastMusic", "playlist save fail", e);
        }
    }

    static long newId(List<Playlist> ps) {
        long id = System.currentTimeMillis();
        for (Playlist p : ps) if (p.id >= id) id = p.id + 1;
        return id;
    }

    /** 归一化歌名 / 歌手：去掉扩展名、空白、标点并转小写，避免旧数据里残留 .mp3 或空格差异导致重复入库。 */
    static String normKeyText(String s) {
        if (s == null) return "";
        String t = s.trim().toLowerCase(Locale.ROOT);
        t = t.replaceAll("\\.(mp3|flac|wav|m4a|ape|ogg|aac|wma|opus)$", "");
        t = t.replaceAll("[\\s\\p{Punct}，。、·_\\-]+", "");
        return t;
    }

    static String songKey(Song s) {
        if (s == null) return "";
        if (s.online) return "online:" + normKeyText(s.titleText()) + ":" + normKeyText(s.artistText());
        if (s.path != null && !s.path.isEmpty()) return "file:" + s.path;
        return "uri:" + s.uri;
    }

    static boolean addSong(Playlist p, Song s) {
        String key = songKey(s);
        for (Song e : p.songs) if (songKey(e).equals(key)) return false;
        p.songs.add(s);
        return true;
    }

    /** 清理歌单内已有重复项（保留先出现的一首）。 */
    static int dedupe(Playlist p) {
        if (p == null || p.songs.size() < 2) return 0;
        Map<String, Song> map = new LinkedHashMap<>();
        for (Song s : p.songs) {
            String k = songKey(s);
            if (!map.containsKey(k)) map.put(k, s);
        }
        int removed = p.songs.size() - map.size();
        if (removed > 0) {
            p.songs.clear();
            p.songs.addAll(map.values());
        }
        return removed;
    }

    static JSONObject toJson(Song s) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", s.id);
        o.put("title", s.title == null ? "" : s.title);
        o.put("artist", s.artist == null ? "" : s.artist);
        o.put("album", s.album == null ? "" : s.album);
        o.put("uri", s.uri == null ? "" : s.uri);
        o.put("path", s.path == null ? "" : s.path);
        o.put("mime", s.mime == null ? "" : s.mime);
        o.put("durationMs", s.durationMs);
        o.put("size", s.size);
        o.put("bitrate", s.bitrate);
        o.put("playCount", s.playCount);
        o.put("online", s.online);
        o.put("coverUrl", s.coverUrl == null ? "" : s.coverUrl);
        o.put("source", Wording.clean(s.source == null ? "" : s.source));
        return o;
    }

    static Song fromJson(JSONObject o) {
        try {
            Song s = new Song();
            s.id = o.optLong("id", 0);
            s.title = o.optString("title", "");
            s.artist = o.optString("artist", "");
            s.album = o.optString("album", "");
            s.uri = o.optString("uri", "");
            s.path = o.optString("path", "");
            s.mime = o.optString("mime", "");
            s.durationMs = o.optLong("durationMs", 0);
            s.size = o.optLong("size", 0);
            s.bitrate = o.optInt("bitrate", 0);
            s.playCount = o.optLong("playCount", 0);
            s.online = o.optBoolean("online", false);
            String cover = o.optString("coverUrl", "");
            s.coverUrl = cover.isEmpty() ? null : cover;
            s.source = Wording.clean(o.optString("source", ""));
            return s;
        } catch (Throwable e) {
            return null;
        }
    }
}