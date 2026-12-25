package com.fastmusic.app;

/** 拼音首字母（仅 API 29+ 有 android.icu，低版本由调用方降级为 #）。单独成类避免低版本加载。 */
final class Pinyin {
    private static android.icu.text.Transliterator TL;
    private static boolean tried;

    private Pinyin() {
    }

    static String initial(String t) {
        if (!tried) {
            tried = true;
            TL = android.icu.text.Transliterator.getInstance("Han-Latin");
        }
        if (TL == null) return null;
        String head = t.substring(0, Math.min(t.length(), 3));
        String py = TL.transliterate(head);
        for (int i = 0; i < py.length(); i++) {
            char ch = Character.toUpperCase(py.charAt(i));
            if (ch >= 'A' && ch <= 'Z') return String.valueOf(ch);
        }
        return null;
    }
}