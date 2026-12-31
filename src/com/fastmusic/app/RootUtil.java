package com.fastmusic.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Root 辅助工具：检测授权、列出受限目录（如 /sdcard/Android/data/<pkg>、/data/data/<pkg>）、
 * 读取受限文件（复制到应用缓存 / 读取文件头 / 整文件字节）。
 * 兼容多种 su 实现：`su -c cmd`（Magisk / SuperSU）、`su 0 sh -c cmd` / `su root sh -c cmd`（AOSP / 模拟器常见）。
 * 所有可能触发 su 授权弹窗的方法都必须在后台线程调用。
 */
final class RootUtil {
    private static volatile int state = 0; // 0 未知，1 已授权，-1 未授权
    private static volatile int style = 0; // 1: su -c ；2: su 0 sh -c ；3: su root sh -c
    private static volatile String suBin = "su";
    private static volatile String diag = "";
    private static final Object LOCK = new Object();
    private static final String[] SU_BINS = {"su", "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/data/adb/magisk/su"};
    private static final String[] STYLE_NAMES = {"", "su -c", "su 0 sh -c", "su root sh -c"};

    private RootUtil() {
    }

    static boolean isKnown() {
        return state != 0;
    }

    static boolean cachedRoot() {
        return state == 1;
    }

    /** 最近一次 Root 检测的简述（用于权限页/失败提示排查）。 */
    static String diag() {
        return diag;
    }

    static void reset() {
        state = 0;
    }

    private static Process startSu(String cmd, int styleIdx, String bin, boolean mergeErr) throws IOException {
        ProcessBuilder pb;
        if (styleIdx == 2) pb = new ProcessBuilder(new String[]{bin, "0", "sh", "-c", cmd});
        else if (styleIdx == 3) pb = new ProcessBuilder(new String[]{bin, "root", "sh", "-c", cmd});
        else pb = new ProcessBuilder(new String[]{bin, "-c", cmd});
        if (mergeErr) pb.redirectErrorStream(true);
        return pb.start();
    }

