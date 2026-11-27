package com.air.nc5dev.editor.bmf;

import com.intellij.openapi.progress.ProgressIndicator;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 记录官方发布的真实写操作，预览时 JDBC 只执行查询。
 * Record the actual vendor DML. Preview JDBC calls execute reads only.
 */
final class BmfPublishSqlPlan {
    private static final Pattern DML = Pattern.compile("(?is)^\\s*(delete\\s+from|insert\\s+into|update)\\s+(md_\\w+)" +
            "\\b.*");
    private static final Pattern DELETE = Pattern.compile("(?is)^\\s*delete\\s+from\\s+md_\\w+\\s+where\\s+(.+)$");
    private static final Pattern READ = Pattern.compile("(?is)^\\s*select\\b.*");
    private static final Pattern TABLE = Pattern.compile("(?i)'(?:[^']|'')*'|(\\b(?:from|join)\\s+)(md_\\w+)\\b");
    private static final Pattern SQL_TOKEN = Pattern.compile("'(?:[^']|'')*'|\\?");
    private static final Pattern SCRIPT_TOKEN = Pattern.compile("'(?:[^']|'')*'|;");
    private final List<Write> writes = new ArrayList<>();
    private final Map<String, List<String>> deletedRows = new HashMap<>();
    private final Set<String> changedRows = new HashSet<>();
    private final ProgressIndicator progress;
    private SQLException unsafe;
    private boolean committed;

    BmfPublishSqlPlan(ProgressIndicator progress) {
        this.progress = progress;
    }

