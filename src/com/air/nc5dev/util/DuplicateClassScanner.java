package com.air.nc5dev.util;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 全限定名重复类扫描。
 *
 * <p>扫描 Java 源码里的 package + 顶层类型声明，按「包名.类名」分组，找出出现 ≥2 次的类。
 * 判定规则沿用之前的扫描脚本：排除路径段精确为 runme / test 的目录，但 test_source 纳入；
 * 只统计真正的源码树（位于 src 路径段下），避免把 out/bin/classes 编译产物算进来。</p>
 */
public final class DuplicateClassScanner {
    private DuplicateClassScanner() {
    }

    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern TYPE = Pattern.compile(
            "^\\s*public\\s+(?:abstract\\s+|final\\s+|static\\s+)*"
                    + "(class|interface|enum|record|@interface)\\s+([A-Za-z_$][\\w$]*)",
            Pattern.MULTILINE);

    /** 一个重复类条目。 */
    public static final class Occurrence {
        public final String path;
        public final int lines;
        public final String kind;
        public final String md5;
        public final boolean inSrc;

        public Occurrence(String path, int lines, String kind, String md5, boolean inSrc) {
            this.path = path;
            this.lines = lines;
            this.kind = kind;
            this.md5 = md5;
            this.inSrc = inSrc;
        }
    }

    /** 扫描结果统计。 */
    public static final class Result {
        public int totalJava;
        public int parseFail;
        public final Map<String, List<Occurrence>> duplicates = new LinkedHashMap<>();
    }

    /** 是否位于真正的源码树（路径含 src 段）。 */
    private static boolean inSrcTree(String path) {
        String p = path.replace('/', File.separatorChar).toLowerCase(Locale.ROOT);
        return p.contains(File.separator + "src" + File.separator);
    }

    /** 路径段精确等于 runme / test 的目录要排除；test_source 不排除。 */
    private static boolean excluded(String path) {
        for (String seg : path.replace('\\', '/').split("/")) {
            String s = seg.toLowerCase(Locale.ROOT);
            if ("runme".equals(s) || "test".equals(s)) return true;
        }
        return false;
    }

    /**
     * 内置排除规则叠加用户自定义排除文件夹。rel / abs 均为小写、'/' 分隔、无首尾斜杠。
     * 单段项按路径段精确匹配，多段项按路径前缀匹配；严禁用子串匹配，避免排除 test 误杀 test_source。
     */
    private static boolean excluded(String rel, String abs, Collection<String> excludeDirs) {
        if (excluded(rel)) return true;
        if (excludeDirs == null || excludeDirs.isEmpty()) return false;
        String[] relSegments = rel.split("/");
        String[] absSegments = abs.split("/");
        for (String exclude : excludeDirs) {
            if (exclude == null || exclude.isEmpty()) continue;
            if (!exclude.contains("/")) {
                for (String segment : relSegments) if (exclude.equals(segment)) return true;
                for (String segment : absSegments) if (exclude.equals(segment)) return true;
            } else if (rel.equals(exclude) || rel.startsWith(exclude + "/")
                    || abs.equals(exclude) || abs.startsWith(exclude + "/")) {
                return true;
            }
        }
        return false;
    }

