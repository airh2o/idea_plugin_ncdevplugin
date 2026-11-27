package com.air.nc5dev.util.exportpatcher;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 根据 NCC Webpack 配置推算入口产物。 Predict entry artifacts using the NCC Webpack configuration.
 */
public final class HotwebsBuildPreview {
    private static final String HASH = "[contenthash:8]";

    private HotwebsBuildPreview() {
    }

    public static Map<String, Path> outputs(Path root, String command, Runnable checkCanceled) throws IOException {
        Path configFile = root.resolve("config.json");
        if (!Files.isRegularFile(configFile)) return Map.of();
        JSONObject config = JSON.parseObject(Files.readString(configFile));
        if (config == null) return Map.of();
        String sourceDir = config.getString("srcDir");
        if (sourceDir == null || sourceDir.isBlank()) sourceDir = "src";
        Path source = resolveInside(root, sourceDir);
        if (source == null || !Files.isDirectory(source)) return Map.of();
        Object configuredExclusions = config.get("buildWithoutHTML");
        List<String> htmlExclusions = strings(configuredExclusions);
        if (configuredExclusions instanceof Collection || !htmlExclusions.isEmpty()) htmlExclusions.add("refer");
        List<String> entries = buildPathOverrides(command);
        if (entries.isEmpty()) entries = strings(config.get("buildEntryPath"));
        if (entries.isEmpty() && !config.containsKey("buildEntryPath")) {
            entries = List.of("./" + sourceDir + "/*/*/*/*/index.js");
        }
        Map<String, Path> result = new LinkedHashMap<>();
        collect(root, source, entries, htmlExclusions, command, false, result, checkCanceled);
        collect(root, source, strings(config.get("extendBuildEntryPath")), htmlExclusions, command, true, result,
                checkCanceled);
        return result;
    }

    private static void collect(Path root, Path source, List<String> patterns, List<String> htmlExclusions,
                                String command, boolean extension, Map<String, Path> result, Runnable checkCanceled)
            throws IOException {
        boolean mobile = command != null && command.matches("(?s).*\\b(?:test-m|build-m)\\b.*");
        for (String pattern : patterns) {
            checkCanceled.run();
            String glob = unix(pattern.trim());
            if (glob.startsWith("./")) glob = glob.substring(2);
            String srcPath = unix(root.relativize(source).toString()) + "/";
            if (!glob.startsWith(srcPath) || !(glob.endsWith("/index.js") || glob.endsWith("/*.js"))) continue;
            String prefix = glob.split("[*?\\[{]", 2)[0];
            int slash = prefix.lastIndexOf('/');
            Path scan = resolveInside(root, prefix.substring(0, slash + 1));
            if (scan == null || !Files.isDirectory(scan)) continue;
            PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + glob);
            PathMatcher zeroDirectories = FileSystems.getDefault().getPathMatcher("glob:" + glob.replace("**/", ""));
            int depth = glob.contains("**") ? Integer.MAX_VALUE
                    : glob.split("/").length - root.relativize(scan).getNameCount();
            try (Stream<Path> files = Files.find(scan, depth, (path, attributes) -> {
                checkCanceled.run();
                Path relative = root.relativize(path);
                return attributes.isRegularFile() && "index.js".equals(path.getFileName().toString())
                        && (matcher.matches(relative) || zeroDirectories.matches(relative));
            })) {
                for (Path entry : files.sorted().collect(Collectors.toList())) {
                    String relative = unix(root.relativize(entry).toString());
                    if (mobile != relative.contains("/mobile_")) continue;
                    String chunk = unix(source.relativize(entry.getParent()).toString());
                    if (extension) {
                        String[] parts = chunk.split("/", 3);
                        if (parts.length < 2) continue;
                        chunk = "NCCExtend/extend_" + parts[1] + (parts.length == 3 ? "/" + parts[2] : "");
                    }
                    addEntry(root, entry, relative, chunk, extension, htmlExclusions, result);
                }
            }
        }
    }

    private static void addEntry(Path root, Path entry, String relative, String chunk, boolean extension,
                                 List<String> htmlExclusions, Map<String, Path> result) throws IOException {
        Path config = entry.getParent().resolve("config.json");
        JSONObject page = !extension && Files.isRegularFile(config) ? JSON.parseObject(Files.readString(config)) :
                new JSONObject();
        String lower = ("/" + chunk + "/").toLowerCase(Locale.ROOT);
        boolean reference =
                List.of("/refer/", "/ref/", "/refers/", "/mobile_refer/").stream().anyMatch(lower::contains);
        Boolean configuredHash = page.getBoolean("hash");
        boolean hashed = !extension && !page.getBooleanValue("isLowCode")
                && (configuredHash == null ? !reference : configuredHash);
        // 内容哈希由 Webpack 生成，预览保留命名规则。 Webpack supplies the content hash at build time.
        String js = hashed ? "/index." + HASH + ".js" : "/index.js";
        result.putIfAbsent(chunk + js, entry);
        String output = page.getString("output");
        Path alias = output == null || output.isBlank() ? null : resolveInside(root, output);
        if (alias != null) result.putIfAbsent(unix(root.relativize(alias).toString()) + js, entry);
        if (htmlExclusions.stream().noneMatch(("./" + relative)::contains))
            result.putIfAbsent(chunk + "/index.html", entry);
    }

    private static final java.util.regex.Pattern HASHED_ENTRY = java.util.regex.Pattern.compile(
            "(?<=/index\\.)[0-9a-fA-F]{8}(?=\\.js$)");

    public static String hashPlaceholder(String path) {
        return HASHED_ENTRY.matcher(path).replaceFirst(HASH);
    }

    private static List<String> buildPathOverrides(String command) {
        List<String> result = new ArrayList<>();
        if (command == null) return result;
        var matcher =
                java.util.regex.Pattern.compile("--env\\.buildPath=(?:\"([^\"]+)\"|'([^']+)'|([^\\s]+))").matcher(command);
        while (matcher.find()) {
            for (int group = 1; group <= 3; group++) if (matcher.group(group) != null) result.add(matcher.group(group));
        }
        return result;
    }

    private static List<String> strings(Object value) {
        List<String> result = new ArrayList<>();
        if (value instanceof String) result.add((String) value);
        else if (value instanceof Collection) {
            for (Object entry : (Collection<?>) value) if (entry instanceof String) result.add((String) entry);
        }
        return result;
    }

    private static Path resolveInside(Path root, String relative) {
        Path path = root.resolve(relative).normalize();
        return path.startsWith(root) && !path.equals(root) ? path : null;
    }

    private static String unix(String path) {
        return path.replace('\\', '/');
    }
}
