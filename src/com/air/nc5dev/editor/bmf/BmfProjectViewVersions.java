package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.ide.projectView.PresentationData;
import com.intellij.ide.projectView.ProjectView;
import com.intellij.ide.projectView.ProjectViewNode;
import com.intellij.ide.projectView.ProjectViewNodeDecorator;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.packageDependencies.ui.PackageDependenciesNode;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.util.concurrency.AppExecutorUtil;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import java.io.InputStream;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public final class BmfProjectViewVersions implements ProjectViewNodeDecorator {
    private static final long CACHE_MILLIS = TimeUnit.MINUTES.toMillis(1);

    @Override
    public void decorate(ProjectViewNode<?> node, PresentationData data) {
        VirtualFile file = node.getVirtualFile();
        Project project = node.getProject();
        if (project == null || project.isDisposed() || file == null || file.isDirectory()
                || !"bmf".equalsIgnoreCase(file.getExtension())) return;
        VersionPair versions = project.getService(Queue.class).cached(file);
        data.setTooltip("<html>文件版本：" + StringUtil.escapeXmlEntities(versions == null ? "读取中…" : versions.fileVersion)
                + "<br>数据库版本：" + StringUtil.escapeXmlEntities(versions == null ? "查询中…" : versions.databaseVersion) + "</html>");
    }

    @Override
    public void decorate(PackageDependenciesNode node, ColoredTreeCellRenderer renderer) {
    }

    public static final class Queue {
        private final Project project;
        private final Map<VirtualFile, VersionPair> cache = new ConcurrentHashMap<>();
        private final Set<VirtualFile> pending = new LinkedHashSet<>();
        private boolean running;

        public Queue(Project project) {
            this.project = project;
        }

        private VersionPair cached(VirtualFile file) {
            VersionPair value = cache.get(file);
            if (value != null && value.stamp == file.getModificationStamp()
                    && value.queriedAt + CACHE_MILLIS > System.currentTimeMillis()) return value;
            synchronized (pending) {
                pending.add(file);
                if (!running) {
                    running = true;
                    AppExecutorUtil.getAppScheduledExecutorService().schedule(this::readQueued, 150,
                            TimeUnit.MILLISECONDS);
                }
            }
            return value != null && value.stamp == file.getModificationStamp() ? value : null;
        }

        private void readQueued() {
            List<VirtualFile> files;
            synchronized (pending) {
                files = new ArrayList<>(pending);
                pending.clear();
            }
            try {
                if (project.isDisposed()) return;
                // 目录渲染只读取缓存，后台把一批 BMF 用同一个默认连接查询，避免拖慢 Project 树。
                // Tree rendering only reads the cache. Batch version queries over one default connection off the UI
                // thread.
                NCDataSourceVO source = BmfDatabaseMetadata.defaultSource(project);
                if (source == null) {
                    update(files, null, "未配置默认数据源");
                } else {
                    try (Connection connection = ConnectionUtil.getConn(source)) {
                        update(files, connection, "未找到组件");
                    } catch (Exception error) {
                        update(files, null, "默认数据源不可用");
                    }
                }
            } catch (RuntimeException error) {
                update(files, null, "读取默认数据源失败");
            } finally {
                synchronized (pending) {
                    pending.removeIf(file -> {
                        VersionPair versions = cache.get(file);
                        return versions != null && versions.stamp == file.getModificationStamp()
                                && versions.queriedAt + CACHE_MILLIS > System.currentTimeMillis();
                    });
                    if (!pending.isEmpty() && !project.isDisposed()) {
                        AppExecutorUtil.getAppScheduledExecutorService().schedule(this::readQueued, 150,
                                TimeUnit.MILLISECONDS);
                    } else {
                        running = false;
                    }
                }
            }
            ApplicationManager.getApplication().invokeLater(() -> {
                if (!project.isDisposed()) ProjectView.getInstance(project).refresh();
            });
        }

        private void update(List<VirtualFile> files, Connection connection, String databaseFallback) {
            for (VirtualFile file : files) {
                if (project.isDisposed()) return;
                long stamp = file.getModificationStamp();
                String fileVersion = "读取失败";
                String databaseVersion = databaseFallback;
                try {
                    String[] header = readHeader(file);
                    fileVersion = header[1] == null || header[1].isBlank() ? "未标注" : header[1];
                    if (connection != null && header[0] != null && !header[0].isBlank()) {
                        try {
                            String version = BmfDatabaseMetadata.componentVersion(connection, header[0]);
                            if (version != null && !version.isBlank()) databaseVersion = version;
                        } catch (java.sql.SQLException error) {
                            databaseVersion = "查询失败";
                        }
                    }
                } catch (Exception error) {
                    databaseVersion = "无法识别组件";
                }
                cache.put(file, new VersionPair(stamp, fileVersion, databaseVersion));
            }
        }
    }

    // 悬浮只需要根元素的组件 ID 和版本，读到根后即停止，避免解析整个文件。
    // Stop after the root element because the project tooltip only needs the component ID and version.
    static String[] readHeader(VirtualFile file) throws Exception {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        try (InputStream input = file.getInputStream()) {
            var reader = factory.createXMLStreamReader(input);
            try {
                while (reader.hasNext()) {
                    if (reader.next() != XMLStreamConstants.START_ELEMENT) continue;
                    if (!"component".equals(reader.getLocalName())) break;
                    return new String[]{reader.getAttributeValue(null, "id"), reader.getAttributeValue(null, "version"
                    )};
                }
            } finally {
                reader.close();
            }
        }
        throw new IllegalArgumentException("BMF 缺少 component 根节点");
    }

    private static final class VersionPair {
        final long queriedAt = System.currentTimeMillis();
        final long stamp;
        final String fileVersion;
        final String databaseVersion;

        VersionPair(long stamp, String fileVersion, String databaseVersion) {
            this.stamp = stamp;
            this.fileVersion = fileVersion;
            this.databaseVersion = databaseVersion;
        }
    }
}