    /** 同步检测是否具备 Root（依次尝试多种 su 调用方式，每种最多等 6 秒）。必须在后台线程调用。 */
    static boolean check() {
        synchronized (LOCK) {
            StringBuilder tried = new StringBuilder();
            for (int st = 1; st <= 3; st++) {
                for (String bin : SU_BINS) {
                    Process p = null;
                    try {
                        p = startSu("id", st, bin, true);
                        String out = readText(p.getInputStream(), 512);
                        boolean finished = p.waitFor(6, TimeUnit.SECONDS);
                        if (!finished) {
                            try {
                                p.destroy();
                            } catch (Throwable ignored) {
                            }
                            tried.append(STYLE_NAMES[st]).append('@').append(bin).append(":超时; ");
                            continue;
                        }
                        int code = p.exitValue();
                        String low = out == null ? "" : out.toLowerCase(Locale.US);
                        if (code == 0 && low.contains("uid=0")) {
                            style = st;
                            suBin = bin;
                            state = 1;
                            diag = STYLE_NAMES[st] + "（" + bin + "）";
                            detectNsWrap();
                            return true;
                        }
                        if (bin.equals("su")) tried.append(STYLE_NAMES[st]).append(":exit=").append(code).append("; ");
                    } catch (Throwable e) {
                        // 该二进制不存在或无 su，尝试下一种
                    } finally {
                        if (p != null) {
                            try {
                                p.destroy();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
            }
            state = -1;
            diag = tried.length() == 0 ? "未找到可用的 su（设备未 Root 或超级用户管理未授权）" : tried.toString();
            return false;
        }
    }

    static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static String readText(InputStream in, int max) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while (bo.size() < max && (n = in.read(buf, 0, Math.min(buf.length, max - bo.size()))) > 0) {
                bo.write(buf, 0, n);
            }
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 部分模拟器/分身环境（如 MuMu 12）会把应用进程里的 /data/data 换成只含自己目录的 tmpfs，
     * 此时 su 也在该命名空间里，看不到其它 App 的 /data/data。
     * 检测到后把命令切到全局挂载命名空间执行：优先 Magisk `su -mm -c`，否则 `nsenter -t 1 -m`。
     */
    private static volatile String nsWrap = ""; // "" / "summ" / "nsenter"

    private static String wrapNs(String cmd) {
        if ("summ".equals(nsWrap)) return "su -mm -c " + quote(cmd);
        if ("nsenter".equals(nsWrap)) return "nsenter -t 1 -m sh -c " + quote(cmd);
        return cmd;
    }

    private static int countLines(String s) {
        if (s == null) return -1;
        String t = s.trim();
        if (t.isEmpty()) return 0;
        try {
            String first = t.split("\\s+")[0];
            return Integer.parseInt(first);
        } catch (Throwable e) {
            return -1;
        }
    }

    private static void detectNsWrap() {
        nsWrap = "";
        try {
            String mt = execRaw("mount | grep ' /data/data '");
            if (mt == null || !mt.contains("tmpfs")) return;
            int inApp = countLines(execRaw("ls /data/data | wc -l"));
            if (inApp < 0 || inApp > 40) return;
            int viaSumm = countLines(execRaw("su -mm -c " + quote("ls /data/data | wc -l")));
            if (viaSumm > inApp) {
                nsWrap = "summ";
                return;
            }
            int viaNs = countLines(execRaw("nsenter -t 1 -m sh -c " + quote("ls /data/data | wc -l")));
            if (viaNs > inApp) nsWrap = "nsenter";
        } catch (Throwable ignored) {
        }
    }

    /** 执行 su 命令（自动处理 /data/data 沙箱命名空间），返回标准输出文本（失败返回 null）。必须在后台线程调用。 */
    static String exec(String cmd) {
        return execRaw(wrapNs(cmd));
    }

    /** 原样在当前命名空间执行 su 命令。 */
    private static String execRaw(String cmd) {
        Process p = null;
        try {
            p = startSu(cmd, style == 0 ? 1 : style, suBin, true);
            String out = readText(p.getInputStream(), 1 << 20);
            boolean finished = p.waitFor(15, TimeUnit.SECONDS);
            if (!finished) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
                return null;
            }
            if (p.exitValue() != 0) return null;
            return out == null ? "" : out;
        } catch (Throwable e) {
            return null;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** Android/data、Android/obb 以及 /data/data、/data/user、/data_mirror 下的路径：普通应用读不到，必须走 Root。 */
    static boolean isRestricted(String absPath) {
        return restrictedPath(absPath);
    }

    private static boolean restrictedPath(String absPath) {
        return absPath != null && (absPath.contains("/Android/data") || absPath.contains("/Android/obb")
                || absPath.startsWith("/data/data/") || absPath.startsWith("/data/user/") || absPath.startsWith("/data_mirror/"));
    }

    /** 该路径是否为目录（受限路径自动走 root 判断）。 */
    static boolean isDirectory(String absPath) {
        try {
            if (new File(absPath).isDirectory()) return true;
        } catch (Throwable ignored) {
        }
        if (!cachedRoot()) return false;
        String out = exec("test -d " + quote(absPath) + " && echo 1");
        if (out != null && out.trim().startsWith("1")) return true;
        // root 命名空间下 /sdcard 可能指向 /storage/self/primary 无法解析，换成 /storage/emulated/0 再试
        if (absPath.startsWith("/sdcard/")) {
            String alt = "/storage/emulated/0/" + absPath.substring("/sdcard/".length());
            out = exec("test -d " + quote(alt) + " && echo 1");
            return out != null && out.trim().startsWith("1");
        }
        return false;
    }

    /** 是否存在（受限路径自动走 root 判断）。 */
    static boolean exists(String absPath) {
        try {
            if (new File(absPath).exists()) return true;
        } catch (Throwable ignored) {
        }
        if (!cachedRoot()) return false;
        String out = exec("test -e " + quote(absPath) + " && echo 1");
        return out != null && out.trim().startsWith("1");
    }

    /**
     * 列出目录下的所有子目录（返回完整绝对路径列表）；目录不可读时返回 null。
     * Android/data 等受限目录强制走 root 列表（系统 FUSE 可能对普通接口返回空列表而不是报错）。
     */
    static List<String> listDirs(String absPath) {
        List<String> out = new ArrayList<>();
        boolean listed = false;
        if (!restrictedPath(absPath)) {
            try {
                File d = new File(absPath);
                File[] fs = d.listFiles();
                if (fs != null) {
                    listed = true;
                    for (File f : fs) {
                        try {
                            if (f.isDirectory()) out.add(f.getAbsolutePath());
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (listed && (!out.isEmpty() || !cachedRoot())) return out;
        if (!cachedRoot()) return listed ? out : null;
        String q = quote(absPath);
        String res = exec("ls -1p " + q + " 2>/dev/null");
        if (res == null && absPath.startsWith("/sdcard/")) {
            // root 命名空间下 /sdcard 可能无法解析，换 /storage/emulated/0
            String alt = "/storage/emulated/0/" + absPath.substring("/sdcard/".length());
            res = exec("ls -1p " + quote(alt) + " 2>/dev/null");
        }
        if (res == null) return listed ? out : null;
        String base = absPath.endsWith("/") ? absPath : absPath + "/";
        for (String ln : res.split("\n")) {
            ln = ln.trim();
            if (ln.isEmpty() || ln.equals(".") || ln.equals("..")) continue;
            if (ln.endsWith("/")) out.add(base + ln.substring(0, ln.length() - 1));
        }
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** 列出目录下所有普通文件（完整路径）；优先原生读取，受限目录走 root ls。返回 null 表示目录不可读。 */
    static List<File> listFiles(String absPath) {
        List<File> out = new ArrayList<>();
        boolean listed = false;
        if (!restrictedPath(absPath)) {
            try {
                File d = new File(absPath);
                File[] fs = d.listFiles();
                if (fs != null) {
                    listed = true;
                    for (File f : fs) {
                        try {
                            if (f.isFile()) out.add(f);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (listed && (!out.isEmpty() || !cachedRoot())) return out;
        if (!cachedRoot()) return listed ? out : null;
        String res = exec("ls -1p " + quote(absPath) + " 2>/dev/null");
        if (res == null && absPath.startsWith("/sdcard/")) {
            String alt = "/storage/emulated/0/" + absPath.substring("/sdcard/".length());
            res = exec("ls -1p " + quote(alt) + " 2>/dev/null");
        }
        if (res == null) return listed ? out : null;
        String base = absPath.endsWith("/") ? absPath : absPath + "/";
        for (String ln : res.split("\n")) {
            ln = ln.trim();
            if (ln.isEmpty() || ln.equals(".") || ln.equals("..") || ln.endsWith("/")) continue;
            out.add(new File(base + ln));
        }
        Collections.sort(out, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        return out;
    }

    /** 文件大小（字节）；Android/data 等受限目录普通接口返回 0，自动改用 Root stat 读取。失败返回 0。 */
    static long length(File f) {
        if (f == null) return 0;
        long n = 0;
        try {
            n = f.length();
        } catch (Throwable ignored) {
        }
        if (n > 0) return n;
        if (!cachedRoot()) return n > 0 ? n : 0;
        String p = f.getAbsolutePath();
        String out = exec("stat -c %s " + quote(p) + " 2>/dev/null");
        long r = parseSize(out);
        if (r <= 0 && p.startsWith("/sdcard/")) {
            String alt = "/storage/emulated/0/" + p.substring("/sdcard/".length());
            r = parseSize(exec("stat -c %s " + quote(alt) + " 2>/dev/null"));
        }
        return r > 0 ? r : n;
    }

    private static long parseSize(String s) {
        if (s == null) return 0;
        s = s.trim();
        if (s.isEmpty()) return 0;
        try {
            // 部分 toybox 的 stat 可能返回多行，取第一行数字
            int nl = s.indexOf('\n');
            if (nl > 0) s = s.substring(0, nl).trim();
            return Long.parseLong(s);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 读取文件开头 n 字节（含受限文件）；失败返回 null。 */
    static byte[] readHead(File f, int n) {
        if (!restrictedPath(f.getAbsolutePath())) {
            try {
                if (f.canRead() && f.length() >= 0) {
                    InputStream in = new FileInputStream(f);
                    try {
                        byte[] b = new byte[n];
                        int done = 0;
                        while (done < n) {
                            int r = in.read(b, done, n - done);
                            if (r <= 0) break;
                            done += r;
                        }
                        if (done > 0) return done == n ? b : java.util.Arrays.copyOf(b, done);
                    } finally {
                        try {
                            in.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (!cachedRoot()) return null;
        Process p = null;
        try {
            p = startSu(wrapNs("head -c " + n + " " + quote(f.getAbsolutePath())), style == 0 ? 1 : style, suBin, false);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[256];
            int r;
            InputStream in = p.getInputStream();
            while (bo.size() < n && (r = in.read(buf, 0, Math.min(buf.length, n - bo.size()))) > 0) bo.write(buf, 0, r);
            boolean finished = p.waitFor(15, TimeUnit.SECONDS);
            if (!finished) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
                return null;
            }
            return bo.size() > 0 ? bo.toByteArray() : null;
        } catch (Throwable e) {
            return null;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 把文件完整读入内存（含受限文件，最多 maxBytes）；失败返回 null。 */
    static byte[] readAll(File f, int maxBytes) {
        if (!restrictedPath(f.getAbsolutePath())) {
            try {
                if (f.canRead() && f.length() >= 0 && f.length() <= maxBytes) {
                    byte[] b = new byte[(int) f.length()];
                    InputStream in = new FileInputStream(f);
                    try {
                        int done = 0;
                        while (done < b.length) {
                            int r = in.read(b, done, b.length - done);
                            if (r <= 0) break;
                            done += r;
                        }
                        return done == b.length ? b : java.util.Arrays.copyOf(b, done);
                    } finally {
                        try {
                            in.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (!cachedRoot()) return null;
        Process p = null;
        try {
            p = startSu(wrapNs("cat " + quote(f.getAbsolutePath())), style == 0 ? 1 : style, suBin, false);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            InputStream in = p.getInputStream();
            byte[] buf = new byte[1 << 16];
            int r;
            while (bo.size() < maxBytes && (r = in.read(buf, 0, Math.min(buf.length, maxBytes - bo.size()))) > 0) {
                bo.write(buf, 0, r);
            }
            boolean finished = p.waitFor(60, TimeUnit.SECONDS);
            if (!finished) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
                return null;
            }
            if (p.exitValue() != 0 && bo.size() == 0) return null;
            return bo.toByteArray();
        } catch (Throwable e) {
            return null;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 把受限文件复制到应用可读的目标文件（dst 放在应用缓存目录）；成功返回 true。 */
    static boolean copyTo(File src, File dst) {
        if (!restrictedPath(src.getAbsolutePath())) {
            try {
                if (src.canRead()) {
                    InputStream in = new FileInputStream(src);
                    try {
                        OutputStream out = new FileOutputStream(dst);
                        try {
                            byte[] buf = new byte[1 << 16];
                            int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                            out.flush();
                        } finally {
                            try {
                                out.close();
                            } catch (Throwable ignored) {
                            }
                        }
                    } finally {
                        try {
                            in.close();
                        } catch (Throwable ignored) {
                        }
                    }
                    return dst.exists() && dst.length() > 0;
                }
            } catch (Throwable ignored) {
            }
        }
        if (!cachedRoot()) return false;
        Process p = null;
        try {
            p = startSu(wrapNs("cat " + quote(src.getAbsolutePath())), style == 0 ? 1 : style, suBin, false);
            InputStream in = p.getInputStream();
            OutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
            } finally {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            boolean finished = p.waitFor(300, TimeUnit.SECONDS);
            if (!finished) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
                return false;
            }
            if (p.exitValue() != 0) return false;
            return dst.exists() && dst.length() > 0;
        } catch (Throwable e) {
            return false;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}