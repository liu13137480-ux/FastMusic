package com.fastmusic.app;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 平台榜单 / 歌单数据源。
 * 榜单名称、平台分类与在线榜单定义保持一致。
 */
final class LxApi {
    static final String UA_PC = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";
    static final String UA_MOBILE = "Mozilla/5.0 (iPhone; CPU iPhone OS 14_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148";
    static final String UA_MIGU = "Mozilla/5.0 (iPhone; CPU iPhone OS 13_2_3 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148";

    static final class Board {
        final String platform, id, name;
        Board(String platform, String id, String name) { this.platform = platform; this.id = id; this.name = name; }
    }

    static final class Pl {
        String platform, id, name, author, cover, playCount;
        int count;
    }

    static final class Ref {
        String platform, id;
        boolean kgCode;
    }

    /** 第六十三轮：酷狗码解析结果（type=2 普通歌单 → specialid；type=4 用户歌单/收藏夹 → global_collection_id）。 */
    static final class KgCodeInfo {
        String collectionId, specialId, name, author, cover;
        int type, count;
    }

    private static final String KG_MOBILE_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 16_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/16.5 Mobile/15E148 Safari/604.1";
    private static final String KG_SIGN_KEY = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt";
    private static final java.util.Map<String, KgCodeInfo> KG_CODE_CACHE = new java.util.HashMap<>();
    private static final java.util.Random KG_RND = new java.util.Random();

    static final class Plat {
        final String key, shortName, label, sourcePrefix;
        final int c1, c2;
        Plat(String key, String shortName, String label, String sourcePrefix, int c1, int c2) {
            this.key = key; this.shortName = shortName; this.label = label; this.sourcePrefix = sourcePrefix; this.c1 = c1; this.c2 = c2;
        }
    }

    static final Plat[] PLATS = new Plat[]{
            new Plat("tx", "小扣", "小扣", "小扣", 0xFF0EA5E9, 0xFF22C55E),
            new Plat("kg", "小钩", "小钩", "小钩", 0xFF2563EB, 0xFF06B6D4),
            new Plat("kw", "小库", "小库", "小库", 0xFFF97316, 0xFFFFB020),
            new Plat("wy", "小沄", "小沄", "小沄", 0xFFE60026, 0xFFFF6B6B),
            new Plat("mg", "小迷", "小迷", "小迷", 0xFFEC4899, 0xFF8B5CF6),
            new Plat("soda", "小琪", "小琪", "小琪", 0xFF06B6D4, 0xFF10B981),
            new Plat("fanqie", "小帆", "小帆", "小帆", 0xFFFF7A18, 0xFFFF3B30),
            new Plat("mi", "小蜜", "小蜜", "小蜜", 0xFFFF6900, 0xFFFFB020)
    };

    static Plat plat(String key) {
        for (Plat p : PLATS) if (p.key.equals(key)) return p;
        return null;
    }

    // 在线榜单定义（name + bangid）
    private static final String[][] BOARDS_TX = {
            {"流行指数榜", "4"}, {"热歌榜", "26"}, {"新歌榜", "27"}, {"飙升榜", "62"}, {"说唱榜", "58"},
            {"喜力电音榜", "57"}, {"网络歌曲榜", "28"}, {"内地榜", "5"}, {"欧美榜", "3"}, {"香港地区榜", "59"},
            {"韩国榜", "16"}, {"短视频榜", "60"}, {"影视金曲榜", "29"}, {"日本榜", "17"}, {"音乐人原创榜", "52"},
            {"K歌金曲榜", "36"}, {"台湾地区榜", "61"}, {"DJ舞曲榜", "63"}, {"综艺新歌榜", "64"}, {"国风热歌榜", "65"},
            {"听歌识曲榜", "67"}, {"动漫音乐榜", "72"}, {"游戏音乐榜", "73"}, {"有声榜", "75"}, {"校园音乐人排行榜", "131"}
    };
    private static final String[][] BOARDS_KG = {
            {"TOP500", "8888"}, {"网络榜", "23784"}, {"飙升榜", "6666"}, {"分享榜", "21101"}, {"纯音乐榜", "33164"},
            {"古风榜", "33161"}, {"粤语榜", "33165"}, {"欧美榜", "33166"}, {"电音榜", "33160"}, {"DJ热歌榜", "24971"}, {"华语新歌榜", "31308"}
    };
    private static final String[][] BOARDS_KW = {
            {"飙升榜", "93"}, {"新歌榜", "17"}, {"热歌榜", "16"}, {"短视频热歌榜", "158"}, {"铃声榜", "292"},
            {"热评榜", "284"}, {"ACG新歌榜", "290"}, {"台湾KKBOX榜", "286"}, {"冬日暖心榜", "279"}, {"巴士随身听榜", "281"},
            {"KTV点唱榜", "255"}, {"家务进行曲榜", "280"}, {"熬夜修仙榜", "282"}, {"枕边轻音乐榜", "283"}, {"古风音乐榜", "278"},
            {"Vlog音乐榜", "264"}, {"电音榜", "242"}, {"流行趋势榜", "187"}, {"现场音乐榜", "204"}, {"ACG神曲榜", "186"},
            {"最强翻唱榜", "185"}, {"经典怀旧榜", "26"}, {"华语榜", "104"}, {"粤语榜", "182"}, {"欧美榜", "22"},
            {"韩语榜", "184"}, {"日语榜", "183"}, {"会员畅听榜", "145"}, {"网红新歌榜", "153"}, {"影视金曲榜", "64"},
            {"DJ嗨歌榜", "176"}, {"真声音", "106"}, {"Billboard榜", "12"}, {"iTunes音乐榜", "49"}, {"beatport电音榜", "180"},
            {"英国UK榜", "13"}, {"百大DJ榜", "164"}, {"YouTube音乐排行榜", "246"}, {"韩国Genie榜", "265"}, {"韩国M-net榜", "14"},
            {"香港电台榜", "8"}, {"日本公信榜", "15"}, {"音乐人原创榜", "151"}
    };
    private static final String[][] BOARDS_WY = {
            {"飙升榜", "19723756"}, {"新歌榜", "3779629"}, {"原创榜", "2884035"}, {"热歌榜", "3778678"}, {"说唱榜", "991319590"},
            {"古典榜", "71384707"}, {"电音榜", "1978921795"}, {"黑胶VIP爱听榜", "5453912201"}, {"ACG榜", "71385702"}, {"韩语榜", "745956260"},
            {"国电榜", "10520166"}, {"UK排行榜周榜", "180106"}, {"美国Billboard榜", "60198"}, {"Beatport全球电子舞曲榜", "3812895"},
            {"KTV唛榜", "21845217"}, {"日本Oricon榜", "60131"}, {"欧美热歌榜", "2809513713"}, {"欧美新歌榜", "2809577409"},
            {"法国 NRJ Vos Hits 周榜", "27135204"}, {"ACG动画榜", "3001835560"}, {"ACG游戏榜", "3001795926"},
            {"ACG VOCALOID榜", "3001890046"}, {"中国新乡村音乐排行榜", "3112516681"}, {"日语榜", "5059644681"}, {"摇滚榜", "5059633707"},
            {"国风榜", "5059642708"}, {"潜力爆款榜", "5338990334"}, {"民谣榜", "5059661515"}, {"听歌识曲榜", "6688069460"},
            {"网络热歌榜", "6723173524"}, {"俄语榜", "6732051320"}, {"越南语榜", "6732014811"}, {"中文DJ榜", "6886768100"},
            {"俄罗斯top hit流行音乐榜", "6939992364"}, {"泰语榜", "7095271308"}, {"BEAT排行榜", "7356827205"},
            {"LOOK直播歌曲榜", "7603212484"}, {"赏音榜", "7775163417"}, {"黑胶VIP新歌榜", "7785123708"},
            {"黑胶VIP热歌榜", "7785066739"}, {"黑胶VIP爱搜榜", "7785091694"}
    };
    private static final String[][] BOARDS_MG = {
            {"新歌榜", "27553319"}, {"热歌榜", "27186466"}, {"原创榜", "27553408"}, {"音乐风向榜", "75959118"}, {"彩铃分贝榜", "76557036"},
            {"会员臻爱榜", "76557745"}, {"港台榜", "23189800"}, {"内地榜", "23189399"}, {"欧美榜", "19190036"}, {"国风金曲榜", "83176390"}
    };
    // 小琪榜单 ID
    private static final String[][] BOARDS_SODA = {
            {"热歌榜", "7036274230471712007"}, {"新歌榜", "7060812597884869927"},
            {"欧美榜", "7061475546400005410"}, {"音乐人歌曲榜", "7415959718721494311"}
    };
    // 小帆（复用榜单数据映射）
    private static final String[][] BOARDS_FANQIE = {
            {"热歌榜", "7036274230471712007"}, {"新歌榜", "7060812597884869927"},
            {"欧美榜", "7061475546400005410"}, {"音乐人歌曲榜", "7415959718721494311"}
    };
    // 小蜜（国内版曲库复用 tx 数据）
    private static final String[][] BOARDS_MI = {
            {"热歌榜", "26"}, {"流行榜", "4"}, {"欧美榜", "3"}, {"短视频榜", "60"}, {"内地榜", "5"}
    };
    private static final String SODA_UA = "LunaPC/3.3.0(359450208)";


