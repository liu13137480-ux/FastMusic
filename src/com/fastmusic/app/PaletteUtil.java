package com.fastmusic.app;

import android.graphics.Bitmap;
import android.graphics.Color;

import java.util.HashMap;
import java.util.Map;

/** 从封面提取主色/次色/深色底，用于播放页流光背景。 */
final class PaletteUtil {
    static final int[] DEFAULT = {0xFF4F6BFF, 0xFF8B4DFF, 0xFF10182E};

    private PaletteUtil() {
    }

    static int[] from(Bitmap src) {
        if (src == null) return DEFAULT.clone();
        try {
            Bitmap b = Bitmap.createScaledBitmap(src, 32, 32, false);
            int[] px = new int[32 * 32];
            b.getPixels(px, 0, 32, 0, 0, 32, 32);
            if (b != src) b.recycle();
            Map<Integer, double[]> buckets = new HashMap<>();
            for (int c : px) {
                int a = (c >>> 24) & 0xFF;
                if (a < 128) continue;
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, bl = c & 0xFF;
                int max = Math.max(r, Math.max(g, bl));
                int min = Math.min(r, Math.min(g, bl));
                if (max < 36 || min > 236) continue;
                float sat = max == 0 ? 0f : (max - min) / (float) max;
                double w = 0.25 + sat * 2.5;
                int key = ((r >> 5) << 6) | ((g >> 5) << 3) | (bl >> 5);
                double[] v = buckets.get(key);
                if (v == null) {
                    v = new double[4];
                    buckets.put(key, v);
                }
                v[0] += w;
                v[1] += r * w;
                v[2] += g * w;
                v[3] += bl * w;
            }
            if (buckets.isEmpty()) return DEFAULT.clone();
            java.util.List<double[]> list = new java.util.ArrayList<>(buckets.values());
            java.util.Collections.sort(list, new java.util.Comparator<double[]>() {
                @Override
                public int compare(double[] a, double[] b) {
                    return Double.compare(b[0], a[0]);
                }
            });
            int[] out = new int[3];
            int got = 0;
            for (double[] v : list) {
                int col = Color.rgb((int) (v[1] / v[0]), (int) (v[2] / v[0]), (int) (v[3] / v[0]));
                if (tooClose(col, out, got)) continue;
                out[got++] = boost(col, got == 1);
                if (got >= 2) break;
            }
            if (got == 0) return DEFAULT.clone();
            if (got == 1) out[1] = shiftHue(out[0], 36f);
            out[2] = Color.HSVToColor(new float[]{hueOf(out[0]), clampF(satOf(out[0]), 0.35f, 0.75f), 0.16f});
            return out;
        } catch (Throwable e) {
            return DEFAULT.clone();
        }
    }

    private static boolean tooClose(int col, int[] used, int n) {
        for (int i = 0; i < n; i++) {
            int dr = Color.red(col) - Color.red(used[i]);
            int dg = Color.green(col) - Color.green(used[i]);
            int db = Color.blue(col) - Color.blue(used[i]);
            if (dr * dr + dg * dg + db * db < 4200) return true;
        }
        return false;
    }

    private static int boost(int col, boolean primary) {
        float[] hsv = new float[3];
        Color.colorToHSV(col, hsv);
        hsv[1] = clampF(Math.max(hsv[1], 0.50f), 0f, 1f);
        hsv[2] = clampF(primary ? Math.max(hsv[2], 0.72f) : Math.max(hsv[2], 0.62f), 0f, 0.92f);
        return Color.HSVToColor(hsv);
    }

    private static float hueOf(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        return hsv[0];
    }

    private static float satOf(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        return hsv[1];
    }

    private static int shiftHue(int c, float deg) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[0] = (hsv[0] + deg) % 360f;
        return Color.HSVToColor(hsv);
    }

    private static float clampF(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}