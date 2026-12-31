package com.fastmusic.app;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 歌单 / 榜单歌曲排序（第六十八轮）：
 * 0 默认顺序（歌单原顺序）、1 歌曲名 A-Z、2 歌手名 A-Z、3 播放量 高→低、4 播放量 低→高。
 * 不修改原列表，返回用于展示的新列表；A-Z 排序按首字母分组（中文取拼音首字母），同组按名称排序。
 */
final class SongSort {
    static final int DEFAULT = 0;
    static final int TITLE_AZ = 1;
    static final int ARTIST_AZ = 2;
    static final int PLAY_DESC = 3;
    static final int PLAY_ASC = 4;
    static final int COUNT = 5;

    static final String[] LABELS = {
            "默认顺序", "歌曲名 A-Z", "歌手名 A-Z", "播放量 从高到低", "播放量 从低到高"
    };

    private SongSort() {
    }

    static String label(int mode) {
        int m = Math.max(0, Math.min(COUNT - 1, mode));
        return LABELS[m];
    }

    /** 首字母所在分组顺序：A..Z → 0..25，# / 未知 → 26（与右侧 A-Z 索引条顺序 A..Z,# 一致）。 */
    static int initialRank(String initial) {
        if (initial == null || initial.isEmpty() || "#".equals(initial)) return 26;
        char c = Character.toUpperCase(initial.charAt(0));
        if (c >= 'A' && c <= 'Z') return c - 'A';
        return 26;
    }

    static List<Song> apply(List<Song> src, int mode) {
        if (src == null) return new ArrayList<>();
        if (mode <= DEFAULT || mode >= COUNT || src.size() < 2) return src;
        if (mode == TITLE_AZ || mode == ARTIST_AZ) return sortByName(src, mode == TITLE_AZ);
        return sortByPlayCount(src, mode == PLAY_DESC);
    }

    private static List<Song> sortByName(List<Song> src, final boolean byTitle) {
        final Collator col = Collator.getInstance(Locale.CHINA);
        final List<Item> items = new ArrayList<>(src.size());
        for (int i = 0; i < src.size(); i++) {
            Song s = src.get(i);
            String key = byTitle ? (s == null ? "" : s.titleText()) : (s == null ? "" : s.artistText());
            String second = byTitle ? (s == null ? "" : s.artistText()) : (s == null ? "" : s.titleText());
            Item it = new Item();
            it.s = s;
            it.idx = i;
            it.key = key == null ? "" : key;
            it.second = second == null ? "" : second;
            it.rank = initialRank(U.initialOf(it.key));
            items.add(it);
        }
        Collections.sort(items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                if (a.rank != b.rank) return a.rank < b.rank ? -1 : 1;
                int c = col.compare(a.key, b.key);
                if (c != 0) return c;
                c = col.compare(a.second, b.second);
                if (c != 0) return c;
                return a.idx < b.idx ? -1 : (a.idx > b.idx ? 1 : 0);
            }
        });
        List<Song> out = new ArrayList<>(items.size());
        for (Item it : items) out.add(it.s);
        return out;
    }

    private static List<Song> sortByPlayCount(List<Song> src, final boolean desc) {
        List<Song> out = new ArrayList<>(src);
        boolean any = false;
        for (Song s : src) {
            if (s != null && s.playCount > 0) {
                any = true;
                break;
            }
        }
        if (!any) {
            // 平台未提供单曲播放量：高→低保持原歌单顺序（平台通常按热度排），低→高反向
            if (!desc) Collections.reverse(out);
            return out;
        }
        Collections.sort(out, new Comparator<Song>() {
            @Override
            public int compare(Song a, Song b) {
                long pa = a == null ? 0 : a.playCount;
                long pb = b == null ? 0 : b.playCount;
                if (pa == pb) return 0;
                int c = pa < pb ? -1 : 1;
                return desc ? -c : c;
            }
        });
        return out;
    }

    private static final class Item {
        Song s;
        int idx;
        String key;
        String second;
        int rank;
    }
}