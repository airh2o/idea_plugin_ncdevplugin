package com.air.nc5dev.util.meta.database;

import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.vo.meta.PropertyDTO;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Collections;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class TableMetadataImporter {
    private static final Pattern DECLARATION = Pattern.compile("\\s*([^(]+?)\\s*(?:\\((\\d+)(?:\\s*,\\s*(\\d+))?\\))" +
            "?\\s*");

    private TableMetadataImporter() {
    }

    // 从 JDBC 元数据读取字段顺序、主键和约束，避免查询任何业务数据行。
    // Read column order, primary keys, and constraints from JDBC metadata without selecting business rows.
    public static List<PropertyDTO> readColumns(Connection connection, String schema, String table) throws SQLException {
        if (table == null || table.trim().isEmpty()) {
            throw new SQLException("请输入表名");
        }
        DatabaseMetaData metadata = connection.getMetaData();
        String catalog = connection.getCatalog();
        String selectedSchema = blankToNull(schema);
        TableName selected = findTable(metadata, catalog, selectedSchema, table.trim());

        Set<String> keys = new HashSet<>();
        try (ResultSet rows = metadata.getPrimaryKeys(selected.catalog, selected.schema, selected.name)) {
            while (rows.next()) {
                keys.add(rows.getString("COLUMN_NAME"));
            }
        }

        // SQLite 元数据可能省略原始长度或精度，读取声明类型以补全字段定义。
        // Recover the declared SQLite type when JDBC metadata omits the original length or precision.
        Map<String, String> declaredTypes = "SQLite".equalsIgnoreCase(metadata.getDatabaseProductName())
                ? sqliteTypes(connection, selected.name) : Collections.emptyMap();
        List<PropertyDTO> fields = new ArrayList<>();
        try (ResultSet rows = metadata.getColumns(selected.catalog, escapePattern(metadata, selected.schema),
                escapePattern(metadata, selected.name), null)) {
            while (rows.next()) {
                String name = rows.getString("COLUMN_NAME");
                boolean key = keys.contains(name);
                int jdbcType = rows.getInt("DATA_TYPE");
                int size = rows.getInt("COLUMN_SIZE");
                Integer scale = rows.getInt("DECIMAL_DIGITS");
                if (rows.wasNull() || (jdbcType != Types.NUMERIC && jdbcType != Types.DECIMAL)) {
                    scale = null;
                }
                String nativeType = rows.getString("TYPE_NAME");
                String declared = declaredTypes.get(name);
                if (declared != null) {
                    Matcher match = DECLARATION.matcher(declared);
                    if (match.matches()) {
                        nativeType = match.group(1).trim();
                        jdbcType = sqliteJdbcType(nativeType, jdbcType);
                        size = match.group(2) == null ? 0 : Integer.parseInt(match.group(2));
                        scale = match.group(3) == null ? null : Integer.valueOf(match.group(3));
                    }
                }
                PropertyDataTypeEnum type = columnType(jdbcType, size, key, scale);
                String description = rows.getString("REMARKS");
                PropertyDTO field = new PropertyDTO()
                        .setName(name)
                        .setFieldName(name)
                        .setDisplayName(blankToNull(description) == null ? name : description)
                        .setDescription(description)
                        .setDataType(type.getDataType())
                        .setDataTypeStyle(300)
                        .setAttrLength(size > 0 && size < 1_000_000_000 ? size : null)
                        .setPrecise(scale)
                        .setDefaultValue(rows.getString("COLUMN_DEF"))
                        .setVisibility(0)
                        .setAttrsequence(rows.getInt("ORDINAL_POSITION"));
                field.fixDisplays();
                field.setIsKey(key);
                field.setNullable(!key && rows.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls);
                if (blankToNull(nativeType) != null) {
                    field.setFieldType(nativeType.toLowerCase(Locale.ROOT));
                }
                fields.add(field);
            }
        }
        fields.sort(Comparator.comparing(PropertyDTO::getAttrsequence));
        return fields;
    }

    private static Map<String, String> sqliteTypes(Connection connection, String table) throws SQLException {
        Map<String, String> types = new HashMap<>();
        String escaped = table.replace("\"", "\"\"");
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("PRAGMA table_info(\"" + escaped + "\")")) {
            while (rows.next()) {
                types.put(rows.getString("name"), rows.getString("type"));
            }
        }
        return types;
    }

    private static int sqliteJdbcType(String type, int fallback) {
        switch (type.toUpperCase(Locale.ROOT)) {
            case "CHAR":
                return Types.CHAR;
            case "VARCHAR":
                return Types.VARCHAR;
            case "DECIMAL":
                return Types.DECIMAL;
            case "NUMERIC":
                return Types.NUMERIC;
            case "DATE":
                return Types.DATE;
            case "DATETIME":
            case "TIMESTAMP":
                return Types.TIMESTAMP;
            case "BOOLEAN":
                return Types.BOOLEAN;
            case "BLOB":
                return Types.BLOB;
            default:
                return fallback;
        }
    }

    private static TableName findTable(DatabaseMetaData metadata, String catalog, String schema, String name)
            throws SQLException {
        List<TableName> exact = matchingTables(metadata, catalog, schema, name);
        if (exact.isEmpty()) {
            String normalized = metadata.storesLowerCaseIdentifiers() ? name.toLowerCase(Locale.ROOT)
                    : name.toUpperCase(Locale.ROOT);
            exact = matchingTables(metadata, catalog, schema, normalized);
        }
        if (exact.size() != 1) {
            throw new SQLException(exact.isEmpty() ? "找不到数据库表 " + name
                    : "找到多个同名表，请指定 Schema");
        }
        return exact.get(0);
    }

    private static List<TableName> matchingTables(DatabaseMetaData metadata, String catalog, String schema, String name)
            throws SQLException {
        List<TableName> matches = new ArrayList<>();
        try (ResultSet rows = metadata.getTables(catalog, escapePattern(metadata, schema),
                escapePattern(metadata, name), new String[]{"TABLE", "VIEW"})) {
            while (rows.next()) {
                if (name.equalsIgnoreCase(rows.getString("TABLE_NAME"))) {
                    matches.add(new TableName(rows.getString("TABLE_CAT"), rows.getString("TABLE_SCHEM"),
                            rows.getString("TABLE_NAME")));
                }
            }
        }
        return matches;
    }

    private static String escapePattern(DatabaseMetaData metadata, String value) throws SQLException {
        if (value == null) {
            return null;
        }
        String escape = metadata.getSearchStringEscape();
        return escape == null || escape.isEmpty() ? value
                : value.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
    }

    private static String blankToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    private static PropertyDataTypeEnum columnType(int jdbcType, int size, boolean key, Integer scale) {
        switch (jdbcType) {
            case Types.CHAR:
            case Types.VARCHAR:
            case Types.NCHAR:
            case Types.NVARCHAR:
                return key && size == 20 ? PropertyDataTypeEnum.BS000010000100001051
                        : PropertyDataTypeEnum.BS000010000100001001;
            case Types.TINYINT:
            case Types.SMALLINT:
            case Types.INTEGER:
                return PropertyDataTypeEnum.BS000010000100001004;
            case Types.NUMERIC:
            case Types.DECIMAL:
                return size > 0 && size <= 9 && Integer.valueOf(0).equals(scale)
                        ? PropertyDataTypeEnum.BS000010000100001004 : PropertyDataTypeEnum.BS000010000100001040;
            case Types.BIGINT:
                return PropertyDataTypeEnum.BS000010000100001040;
            case Types.FLOAT:
            case Types.REAL:
            case Types.DOUBLE:
                return PropertyDataTypeEnum.BS000010000100001031;
            case Types.BIT:
            case Types.BOOLEAN:
                return PropertyDataTypeEnum.BS000010000100001032;
            case Types.DATE:
                return PropertyDataTypeEnum.BS000010000100001033;
            case Types.TIME:
            case Types.TIME_WITH_TIMEZONE:
                return PropertyDataTypeEnum.BS000010000100001036;
            case Types.TIMESTAMP:
            case Types.TIMESTAMP_WITH_TIMEZONE:
                return PropertyDataTypeEnum.BS000010000100001034;
            case Types.BLOB:
            case Types.BINARY:
            case Types.VARBINARY:
            case Types.LONGVARBINARY:
                return PropertyDataTypeEnum.BS000010000100001053;
            case Types.CLOB:
            case Types.NCLOB:
            case Types.LONGVARCHAR:
            case Types.LONGNVARCHAR:
                return PropertyDataTypeEnum.BS000010000100001030;
            default:
                return PropertyDataTypeEnum.BS000010000100001001;
        }
    }

    private static final class TableName {
        final String catalog;
        final String schema;
        final String name;

        TableName(String catalog, String schema, String name) {
            this.catalog = catalog;
            this.schema = schema;
            this.name = name;
        }
    }
}