    private static String md5(File file) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
            byte[] bytes = Files.readAllBytes(file.toPath());
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable e) {
            return "";
        }
    }

    /** 扫描单个根目录（兼容旧调用）。 */
    public static Result scan(File root, com.intellij.openapi.progress.ProgressIndicator indicator) {
        return scan(root, indicator, Collections.emptySet());
    }

    /** 扫描单个根目录，并叠加用户自定义的排除文件夹。 */
    public static Result scan(File root, com.intellij.openapi.progress.ProgressIndicator indicator,
                              Collection<String> excludeDirs) {
        Result result = new Result();
        if (root == null || !root.isDirectory()) return result;
        Map<String, List<Occurrence>> groups = new HashMap<>();
        try (Stream<Path> walk = Files.walk(root.toPath())) {
            List<Path> javaFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".java"))
                    .collect(java.util.stream.Collectors.toList());
            int idx = 0;
            for (Path path : javaFiles) {
                if (indicator != null) {
                    if (indicator.isCanceled()) break;
                    if (++idx % 50 == 0) indicator.setFraction((double) idx / javaFiles.size());
                    indicator.setText("(" + idx + "/" + javaFiles.size() + ") " + path.getFileName());
                }
                File file = path.toFile();
                String rel = root.toPath().relativize(path).toString().replace('\\', '/');
                String abs = path.toAbsolutePath().toString().replace('\\', '/');
                if (excluded(rel.toLowerCase(Locale.ROOT), abs.toLowerCase(Locale.ROOT), excludeDirs)) continue;
                result.totalJava++;
                String text;
                try {
                    text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
                } catch (Throwable e) {
                    result.parseFail++;
                    continue;
                }
                Matcher pm = PACKAGE.matcher(text);
                String pkg = pm.find() ? pm.group(1) : "";
                Matcher tm = TYPE.matcher(text);
                int lines = countLines(text);
                String hash = null;
                while (tm.find()) {
                    String kind = tm.group(1);
                    String name = tm.group(2);
                    String key = (pkg.isEmpty() ? name : pkg + "." + name);
                    if (hash == null) hash = md5(file);
                    Occurrence occ = new Occurrence(rel, lines, kind, hash, inSrcTree(rel));
                    groups.computeIfAbsent(key, k -> new ArrayList<>()).add(occ);
                }
            }
        } catch (Throwable ignored) {
        }
        for (Map.Entry<String, List<Occurrence>> e : groups.entrySet()) {
            if (e.getValue().size() >= 2) result.duplicates.put(e.getKey(), e.getValue());
        }
        return result;
    }

    private static int countLines(String text) {
        int n = 1;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') n++;
        return n;
    }

    /** 全部重复中「≥2 份都在 src 树」的真正源码重复。 */
    public static Map<String, List<Occurrence>> realSourceDuplicates(Result r) {
        Map<String, List<Occurrence>> out = new LinkedHashMap<>();
        for (Map.Entry<String, List<Occurrence>> e : r.duplicates.entrySet()) {
            long inSrc = e.getValue().stream().filter(o -> o.inSrc).count();
            if (inSrc >= 2) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    /** 生成 Markdown 报告文本。 */
    public static String toMarkdown(Result r, String rootPath) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 重复 Java 类检查报告\n\n");
        sb.append("- 扫描根目录：`").append(rootPath).append("`\n");
        sb.append("- Java 文件总数：").append(r.totalJava).append("，读取失败：").append(r.parseFail).append("\n");
        sb.append("- 出现重复的类（包名+类名）：").append(r.duplicates.size()).append("\n");
        sb.append("- 其中 ≥2 份在 src 源码树（真正重复）：").append(realSourceDuplicates(r).size()).append("\n\n");
        appendSection(sb, "A. 真正源码重复（≥2 份在 src 树）", realSourceDuplicates(r));
        appendSection(sb, "B. 所有重复（含非 src 文件）", r.duplicates);
        return sb.toString();
    }

    private static void appendSection(StringBuilder sb, String title, Map<String, List<Occurrence>> data) {
        sb.append("## ").append(title).append("（共 ").append(data.size()).append(" 个）\n\n");
        List<String> keys = new ArrayList<>(data.keySet());
        Collections.sort(keys);
        for (String key : keys) {
            List<Occurrence> occs = data.get(key);
            boolean same = occs.stream().map(o -> o.md5).distinct().count() <= 1;
            sb.append("### ").append(key).append(" → ").append(occs.size()).append(" 份（")
                    .append(same ? "内容完全相同" : "内容不同，需人工核对").append("）\n\n");
            for (Occurrence o : occs) {
                sb.append("- ").append(o.inSrc ? "[SRC]" : "[非SRC]").append(" ")
                        .append(o.lines).append(" 行 `").append(o.path).append("`\n");
            }
            sb.append("\n");
        }
    }
}
