package com.air.nc5dev.util.exportpatcher;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VirtualFile;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 数据库脚本配置页与导出入口共享文件范围。 Share the database script config scope between the UI and exporter.
 */
public final class SqlExportConfigFiles {
    private SqlExportConfigFiles() {
    }

    public static List<File> find(Module module) {
        // 模块描述文件可能集中放在 .idea，脚本仍随内容根一起查找。
        // Module descriptors can live under .idea; script configs can still reside in the content roots.
        LinkedHashSet<String> roots = ReadAction.compute(() -> {
            LinkedHashSet<String> paths = new LinkedHashSet<>();
            if (module.isDisposed()) return paths;
            for (VirtualFile root : ModuleRootManager.getInstance(module).getContentRoots()) {
                if (root.isInLocalFileSystem()) paths.add(root.getPath());
            }
            File directory = new File(module.getModuleFilePath()).getAbsoluteFile().getParentFile();
            if (directory != null) paths.add(directory.getPath());
            return paths;
        });
        LinkedHashMap<String, File> files = new LinkedHashMap<>();
        for (String root : roots) for (File file : find(new File(root))) files.putIfAbsent(key(file), file);
        return new ArrayList<>(files.values());
    }

    public static List<File> find(File moduleDirectory) {
        File conf = new File(moduleDirectory, "script/conf");
        List<File> result = new ArrayList<>();
        addXml(conf, result);
        addXml(new File(conf, "initdata"), result);
        return result;
    }

    private static void addXml(File directory, List<File> result) {
        File[] files = directory.listFiles(file -> file.isFile() && file.getName().toLowerCase(Locale.ROOT).endsWith(
                ".xml"));
        if (files == null) return;
        Arrays.sort(files,
                Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER).thenComparing(File::getName));
        result.addAll(Arrays.asList(files));
    }

    public static String key(File file) {
        return file.toPath().toAbsolutePath().normalize().toString();
    }

    public static String selectionKey(String moduleName, String path) {
        // 共享内容根的模块依然各自选择。 Preserve independent selections for modules that share a content root.
        return moduleName + '\u0000' + path;
    }
}
