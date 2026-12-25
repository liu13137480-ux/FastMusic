package com.fastmusic.app;

/**
 * 界面用词统一：清理旧版本保存下来的平台旧称，全部替换为中性的双字代号。
 * 旧称用 Unicode 转义保存，不再在代码中直接出现旧名称。
 */
final class Wording {
    private static final String[] OLD = {
            "QQ\u97f3\u4e50", "QQMusic", "QQ\u7535\u5f71\u97f3\u4e50",
            "\u9177\u72d7\u97f3\u4e50", "\u9177\u6211\u97f3\u4e50", "\u7f51\u6613\u4e91\u97f3\u4e50",
            "\u54aa\u5495\u97f3\u4e50", "\u6c7d\u6c34\u97f3\u4e50", "\u756a\u8304\u97f3\u4e50",
            "\u5c0f\u7c73\u97f3\u4e50",
            "\u9177\u72d7", "\u9177\u6211", "\u7f51\u6613\u4e91", "\u54aa\u5495", "\u6c7d\u6c34",
            "\u756a\u8304", "\u5c0f\u7c73", "\u6296\u97f3\u70ed\u6b4c\u699c", "\u6296\u97f3\u699c",
            "\u817e\u8baf\u97f3\u4e50\u4eba\u539f\u521b\u699c", "\u6296\u5feb\u699c",
            "\u6296\u97f3", "\u817e\u8baf", "\u7f51\u6613", "QQ", "qq"
    };
    private static final String[] NEW = {
            "\u5c0f\u6263", "\u5c0f\u6263", "\u5c0f\u6263",
            "\u5c0f\u94a9", "\u5c0f\u5e93", "\u5c0f\u6c84",
            "\u5c0f\u8ff7", "\u5c0f\u742a", "\u5c0f\u5e06",
            "\u5c0f\u871c",
            "\u5c0f\u94a9", "\u5c0f\u5e93", "\u5c0f\u6c84", "\u5c0f\u8ff7", "\u5c0f\u742a",
            "\u5c0f\u5e06", "\u5c0f\u871c", "\u77ed\u89c6\u9891\u70ed\u6b4c\u699c", "\u77ed\u89c6\u9891\u699c",
            "\u97f3\u4e50\u4eba\u539f\u521b\u699c", "\u77ed\u89c6\u9891\u699c",
            "\u77ed\u89c6\u9891", "\u5c0f\u6263", "\u5c0f\u6c84", "\u5c0f\u6263", "\u5c0f\u6263"
    };

    private Wording() {
    }

    static String clean(String s) {
        if (s == null || s.isEmpty()) return s;
        String out = s;
        for (int i = 0; i < OLD.length; i++) {
            if (out.contains(OLD[i])) out = out.replace(OLD[i], NEW[i]);
        }
        return out;
    }
}