    private LxApi() {
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Throwable e) {
            return s == null ? "" : s;
        }
    }

    private static String https(String u) {
        if (u == null) return null;
        u = u.trim();
        if (u.startsWith("//")) return "https:" + u;
        if (u.startsWith("http://")) return "https://" + u.substring(7);
        return u;
    }

    private static String extractJson(String body) {
        if (body == null) return "";
        int s = body.indexOf('{');
        int e = body.lastIndexOf('}');
        return (s >= 0 && e > s) ? body.substring(s, e + 1) : body;
    }

    private static Song makeSong(String platform, String keyId, String title, String artist, String album, long durMs, String cover) {
        Song s = new Song();
        s.online = true;
        s.title = title == null ? "" : title.trim();
        s.artist = artist == null ? "" : artist.trim();
        s.album = album == null ? "" : album.trim();
        s.durationMs = Math.max(0, durMs);
        s.coverUrl = cover == null || cover.trim().isEmpty() ? null : https(cover.trim());
        s.source = Wording.clean(platform);
        s.onlinePlatform = platform;
        s.onlineKeyId = keyId;
        s.id = Song.onlineId(Math.abs((platform + ":" + keyId).hashCode()) * 1000003L + 17);
        s.uri = "";
        return s;
    }

    private static String joinSingers(JSONArray arr, String nameKey) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String n = o.optString(nameKey, "");
            if (n.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(" / ");
            sb.append(n.trim());
        }
        return sb.toString();
    }

    // ==================== 榜单 ====================

    static List<Board> boards(String platform) {
        String[][] src;
        if ("tx".equals(platform)) src = BOARDS_TX;
        else if ("kg".equals(platform)) src = BOARDS_KG;
        else if ("kw".equals(platform)) src = BOARDS_KW;
        else if ("wy".equals(platform)) src = BOARDS_WY;
        else if ("mg".equals(platform)) src = BOARDS_MG;
        else if ("soda".equals(platform)) src = BOARDS_SODA;
        else if ("fanqie".equals(platform)) src = BOARDS_FANQIE;
        else if ("mi".equals(platform)) src = BOARDS_MI;
        else src = new String[0][];
        List<Board> out = new ArrayList<>();
        for (String[] b : src) out.add(new Board(platform, b[1], b[0]));
        return out;
    }

    static List<Song> board(Board b) {
        return boardLimit(b, 500);
    }

    /** 按数量上限抓取榜单（最高 500 首；封面预览只需少量歌曲，避免拉整张榜）。 */
    static List<Song> boardLimit(Board b, int limit) {
        Plat p = plat(b.platform);
        if (p == null) return new ArrayList<>();
        int lim = Math.max(1, Math.min(500, limit));
        String source = p.sourcePrefix + " · " + b.name;
        // 第六十五轮：封面预览（limit<=5）只取少量歌曲，不触发「不足 200 首补热歌/新歌」或整榜分页拉取
        boolean brief = lim <= 5;
        // 第一轮：MusicFree 协议优先用同平台插件取榜单歌曲，榜单名对应不上时再走原接口
        if (!brief && MusicFreeManager.isMode()) {
            try {
                List<Song> mf = MusicFreeManager.boardSongs(b.platform, b.name, lim);
                if (mf != null && !mf.isEmpty()) return mf;
            } catch (Throwable ignored) {
            }
        }
        if ("tx".equals(b.platform)) return brief ? OnlineApi.chartQQBrief(b.id, source, lim) : OnlineApi.chartQQ(b.id, source, lim);
        if ("wy".equals(b.platform)) return brief ? OnlineApi.chartNeteaseBrief(b.id, source, lim) : OnlineApi.chartNetease(b.id, source, lim);
        if ("kg".equals(b.platform)) return OnlineApi.chartKugou(b.id, source, lim);
        if ("kw".equals(b.platform)) return kwBoard(b.id, source, lim);
        if ("mg".equals(b.platform)) return mgBoard(b.id, source, lim);
        if ("soda".equals(b.platform) || "fanqie".equals(b.platform)) return sodaBoard(b.id, source, lim);
        if ("mi".equals(b.platform)) return brief ? OnlineApi.chartQQBrief(b.id, source, lim) : OnlineApi.chartQQ(b.id, source, lim);
        return new ArrayList<>();
    }

    /** 榜单歌曲数量（轻量请求）：榜单方格右下角显示。 */
    static int boardCount(Board b) {
        try {
            if ("tx".equals(b.platform) || "mi".equals(b.platform)) return OnlineApi.chartQQCount(b.id);
            if ("wy".equals(b.platform)) return OnlineApi.chartNeteaseCount(b.id);
            if ("kg".equals(b.platform)) return OnlineApi.chartKugouCount(b.id);
            if ("kw".equals(b.platform)) return kwBoardCount(b.id);
            if ("mg".equals(b.platform)) return mgBoardCount(b.id);
            // 汽水/番茄没有轻量计数接口：不再为了显示数量整榜拉 500 首，直接不显示数量
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /** 自动获取榜单封面：优先取榜单首曲封面；没有封面时用首曲歌名/歌手在 iTunes 兜底搜索。 */
    static String boardCover(Board b) {
        try {
            List<Song> list = boardLimit(b, 3);
            if (list == null || list.isEmpty()) return null;
            for (Song s : list) {
                if (s.coverUrl != null && !s.coverUrl.trim().isEmpty()) return https(s.coverUrl);
                if (s.title != null && !s.title.trim().isEmpty()) break;
            }
            Song first = list.get(0);
            return OnlineApi.searchCover(first.titleText(), first.artistText());
        } catch (Throwable e) {
            return null;
        }
    }

    private static List<Song> kwBoard(String id, String source, int limit) {
        List<Song> out = new ArrayList<>();
        try {
            int lim = Math.max(1, Math.min(500, limit));
            String url = "https://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=0&rn=" + lim + "&type=bang&data=content&id=" + enc(id)
                    + "&show_copyright_off=0&pcmp4=1&isbang=1";
            String body = OnlineApi.get(url, 8000, 15000, UA_PC, "http://www.kuwo.cn/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONArray arr = j.optJSONArray("musiclist");
            if (arr == null) return out;
            for (int i = 0; i < arr.length() && out.size() < lim; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                long dur = o.optLong("duration", 0);
                if (dur > 0 && dur < 10000) dur *= 1000L;
                Song s = makeSong("kw", "chart:" + id + ":" + o.optString("id", String.valueOf(i)), o.optString("name", ""),
                        o.optString("artist", ""), o.optString("album", ""), dur, o.optString("pic", ""));
                s.playCount = Math.max(0, o.optLong("score100", 0));
                if (!s.title.isEmpty()) out.add(s);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "kw board fail " + id, e);
        }
        return out;
    }

    private static int kwBoardCount(String id) {
        try {
            String url = "https://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=0&rn=1&type=bang&data=content&id=" + enc(id)
                    + "&show_copyright_off=0&pcmp4=1&isbang=1";
            String body = OnlineApi.get(url, 8000, 18000, UA_PC, "http://www.kuwo.cn/");
            JSONObject j = new JSONObject(extractJson(body));
            int n = 0;
            try { n = Integer.parseInt(j.optString("num", "0").trim()); } catch (Throwable ignored) {}
            if (n <= 0) {
                JSONArray arr = j.optJSONArray("musiclist");
                n = arr == null ? 0 : arr.length();
            }
            return Math.min(500, n);
        } catch (Throwable e) {
            return 0;
        }
    }

    private static int mgBoardCount(String id) {
        try {
            String url = "https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/querycontentbyId.do?columnId=" + enc(id) + "&needAll=0";
            String body = OnlineApi.get(url, 8000, 15000, UA_PC, "https://app.c.nf.migu.cn/");
            JSONObject ci = new JSONObject(extractJson(body)).optJSONObject("columnInfo");
            if (ci == null) return 0;
            int n = ci.optInt("contentsCount", 0);
            return Math.min(500, n);
        } catch (Throwable e) {
            return 0;
        }
    }

    private static long parseMMSS(String t) {
        try {
            if (t == null) return 0;
            String[] p = t.trim().split(":");
            if (p.length == 2) return (Long.parseLong(p[0]) * 60L + Long.parseLong(p[1])) * 1000L;
            if (p.length == 3) return (Long.parseLong(p[0]) * 3600L + Long.parseLong(p[1]) * 60L + Long.parseLong(p[2])) * 1000L;
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /** 解析平台播放量文本（如 "1234" / "1.2万" / "3.4亿"）；无法解析返回 0。 */
    private static long parseCountText(String s) {
        if (s == null) return 0;
        String t = s.trim().replace(",", "").replace(" ", "");
        if (t.isEmpty()) return 0;
        double mul = 1D;
        if (t.endsWith("亿")) {
            mul = 100000000D;
            t = t.substring(0, t.length() - 1);
        } else if (t.endsWith("万") || t.endsWith("w") || t.endsWith("W")) {
            mul = 10000D;
            t = t.substring(0, t.length() - 1);
        }
        try {
            return (long) (Double.parseDouble(t) * mul);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static List<Song> mgBoard(String id, String source, int limit) {
        List<Song> out = new ArrayList<>();
        try {
            int lim = Math.max(1, Math.min(500, limit));
            String url = "https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/querycontentbyId.do?columnId=" + enc(id) + "&needAll=0";
            String body = OnlineApi.get(url, 8000, 15000, UA_PC, "https://app.c.nf.migu.cn/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONObject ci = j.optJSONObject("columnInfo");
            JSONArray arr = ci == null ? null : ci.optJSONArray("contents");
            if (arr == null) return out;
            for (int i = 0; i < arr.length() && out.size() < lim; i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                JSONObject o = it.optJSONObject("objectInfo");
                if (o == null) continue;
                String title = o.optString("songName", "");
                String artist = o.optString("singer", "");
                if (artist.trim().isEmpty()) artist = joinSingers(o.optJSONArray("singerList"), "name");
                long dur = parseMMSS(o.optString("length", ""));
                String cid = o.optString("copyrightId", "");
                if (cid.isEmpty()) cid = o.optString("contentId", String.valueOf(i));
                Song s = makeSong("mg", "chart:" + id + ":" + cid + ":" + i, title, artist, o.optString("album", ""), dur, "");
                s.playCount = parseCountText(o.optString("playNumDesc", o.optString("playNum", "")));
                if (!s.title.isEmpty()) out.add(s);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "mg board fail " + id, e);
        }
        return out;
    }

    // ==================== 歌单（平台推荐歌单） ====================

    static List<Pl> playlists(String platform) {
        return playlists(platform, 1);
    }

    /** 分页获取平台推荐歌单：page 从 1 开始，最多支持 100 页。 */
    static List<Pl> playlists(String platform, int page) {
        int pg = Math.max(1, Math.min(100, page));
        if (MusicFreeManager.isMode()) {
            try {
                List<Pl> mf = MusicFreeManager.playlists(platform, pg);
                if (mf != null) return mf;
            } catch (Throwable ignored) {
            }
        }
        if ("tx".equals(platform)) return txPlaylists(pg);
        if ("wy".equals(platform)) return wyPlaylists(pg);
        if ("kg".equals(platform)) return kgPlaylists(pg);
        if ("kw".equals(platform)) return kwPlaylists(pg);
        if ("mg".equals(platform)) return mgPlaylists(pg);
        if ("soda".equals(platform)) return sodaPlaylists(0, "soda");
        if ("fanqie".equals(platform)) {
            List<Pl> fq = sodaPlaylists(0, "fanqie");
            if (fq.size() > 4) java.util.Collections.rotate(fq, 4);
            return fq;
        }
        if ("mi".equals(platform)) return miPlaylists(pg);
        return new ArrayList<>();
    }

    // ==================== 每日推荐 ====================
    private static final java.util.HashMap<String, List<Song>> DAILY_CACHE = new java.util.HashMap<>();

    private static String dailyBoardId(String platform) {
        if ("tx".equals(platform) || "mi".equals(platform)) return "26";      // 热歌榜
        if ("wy".equals(platform)) return "3778678";                        // 热歌榜
        if ("kg".equals(platform)) return "8888";                           // TOP500
        if ("kw".equals(platform)) return "16";                             // 热歌榜
        if ("mg".equals(platform)) return "27186466";                       // 热歌榜
        if ("soda".equals(platform) || "fanqie".equals(platform)) return "7036274230471712007";
        return null;
    }

    /** 第八十三轮：每个平台歌单广场第一格的「每日推荐」歌曲（每天按日期轮换 30 首，进程内按天缓存）。 */
    static List<Song> dailySongs(String platform) {
        String id = dailyBoardId(platform);
        if (id == null) return new ArrayList<>();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String dayKey = platform + "@" + cal.get(java.util.Calendar.YEAR) + "-" + (cal.get(java.util.Calendar.MONTH) + 1)
                + "-" + cal.get(java.util.Calendar.DAY_OF_MONTH);
        synchronized (DAILY_CACHE) {
            List<Song> cached = DAILY_CACHE.get(dayKey);
            if (cached != null && !cached.isEmpty()) return new ArrayList<>(cached);
            if (DAILY_CACHE.size() > 40) DAILY_CACHE.clear();
        }
        List<Song> base = boardLimit(new Board(platform, id, "热歌榜"), 60);
        if (base == null || base.isEmpty()) return new ArrayList<>();
        int n = Math.min(30, base.size());
        int shift = cal.get(java.util.Calendar.DAY_OF_YEAR) % base.size();
        List<Song> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Song s = base.get((shift + i) % base.size());
            if (s == null) continue;
            out.add(s);
        }
        synchronized (DAILY_CACHE) {
            if (!out.isEmpty()) DAILY_CACHE.put(dayKey, new ArrayList<>(out));
        }
        return out;
    }

    /** 第七十七轮：按关键词搜索公开歌单/专辑（QQ/酷狗/酷我/咪咕走已启用 MusicFree 插件，网易云原生接口兜底）。 */
    static List<Pl> searchPlaylists(String keyword) {
        List<Pl> out = new ArrayList<>();
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) return out;
        if (MusicFreeManager.isMode()) {
            try {
                List<Pl> mf = MusicFreeManager.searchSheets(kw, 24);
                if (mf != null) out.addAll(mf);
            } catch (Throwable ignored) {
            }
        }
        // 网易云公开歌单搜索接口（实测「经典歌曲500首」可返回多个歌单）
        try {
            String body = OnlineApi.get("https://music.163.com/api/search/get?s=" + enc(kw) + "&type=1000&limit=12&offset=0",
                    4500, 7000, UA_PC, "https://music.163.com/");
            if (body != null && body.trim().startsWith("{")) {
                JSONObject j = new JSONObject(body);
                JSONObject r = j.optJSONObject("result");
                JSONArray arr = r == null ? null : r.optJSONArray("playlists");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        Pl pl = new Pl();
                        pl.platform = "wy";
                        pl.id = o.optString("id", "");
                        pl.name = o.optString("name", "");
                        if (pl.id.isEmpty() || pl.name.isEmpty()) continue;
                        pl.cover = o.optString("coverImgUrl", "");
                        pl.count = o.optInt("trackCount", 0);
                        pl.playCount = playCountText(o.optLong("playCount", 0));
                        JSONObject cr = o.optJSONObject("creator");
                        pl.author = cr == null ? "" : cr.optString("nickname", "");
                        boolean dup = false;
                        for (Pl e : out) if ("wy".equals(e.platform) && e.id.equals(pl.id)) { dup = true; break; }
                        if (!dup) out.add(pl);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String playCountText(long n) {
        if (n <= 0) return "";
        if (n >= 100000000L) return String.format(java.util.Locale.ROOT, "%.1f亿", n / 100000000.0);
        if (n >= 10000L) return String.format(java.util.Locale.ROOT, "%.1f万", n / 10000.0);
        return String.valueOf(n);
    }

    private static List<Pl> txPlaylists(int page) {
        List<Pl> out = new ArrayList<>();
        try {
            int from = (Math.max(1, page) - 1) * 30;
            String data = "{\"comm\":{\"cv\":1602,\"ct\":20},\"playlist\":{\"module\":\"music.playlist.PlaylistSquare\",\"method\":\"GetRecommendWhole\",\"param\":{\"IsReqFeed\":true,\"FeedReq\":{\"From\":" + from + ",\"Size\":30}}}}";
            String url = "https://u.y.qq.com/cgi-bin/musicu.fcg?loginUin=0&hostUin=0&format=json&inCharset=utf-8&outCharset=utf-8&notice=0&platform=wk_v15.json&needNewCode=0&data=" + enc(data);
            String body = OnlineApi.get(url, 8000, 18000, UA_PC, "https://y.qq.com/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONObject pl = j.optJSONObject("playlist");
            JSONObject d = pl == null ? null : pl.optJSONObject("data");
            JSONObject feed = d == null ? null : d.optJSONObject("FeedRsp");
            JSONArray arr = feed == null ? null : feed.optJSONArray("List");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject wrap = arr.optJSONObject(i);
                JSONObject item = wrap == null ? null : wrap.optJSONObject("Playlist");
                JSONObject b = item == null ? null : item.optJSONObject("basic");
                if (b == null) continue;
                Pl p = new Pl();
                p.platform = "tx";
                p.id = b.optString("tid", "");
                p.name = b.optString("title", "");
                JSONObject creator = b.optJSONObject("creator");
                p.author = creator == null ? "" : creator.optString("nick", "");
                JSONObject cover = b.optJSONObject("cover");
                p.cover = cover == null ? "" : https(cover.optString("medium_url", cover.optString("default_url", "")));
                p.count = b.optInt("song_cnt", 0);
                long pc = b.optLong("play_cnt", 0);
                p.playCount = pc > 10000 ? (pc / 10000) + "万" : String.valueOf(pc);
                if (!p.id.isEmpty() && !p.name.isEmpty()) out.add(p);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "tx playlists fail", e);
        }
        return out;
    }

    private static List<Pl> wyPlaylists(int page) {
        List<Pl> out = new ArrayList<>();
        try {
            int offset = (Math.max(1, page) - 1) * 30;
            String body = OnlineApi.get("https://music.163.com/api/personalized/playlist?limit=30&offset=" + offset, 8000, 18000, UA_PC, "https://music.163.com/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONArray arr = j.optJSONArray("result");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Pl p = new Pl();
                p.platform = "wy";
                p.id = o.optString("id", "");
                p.name = o.optString("name", "");
                JSONObject creator = o.optJSONObject("creator");
                p.author = creator == null ? "" : creator.optString("nickname", "");
                p.cover = https(o.optString("picUrl", ""));
                p.count = o.optInt("trackCount", 0);
                long pc = o.optLong("playCount", 0);
                p.playCount = pc > 10000 ? (pc / 10000) + "万" : String.valueOf(pc);
                if (!p.id.isEmpty() && !p.name.isEmpty()) out.add(p);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "wy playlists fail", e);
        }
        return out;
    }

    private static List<Pl> kgPlaylists(int page) {
        List<Pl> out = new ArrayList<>();
        try {
            String body = OnlineApi.get("https://m.kugou.com/plist/index/get_data?page=" + Math.max(1, page) + "&pagesize=30&json=true", 8000, 18000, UA_MOBILE, "https://m.kugou.com/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONObject pl = j.optJSONObject("plist");
            JSONObject list = pl == null ? null : pl.optJSONObject("list");
            JSONArray arr = list == null ? null : list.optJSONArray("info");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Pl p = new Pl();
                p.platform = "kg";
                p.id = o.optString("specialid", "");
                p.name = o.optString("specialname", "");
                p.author = o.optString("nickname", "");
                p.cover = https(o.optString("imgurl", "").replace("{size}", "400"));
                p.count = o.optInt("songcount", 0);
                long pc = o.optLong("playcount", 0);
                p.playCount = pc > 10000 ? (pc / 10000) + "万" : String.valueOf(pc);
                if (!p.id.isEmpty() && !p.name.isEmpty()) out.add(p);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "kg playlists fail", e);
        }
        return out;
    }

    private static List<Pl> kwPlaylists(int page) {
        List<Pl> out = new ArrayList<>();
        try {
            String body = OnlineApi.get("https://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?loginUid=0&loginSid=0&appUid=76039576&pn=" + Math.max(1, page) + "&rn=30&order=hot", 8000, 18000, UA_PC, "http://www.kuwo.cn/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONObject d = j.optJSONObject("data");
            JSONArray arr = d == null ? null : d.optJSONArray("data");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Pl p = new Pl();
                p.platform = "kw";
                p.id = o.optString("id", "");
                p.name = o.optString("name", "");
                p.author = o.optString("uname", "");
                p.cover = https(o.optString("img", ""));
                p.count = o.optInt("total", 0);
                long pc = o.optLong("listencnt", 0);
                p.playCount = pc > 10000 ? (pc / 10000) + "万" : String.valueOf(pc);
                if (!p.id.isEmpty() && !p.name.isEmpty()) out.add(p);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "kw playlists fail", e);
        }
        return out;
    }

    private static List<Pl> mgPlaylists(int page) {
        List<Pl> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try {
            String body = OnlineApi.get("https://app.c.nf.migu.cn/pc/bmw/page-data/playlist-square-recommend/v1.0?templateVersion=2&pageNo=" + Math.max(1, page), 8000, 18000, UA_MIGU, "https://m.music.migu.cn/");
            JSONObject j = new JSONObject(extractJson(body));
            collectMgPlaylists(j.optJSONObject("data"), seen, out);
        } catch (Throwable e) {
            Log.w("FastMusic", "mg playlists fail", e);
        }
        return out;
    }

    private static void collectMgPlaylists(Object node, Set<String> seen, List<Pl> out) {
        if (node == null || out.size() >= 30) return;
        if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length() && out.size() < 30; i++) collectMgPlaylists(a.opt(i), seen, out);
            return;
        }
        if (!(node instanceof JSONObject)) return;
        JSONObject o = (JSONObject) node;
        String action = o.optString("action", "");
        if (action.contains("song-list-info?id=")) {
            String id = action.substring(action.indexOf("id=") + 3);
            int amp = id.indexOf('&');
            if (amp >= 0) id = id.substring(0, amp);
            id = id.replaceAll("[^0-9]", "");
            JSONObject le = o.optJSONObject("logEvent");
            String nm = le == null ? "" : le.optString("contentName", "");
            if (nm.trim().isEmpty()) nm = o.optString("name", "");
            if (!id.isEmpty() && !nm.trim().isEmpty() && !seen.contains(id)) {
                seen.add(id);
                Pl p = new Pl();
                p.platform = "mg";
                p.id = id;
                p.name = nm;
                p.author = "小迷";
                p.cover = https(o.optString("img", o.optString("img2", "")));
                p.count = 0;
                p.playCount = "";
                out.add(p);
            }
        }
        JSONArray names = o.names();
        if (names == null) return;
        for (int i = 0; i < names.length() && out.size() < 30; i++) {
            String k = names.optString(i);
            if ("logEvent".equals(k)) continue;
            collectMgPlaylists(o.opt(k), seen, out);
        }
    }

    // ==================== 歌单歌曲 ====================

    /** 导入进度回调：done 已获取歌曲数，total 为歌单总数（未知时 <=0）。 */
    interface ImportProgress {
        void onProgress(int done, int total);
    }

    static List<Song> playlistSongs(String platform, String id, String sourceName) {
        return playlistSongs(platform, id, sourceName, null);
    }

    static List<Song> playlistSongs(String platform, String id, String sourceName, ImportProgress progress) {
        if (MusicFreeManager.isMode()) {
            try {
                List<Song> mf = MusicFreeManager.playlistSongs(platform, id, sourceName);
                if (mf != null && !mf.isEmpty()) {
                    if (progress != null) {
                        progress.onProgress(0, mf.size());
                        progress.onProgress(mf.size(), mf.size());
                    }
                    return mf;
                }
            } catch (Throwable ignored) {
            }
        }
        if ("wy".equals(platform)) return wyPlaylistSongs(id, sourceName, progress);
        List<Song> out;
        if ("tx".equals(platform)) out = txPlaylistSongs(id, sourceName);
        else if ("kg".equals(platform)) out = kgPlaylistSongs(id, sourceName, progress);
        else if ("kw".equals(platform)) out = kwPlaylistSongs(id, sourceName);
        else if ("mg".equals(platform)) out = mgPlaylistSongs(id, sourceName);
        else if ("soda".equals(platform) || "fanqie".equals(platform)) out = sodaPlaylistSongs(id, sourceName);
        else if ("mi".equals(platform)) out = txPlaylistSongs(id, sourceName);
        else out = new ArrayList<>();
        if (progress != null) {
            progress.onProgress(0, out.size());
            progress.onProgress(out.size(), out.size());
        }
        return out;
    }

    /** 获取分享歌单的名称/作者等元信息（导入时默认使用分享歌单原名称）。 */
    static Pl playlistInfo(String platform, String id) {
        Pl p = new Pl();
        p.platform = platform;
        p.id = id;
        p.name = "";
        p.author = "";
        p.cover = "";
        p.count = 0;
        p.playCount = "";
        if (MusicFreeManager.isMode()) {
            try {
                Pl mf = MusicFreeManager.playlistInfo(platform, id);
                if (mf != null) return mf;
            } catch (Throwable ignored) {
            }
        }
        try {
            if ("wy".equals(platform)) {
                String body = OnlineApi.get("https://music.163.com/api/v6/playlist/detail?id=" + enc(id) + "&n=0&s=0",
                        8000, 15000, UA_PC, "https://music.163.com/");
                JSONObject j = new JSONObject(extractJson(body));
                JSONObject pl = j.optJSONObject("playlist");
                if (pl != null) {
                    p.name = pl.optString("name", "");
                    JSONObject creator = pl.optJSONObject("creator");
                    p.author = creator == null ? "" : creator.optString("nickname", "");
                    p.cover = https(pl.optString("coverImgUrl", ""));
                    p.count = pl.optInt("trackCount", 0);
                }
            } else if ("tx".equals(platform) || "mi".equals(platform)) {
                try {
                    String disstid = (id != null && id.matches("\\d+")) ? id : ("\"" + id + "\"");
                    String data = "{\"comm\":{\"ct\":24,\"cv\":0},\"req_0\":{\"module\":\"music.srfDissInfo.aiDissInfo\",\"method\":\"uniform_get_Dissinfo\",\"param\":{\"disstid\":" + disstid + ",\"enc_host_uin\":\"\",\"tag\":1,\"userinfo\":1,\"song_begin\":0,\"song_num\":1}}}";
                    String body = OnlineApi.get("https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=" + enc(data), 8000, 15000, UA_PC, "https://y.qq.com/");
                    JSONObject j = new JSONObject(extractJson(body));
                    JSONObject req0 = j.optJSONObject("req_0");
                    JSONObject d = req0 == null ? null : req0.optJSONObject("data");
                    JSONObject dir = d == null ? null : d.optJSONObject("dirinfo");
                    if (dir != null) {
                        p.name = dir.optString("title", "");
                        JSONObject creator = dir.optJSONObject("creator");
                        p.author = creator == null ? dir.optString("host_nick", "") : creator.optString("nick", dir.optString("host_nick", ""));
                        p.cover = https(dir.optString("picurl", ""));
                        p.count = dir.optInt("songnum", 0);
                    }
                } catch (Throwable ignored) {
                }
                if (p.name == null || p.name.isEmpty()) {
                    String url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=1&new_format=1&disstid=" + enc(id)
                            + "&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
                    String body = OnlineApi.get(url, 8000, 15000, UA_PC, "https://y.qq.com/");
                    JSONObject j = new JSONObject(extractJson(body));
                    JSONArray cds = j.optJSONArray("cdlist");
                    JSONObject cd = cds == null ? null : cds.optJSONObject(0);
                    if (cd != null) {
                        p.name = cd.optString("dissname", "");
                        p.author = cd.optString("nickname", "");
                        p.count = cd.optInt("songnum", 0);
                    }
                }
            } else if ("kg".equals(platform)) {
                if (id != null && id.startsWith("kgcode:")) {
                    // 第六十三轮：纯数字酷狗码，元信息直接来自酷狗码解析结果
                    KgCodeInfo kc = resolveKugouCode(id.substring("kgcode:".length()));
                    if (kc != null) {
                        p.name = kc.name == null ? "" : kc.name;
                        p.author = kc.author == null ? "" : kc.author;
                        p.cover = kc.cover == null ? "" : kc.cover;
                        p.count = Math.max(0, kc.count);
                    }
                } else {
                    String body = OnlineApi.get("https://mobiles.kugou.com/api/v5/special/info?specialid=" + enc(id),
                            8000, 15000, UA_MOBILE, "https://m.kugou.com/");
                    JSONObject j = new JSONObject(extractJson(body));
                    JSONObject d = j.optJSONObject("data");
                    if (d != null) {
                        p.name = d.optString("specialname", "");
                        p.author = d.optString("nickname", "");
                        p.cover = https(d.optString("imgurl", "").replace("{size}", "400"));
                        p.count = d.optInt("songcount", 0);
                    }
                }
            } else if ("kw".equals(platform)) {
                String url = "https://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=" + enc(id) + "&pn=0&rn=1&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1";
                String body = OnlineApi.get(url, 8000, 15000, UA_PC, "http://www.kuwo.cn/");
                JSONObject j = new JSONObject(extractJson(body));
                p.name = j.optString("title", "");
                p.author = j.optString("uname", "");
                p.cover = https(j.optString("pic", ""));
                p.count = j.optInt("total", 0);
            } else if ("soda".equals(platform) || "fanqie".equals(platform)) {
                // 第三十二轮：导入小琪/小帆歌单时读取分享歌单原名与作者
                Pl sp = sodaPlaylistInfo(id);
                p.name = sp.name;
                p.author = sp.author;
                p.cover = sp.cover;
                p.count = sp.count;
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "playlist info fail " + platform + " " + id, e);
        }
        return p;
    }

    /** 小沄歌单：详情接口只返回前 6 首，改用 trackIds 全量 + 批量 song/detail 拉全部歌曲。 */
    private static List<Song> wyPlaylistSongs(String id, String sourceName, ImportProgress progress) {
        List<Song> out = new ArrayList<>();
        try {
            String body = OnlineApi.get("https://music.163.com/api/v6/playlist/detail?id=" + enc(id) + "&n=0&s=0",
                    8000, 15000, UA_PC, "https://music.163.com/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONObject pl = j.optJSONObject("playlist");
            List<String> ids = new ArrayList<>();
            JSONArray tids = pl == null ? null : pl.optJSONArray("trackIds");
            if (tids != null) {
                for (int i = 0; i < tids.length(); i++) {
                    JSONObject t = tids.optJSONObject(i);
                    if (t == null) continue;
                    String sid = t.optString("id", "");
                    if (!sid.isEmpty()) ids.add(sid);
                }
            }
            if (ids.isEmpty()) {
                // 兼容仅有 tracks 的返回
                JSONArray tracks = pl == null ? null : pl.optJSONArray("tracks");
                if (tracks != null) {
                    for (int i = 0; i < tracks.length(); i++) {
                        JSONObject o = tracks.optJSONObject(i);
                        if (o == null) continue;
                        String sid = o.optString("id", "");
                        if (!sid.isEmpty()) ids.add(sid);
                    }
                }
            }
            if (ids.isEmpty()) return OnlineApi.chartNetease(id, sourceName, 100);
            // 第三十三轮：大歌单分批拉取时回传进度（已获取/总数），供导入提示显示
            if (progress != null) progress.onProgress(0, ids.size());
            for (int start = 0; start < ids.size(); start += 200) {
                int end = Math.min(ids.size(), start + 200);
                StringBuilder arr = new StringBuilder("[");
                for (int i = start; i < end; i++) {
                    if (i > start) arr.append(',');
                    arr.append(ids.get(i));
                }
                arr.append(']');
                String u = "https://music.163.com/api/song/detail?ids=" + enc(arr.toString());
                try {
                    String sb = OnlineApi.get(u, 8000, 15000, UA_PC, "https://music.163.com/");
                    JSONObject sj = new JSONObject(extractJson(sb));
                    JSONArray songs = sj.optJSONArray("songs");
                    if (songs == null) continue;
                    for (int i = 0; i < songs.length(); i++) {
                        JSONObject o = songs.optJSONObject(i);
                        if (o == null) continue;
                        String title = o.optString("name", "");
                        String artist = joinSingers(o.optJSONArray("artists"), "name");
                        if (artist.trim().isEmpty()) artist = joinSingers(o.optJSONArray("ar"), "name");
                        JSONObject al = o.optJSONObject("album");
                        if (al == null) al = o.optJSONObject("al");
                        String album = al == null ? "" : al.optString("name", "");
                        String pic = al == null ? "" : al.optString("picUrl", "");
                        long dur = o.optLong("duration", o.optLong("dt", 0));
                        String sid = o.optString("id", String.valueOf(out.size()));
                        Song s = makeSong("wy", "pl:" + id + ":" + sid + ":" + out.size(), title, artist, album, dur, pic);
                        s.playCount = Math.max(0, o.optLong("popularity", o.optLong("pop", o.optLong("score", 0))));
                        if (sourceName != null && !sourceName.isEmpty()) s.source = Wording.clean(sourceName);
                        if (!s.title.isEmpty()) out.add(s);
                    }
                } catch (Throwable e) {
                    Log.w("FastMusic", "wy song chunk fail " + id + " @" + start, e);
                }
                if (progress != null) progress.onProgress(out.size(), ids.size());
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "wy playlist songs fail", e);
        }
        if (out.isEmpty()) return OnlineApi.chartNetease(id, sourceName, 100);
        return out;
    }

    private static List<Song> txPlaylistSongs(String id, String sourceName) {
        List<Song> out = new ArrayList<>();
        try {
            String disstid = (id != null && id.matches("\\d+")) ? id : ("\"" + id + "\"");
            int begin = 0;
            // 第二十九轮：旧 qzone 接口对很多歌单返回 check privacy error（歌单加载失败），
            // 改用 musicu.fcg 的 uniform_get_Dissinfo，分页每页 500 首，最多取 1500 首。
            for (int page = 0; page < 3; page++) {
                String data = "{\"comm\":{\"ct\":24,\"cv\":0},\"req_0\":{\"module\":\"music.srfDissInfo.aiDissInfo\",\"method\":\"uniform_get_Dissinfo\",\"param\":{\"disstid\":" + disstid + ",\"enc_host_uin\":\"\",\"tag\":1,\"userinfo\":1,\"song_begin\":" + begin + ",\"song_num\":500}}}";
                String url = "https://u.y.qq.com/cgi-bin/musicu.fcg?format=json&data=" + enc(data);
                String body = OnlineApi.get(url, 8000, 15000, UA_PC, "https://y.qq.com/");
                JSONObject j = new JSONObject(extractJson(body));
                JSONObject req0 = j.optJSONObject("req_0");
                JSONObject d = req0 == null ? null : req0.optJSONObject("data");
                JSONArray arr = d == null ? null : d.optJSONArray("songlist");
                if (arr == null || arr.length() == 0) break;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String title = o.optString("name", o.optString("title", ""));
                    String artist = joinSingers(o.optJSONArray("singer"), "name");
                    JSONObject al = o.optJSONObject("album");
                    String album = al == null ? "" : al.optString("name", "");
                    String mid = o.optString("mid", String.valueOf(begin + i));
                    String albumMid = al == null ? "" : al.optString("mid", "");
                    String cover = albumMid.isEmpty() ? "" : "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                    long dur = o.optLong("interval", 0);
                    if (dur > 0 && dur < 10000) dur *= 1000L;
                    Song s = makeSong("tx", "pl:" + id + ":" + mid + ":" + (begin + i), title, artist, album, dur, cover);
                    if (sourceName != null && !sourceName.isEmpty()) s.source = Wording.clean(sourceName);
                    if (!s.title.isEmpty()) out.add(s);
                }
                if (arr.length() < 500) break;
                begin += arr.length();
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "tx playlist songs(new) fail", e);
        }
        if (out.isEmpty()) return txPlaylistSongsLegacy(id, sourceName);
        return out;
    }

    /** 旧版 qzone 歌单接口，仅作为新接口异常时的兜底。 */
    private static List<Song> txPlaylistSongsLegacy(String id, String sourceName) {
        List<Song> out = new ArrayList<>();
        try {
            String url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=" + enc(id)
                    + "&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0";
            String body = OnlineApi.get(url, 8000, 15000, UA_PC, "https://y.qq.com/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONArray cds = j.optJSONArray("cdlist");
            JSONObject cd = cds == null ? null : cds.optJSONObject(0);
            JSONArray arr = cd == null ? null : cd.optJSONArray("songlist");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String title = o.optString("name", o.optString("songname", ""));
                String artist = joinSingers(o.optJSONArray("singer"), "name");
                JSONObject al = o.optJSONObject("album");
                String album = al == null ? o.optString("albumname", "") : al.optString("name", "");
                String mid = o.optString("mid", o.optString("songmid", String.valueOf(i)));
                String albumMid = al == null ? o.optString("albummid", "") : al.optString("mid", "");
                String cover = albumMid.isEmpty() ? "" : "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                long dur = o.optLong("interval", 0);
                if (dur > 0 && dur < 10000) dur *= 1000L;
                Song s = makeSong("tx", "pl:" + id + ":" + mid + ":" + i, title, artist, album, dur, cover);
                if (sourceName != null && !sourceName.isEmpty()) s.source = Wording.clean(sourceName);
                if (!s.title.isEmpty()) out.add(s);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "tx playlist songs fail", e);
        }
        return out;
    }

    // ==================== 小钩（酷狗）歌单 / 酷狗码 ====================

    private static String kgRandomHex(int bytes) {
        byte[] b = new byte[bytes];
        synchronized (KG_RND) {
            KG_RND.nextBytes(b);
        }
        StringBuilder sb = new StringBuilder(bytes * 2);
        for (byte x : b) sb.append(String.format(java.util.Locale.ROOT, "%02x", x & 0xff));
        return sb.toString();
    }

    /**
     * 第六十三轮：解析纯数字酷狗码（酷狗音乐分享码，如 18239806）。
     * POST https://t.kugou.com/command/ 返回歌单类型、名称、作者、封面、歌曲数与 collection / specialid。
     */
    static KgCodeInfo resolveKugouCode(String code) {
        if (code == null) return null;
        code = code.trim();
        if (!code.matches("\\d{4,12}")) return null;
        synchronized (KG_CODE_CACHE) {
            KgCodeInfo hit = KG_CODE_CACHE.get(code);
            if (hit != null) return hit;
        }
        try {
            String body = "{\"appid\":1001,\"clientver\":9020,\"mid\":\"21511157a05844bd085308bc76ef3343\","
                    + "\"clienttime\":640612895,\"key\":\"36164c4015e704673c588ee202b9ecb8\",\"data\":\"" + code + "\"}";
            String resp = OnlineApi.postJsonWithHeaders("https://t.kugou.com/command/", body, 8000, 18000,
                    KG_MOBILE_UA, "https://m.kugou.com/",
                    "KG-RC", "1", "KG-THash", "network_super_call.cpp:3676261689:379");
            JSONObject j = new JSONObject(extractJson(resp));
            if (j.optInt("status", 0) != 1) return null;
            JSONObject d = j.optJSONObject("data");
            JSONObject info = d == null ? null : d.optJSONObject("info");
            if (info == null) return null;
            KgCodeInfo k = new KgCodeInfo();
            k.type = info.optInt("type", 0);
            k.name = info.optString("name", "");
            k.author = info.optString("username", "");
            k.cover = https(info.optString("img", "").replace("{size}", "400"));
            k.count = info.optInt("count", 0);
            k.collectionId = info.optString("global_collection_id", "");
            k.specialId = info.optString("specialid", info.optString("id", ""));
            if (k.type != 2 && k.type != 4) return null;
            if (k.type == 4 && (k.collectionId == null || k.collectionId.isEmpty())) return null;
            if (k.type == 2 && (k.specialId == null || k.specialId.isEmpty() || "0".equals(k.specialId))) return null;
            synchronized (KG_CODE_CACHE) {
                KG_CODE_CACHE.put(code, k);
            }
            return k;
        } catch (Throwable e) {
            Log.w("FastMusic", "kugou code resolve fail " + code, e);
            return null;
        }
    }

    /** 酷狗 collection 分页请求：参数按 key 字典序拼 KEY+k=v+KEY 取 MD5 作为 signature。 */
    private static String kgCollectionPage(String collectionId, int page, int pageSize) throws Exception {
        String now = String.valueOf(System.currentTimeMillis());
        String hex = kgRandomHex(16);
        java.util.TreeMap<String, String> params = new java.util.TreeMap<>();
        params.put("appid", "1058");
        params.put("clienttime", now);
        params.put("clientver", "20000");
        params.put("dfid", "-");
        params.put("global_collection_id", collectionId);
        params.put("mid", hex);
        params.put("module", "playlist");
        params.put("page", String.valueOf(page));
        params.put("pagesize", String.valueOf(pageSize));
        params.put("srcappid", "2919");
        params.put("token", "");
        params.put("type", "0");
        params.put("uid", "0");
        params.put("uuid", hex);
        StringBuilder raw = new StringBuilder(KG_SIGN_KEY);
        for (java.util.Map.Entry<String, String> e : params.entrySet()) {
            raw.append(e.getKey()).append('=').append(e.getValue());
        }
        raw.append(KG_SIGN_KEY);
        String sign = OnlineCache.md5(raw.toString());
        StringBuilder url = new StringBuilder("https://pubsongscdn.kugou.com/v2/get_other_list_file?");
        boolean first = true;
        for (java.util.Map.Entry<String, String> e : params.entrySet()) {
            if (!first) url.append('&');
            first = false;
            url.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        url.append("&signature=").append(sign);
        return OnlineApi.getWithHeaders(url.toString(), 8000, 15000, KG_MOBILE_UA, "https://activity.kugou.com/");
    }

    /** 兼容旧版 special/song 与新版 collection 的歌曲字段（songname/name、singername/singerinfo、duration/timelen 等）。 */
    private static Song kgSongFromJson(String keyId, String sourceName, JSONObject o, int idx) {
        if (o == null) return null;
        String fn = o.optString("filename", "");
        String title = o.optString("songname", "");
        if (title.trim().isEmpty()) title = o.optString("name", "");
        String artist = o.optString("singername", "");
        JSONObject si = o.optJSONObject("singerinfo");
        if (si != null) {
            String n = si.optString("name", "").trim();
            if (!n.isEmpty()) artist = n;
        } else {
            JSONArray sia = o.optJSONArray("singerinfo");
            if (sia != null && sia.length() > 0) {
                String jn = joinSingers(sia, "name");
                if (!jn.trim().isEmpty()) artist = jn;
            }
        }
        if (title.contains(" - ")) {
            String[] parts = title.split(" - ", 2);
            if (artist.trim().isEmpty()) artist = parts[0].trim();
        }
        if (!artist.trim().isEmpty() && title.startsWith(artist.trim() + " - ")) {
            title = title.substring(artist.trim().length() + 3).trim();
        }
        if (title.trim().isEmpty() && fn.contains(" - ")) {
            String[] parts = fn.split(" - ", 2);
            title = parts[1].trim();
            if (artist.trim().isEmpty()) artist = parts[0].trim();
        }
        if (title.trim().isEmpty()) title = fn;
        if (title.trim().isEmpty()) return null;
        String album = o.optString("album_name", "");
        JSONObject al = o.optJSONObject("albuminfo");
        if (al != null && !al.optString("name", "").trim().isEmpty()) album = al.optString("name", "");
        String hash = o.optString("hash", String.valueOf(idx));
        long dur = o.optLong("timelen", 0);
        if (dur <= 0) dur = o.optLong("duration", 0);
        if (dur > 0 && dur < 10000) dur *= 1000L;
        String cover = o.optString("cover", "");
        if (cover.trim().isEmpty()) cover = o.optString("imgurl", "");
        cover = cover.replace("{size}", "400");
        Song s = makeSong("kg", keyId + ":" + hash + ":" + idx, title, artist, album, dur, cover);
        if (sourceName != null && !sourceName.isEmpty()) s.source = Wording.clean(sourceName);
        return s;
    }

    private static List<Song> kgPlaylistSongs(String id, String sourceName) {
        return kgPlaylistSongs(id, sourceName, null);
    }

    private static List<Song> kgPlaylistSongs(String id, String sourceName, ImportProgress progress) {
        if (id != null && id.startsWith("kgcode:")) {
            KgCodeInfo k = resolveKugouCode(id.substring("kgcode:".length()));
            if (k == null) return new ArrayList<>();
            if (k.type == 4) return kgCollectionSongs(id, k.collectionId, k.count, sourceName, progress);
            return kgSpecialSongs(id, k.specialId, sourceName, progress);
        }
        return kgSpecialSongs(id, id, sourceName, progress);
    }

    /** 普通歌单（specialid）分页拉取（每页 100 首）。 */
    private static List<Song> kgSpecialSongs(String keyId, String specialId, String sourceName, ImportProgress progress) {
        List<Song> out = new ArrayList<>();
        if (specialId == null || specialId.isEmpty()) return out;
        int total = 0;
        for (int page = 1; page <= 30; page++) {
            try {
                String url = "https://mobiles.kugou.com/api/v3/special/song?specialid=" + enc(specialId)
                        + "&page=" + page + "&pagesize=100&plat=0&version=8000";
                String body = OnlineApi.get(url, 8000, 15000, UA_MOBILE, "https://m.kugou.com/");
                JSONObject j = new JSONObject(extractJson(body));
                JSONObject d = j.optJSONObject("data");
                if (d != null) {
                    int c = d.optInt("total", d.optInt("count", 0));
                    if (c > total) total = c;
                }
                JSONArray arr = d == null ? null : d.optJSONArray("info");
                if (arr == null || arr.length() == 0) break;
                for (int i = 0; i < arr.length(); i++) {
                    Song s = kgSongFromJson(keyId, sourceName, arr.optJSONObject(i), (page - 1) * 100 + i);
                    if (s != null && !s.title.isEmpty()) out.add(s);
                }
                if (progress != null) progress.onProgress(out.size(), Math.max(total, out.size()));
                if (arr.length() < 100) break;
            } catch (Throwable e) {
                Log.w("FastMusic", "kg special page fail p=" + page, e);
                break;
            }
        }
        if (progress != null) progress.onProgress(out.size(), Math.max(total, out.size()));
        return out;
    }

    /** 用户歌单 / 收藏夹（global_collection_id）分页拉取（每页 100 首，最多 50 页）。 */
    private static List<Song> kgCollectionSongs(String keyId, String collectionId, int knownTotal, String sourceName, ImportProgress progress) {
        List<Song> out = new ArrayList<>();
        if (collectionId == null || collectionId.isEmpty()) return out;
        int total = Math.max(0, knownTotal);
        if (progress != null) progress.onProgress(0, total);
        String lastFp = "";
        for (int page = 1; page <= 50 && out.size() < 5000; page++) {
            try {
                String body = kgCollectionPage(collectionId, page, 100);
                JSONObject j = new JSONObject(extractJson(body));
                JSONObject d = j.optJSONObject("data");
                if (d != null && d.optInt("count", 0) > total) total = d.optInt("count", 0);
                JSONArray arr = d == null ? null : d.optJSONArray("info");
                if (arr == null || arr.length() == 0) break;
                String fp = arr.toString();
                if (fp.equals(lastFp)) break;
                lastFp = fp;
                for (int i = 0; i < arr.length(); i++) {
                    Song s = kgSongFromJson(keyId, sourceName, arr.optJSONObject(i), (page - 1) * 100 + i);
                    if (s != null && !s.title.isEmpty()) out.add(s);
                }
                if (progress != null) progress.onProgress(out.size(), Math.max(total, out.size()));
                if (arr.length() < 100) break;
                if (total > 0 && out.size() >= total) break;
                try {
                    Thread.sleep(120);
                } catch (Throwable ignored) {
                }
            } catch (Throwable e) {
                Log.w("FastMusic", "kg collection page fail p=" + page, e);
                break;
            }
        }
        if (progress != null) progress.onProgress(out.size(), Math.max(total, out.size()));
        return out;
    }

    private static List<Song> kwPlaylistSongs(String id, String sourceName) {
        List<Song> out = new ArrayList<>();
        try {
            String url = "https://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=" + enc(id) + "&pn=0&rn=100&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1";
            String body = OnlineApi.get(url, 8000, 15000, UA_PC, "http://www.kuwo.cn/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONArray arr = j.optJSONArray("musiclist");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                long dur = o.optLong("duration", 0);
                if (dur > 0 && dur < 10000) dur *= 1000L;
                String cover = o.optString("albumpic", o.optString("musicPic", ""));
                Song s = makeSong("kw", "pl:" + id + ":" + o.optString("id", String.valueOf(i)) + ":" + i, o.optString("name", ""),
                        o.optString("artist", ""), o.optString("album", ""), dur, cover);
                s.playCount = Math.max(0, o.optLong("score100", 0));
                if (sourceName != null && !sourceName.isEmpty()) s.source = Wording.clean(sourceName);
                if (!s.title.isEmpty()) out.add(s);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "kw playlist songs fail", e);
        }
        return out;
    }

    private static List<Song> mgPlaylistSongs(String id, String sourceName) {
        List<Song> out = new ArrayList<>();
        try {
            String url = "https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/song/v2.0?pageNo=1&pageSize=100&playlistId=" + enc(id);
            String body = OnlineApi.get(url, 8000, 15000, UA_MIGU, "https://m.music.migu.cn/");
            JSONObject j = new JSONObject(extractJson(body));
            JSONObject d = j.optJSONObject("data");
            JSONArray arr = d == null ? null : d.optJSONArray("songList");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String title = o.optString("songName", "");
                String artist = joinSingers(o.optJSONArray("singerList"), "name");
                if (artist.trim().isEmpty()) artist = o.optString("singer", "");
                String album = o.optString("album", "");
                long dur = o.optLong("duration", 0);
                if (dur > 10000000L) dur = dur / 1000L;
                String cover = o.optString("img1", o.optString("img2", ""));
                String cid = o.optString("copyrightId", String.valueOf(i));
                Song s = makeSong("mg", "pl:" + id + ":" + cid + ":" + i, title, artist, album, dur, cover);
                s.playCount = parseCountText(o.optString("playNumDesc", o.optString("playNum", "")));
                if (sourceName != null && !sourceName.isEmpty()) s.source = Wording.clean(sourceName);
                if (!s.title.isEmpty()) out.add(s);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "mg playlist songs fail", e);
        }
        return out;
    }

    // ==================== 8 家音乐分享链接识别 ====================

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s，,。；;\"'<>]+");

    static Ref parseLink(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return null;
        Matcher m = URL_PATTERN.matcher(trimmed);
        if (m.find()) {
            String url = m.group();
            Ref r = parseUrl(url);
            if (r != null) return r;
            // 短链尝试跟随一次重定向
            try {
                String resolved = resolveRedirect(url);
                if (resolved != null && !resolved.equals(url)) return parseUrl(resolved);
            } catch (Throwable ignored) {
            }
            return null;
        }
        // 第六十三轮：酷狗音乐分享的纯数字酷狗码（如 18239806，也兼容「酷狗码：18239806」）
        Matcher cm = Pattern.compile("^(?:酷狗(?:音乐)?(?:歌单)?码?[:：\\s]*)?(\\d{5,12})$").matcher(trimmed);
        if (cm.find()) {
            String digits = cm.group(1);
            if (digits != null && !digits.isEmpty()) {
                Ref r = new Ref();
                r.platform = "kg";
                r.id = "kgcode:" + digits;
                r.kgCode = true;
                return r;
            }
        }
        return null;
    }

    private static Ref parseUrl(String url) {
        if (url == null) return null;
        String lower = url.toLowerCase();
        String host = "";
        try {
            host = new URL(url).getHost();
            if (host == null) host = "";
        } catch (Throwable ignored) {
        }
        host = host.toLowerCase();
        String id = null;
        String platform = null;
        if (lower.contains("music.163.com") || host.endsWith("163.com") || host.contains("163cn.tv")) {
            platform = "wy";
            id = firstGroup(url, "[?&#](?:id|playlistId)=(\\d+)");
            if (id == null) id = firstGroup(url, "/playlist/(\\d+)");
        } else if (host.contains("kugou.com")) {
            platform = "kg";
            id = firstGroup(url, "/(?:single|plist/list|special)/(\\d+)");
            if (id == null) id = firstGroup(url, "[?&](?:specialid|special_id|id)=(\\d+)");
        } else if (host.contains("kuwo.cn")) {
            platform = "kw";
            id = firstGroup(url, "/playlist_detail/(\\d+)");
            if (id == null) id = firstGroup(url, "[?&](?:id|playlistId|pid)=(\\d+)");
        } else if (host.contains("migu.cn")) {
            platform = "mg";
            id = firstGroup(url, "/playlist/(\\d+)");
            if (id == null) id = firstGroup(url, "[?&](?:id|playlistId|columnId)=(\\d+)");
        } else if (host.contains("qq.com")) {
            platform = "tx";
            id = firstGroup(url, "[?&](?:id|disstid|playlistId)=(\\d+)");
            if (id == null) id = firstGroup(url, "/playlist/(\\d+)");
            if (id == null) id = firstGroup(url, "/playsquare/(\\d+)");
        } else if (host.contains("qishui.douyin.com") || host.contains("music.douyin.com")
                || host.contains("qishui.com") || host.contains("douyin.com")) {
            // 第三十二轮：小琪分享链接（含 qishui.douyin.com 短链跟随跳转后的 music.douyin.com/qishui/share/playlist）
            platform = "soda";
            id = firstGroup(url, "[?&](?:playlist_id|playlistId|id)=(\\d+)");
            if (id == null) id = firstGroup(url, "/playlist/(\\d+)");
            if (id == null) id = firstGroup(url, "/share/playlist/(\\d+)");
        }
        if (platform == null || id == null || id.isEmpty()) return null;
        Ref r = new Ref();
        r.platform = platform;
        r.id = id;
        return r;
    }

    private static String firstGroup(String s, String regex) {
        try {
            Matcher m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(s);
            if (m.find()) return m.group(1);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String resolveRedirect(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(true);
            // 汽水短链识别：Android 默认可能拒绝跨协议跳转，这里显式开启
            c.setRequestProperty("User-Agent", UA_PC);
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            int code = c.getResponseCode();
            String loc = c.getHeaderField("Location");
            if (loc != null && !loc.isEmpty() && code >= 300 && code < 400) {
                String next = new URL(new URL(url), loc).toString();
                if (!next.equals(url)) {
                    try { c.disconnect(); } catch (Throwable ignored) {}
                    c = null;
                    return resolveRedirect(next);
                }
            }
            return c.getURL().toString();
        } catch (Throwable e) {
            return null;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) {}
        }
    }

    // ==================== 小琪 / 小帆 ====================

    private static String sodaParams() {
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        sb.append("aid=386088&app_name=luna_pc&region=cn&geo_region=cn&os_region=cn&sim_region=");
        sb.append("&device_id=").append(now).append("&cdid=&iid=").append(now + 1);
        sb.append("&version_name=3.3.0&version_code=30030000&channel=official&build_mode=master");
        sb.append("&network_carrier=&ac=wifi&tz_name=Asia/Shanghai&resolution=");
        sb.append("&device_platform=windows&device_type=Windows&os_version=Windows%2011&fp=").append(now);
        return sb.toString();
    }

    private static String sodaGet(String url) throws Exception {
        return OnlineApi.getWithHeaders(url, 8000, 14000, SODA_UA, "https://www.qishui.com/",
                "x-luna-background-type", "foreground", "x-luna-is-background-req", "0", "x-luna-is-local-user", "1");
    }

    private static String sodaPost(String url, String json) throws Exception {
        return OnlineApi.postJsonWithHeaders(url, json, 8000, 14000, SODA_UA, "https://www.qishui.com/",
                "x-luna-background-type", "foreground", "x-luna-is-background-req", "0", "x-luna-is-local-user", "1");
    }

    private static String sodaImage(JSONObject img) {
        if (img == null) return "";
        String uri = img.optString("uri", "");
        String tpl = img.optString("template_prefix", "");
        JSONArray urls = img.optJSONArray("urls");
        String base = urls != null && urls.length() > 0 ? urls.optString(0, "") : "";
        if (!uri.isEmpty() && !tpl.isEmpty()) {
            return "https://p3-luna.douyinpic.com/img/" + uri + "~" + tpl + "-resize:960:960.png";
        }
        if (!uri.isEmpty() && !base.contains(uri)) base = base + uri;
        return base;
    }

    private static List<Song> sodaBoard(String id, String source, int limit) {
        List<Song> out = new ArrayList<>();
        try {
            int lim = Math.max(1, Math.min(500, limit));
            String body = sodaGet("https://api.qishui.com/luna/pc/charts/" + enc(id) + "?" + sodaParams());
            JSONObject j = new JSONObject(extractJson(body));
            JSONObject chart = j.optJSONObject("chart");
            JSONArray ranks = chart == null ? null : chart.optJSONArray("track_ranks");
            if (ranks == null) return out;
            for (int i = 0; i < ranks.length() && out.size() < lim; i++) {
                JSONObject it = ranks.optJSONObject(i);
                JSONObject track = it == null ? null : it.optJSONObject("track");
                if (track == null) continue;
                Song s = sodaTrack(track, "soda", "chart:" + id + ":" + track.optString("id", String.valueOf(i)), source);
                if (s != null && !s.title.isEmpty()) out.add(s);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "soda board fail " + id, e);
        }
        return out;
    }

    private static Song sodaTrack(JSONObject track, String platform, String keyId, String sourceName) {
        if (track == null) return null;
        String title = track.optString("name", "");
        String artist = joinSingers(track.optJSONArray("artists"), "name");
        JSONObject album = track.optJSONObject("album");
        String albumName = album == null ? "" : album.optString("name", "");
        String cover = album == null ? "" : sodaImage(album.optJSONObject("url_cover"));
        long dur = track.optLong("duration", 0);
        if (dur > 0 && dur < 1000) dur *= 1000L;
        Song s = makeSong(platform, keyId, title, artist, albumName, dur, cover);
        s.source = sourceName == null ? "" : Wording.clean(sourceName);
        return s;
    }

    private static List<Pl> sodaPlaylists(int channel, String platform) {
        List<Pl> out = new ArrayList<>();
        try {
            String payload = "{\"block_type\":\"discover_playlist_mix\",\"feed_discover_extra\":{},\"latest_douyin_liked_playlist_show_ts\":0,\"sub_channel_id\":" + channel + "}";
            String body = sodaPost("https://api.qishui.com/luna/pc/discover/mix?" + sodaParams(), payload);
            JSONObject j = new JSONObject(extractJson(body));
            JSONArray blocks = j.optJSONArray("inner_block");
            if (blocks == null) return out;
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < blocks.length() && out.size() < 30; i++) {
                JSONObject block = blocks.optJSONObject(i);
                JSONArray res = block == null ? null : block.optJSONArray("resources");
                if (res == null) continue;
                for (int k = 0; k < res.length() && out.size() < 30; k++) {
                    JSONObject r = res.optJSONObject(k);
                    String type = r == null ? "" : r.optString("type", "");
                    if (!type.isEmpty() && !"playlist".equals(type)) continue;
                    JSONObject ent = r == null ? null : r.optJSONObject("entity");
                    JSONObject pl = ent == null ? null : ent.optJSONObject("playlist");
                    if (pl == null) continue;
                    String id = pl.optString("id", "");
                    if (id.isEmpty() || seen.contains(id)) continue;
                    seen.add(id);
                    Pl p = new Pl();
                    p.platform = platform;
                    p.id = id;
                    p.name = pl.optString("title", pl.optString("public_title", ""));
                    JSONObject owner = pl.optJSONObject("owner");
                    p.author = owner == null ? "" : owner.optString("nickname", "");
                    p.cover = https(sodaImage(pl.optJSONObject("url_cover")));
                    p.count = pl.optInt("count_tracks", 0);
                    long pc = pl.optLong("play_count", 0);
                    p.playCount = pc > 10000 ? (pc / 10000) + "万" : (pc > 0 ? String.valueOf(pc) : "");
                    if (!p.id.isEmpty() && !p.name.isEmpty()) out.add(p);
                }
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "soda playlists fail", e);
        }
        return out;
    }

    private static List<Song> sodaPlaylistSongs(String id, String sourceName) {
        List<Song> out = new ArrayList<>();
        try {
            String url = "https://api.qishui.com/luna/pc/playlist/detail?" + sodaParams()
                    + "&playlist_id=" + enc(id) + "&cursor=0&count=100";
            String body = sodaGet(url);
            JSONObject j = new JSONObject(extractJson(body));
            JSONArray arr = j.optJSONArray("media_resources");
            if (arr == null) return out;
            for (int i = 0; i < arr.length() && out.size() < 100; i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                String type = item.optString("type", "");
                if (!type.isEmpty() && !"track".equals(type)) continue;
                JSONObject ent = item.optJSONObject("entity");
                JSONObject wrap = ent == null ? null : ent.optJSONObject("track_wrapper");
                JSONObject track = wrap == null ? null : wrap.optJSONObject("track");
                if (track == null) continue;
                Song s = sodaTrack(track, "soda", "pl:" + id + ":" + track.optString("id", String.valueOf(i)), sourceName);
                if (s != null && !s.title.isEmpty()) out.add(s);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "soda playlist songs fail " + id, e);
        }
        return out;
    }

    private static Pl sodaPlaylistInfo(String id) {
        Pl p = new Pl();
        p.platform = "soda";
        p.id = id;
        p.name = "";
        p.author = "";
        p.cover = "";
        try {
            String url = "https://api.qishui.com/luna/pc/playlist/detail?" + sodaParams()
                    + "&playlist_id=" + enc(id) + "&cursor=0&count=1";
            JSONObject j = new JSONObject(extractJson(sodaGet(url)));
            JSONObject pl = j.optJSONObject("playlist");
            if (pl != null) {
                p.name = pl.optString("title", "");
                JSONObject owner = pl.optJSONObject("owner");
                p.author = owner == null ? "" : owner.optString("nickname", "");
                p.cover = https(sodaImage(pl.optJSONObject("url_cover")));
                p.count = pl.optInt("count_tracks", 0);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "soda playlist info fail", e);
        }
        return p;
    }

    /** 小蜜：歌单/榜单复用 tx 数据并标注代号。 */
    private static List<Pl> miPlaylists(int page) {
        List<Pl> out = new ArrayList<>();
        try {
            List<Pl> src = txPlaylists(page);
            for (int i = 0; i < src.size(); i++) {
                Pl p = src.get(i);
                Pl n = new Pl();
                n.platform = "mi";
                n.id = p.id;
                n.name = p.name;
                n.author = p.author == null || p.author.isEmpty() ? "小蜜" : p.author;
                n.cover = p.cover;
                n.count = p.count;
                n.playCount = p.playCount;
                out.add(n);
            }
        } catch (Throwable e) {
            Log.w("FastMusic", "mi playlists fail", e);
        }
        return out;
    }
}