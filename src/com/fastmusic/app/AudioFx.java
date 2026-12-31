package com.fastmusic.app;

import java.util.Locale;

/* JADX INFO: Access modifiers changed from: package-private */
/* loaded from: classes.dex */
public final class AudioFx {
    static final int CUSTOM = 41;
    static final float[] FREQS = {31.0f, 62.0f, 125.0f, 250.0f, 500.0f, 1000.0f, 2000.0f, 4000.0f, 8000.0f, 16000.0f};
    static final String[] FREQ_LABELS = {"31", "62", "125", "250", "500", "1K", "2K", "4K", "8K", "16K"};
    static final Preset[] PRESETS = {new Preset("Original Sound", "原声 · 关闭均衡", new float[]{0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f}, 0, 0, 0), new Preset("低音 Bass", "BASS · Monafly 低频增强", new float[]{6.0f, 5.5f, 4.5f, 2.5f, 0.0f, -0.5f, -1.0f, -1.0f, 0.0f, 1.0f}, 300, 0, 0), new Preset("清澈 Clear V2", "CLEAR V2 · Syaoran 通透解析", new float[]{-1.0f, 0.0f, 1.0f, 2.0f, 3.5f, 4.5f, 4.0f, 3.0f, 2.0f, 1.5f}, 0, 0, 0), new Preset("清澈悦耳", "CLEAR SWEET · Monafly 人声与高频", new float[]{-1.5f, -0.5f, 0.5f, 1.5f, 2.5f, 3.5f, 3.0f, 2.0f, 1.5f, 1.0f}, 0, 200, 0), new Preset("AKG K240 MKII", "Headphone.com · 专业监听曲线", new float[]{1.5f, 2.0f, 1.5f, 0.5f, -0.5f, -0.5f, 0.5f, 1.5f, 2.5f, 2.0f}, 0, 0, 0), new Preset("Apple AirPods", "oratory1990 · 半入耳修正", new float[]{2.0f, 1.5f, 0.5f, 0.0f, -0.5f, 0.5f, 1.0f, 2.0f, 2.5f, 2.0f}, 0, 0, 0), new Preset("Apple AirPods Max", "Crinical · GRAS 43AG-7", new float[]{1.5f, 2.0f, 1.0f, 0.5f, 0.0f, 0.5f, 1.5f, 1.5f, 1.5f, 1.0f}, 0, 0, 0), new Preset("Apple AirPods Pro", "Rtings · 主动降噪耳机", new float[]{2.5f, 2.0f, 1.0f, 0.5f, 0.0f, 0.5f, 1.0f, 2.0f, 2.5f, 1.5f}, 0, 0, 0), new Preset("Beats Pro", "Innerfidelity · 澎湃低频", new float[]{4.0f, 3.5f, 2.0f, 0.5f, -1.0f, -1.5f, -0.5f, 0.5f, 1.0f, 0.5f}, 80, 0, 0), new Preset("Bose QuietComfort 35 II", "Rtings · 温和耐听", new float[]{2.5f, 2.5f, 1.5f, 0.5f, 0.0f, -0.5f, 0.0f, 0.5f, 1.0f, 0.5f}, 0, 0, 0), new Preset("Google Pixel Buds 2", "Rtings · 均衡通勤", new float[]{3.0f, 2.5f, 1.5f, 0.0f, -0.5f, 0.5f, 1.5f, 2.0f, 2.0f, 1.5f}, 0, 0, 0), new Preset("HZSOUND Heart Mirror", "Satra Tarigan · 女毒清亮", new float[]{0.5f, 1.0f, 1.5f, 1.0f, 0.5f, 0.0f, 1.0f, 2.0f, 3.0f, 2.5f}, 0, 0, 0), new Preset("Moondrop Quarks", "Crinical · 入门水月", new float[]{3.0f, 2.5f, 1.5f, 0.0f, -0.5f, 0.5f, 1.5f, 2.0f, 1.5f, 1.0f}, 0, 0, 0), new Preset("Moondrop Spaceship", "Crinical · 清透高频", new float[]{1.5f, 1.5f, 1.0f, 0.5f, 0.5f, 0.5f, 1.5f, 2.5f, 3.0f, 2.0f}, 0, 0, 0), new Preset("Moondrop SSP", "Crinical · 均衡人声", new float[]{2.0f, 1.5f, 1.0f, 0.5f, 0.0f, 0.5f, 1.5f, 2.5f, 3.0f, 2.5f}, 0, 0, 0), new Preset("Moondrop SSR", "Crinical · 亮丽女声", new float[]{1.5f, 1.5f, 1.0f, 0.0f, 0.0f, 0.5f, 1.5f, 2.5f, 3.0f, 2.0f}, 0, 0, 0), new Preset("Moondrop Starfield", "Crinical · 温润耐听", new float[]{2.0f, 1.5f, 1.0f, 0.5f, 0.5f, 1.0f, 1.5f, 1.5f, 1.5f, 1.0f}, 0, 0, 0), new Preset("NiceHCK Vido", "Reference Audio Analyzer", new float[]{1.0f, 1.0f, 0.5f, 0.5f, 0.5f, 1.0f, 2.0f, 2.5f, 2.0f, 1.5f}, 0, 0, 0), new Preset("OnePlus Buds", "Rtings · 明亮饱满", new float[]{2.0f, 2.0f, 1.0f, 0.0f, 0.0f, 0.5f, 1.5f, 2.0f, 2.0f, 1.5f}, 0, 0, 0), new Preset("OnePlus Buds Z", "Rtings · 活力低音", new float[]{3.0f, 2.5f, 1.5f, 0.5f, 0.0f, 0.5f, 1.0f, 2.0f, 2.5f, 1.5f}, 0, 0, 0), new Preset("OPPO Enco X", "oratory1990 · 旗舰圈铁", new float[]{1.5f, 1.5f, 1.0f, 0.5f, 0.5f, 0.5f, 1.0f, 1.5f, 2.0f, 1.5f}, 0, 0, 0), new Preset("OPPO Enco X2", "Monafly · 宽声场", new float[]{2.0f, 1.5f, 0.5f, 0.0f, 0.0f, 0.5f, 1.0f, 1.5f, 2.0f, 2.0f}, 0, 0, 0), new Preset("QCY T1C", "Reference Audio Analyzer", new float[]{2.5f, 2.0f, 1.0f, 0.0f, 0.0f, 0.5f, 1.5f, 2.0f, 2.5f, 1.5f}, 0, 0, 0), new Preset("QCY T5 Pro", "Reference Audio Analyzer", new float[]{3.0f, 2.0f, 1.0f, 0.0f, -0.5f, 0.5f, 1.5f, 2.5f, 2.5f, 1.0f}, 0, 0, 0), new Preset("Samsung EO-IG955 (AKG)", "Crinical · 经典配塞", new float[]{2.5f, 2.0f, 1.5f, 0.5f, -0.5f, 0.0f, 1.0f, 2.0f, 2.5f, 1.5f}, 0, 0, 0), new Preset("Samsung Galaxy Buds", "oratory1990 · 哈曼目标", new float[]{2.0f, 1.5f, 1.0f, 0.5f, 0.0f, 0.5f, 1.0f, 1.5f, 1.5f, 1.0f}, 0, 0, 0), new Preset("Samsung Galaxy Buds2", "Crinical · 均衡通透", new float[]{2.5f, 2.0f, 1.0f, 0.0f, 0.0f, 0.5f, 1.5f, 2.0f, 2.0f, 1.5f}, 0, 0, 0), new Preset("Samsung Galaxy Buds Live", "Rtings · 开阔自然", new float[]{2.0f, 1.5f, 0.5f, 0.0f, -0.5f, 0.5f, 1.5f, 2.0f, 2.5f, 1.5f}, 0, 0, 0), new Preset("Samsung Galaxy Buds Pro", "Crinical · 全能降噪", new float[]{2.5f, 2.0f, 1.0f, 0.0f, 0.0f, 0.5f, 1.0f, 2.0f, 2.0f, 1.5f}, 0, 0, 0), new Preset("Samsung Galaxy Buds+", "Rtings · 清亮人声", new float[]{2.0f, 1.5f, 0.5f, 0.0f, -0.5f, 0.0f, 1.0f, 2.0f, 2.5f, 2.0f}, 0, 0, 0), new Preset("Sennheiser IE 60", "Reference Audio Analyzer", new float[]{3.0f, 2.5f, 1.5f, 0.0f, -0.5f, 0.0f, 1.0f, 2.0f, 2.5f, 2.0f}, 0, 0, 0), new Preset("Simgot Audio EM2", "Reference Audio Analyzer", new float[]{2.0f, 1.5f, 1.0f, 0.5f, 0.5f, 1.0f, 1.5f, 2.0f, 1.5f, 1.0f}, 0, 0, 0), new Preset("Sony MDR-EX15LP", "Reference Audio Analyzer", new float[]{2.5f, 2.0f, 1.0f, 0.0f, -0.5f, 0.5f, 1.5f, 2.5f, 2.0f, 1.0f}, 0, 0, 0), new Preset("Sony WF-1000XM3", "Crinical · 降噪豆", new float[]{3.0f, 2.5f, 1.5f, 0.5f, 0.0f, 0.5f, 1.0f, 1.5f, 1.5f, 1.0f}, 0, 0, 0), new Preset("Sony WF-1000XM4", "Crinical · 新一代降噪豆", new float[]{2.5f, 2.5f, 1.5f, 0.5f, 0.0f, 0.5f, 1.5f, 2.0f, 2.0f, 1.5f}, 0, 0, 0), new Preset("Sony WH-1000XM3", "oratory1990 · 头戴降噪", new float[]{3.0f, 2.5f, 1.5f, 0.5f, -0.5f, 0.0f, 0.5f, 1.0f, 1.0f, 0.5f}, 0, 0, 0), new Preset("Sony WH-900N", "oratory1990 · 流行耐听", new float[]{2.5f, 2.0f, 1.0f, 0.5f, 0.0f, 0.5f, 1.0f, 1.5f, 1.5f, 1.0f}, 0, 0, 0), new Preset("Sony WH-H910N", "Rtings · 轻快低频", new float[]{3.0f, 2.5f, 1.5f, 0.5f, -0.5f, 0.0f, 0.5f, 1.0f, 1.5f, 1.0f}, 0, 0, 0), new Preset("TFZ Mylove 2", "Crinical · 人声贴耳", new float[]{2.0f, 1.5f, 1.0f, 0.5f, 0.0f, 0.5f, 1.5f, 2.0f, 2.5f, 2.0f}, 0, 0, 0), new Preset("VSonic GR07", "Crinical · 经典动圈", new float[]{2.0f, 1.5f, 0.5f, 0.0f, 0.5f, 0.5f, 1.0f, 2.0f, 2.5f, 2.0f}, 0, 0, 0), new Preset("Whizzer HE01", "Crinical · 暖声杂食", new float[]{1.5f, 1.5f, 1.0f, 0.5f, 0.5f, 1.0f, 1.5f, 2.0f, 2.0f, 1.5f}, 0, 0, 0), new Preset("自定义 Custom", "手动调节 10 段均衡器", new float[]{0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f}, 0, 0, 0)};

