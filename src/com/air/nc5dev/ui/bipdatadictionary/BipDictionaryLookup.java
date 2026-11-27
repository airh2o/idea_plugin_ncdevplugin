package com.air.nc5dev.ui.bipdatadictionary;

import com.air.nc5dev.ui.datadictionary.DictionaryBackend;
import com.air.nc5dev.util.NcSearchQuery;
import com.intellij.openapi.progress.ProgressIndicator;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * BIP 旗舰版读取独立的 iuap_metadata_base 库和租户模型。
 * BIP Flagship uses its own iuap_metadata_base schema and tenant model.
 */
final class BipDictionaryLookup implements DictionaryBackend {
    @Override
    public List<ObjectRow> search(Connection connection, String keyword, ProgressIndicator progress) throws SQLException {
        NcSearchQuery query = new NcSearchQuery(keyword);
        if (query.isEmpty()) return List.of();
        String[] columns = {"table_name", "name", "display_name", "uri"};
        String sql = "select uri, table_name, name, display_name, ytenant_id from iuap_metadata_base.md_meta_class "
                + "where " + query.sqlFilter(columns) + " order by " + query.sqlRank(columns) + "name, uri, ytenant_id";
        List<ObjectRow> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setMaxRows(RESULT_LIMIT + 1);
            query.bindRank(statement, query.bindTerms(statement, 1, columns.length), columns.length);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    progress.checkCanceled();
                    rows.add(new ObjectRow(result.getString(1), result.getString(2), result.getString(3),
                            result.getString(4), result.getString(1), result.getString(5), 201));
                }
            }
        }
        rows.sort(java.util.Comparator.comparingInt((ObjectRow row) -> row.searchScore(query)).reversed());
        return rows;
    }

    @Override
    public ObjectRow findReferenceEntity(Connection connection, ObjectRow owner, String target,
                                         ProgressIndicator progress)
            throws SQLException {
        // BIP 只用当前租户的实体 URI，枚举 URI 不进入展开逻辑。
        // Resolve only entity URIs in the current BIP tenant. Enum URIs are excluded.
        String sql = "select uri, ytenant_id from iuap_metadata_base.md_meta_class where uri=? and ytenant_id=?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, target);
            statement.setString(2, owner.scope);
            try (ResultSet result = statement.executeQuery()) {
                progress.checkCanceled();
                return result.next() ? new ObjectRow(result.getString(1), null, null, null, null, result.getString(2)
                        , 201) : null;
            }
        }
    }

    @Override
    public List<FieldRow> readFields(Connection connection, ObjectRow object, ProgressIndicator progress) throws SQLException {
        // 同一 URI 可出现在多个租户，必须按当前租户读取字段。
        // The same URI can occur in multiple tenants, so use the selected tenant when looking up attributes.
        String sql = "select field_name, name, display_name, biz_type, length, is_nullable, default_value, "
                + "coalesce(ref_meta_class_uri, ref_enum_uri), display_name, ref_meta_class_uri "
                + "from iuap_metadata_base.md_attribute where object_uri=? and ytenant_id=? order by name";
        List<FieldRow> rows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, object.id);
            statement.setString(2, object.scope);
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    progress.checkCanceled();
                    rows.add(new FieldRow(result.getString(1), result.getString(2), result.getString(3),
                            result.getString(4), result.getString(5), result.getString(6), result.getString(7),
                            result.getString(8), result.getString(9)).withReference(result.getString(10)));
                }
            }
        }
        return rows;
    }
}
