package com.air.nc5dev.util.exportpatcher;

import java.io.File;

/**
 * 一个补丁目标及其对应的源文件，JAR 条目保留外层文件和内部路径。
 * A patch destination and its source, with the archive file and entry name kept separately for JAR entries.
 */
public final class PatchPreviewEntry {
    public final String source;
    public final String path;
    public final File destination;
    public final String jarEntry;
    public final File manifest;
    public final String defaultManifestName;
    public final boolean predicted;

    public PatchPreviewEntry(String source, String path, File destination, String jarEntry,
                             File manifest, String defaultManifestName) {
        this(source, path, destination, jarEntry, manifest, defaultManifestName, false);
    }

    private PatchPreviewEntry(String source, String path, File destination, String jarEntry,
                              File manifest, String defaultManifestName, boolean predicted) {
        this.source = source;
        this.path = path;
        this.destination = destination;
        this.jarEntry = jarEntry;
        this.manifest = manifest;
        this.defaultManifestName = defaultManifestName;
        this.predicted = predicted;
    }

    public static PatchPreviewEntry generated(String description, String path) {
        return new PatchPreviewEntry(description, path, null, null, null, null);
    }

    public static PatchPreviewEntry predictedFrontend(File source, String path, File destination) {
        return new PatchPreviewEntry(source.getAbsolutePath(), path, destination, null, null, null, true);
    }

    public boolean isSelectable() {
        return destination != null;
    }

    public boolean isFrontendResource() {
        return path.startsWith("hotwebs/nccloud/resources/") || path.startsWith("replacement/hotwebs/nccloud" +
                "/resources/");
    }
}