    Connection previewConnection(Connection readOnly) {
        return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "createStatement":
                            return statement(readOnly.createStatement(), null);
                        case "prepareStatement":
                            String sql = (String) args[0];
                            if (READ.matcher(sql).matches())
                                return statement(readOnly.prepareStatement(simulatedRead(sql)), sql);
                            requireDml(sql);
                            return statement(null, sql);
                        case "getAutoCommit":
                            return false;
                        case "commit":
                            committed = true;
                            return null;
                        case "rollback":
                            writes.clear();
                            committed = false;
                            return null;
                        case "close":
                        case "setAutoCommit":
                            return null;
                        case "getMetaData":
                        case "isClosed":
                            return invoke(readOnly, method, args);
                        case "toString":
                            return "Read-only MDP preview";
                        default:
                            throw unsupported("连接方法 " + method.getName());
                    }
                });
    }

    private Object statement(Statement readDelegate, String preparedSql) {
        Class<?> jdbcType = preparedSql == null ? Statement.class : PreparedStatement.class;
        Map<Integer, Binding> parameters = new LinkedHashMap<>();
        List<Write> batch = new ArrayList<>();
        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{jdbcType}, (proxy, method, args) -> {
            String name = method.getName();
            switch (name) {
                case "executeQuery":
                    progress.checkCanceled();
                    if (preparedSql != null && readDelegate != null) return invoke(readDelegate, method, args);
                    if (preparedSql == null) return readDelegate.executeQuery(simulatedRead((String) args[0]));
                    throw unsupported("查询语句");
                case "addBatch":
                    batch.add(asWrite(preparedSql, args, parameters));
                    return null;
                case "executeBatch":
                    progress.checkCanceled();
                    for (Write write : batch) record(write);
                    int[] counts = new int[batch.size()];
                    Arrays.fill(counts, 1);
                    batch.clear();
                    return counts;
                case "executeUpdate":
                    record(asWrite(preparedSql, args, parameters));
                    return 1;
                case "execute":
                    if (preparedSql == null && READ.matcher((String) args[0]).matches()) {
                        return readDelegate.execute(simulatedRead((String) args[0]));
                    }
                    record(asWrite(preparedSql, args, parameters));
                    return false;
                case "getUpdateCount":
                    return 1;
                case "clearBatch":
                    batch.clear();
                    return null;
                case "clearParameters":
                    parameters.clear();
                    return readDelegate == null ? null : invoke(readDelegate, method, args);
                case "close":
                    if (readDelegate != null) readDelegate.close();
                    return null;
                case "toString":
                    return "MDP preview statement";
                default:
                    if (name.startsWith("set")) {
                        if (readDelegate != null) return invoke(readDelegate, method, args);
                        if (args.length >= 2 && args[0] instanceof Integer) {
                            Binding value = new Binding(method, args.clone());
                            literal(value.value());
                            parameters.put((Integer) args[0], value);
                            return null;
                        }
                    }
                    throw unsupported("语句方法 " + name);
            }
        });
    }

    private Write asWrite(String prepared, Object[] args, Map<Integer, Binding> values) throws SQLException {
        String sql = prepared == null ? (String) args[0] : prepared;
        requireDml(sql);
        Write write = new Write(sql, Map.copyOf(values));
        write.render();
        return write;
    }

    private void record(Write write) throws SQLException {
        progress.checkCanceled();
        Matcher kind = requireDml(write.sql);
        String table = kind.group(2).toLowerCase(Locale.ROOT);
        Matcher delete = DELETE.matcher(write.render());
        if (delete.matches()) deletedRows.computeIfAbsent(table, key -> new ArrayList<>()).add(delete.group(1));
        else changedRows.add(table);
        writes.add(write);
    }

    private Matcher requireDml(String sql) throws SQLException {
        Matcher matcher = DML.matcher(sql);
        if (!matcher.matches()) throw unsupported("非元数据写语句");
        if (SCRIPT_TOKEN.matcher(sql).results().anyMatch(token -> ";".equals(token.group()))) {
            throw unsupported("单条官方语句包含脚本分隔符");
        }
        return matcher;
    }

    private String simulatedRead(String sql) throws SQLException {
        if (!READ.matcher(sql).matches()) throw unsupported("非只读语句");
        Matcher tables = TABLE.matcher(sql);
        StringBuffer result = new StringBuffer();
        while (tables.find()) {
            if (tables.group(2) == null) continue;
            String name = tables.group(2);
            String key = name.toLowerCase(Locale.ROOT);
            if (changedRows.contains(key)) throw unsupported("官方流程在写入后重新读取 " + name);
            List<String> deleted = deletedRows.get(key);
            if (deleted == null) continue;
            if (deleted.stream().anyMatch(value -> Pattern.compile("(?i)\\bselect\\b").matcher(value).find())) {
                throw unsupported("官方流程需要读取复杂删除结果 " + name);
            }
            // 官方在删除当前组件后检查重名；预览只在查询中排除将被删除的记录。
            // The vendor checks duplicates after deleting the old component. Exclude those rows in preview reads only.
            StringBuilder view = new StringBuilder(tables.group(1)).append("(select * from ").append(name).append(" " +
                    "where ");
            for (int index = 0; index < deleted.size(); index++) {
                if (index > 0) view.append(" and ");
                view.append("case when (").append(deleted.get(index)).append(") then 0 else 1 end=1");
            }
            tables.appendReplacement(result, Matcher.quoteReplacement(view.append(')').toString()));
        }
        tables.appendTail(result);
        return result.toString();
    }

    private SQLException unsupported(String detail) {
        if (unsafe == null) unsafe = new SQLException("无法可靠预览官方数据库操作：" + detail);
        return unsafe;
    }

    String script() throws SQLException {
        if (unsafe != null) throw unsafe;
        if (!committed || writes.isEmpty()) throw new SQLException("官方校验未生成可执行的元数据语句");
        StringBuilder script = new StringBuilder("-- NC MDP 元数据操作 · Oracle 脚本模式\n"
                + "SET DEFINE OFF\nWHENEVER SQLERROR EXIT SQL.SQLCODE ROLLBACK\n\n");
        for (Write write : writes) script.append(write.render()).append(";\n");
        return script.append("\nCOMMIT;\n").toString();
    }

    int size() {
        return writes.size();
    }

    void execute(Connection target, ProgressIndicator indicator) throws Exception {
        script();
        for (Write write : writes) {
            indicator.checkCanceled();
            try (PreparedStatement statement = target.prepareStatement(write.sql)) {
                for (Binding binding : write.bindings.values()) {
                    try {
                        invoke(statement, binding.method, binding.args);
                    } catch (Throwable error) {
                        if (error instanceof Exception) throw (Exception) error;
                        throw (Error) error;
                    }
                }
                statement.executeUpdate();
            }
        }
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException error) {
            throw error.getCause();
        }
    }

    private static String literal(Object value) throws SQLException {
        if (value == null) return "NULL";
        if (value instanceof Number) return value.toString();
        if (value instanceof Boolean) return Boolean.TRUE.equals(value) ? "1" : "0";
        if (value instanceof java.sql.Timestamp) return "TIMESTAMP '" + value + "'";
        if (value instanceof java.sql.Date) return "DATE '" + value + "'";
        if (value instanceof String) return "'" + ((String) value).replace("'", "''") + "'";
        throw new SQLException("官方语句包含无法转成脚本的 JDBC 参数类型：" + value.getClass().getSimpleName());
    }

    private static final class Binding {
        final Method method;
        final Object[] args;

        Binding(Method method, Object[] args) {
            this.method = method;
            this.args = args;
        }

        Object value() {
            return "setNull".equals(method.getName()) ? null : args[1];
        }
    }

    private static final class Write {
        final String sql;
        final Map<Integer, Binding> bindings;

        Write(String sql, Map<Integer, Binding> bindings) {
            this.sql = sql;
            this.bindings = bindings;
        }

        String render() throws SQLException {
            Matcher tokens = SQL_TOKEN.matcher(sql);
            StringBuffer rendered = new StringBuffer();
            int number = 0;
            while (tokens.find()) {
                if (!"?".equals(tokens.group())) continue;
                Binding value = bindings.get(++number);
                if (value == null) throw new SQLException("官方语句缺少第 " + number + " 个参数");
                tokens.appendReplacement(rendered, Matcher.quoteReplacement(literal(value.value())));
            }
            tokens.appendTail(rendered);
            return rendered.toString().trim();
        }
    }
}
