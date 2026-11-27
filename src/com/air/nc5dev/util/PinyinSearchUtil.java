package com.air.nc5dev.util;

import net.sourceforge.pinyin4j.PinyinHelper;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 中文转拼音的搜索辅助工具：给文本扩展出全拼与首字母两种可检索形式。
 * 依赖 libs 下的 pinyin4j。转换结果带缓存，避免过滤时对每个单元格重复计算。
 * Extend Chinese text with full-pinyin and initial-letter forms for search, backed by pinyin4j
 * with a small cache so filtering does not reconvert every cell on each keystroke.
 */
public final class PinyinSearchUtil {
    private PinyinSearchUtil() {
    }

    /**
     * 全拼与首字母的分隔前缀，附加在原文本后面，避免影响原中文匹配。
     */
    private static final String FULL_PREFIX = " pyf ";
    private static final String INITIAL_PREFIX = " pyi ";

    /**
     * 转换结果缓存，key 为原文本，value 为扩展后的可检索串。
     */
    private static final java.util.Map<String, String> CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int MAX_CACHE = 4000;

    /**
     * 返回「原文本 + 全拼 + 首字母」的可检索串。
     * 若文本不含中文则原样返回；空值返回空串。
     * Returns "text + full pinyin + initials" as one searchable string.
     */
    public static String searchable(String text) {
        if (text == null || text.isEmpty()) return "";
        String cached = CACHE.get(text);
        if (cached != null) return cached;
        String extended = extend(text);
        if (CACHE.size() >= MAX_CACHE) CACHE.clear();
        CACHE.put(text, extended);
        return extended;
    }

    /**
     * 只取拼音检索部分（全拼 + 首字母），用于判断输入是否为拼音查询。
     */
    public static String pinyinForms(String text) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder full = new StringBuilder();
        StringBuilder initial = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            String[] pys = PinyinHelper.toHanyuPinyinStringArray(c);
            if (pys == null || pys.length == 0) {
                if (Character.isLetterOrDigit(c)) {
                    full.append(Character.toLowerCase(c));
                    initial.append(Character.toLowerCase(c));
                }
                continue;
            }
            // 多音字：把所有读音都写入，保证任一读音都能命中。
            // Polyphonic characters: include every reading so any of them can match.
            Set<String> used = new LinkedHashSet<>();
            for (String py : pys) {
                String base = py.replaceAll("[^a-zA-Z]", "").toLowerCase(Locale.ROOT);
                if (base.isEmpty()) continue;
                used.add(base);
            }
            for (String base : used) {
                if (full.length() > 0) full.append(' ');
                full.append(base);
                initial.append(base.charAt(0));
            }
        }
        return full.toString().trim() + " " + initial.toString().trim();
    }

    private static String extend(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        if (!containsChinese(text)) return lower;
        String forms = pinyinForms(text).trim();
        if (forms.isEmpty()) return lower;
        return lower + FULL_PREFIX + forms;
    }

    private static boolean containsChinese(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.getType(text.charAt(i)) == Character.OTHER_LETTER) return true;
        }
        return false;
    }
}