    /* loaded from: classes.dex */
    static final class Preset {
        final int bass;
        final float[] gains;
        final String name;
        final int reverb;
        final String sub;
        final int virtualizer;

        Preset(String str, String str2, float[] fArr, int i, int i2, int i3) {
            this.name = str;
            this.sub = str2;
            this.gains = fArr;
            this.bass = i;
            this.virtualizer = i2;
            this.reverb = i3;
        }
    }

    private AudioFx() {
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static int count() {
        return PRESETS.length;
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static float[] customGains(Prefs prefs) {
        String fxCustomGains;
        float[] fArr = new float[10];
        if (prefs != null && (fxCustomGains = prefs.fxCustomGains()) != null && !fxCustomGains.trim().isEmpty()) {
            String[] split = fxCustomGains.split(",");
            for (int i = 0; i < 10 && i < split.length; i++) {
                try {
                    fArr[i] = Math.max(-12.0f, Math.min(12.0f, Float.parseFloat(split[i].trim())));
                } catch (Throwable unused) {
                }
            }
        }
        return fArr;
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static String encodeGains(float[] fArr) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < 10) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(Locale.US, "%.1f", Float.valueOf((fArr == null || i >= fArr.length) ? 0.0f : fArr[i])));
            i++;
        }
        return sb.toString();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static float gainAt(float[] fArr, float f) {
        if (fArr == null || fArr.length == 0) {
            return 0.0f;
        }
        float[] fArr2 = FREQS;
        int i = 0;
        if (f <= fArr2[0]) {
            return fArr[0];
        }
        if (f >= fArr2[fArr2.length - 1]) {
            return fArr[Math.min(fArr.length - 1, fArr2.length - 1)];
        }
        while (true) {
            float[] fArr3 = FREQS;
            if (i >= fArr3.length - 1) {
                return fArr[fArr.length - 1];
            }
            int i2 = i + 1;
            if (f <= fArr3[i2]) {
                float log = (float) Math.log(f / fArr3[i]);
                float log2 = (float) Math.log(fArr3[i2] / fArr3[i]);
                float f2 = log2 > 0.0f ? log / log2 : 0.0f;
                float f3 = fArr[Math.min(i, fArr.length - 1)];
                return f3 + ((fArr[Math.min(i2, fArr.length - 1)] - f3) * f2);
            }
            i = i2;
        }
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static float[] gainsFor(Prefs prefs) {
        int fxPreset = prefs == null ? 0 : prefs.fxPreset();
        Preset[] presetArr = PRESETS;
        int max = Math.max(0, Math.min(presetArr.length - 1, fxPreset));
        return max == CUSTOM ? customGains(prefs) : (float[]) presetArr[max].gains.clone();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    public static String name(int i) {
        return PRESETS[Math.max(0, Math.min(PRESETS.length - 1, i))].name;
    }
}
