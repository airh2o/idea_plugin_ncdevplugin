package com.air.nc5dev.editor.bmf;

import com.intellij.openapi.progress.ProgressIndicator;

import javax.swing.JComboBox;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class BmfRefInfoCatalog {
    private BmfRefInfoCatalog() {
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
