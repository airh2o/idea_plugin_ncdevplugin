package com.air.nc5dev.util.exportpatcher;

import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// 集中定义公开、私有、客户端代码的目录和 JAR 命名，确保预览与写出一致。
// Centralize public, private, and client directories and archive names so preview and export agree.
public enum ModuleJarLayout {
    PUBLIC("classes", "lib", "public_"),
    PRIVATE("META-INF/classes", "META-INF/lib", "private_"),
    CLIENT("client/classes", "client/lib", "ui_");

    private final String classes;
    private final String library;
    private final String prefix;

    ModuleJarLayout(String classes, String library, String prefix) {
        this.classes = classes;
        this.library = library;
        this.prefix = prefix;
    }

    public static List<ModuleJarLayout> enabled(boolean ncCloud) {
        return ncCloud ? Arrays.asList(PUBLIC, PRIVATE) : Arrays.asList(values());
    }

    public File classesDirectory(File module) {
        return new File(module, classes);
    }

    public File libraryDirectory(File module) {
        return new File(module, library);
    }

    public String archiveName(File module) {
        return prefix + module.getName();
    }

    public String entryName(File module, File target) {
        Path root = classesDirectory(module).toPath().toAbsolutePath().normalize();
        Path path = target.toPath().toAbsolutePath().normalize();
        return path.startsWith(root) && !path.equals(root)
                ? root.relativize(path).toString().replace(File.separatorChar, '/') : null;
    }

    public boolean includes(String entry, boolean sourceArchive) {
        return !entry.toLowerCase(Locale.ROOT).endsWith(sourceArchive ? ".class" : ".java");
    }

    public File archive(File module, boolean sourceArchive) {
        return new File(libraryDirectory(module), archiveName(module) + (sourceArchive ? "_src.jar" : ".jar"));
    }
}
