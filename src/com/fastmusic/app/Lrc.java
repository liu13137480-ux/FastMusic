package com.fastmusic.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** LRC 歌词解析：支持多时间标签、[offset]、逐字标签剥离。 */
final class Lrc {
    static final class Line {
        final long time;
        final String text;
        String trans;

        Line(long time, String text) {
            this.time = time;
            this.text = text;
        }
    }

    private static final Pattern TIME_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern ENHANCED = Pattern.compile("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>");

    final List<Line> lines = new ArrayList<>();

    boolean isEmpty() {
        return lines.isEmpty();
    }

    static Lrc parse(String raw) {
        return parse(raw, null);
    }

    /** 解析歌词并合并翻译歌词（按时间戳就近匹配，外文与译文同时显示）。 */
    static Lrc parse(String raw, String transRaw) {
        Lrc out = new Lrc();
        if (raw == null || raw.trim().isEmpty()) return out;
        long offset = LocalLyrics.parseOffset(raw);
        String[] rows = raw.split("\\r?\\n");
        List<Line> tmp = new ArrayList<>();
        for (String row : rows) {
            if (row == null) continue;
            String line = row.trim();
            if (line.isEmpty()) continue;
            Matcher m = TIME_TAG.matcher(line);
            List<Long> times = new ArrayList<>();
            while (m.find()) {
                try {
                    int mm = Integer.parseInt(m.group(1));
                    int ss = Integer.parseInt(m.group(2));
                    String frac = m.group(3);
                    long ms = 0;
                    if (frac != null) {
                        if (frac.length() == 1) ms = Integer.parseInt(frac) * 100L;
                        else if (frac.length() == 2) ms = Integer.parseInt(frac) * 10L;
                        else ms = Integer.parseInt(frac.substring(0, 3));
                    }
                    times.add(mm * 60000L + ss * 1000L + ms);
                } catch (Throwable ignored) {
                }
            }
            if (times.isEmpty()) continue; // 元信息行 [ti:] [ar:] 等直接跳过
            String text = TIME_TAG.matcher(line).replaceAll("");
            text = ENHANCED.matcher(text).replaceAll("").trim();
            if (text.isEmpty()) continue;
            text = Zh.convert(text);
            // 第三十四轮：纯音乐提示语统一为「纯音乐，请欣赏！」，覆盖播放页歌词 / 播放条 / 所有解析来源
            text = normalizePureMusic(text);
            for (Long t : times) tmp.add(new Line(Math.max(0L, t - offset), text));
        }
        Collections.sort(tmp, new Comparator<Line>() {
            @Override
            public int compare(Line a, Line b) {
                return Long.compare(a.time, b.time);
            }
        });
        // 同一时间戳相邻去重
        String last = null;
        long lastT = -1;
        for (Line l : tmp) {
            if (l.time == lastT && l.text.equals(last)) continue;
            out.lines.add(l);
            lastT = l.time;
            last = l.text;
        }
        if (transRaw != null && !transRaw.trim().isEmpty()) {
            Lrc tr = parse(transRaw, null);
            if (!tr.lines.isEmpty()) {
                if (tr.lines.size() == out.lines.size()) {
                    // 行数一致：逐行一一对应（纯译文/同版译词），避免时间戳微小偏差导致整句漏译
                    for (int i = 0; i < out.lines.size(); i++) {
                        Line l = out.lines.get(i);
                        Line tl = tr.lines.get(i);
                        if (tl != null && tl.text != null && !tl.text.equals(l.text) && !translationAlreadyInMain(out.lines, l, tl.text)) l.trans = tl.text;
                    }
                } else {
                    boolean[] used = new boolean[tr.lines.size()];
                    // 第一轮：2.8 秒内的最近未使用译文
                    for (Line l : out.lines) {
                        int bi = -1;
                        long bestDiff = Long.MAX_VALUE;
                        for (int j = 0; j < tr.lines.size(); j++) {
                            if (used[j]) continue;
                            Line tl = tr.lines.get(j);
                            long diff = Math.abs(tl.time - l.time);
                            if (diff < bestDiff) {
                                bestDiff = diff;
                                bi = j;
                            }
                        }
                        if (bi >= 0 && bestDiff <= 2800 && tr.lines.get(bi).text != null && !tr.lines.get(bi).text.equals(l.text)
                                && !translationAlreadyInMain(out.lines, l, tr.lines.get(bi).text)) {
                            l.trans = tr.lines.get(bi).text;
                            used[bi] = true;
                        }
                    }
                    // 第二轮：仍有缺译的行放宽到 7 秒内找最近未使用译文，尽量补齐
                    for (Line l : out.lines) {
                        if (l.trans != null && !l.trans.isEmpty()) continue;
                        int bi = -1;
                        long bestDiff = Long.MAX_VALUE;
                        for (int j = 0; j < tr.lines.size(); j++) {
                            if (used[j]) continue;
                            long diff = Math.abs(tr.lines.get(j).time - l.time);
                            if (diff < bestDiff) {
                                bestDiff = diff;
                                bi = j;
                            }
                        }
                        if (bi >= 0 && bestDiff <= 7000 && tr.lines.get(bi).text != null && !tr.lines.get(bi).text.equals(l.text)
                                && !translationAlreadyInMain(out.lines, l, tr.lines.get(bi).text)) {
                            l.trans = tr.lines.get(bi).text;
                            used[bi] = true;
                        }
                    }
                }
            }
        }
        return out;
    }

    private static String normalizePureMusic(String text) {
        if (text == null) return "";
        String t = text.trim();
        if (t.contains("没有填词") || (t.contains("纯音乐") && t.contains("欣赏"))) {
            return "纯音乐，请欣赏！";
        }
        return text;
    }

    /** 原始歌词本身已把译文作为独立行携带（双语歌词）时，避免再重复挂一条翻译造成双份显示。 */
    private static boolean translationAlreadyInMain(List<Line> main, Line cur, String text) {
        if (text == null || text.isEmpty()) return false;
        for (Line m : main) {
            if (m != cur && m.text != null && m.text.equals(text) && Math.abs(m.time - cur.time) <= 5000) return true;
        }
        return false;
    }

    boolean hasTranslation() {
        for (Line l : lines) if (l.trans != null && !l.trans.isEmpty()) return true;
        return false;
    }

    /** 当前时间对应的歌词行下标；空歌词返回 -1。 */
    int indexAt(long pos) {
        if (lines.isEmpty()) return -1;
        int lo = 0, hi = lines.size() - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).time <= pos) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans < 0 ? 0 : ans;
    }

    /** 当前行已唱进度 0~1（按与下一行的时间间隔线性估算）。 */
    float progress(int idx, long pos) {
        if (idx < 0 || idx >= lines.size()) return 0f;
        long a = lines.get(idx).time;
        long b = idx + 1 < lines.size() ? lines.get(idx + 1).time : a + 6000L;
        if (pos <= a) return 0f;
        if (b <= a) return 1f;
        return Math.max(0f, Math.min(1f, (pos - a) / (float) (b - a)));
    }
}