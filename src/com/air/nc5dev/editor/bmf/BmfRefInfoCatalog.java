package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComboBox;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

final class BmfRefInfoCatalog {
    private static final Key<Map<List<String>, Load>> CACHE = Key.create("nc.bmf.refinfo.cache");

    private BmfRefInfoCatalog() {
    }

    // 同一项目和数据源共享查询与结果，只有主动重载才替换缓存。界面线程维护缓存状态。
    // Share one request and result per project and data source. Only explicit reload replaces the EDT-owned cache.
    static void load(Project project, boolean reload, Consumer<List<Entry>> ready) {
        Map<List<String>, Load> cache = project.getUserData(CACHE);
        if (cache == null) {
            cache = new HashMap<>();
            project.putUserData(CACHE, cache);
        }
        List<String> key = sourceKey(project);
        Load existing = cache.get(key);
        if (!reload && existing != null) {
            if (existing.entries == null) existing.listeners.add(ready);
            else ready.accept(existing.entries);
            return;
        }

        Load request = new Load();
        if (existing != null && existing.entries == null) request.listeners.addAll(existing.listeners);
        request.listeners.add(ready);
        cache.put(key, request);
        Map<List<String>, Load> projectCache = cache;
        new Task.Backgroundable(project, "读取参照目录 BD_REFINFO", true) {
            private List<Entry> loaded = List.of();
            private boolean sourceChanged;

            @Override public void run(@NotNull ProgressIndicator indicator) {
                var source = BmfDatabaseMetadata.defaultSource(project);
                sourceChanged = !key.equals(sourceKey(project));
                if (sourceChanged || source == null) return;
                indicator.checkCanceled();
                try (var connection = ConnectionUtil.getConn(source)) {
                    loaded = List.copyOf(read(connection, indicator));
                } catch (SQLException | ClassNotFoundException error) {
                    throw new IllegalStateException("无法读取 BD_REFINFO", error);
                }
            }

            @Override public void onThrowable(@NotNull Throwable error) {
                LogUtil.error("参照目录暂不可用 · 可手动输入参照名称", error);
            }

            @Override public void onFinished() {
                if (project.isDisposed() || projectCache.get(key) != request) return;
                request.entries = loaded;
                if (sourceChanged) projectCache.remove(key);
                List<Consumer<List<Entry>>> listeners = List.copyOf(request.listeners);
                request.listeners.clear();
                listeners.forEach(listener -> listener.accept(request.entries));
            }
        }.queue();
    }

    private static List<String> sourceKey(Project project) {
        String name = NCPropXmlUtil.getDefaultDataSourceName(project);
        return Arrays.asList(ProjectNCConfigUtil.getNCHomePath(project),
                ProjectNCConfigUtil.getConfigValue(project, ProjectNCConfigUtil.KEY_PROJECT_NC_CONFIG_PROP_PATH),
                name, name == null || name.isBlank() ? ProjectNCConfigUtil.getConfigValue(project, "data_source_index") : null);
    }

    private static final class Load {
        final List<Consumer<List<Entry>>> listeners = new ArrayList<>();
        List<Entry> entries;
    }

    // bd_refinfo 的名称是 BMF refModelName。编码、模块和元数据类型用于区分与排序。
    // Store the BD_REFINFO name in BMF refModelName and use code, module and metadata type to disambiguate suggestions.
    static List<Entry> read(Connection connection, ProgressIndicator indicator) throws SQLException {
        List<Entry> entries = new ArrayList<>();
        try (var statement = connection.prepareStatement("select * from bd_refinfo")) {
            try {
                statement.setQueryTimeout(20);
            } catch (java.sql.SQLFeatureNotSupportedException ignored) {
            }
            try (ResultSet rows = statement.executeQuery()) {
                Map<String, Integer> columns = new HashMap<>();
                var metadata = rows.getMetaData();
                for (int i = 1; i <= metadata.getColumnCount(); i++) {
                    columns.put(metadata.getColumnLabel(i).toLowerCase(Locale.ROOT), i);
                }
                while (rows.next()) {
                    indicator.checkCanceled();
                    String dr = string(rows, columns, "dr");
                    if (!dr.isBlank() && !"0".equals(dr)) continue;
                    String name = string(rows, columns, "name", "refname");
                    if (!name.isBlank()) entries.add(new Entry(name, string(rows, columns, "code", "refcode"),
                            string(rows, columns, "modulename"), string(rows, columns, "metadatatypename")));
                }
            }
        }
        return entries;
    }

    static List<Entry> ordered(List<Entry> items, Set<String> types) {
        List<Entry> result = new ArrayList<>(items);
        result.sort(Comparator.comparing((Entry entry) -> !types.contains(entry.type.toLowerCase(Locale.ROOT)))
                .thenComparing(entry -> entry.name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(entry -> entry.code, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    static String value(JComboBox<?> combo) {
        Object current = combo.isEditable() ? combo.getEditor().getItem() : combo.getSelectedItem();
        return current instanceof Entry ? ((Entry) current).name : current == null ? "" : current.toString();
    }

    private static String string(ResultSet rows, Map<String, Integer> columns, String... keys) throws SQLException {
        for (String key : keys) {
            Integer column = columns.get(key);
            if (column != null) {
                String value = rows.getString(column);
                if (value != null && !value.isBlank()) return value.trim();
            }
        }
        return "";
    }

    static final class Entry {
        final String name;
        final String code;
        final String module;
        final String type;

        Entry(String name, String code, String module, String type) {
            this.name = name;
            this.code = code;
            this.module = module;
            this.type = type;
        }

        @Override
        public String toString() {
            return name + (code.isBlank() ? "" : " (" + code + ")") + (module.isBlank() ? "" : " · " + module);
        }
    }
}
