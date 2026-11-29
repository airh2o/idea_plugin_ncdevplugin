package com.air.nc5dev.ui.datadictionary;

import com.air.nc5dev.util.NcSearchQuery;
import com.intellij.openapi.progress.ProgressIndicator;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 查询界面只依赖展示结构，各产品负责自己的 SQL 和元数据模型。
 * The lookup UI depends on display rows; each product owns its SQL and metadata model.
 */
public interface DictionaryBackend {
    int RESULT_LIMIT = 200;

    List<ObjectRow> search(Connection connection, String keyword, ProgressIndicator progress) throws SQLException;

    List<FieldRow> readFields(Connection connection, ObjectRow object, ProgressIndicator progress) throws SQLException;

    // 展开按元数据 ID 查实体，避免把同名对象或枚举误当成子实体。
    // Resolve by metadata identity so look-alike names and enums cannot open as child entities.
    ObjectRow findReferenceEntity(Connection connection, ObjectRow owner, String target, ProgressIndicator progress)
            throws SQLException;

    final class ObjectRow {
        public final String id;
        public final String scope;
        final String table;
        final String name;
        final String label;
        final String className;
        final int classType;

        public ObjectRow(String id, String table, String name, String label, String className, String scope,
                         int classType) {
            this.id = id;
            this.table = table;
            this.name = name;
            this.label = label;
            this.className = className;
            this.scope = scope;
            this.classType = classType;
        }

        Object[] values() {
            return new Object[]{table, label, name, className, scope};
        }

        public int searchScore(NcSearchQuery query) {
            return query.score(table, name, label, className);
        }
    }

    final class FieldRow {
        static final int DESCRIPTION = 8;
        final String name;
        final Object[] values;
        int order = Integer.MAX_VALUE;
        String referenceTarget;
        org.dom4j.Element bmfAttribute;

        public FieldRow(String name, Object... metadata) {
            this.name = name;
            values = new Object[metadata.length + 1];
            values[0] = Objects.toString(name, "");
            System.arraycopy(metadata, 0, values, 1, metadata.length);
        }

        public FieldRow withReference(String target) {
            referenceTarget = target;
            return this;
        }

        void appendReferenceNames(Set<String> names) {
            String previous = Objects.toString(values[DESCRIPTION], "");
            String references = "参照：" + String.join("、", names);
            values[DESCRIPTION] = previous.isBlank() ? references : previous + " · " + references;
        }
    }
}
