package com.air.nc5dev.editor.bmf;

import com.intellij.openapi.progress.ProgressIndicator;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 预览、导出和执行共享同一份 Oracle DDL。 Preview, export and execute the same Oracle DDL plan.
 */
final class BmfOracleDdl {
    private final Map<String, List<String>> tables = new LinkedHashMap<>();

    BmfOracleDdl(Map<String, List<String>> tables) {
        tables.forEach((table, statements) -> this.tables.put(table, List.copyOf(statements)));
    }

    String script() {
        StringBuilder script = new StringBuilder();
        for (List<String> statements : tables.values()) script.append(String.join(";\n", statements)).append(";\n\n");
        return script.toString();
    }

    String tableNames() {
        return String.join("、", tables.keySet());
    }

    void execute(Connection connection, ProgressIndicator indicator, List<String> created) throws SQLException {
        if (!connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("oracle")) {
            throw new SQLException("建表语句需要 Oracle 数据源");
        }
        // 先检查全部表名，减少 Oracle DDL 隐式提交导致的部分创建。
        // Preflight all before running Oracle DDL, whose implicit commits can leave partial results.
        String query = "select object_type from all_objects where owner=sys_context('USERENV','CURRENT_SCHEMA') and " +
                "object_name=?"
                + " and object_type in ('TABLE','VIEW','SEQUENCE','SYNONYM','PROCEDURE','FUNCTION','PACKAGE'," +
                "'MATERIALIZED VIEW','TYPE')";
        try (var statement = connection.prepareStatement(query)) {
            statement.setQueryTimeout(30);
            for (String table : tables.keySet()) {
                indicator.checkCanceled();
                statement.setString(1, table.toUpperCase(Locale.ROOT));
                try (var result = statement.executeQuery()) {
                    if (result.next())
                        throw new SQLException("当前 schema 已存在同名对象 " + table + " (" + result.getString(1) + ")");
                }
            }
        }
        try (var statement = connection.createStatement()) {
            statement.setQueryTimeout(60);
            for (var table : tables.entrySet()) {
                indicator.setText("正在执行 Oracle DDL · " + table.getKey());
                List<String> sql = table.getValue();
                for (int index = 0; index < sql.size(); index++) {
                    indicator.checkCanceled();
                    try {
                        statement.execute(sql.get(index));
                    } catch (SQLException error) {
                        throw new SQLException("表 " + table.getKey() + " 的第 " + (index + 1)
                                + " 条语句失败 · " + error.getMessage(), error);
                    }
                    if (index == 0) created.add(table.getKey());
                }
            }
        }
    }
}
