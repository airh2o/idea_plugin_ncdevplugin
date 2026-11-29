package com.air.nc5dev.ui.datadictionary;

import com.air.nc5dev.enums.NcVersionEnum;
import com.air.nc5dev.util.NcSearchQuery;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.util.meta.consts.DataTypeStyleConverter;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.diagnostic.Logger;
import org.dom4j.DocumentHelper;
import org.dom4j.Element;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Collections;
import java.util.stream.Collectors;

// 将字典查询和界面分开，各数据库版本共用按对象加载的入口。
// Separate dictionary queries from the UI and expose the same on-demand lookup for each schema variant.
final class DictionaryLookup implements DictionaryBackend {
    private static final Logger LOG = Logger.getInstance(DictionaryLookup.class);
    private final NcVersionEnum version;

    DictionaryLookup(NcVersionEnum version) {
        this.version = version;
    }

    @Override
    public List<ObjectRow> search(Connection connection, String keyword, ProgressIndicator progress) throws SQLException {
        boolean legacy = usesLegacyTableName(connection);
        String table = legacy ? "(select t.name from md_table t where t.id=c.id)" : "c.defaulttablename";
        String objects = "select c.id, " + table + " as tbl, c.name, c.displayname as label, "
                + "c.fullclassname as class_name, c.componentid as scope_id, c.classtype from md_class c";
        NcSearchQuery query = new NcSearchQuery(keyword);
        if (query.isEmpty()) return List.of();
        String[] columns = {"q.tbl", "q.name", "q.label", "q.class_name"};
        String sql = "select q.id, q.tbl, q.name, q.label, q.class_name, q.scope_id, q.classtype from (" + objects +
                ") q "
                + "where " + query.sqlFilter(columns) + " order by " + query.sqlRank(columns) + "q.name, q.id, q" +
                ".scope_id";
        List<ObjectRow> rows = new ArrayList<>();
        try (PreparedStatement statement = prepare(connection, sql)) {
            statement.setMaxRows(RESULT_LIMIT + 1);
            query.bindRank(statement, query.bindTerms(statement, 1, columns.length), columns.length);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    progress.checkCanceled();
                    int classType = result.getInt(7);
                    rows.add(new ObjectRow(result.getString(1), classType == 203 ? null : result.getString(2),
                            result.getString(3), result.getString(4), result.getString(5), result.getString(6),
                            classType));
                }
            }
        }
        rows.sort(Comparator.comparingInt((ObjectRow row) -> row.searchScore(query)).reversed());
        return rows;
    }

    private boolean usesLegacyTableName(Connection connection) throws SQLException {
        // 以现有 NC 版本为默认，再检查所选库的实际结构，兼容工程连接到不同版本的 NC 库。
        // Start from the configured NC version and inspect the selected database layout for cross-version connections.
        boolean legacy = version == NcVersionEnum.NC5 || version == NcVersionEnum.U8Cloud;
        try (PreparedStatement statement = prepare(connection, "select c.* from md_class c where 1=0");
             ResultSet result = statement.executeQuery()) {
            ResultSetMetaData columns = result.getMetaData();
            if (columns == null || columns.getColumnCount() == 0) return legacy;
            for (int i = 1; i <= columns.getColumnCount(); i++) {
                if ("defaulttablename".equalsIgnoreCase(columns.getColumnLabel(i))) return false;
            }
            return true;
        }
    }

    @Override
    public ObjectRow findReferenceEntity(Connection connection, ObjectRow owner, String target,
                                         ProgressIndicator progress)
            throws SQLException {
        try (PreparedStatement statement = prepare(connection, "select id, componentid from md_class where id=? and " +
                "classtype=201")) {
            statement.setString(1, target);
            try (ResultSet result = statement.executeQuery()) {
                progress.checkCanceled();
                return result.next() ? new ObjectRow(result.getString(1), null, null, null, null, result.getString(2)
                        , 201) : null;
            }
        }
    }

    @Override
    public List<FieldRow> readFields(Connection connection, ObjectRow object, ProgressIndicator progress)
            throws SQLException {
        return object.classType == 203 ? readEnumValues(connection, object.id, progress)
                : readNcFields(connection, object.id, progress);
    }

    private static List<FieldRow> readEnumValues(Connection connection, String classId, ProgressIndicator progress)
            throws SQLException {
        // NC 的枚举值在 md_enumvalue，实体属性和枚举值不能用同一张表查询。
        // NC enum values live in md_enumvalue, separate from entity attributes.
        List<FieldRow> rows = new ArrayList<>();
        try (PreparedStatement statement = prepare(connection, "select value, name from md_enumvalue where id=? order" +
                " by value")) {
            statement.setString(1, classId);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    progress.checkCanceled();
                    rows.add(new FieldRow(null, result.getString(1), result.getString(2),
                            "枚举值", null, null, null, null, null));
                }
            }
        }
        return rows;
    }

    private static List<FieldRow> readNcFields(Connection connection, String classId,
                                               ProgressIndicator progress) throws SQLException {
        // NC 各版本的可选字段列名不同，先按实体读取，再从实际列中解析。
        // NC releases use different optional column names. Query by entity and resolve columns from the result schema.
        List<FieldRow> rows = new ArrayList<>();
        try (PreparedStatement statement = prepare(connection, "select p.* from md_property p where p.classid=?")) {
            statement.setString(1, classId);
            try (ResultSet result = statement.executeQuery()) {
                Map<String, Integer> columns = new HashMap<>();
                ResultSetMetaData metadata = result.getMetaData();
                for (int index = 1; index <= metadata.getColumnCount(); index++) {
                    columns.put(metadata.getColumnLabel(index).toLowerCase(Locale.ROOT), index);
                }
                while (result.next()) {
                    progress.checkCanceled();
                    String name = value(result, columns, "name");
                    String field = value(result, columns, "fieldname", "field_name", "columnname", "column_name",
                            "name");
                    String type = value(result, columns, "datatype", "data_type");
                    PropertyDataTypeEnum knownType = PropertyDataTypeEnum.ofType(type);
                    FieldRow row = new FieldRow(field, name, value(result, columns, "displayname", "display_name"),
                            knownType == null ? type : knownType.getTypeDisplayName(),
                            value(result, columns, "attrlength", "length"),
                            value(result, columns, "nullable", "isnullable", "is_nullable"),
                            value(result, columns, "defaultvalue", "default_value"),
                            value(result, columns, "refmodelname", "ref_model_name"),
                            value(result, columns, "description", "remark"))
                            .withReference(knownType == null ? type : null);
                    if (name != null && !name.isBlank() && type != null && !type.isBlank()) {
                        row.bmfAttribute = bmfAttribute(result, columns, row, type, knownType);
                    }
                    String order = value(result, columns, "attrsequence", "sequence");
                    if (order != null && !order.isBlank()) {
                        try {
                            row.order = Integer.parseInt(order.trim());
                        } catch (NumberFormatException ignored) {
                            // 未知顺序放在末尾并按字段名排列。
                            // Keep unknown positions at the end and sort them by field name.
                        }
                    }
                    rows.add(row);
                }
            }
        }
        rows.sort(Comparator.comparingInt((FieldRow row) -> row.order)
                .thenComparing(row -> Objects.toString(row.name, "")));
        appendReferenceDescriptions(connection, rows, progress);
        return rows;
    }

    private static Element bmfAttribute(ResultSet result, Map<String, Integer> columns, FieldRow row, String type,
                                        PropertyDataTypeEnum knownType) throws SQLException {
        // 栏目中的类型是显示文字，BMF 要保存数据库返回的真实类型编码及物理字段信息。
        // Use the raw metadata type ID and storage attributes for BMF, independent of the table labels.
        Element field = DocumentHelper.createElement("attribute");
        String style = value(result, columns, "datatypestyle", "data_type_style");
        if (style != null && style.matches("30[0-5]")) style = new DataTypeStyleConverter().getConvertBefor(Integer.valueOf(style));
        if (style == null || style.isBlank()) style = knownType == null ? "REF" : "SINGLE";
        String fieldType = value(result, columns, "fieldtype", "field_type", "dbtype");
        if (fieldType == null && knownType != null) fieldType = knownType.getFieldType();
        field.addAttribute("dataType", type).addAttribute("dataTypeStyle", style)
                .addAttribute("fieldType", fieldType).addAttribute("dbtype", fieldType)
                .addAttribute("fieldName", row.name)
                .addAttribute("name", (String) row.values[1]).addAttribute("displayName", (String) row.values[2])
                .addAttribute("typeName", knownType == null ? value(result, columns, "typename", "type_name") : knownType.getTypeName())
                .addAttribute("typeDisplayName", knownType == null ? value(result, columns, "typedisplayname", "type_display_name") : knownType.getTypeDisplayName())
                .addAttribute("length", (String) row.values[4]).addAttribute("defaultValue", (String) row.values[6])
                .addAttribute("refModelName", (String) row.values[7]).addAttribute("description", (String) row.values[8])
                .addAttribute("precise", value(result, columns, "precise", "precision"))
                .addAttribute("accessStrategy", value(result, columns, "accessstrategy", "access_strategy"));
        Object nullable = row.values[5];
        if (nullable != null) field.addAttribute("isNullable", Boolean.toString(
                Set.of("y", "true", "1", "yes", "t").contains(nullable.toString().trim().toLowerCase(Locale.ROOT))));
        return field;
    }

    private static void appendReferenceDescriptions(Connection connection, List<FieldRow> fields,
                                                    ProgressIndicator progress) {
        List<String> ids = fields.stream().map(field -> field.referenceTarget)
                .filter(id -> id != null && !id.isBlank()).distinct().collect(Collectors.toList());
        if (ids.isEmpty()) return;
        Map<String, Set<String>> names = new HashMap<>();
        // 用引用目标的元数据类型找参照，参照自己的命名空间可能与组件命名空间不同。
        // Join by the target metadata type because a reference may be registered under a different namespace.
        for (int offset = 0; offset < ids.size(); offset += 250) {
            progress.checkCanceled();
            List<String> batch = ids.subList(offset, Math.min(offset + 250, ids.size()));
            String marks = String.join(",", Collections.nCopies(batch.size(), "?"));
            String sql = "select distinct c.id, r.name from md_class c join bd_refinfo r on "
                    + "(lower(r.metadatatypename)=lower(c.name) or lower(r.metadatatypename)=lower(c.fullclassname)) "
                    + "where c.classtype=201 and c.id in (" + marks + ") and coalesce(r.dr,0)=0 and r.name is not null "
                    + "order by c.id,r.name";
            try (PreparedStatement statement = prepare(connection, sql)) {
                for (int i = 0; i < batch.size(); i++) statement.setString(i + 1, batch.get(i));
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        progress.checkCanceled();
                        String name = rows.getString(2);
                        if (name != null && !name.isBlank()) {
                            names.computeIfAbsent(rows.getString(1), key -> new LinkedHashSet<>()).add(name.trim());
                        }
                    }
                }
            } catch (SQLException unavailable) {
                // 老库没有参照表或字段时，基本字段仍然可查询。 The field grid stays usable if the optional catalog is absent.
                LOG.debug("Unable to read dictionary reference names from BD_REFINFO", unavailable);
                break;
            }
        }
        for (FieldRow field : fields) {
            Set<String> matches = names.get(field.referenceTarget);
            if (matches != null && !matches.isEmpty()) field.appendReferenceNames(matches);
        }
    }

    private static String value(ResultSet result, Map<String, Integer> columns, String... names) throws SQLException {
        for (String name : names) {
            Integer index = columns.get(name);
            if (index == null) continue;
            String value = result.getString(index);
            if (value != null) return value;
        }
        return null;
    }

    private static PreparedStatement prepare(Connection connection, String sql) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        try {
            statement.setQueryTimeout(30);
            return statement;
        } catch (java.sql.SQLFeatureNotSupportedException ignored) {
            return statement;
        } catch (SQLException error) {
            statement.close();
            throw error;
        }
    }
}
