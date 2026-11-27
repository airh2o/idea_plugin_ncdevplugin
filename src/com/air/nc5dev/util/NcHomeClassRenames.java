package com.air.nc5dev.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 先建立重命名计划，超出限制时不会写文件。 Plan the operation before writing any filenames.
 */
public final class NcHomeClassRenames {
    public static final int LIMIT = 100_000;
    private static final String SUFFIX = ".idea_plugin_rename";

    private NcHomeClassRenames() {
    }

    public static List<Path> plan(Path home, Map<Path, String> sourceRoots, boolean restore, Runnable checkCanceled)
            throws IOException {
        Map<String, Set<String>> sourcePackages = new HashMap<>();
        if (!restore) {
            int[] sourceFiles = {0};
            for (Map.Entry<Path, String> root : sourceRoots.entrySet()) {
                if (!Files.isDirectory(root.getKey())) continue;
                visit(root.getKey(), checkCanceled, file -> {
                    String name = file.getFileName().toString();
                    if (!name.toLowerCase(Locale.ROOT).endsWith(".java")) return;
                    if (++sourceFiles[0] > LIMIT) throw new IOException("工程 Java 源文件超过 " + LIMIT + " 个");
                    Path relative = root.getKey().relativize(file.getParent());
                    String packagePath = relative.toString().replace(File.separatorChar, '/');
                    String prefix = root.getValue().replace('.', '/');
                    if (!prefix.isEmpty()) packagePath = packagePath.isEmpty() ? prefix : prefix + "/" + packagePath;
                    sourcePackages.computeIfAbsent(name.substring(0, name.length() - 5), ignored -> new HashSet<>())
                            .add(packagePath);
                });
            }
        }
        List<Path> plan = new ArrayList<>();
        for (String dir : List.of("modules", "hotwebs", "external")) {
            Path root = home.resolve(dir);
            if (!Files.isDirectory(root, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
            visit(root, checkCanceled, file -> {
                String name = file.getFileName().toString();
                if (restore) {
                    if (!name.endsWith(SUFFIX)) return;
                    name = name.substring(0, name.length() - SUFFIX.length());
                }
                if (!name.endsWith(".class") && !name.endsWith(".java")) return;
                if (!restore && !matches(root, file, name, sourcePackages)) return;
                if (plan.size() >= LIMIT) throw new IOException("待处理的 HOME 文件超过 " + LIMIT + " 个");
                plan.add(file);
            });
        }
        return plan;
    }

    private static boolean matches(Path root, Path file, String name, Map<String, Set<String>> sourcePackages) {
        String simpleName = name.substring(0, name.lastIndexOf('.'));
        int nested = simpleName.indexOf('$');
        String directory = root.relativize(file.getParent()).toString().replace(File.separatorChar, '/');
        String marker = "/classes/";
        String candidate = "/" + directory + "/";
        int classRoot = candidate.indexOf(marker);
        if (classRoot >= 0) {
            directory = candidate.substring(classRoot + marker.length());
            if (directory.endsWith("/")) directory = directory.substring(0, directory.length() - 1);
            return sourcePackages.getOrDefault(simpleName, Set.of()).contains(directory)
                    || nested > 0 && sourcePackages.getOrDefault(simpleName.substring(0, nested), Set.of()).contains(directory);
        }
        // 旧 HOME 也可能直接放置包目录，按完整路径后缀匹配。 Older layouts may place packages directly under the module.
        final String packagePath = directory;
        return suffixMatches(sourcePackages.get(simpleName), packagePath)
                || nested > 0 && suffixMatches(sourcePackages.get(simpleName.substring(0, nested)), packagePath);
    }

    private static boolean suffixMatches(Set<String> packages, String directory) {
        return packages != null && packages.stream().anyMatch(path -> path.equals(directory)
                || !path.isEmpty() && directory.endsWith("/" + path));
    }

    public static int apply(List<Path> plan, boolean restore, Runnable checkCanceled, Consumer<Path> progress,
                            Consumer<IOException> error) {
        int changed = 0;
        for (Path file : plan) {
            checkCanceled.run();
            progress.accept(file);
            String name = file.getFileName().toString();
            Path target = file.resolveSibling(restore ? name.substring(0, name.length() - SUFFIX.length()) :
                    name + SUFFIX);
            try {
                // 不覆盖原文件或备份。 Never overwrite an original file or a previous backup.
                Files.move(file, target);
                changed++;
            } catch (IOException e) {
                error.accept(e);
            }
        }
        return changed;
    }

    private static void visit(Path root, Runnable checkCanceled, FileVisitor visit) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                checkCanceled.run();
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                checkCanceled.run();
                if (attrs.isRegularFile()) visit.accept(file);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private interface FileVisitor {
        void accept(Path file) throws IOException;
    }
}
