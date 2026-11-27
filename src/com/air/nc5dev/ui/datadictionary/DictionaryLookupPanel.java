package com.air.nc5dev.ui.datadictionary;

import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.enums.NcVersionEnum;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.datatransfer.StringSelection;
import java.sql.Connection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

// 共用 IDEA 快速查询面板，按选中对象加载字段，避免复用整库 HTML 导出流程。
// Share the native quick lookup panel and load fields for the selected object without running the full HTML export.
public final class DictionaryLookupPanel extends JPanel {
    private final Project project;
    private final Supplier<NCDataSourceVO> source;
    private final Supplier<DictionaryBackend> backend;
    private final SearchTextField query = new SearchTextField(false);
    private final SearchTextField fieldFilter = new SearchTextField(false);
    private final JBLabel searchStatus = new JBLabel("输入表名、元数据名称或类名，按 Enter 查询");
    private final JBLabel fieldStatus = new JBLabel("选择一条结果查看字段");
    private final JButton copy = new JButton("复制 SELECT");
    private final DefaultTableModel resultsModel;
    private final JBTable resultsTable;
    private final DictionaryFieldsTable fieldsTable = new DictionaryFieldsTable(this::showReference);
    private List<DictionaryBackend.ObjectRow> results = List.of();
    private DictionaryBackend.ObjectRow selected;
    private NCDataSourceVO queriedSource;
    private DictionaryBackend queriedBackend;
    // 连接、关键词或选中行变化后丢弃旧结果。 Discard stale results after the source, query, or selection changes.
    private int searchRevision;
    private int fieldRevision;

    public static DictionaryLookupPanel nc(Project project, Supplier<NCDataSourceVO> source,
                                           Supplier<NcVersionEnum> version) {
        return new DictionaryLookupPanel(project, source, () -> new DictionaryLookup(version.get()), "组件 ID");
    }

    public DictionaryLookupPanel(Project project, Supplier<NCDataSourceVO> source,
                                 Supplier<DictionaryBackend> backend, String scopeLabel) {
        super(new BorderLayout(0, JBUI.scale(8)));
        this.project = project;
        this.source = source;
        this.backend = backend;
        setBorder(JBUI.Borders.empty(10));
        setPreferredSize(JBUI.size(850, 560));

        resultsModel = model("表名", "显示名称", "元数据名称", "类名 / URI", scopeLabel);
        resultsTable = new AutoFitJBTable(resultsModel);
        resultsTable.setAutoCreateRowSorter(true);
        resultsTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        resultsTable.getEmptyText().setText("查询结果显示在这里");
        resultsTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) showFields();
        });

        JButton search = new JButton("查询字典");
        query.getTextEditor().getEmptyText().setText("表名、元数据名称或类名");
        query.getTextEditor().addActionListener(event -> search());
        search.addActionListener(event -> search());
        JPanel searchBar = toolbar(query, search);

        fieldsTable.getModel().addTableModelListener(event -> updateCopy());
        fieldFilter.getTextEditor().getEmptyText().setText("筛选字段名称、类型或说明");
        fieldFilter.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                fieldsTable.setFilter(fieldFilter.getText());
            }
        });
        copy.setEnabled(false);
        copy.addActionListener(event -> copySelect());

        JPanel fieldPanel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        fieldPanel.add(toolbar(fieldFilter, copy), BorderLayout.NORTH);
        fieldPanel.add(new JBScrollPane(fieldsTable), BorderLayout.CENTER);
        fieldPanel.add(fieldStatus, BorderLayout.SOUTH);
        JBSplitter split = new JBSplitter(true, 0.35f);
        split.setFirstComponent(new JBScrollPane(resultsTable));
        split.setSecondComponent(fieldPanel);
        JPanel body = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        body.add(searchStatus, BorderLayout.NORTH);
        body.add(split, BorderLayout.CENTER);
        add(searchBar, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);
    }

    public void resetSource() {
        searchRevision++;
        fieldRevision++;
        queriedSource = null;
        results = List.of();
        resultsModel.setRowCount(0);
        showFields();
        searchStatus.setText("输入表名、元数据名称或类名，按 Enter 查询");
    }

    private void search() {
        String text = query.getText().trim();
        if (text.isEmpty()) return;
        resetSource();
        NCDataSourceVO dataSource;
        DictionaryBackend lookup;
        try {
            dataSource = source.get();
            lookup = backend.get();
        } catch (RuntimeException error) {
            showError(searchStatus, "无法读取数据源配置", error);
            return;
        }
        if (dataSource == null || dataSource.getDatabaseUrl() == null || dataSource.getDatabaseUrl().isBlank()) {
            searchStatus.setText("请先在连接设置中选择数据源或填写临时连接");
            return;
        }
        int revision = searchRevision;
        searchStatus.setText("正在查询元数据…");
        new Task.Backgroundable(project, "查询数据字典", true) {
            private List<DictionaryBackend.ObjectRow> matches;

            @Override
            public void run(@NotNull ProgressIndicator indicator) throws com.intellij.openapi.progress.ProcessCanceledException {
                try (Connection connection = ConnectionUtil.getConn(dataSource)) {
                    matches = lookup.search(connection, text, indicator);
                } catch (java.sql.SQLException | ClassNotFoundException error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            @Override
            public void onSuccess() {
                if (revision != searchRevision) return;
                boolean limited = matches.size() > DictionaryBackend.RESULT_LIMIT;
                results = limited ? matches.subList(0, DictionaryBackend.RESULT_LIMIT) : matches;
                queriedSource = dataSource;
                queriedBackend = lookup;
                for (DictionaryBackend.ObjectRow match : results) resultsModel.addRow(match.values());
                searchStatus.setText(limited ? "显示前 200 项，可以输入更精确的关键词"
                        : results.isEmpty() ? "未找到匹配的元数据" : "找到 " + results.size() + " 项");
                if (!results.isEmpty()) resultsTable.setRowSelectionInterval(0, 0);
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                if (revision == searchRevision) showError(searchStatus, "字典查询失败", error);
            }

            @Override
            public void onCancel() {
                if (revision == searchRevision) searchStatus.setText("已取消查询");
            }
        }.queue();
    }

    private void showFields() {
        // 用户选中对象后才读取其字段。 Load fields only for the selected object.
        int revision = ++fieldRevision;
        selected = null;
        fieldsTable.setFields(null, List.of());
        fieldFilter.setText("");
        updateCopy();
        int row = resultsTable.getSelectedRow();
        if (row < 0 || queriedSource == null) {
            fieldStatus.setText("选择一条结果查看字段");
            return;
        }
        DictionaryBackend.ObjectRow object = results.get(resultsTable.convertRowIndexToModel(row));
        NCDataSourceVO dataSource = queriedSource;
        DictionaryBackend lookup = queriedBackend;
        fieldStatus.setText("正在读取字段…");
        new Task.Backgroundable(project, "读取元数据字段", true) {
            private List<DictionaryBackend.FieldRow> fields;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try (Connection connection = ConnectionUtil.getConn(dataSource)) {
                    fields = lookup.readFields(connection, object, indicator);
                } catch (java.sql.SQLException | ClassNotFoundException error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            @Override
            public void onSuccess() {
                if (revision != fieldRevision) return;
                selected = object;
                fieldsTable.setFields(object, fields);
                fieldStatus.setText(fields.size() + " 项");
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                if (revision == fieldRevision) showError(fieldStatus, "字段读取失败", error);
            }

            @Override
            public void onCancel() {
                if (revision == fieldRevision) fieldStatus.setText("已取消读取字段");
            }
        }.queue();
    }

    private void showReference(DictionaryFieldsTable.Node node) {
        // 展开时才查目标和字段；切换表或连接后丢弃返回结果。
        // Load the target and its fields on expansion, then ignore results if the table or connection changes.
        int revision = fieldRevision;
        NCDataSourceVO dataSource = queriedSource;
        DictionaryBackend lookup = queriedBackend;
        fieldStatus.setToolTipText(null);
        fieldStatus.setText("正在读取引用实体字段…");
        new Task.Backgroundable(project, "读取引用实体字段", true) {
            private DictionaryBackend.ObjectRow target;
            private List<DictionaryBackend.FieldRow> children = List.of();

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try (Connection connection = ConnectionUtil.getConn(dataSource)) {
                    target = lookup.findReferenceEntity(connection, node.owner, node.field.referenceTarget, indicator);
                    if (target != null && !node.ancestorContains(target.id))
                        children = lookup.readFields(connection, target, indicator);
                } catch (java.sql.SQLException | ClassNotFoundException error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            @Override
            public void onSuccess() {
                if (revision != fieldRevision) return;
                fieldsTable.finishLoading(node, target, children);
                fieldStatus.setText(children.isEmpty() ? "此引用没有可展开的实体字段" : "已展开引用实体 · " + children.size() + " 个字段");
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                if (revision != fieldRevision) return;
                fieldsTable.finishLoading(node, null, null);
                showError(fieldStatus, "引用字段读取失败，可再次点击重试", error);
            }

            @Override
            public void onCancel() {
                if (revision != fieldRevision) return;
                fieldsTable.finishLoading(node, null, null);
                fieldStatus.setText("已取消读取引用字段");
            }
        }.queue();
    }

    private void updateCopy() {
        copy.setEnabled(selected != null && selected.table != null && !selected.table.isBlank()
                && fieldsTable.visibleRootFields().stream().anyMatch(field -> field.name != null && !field.name.isBlank()));
    }

    private void copySelect() {
        Set<String> names = new LinkedHashSet<>();
        // 子实体字段属于另一张表，复制 SELECT 只使用当前表的筛选结果。
        // Referenced fields belong to other tables. Copy SELECT uses only the filtered current table.
        for (DictionaryBackend.FieldRow field : fieldsTable.visibleRootFields()) {
            String name = field.name;
            if (name != null && !name.isBlank()) names.add(name);
        }
        if (names.isEmpty()) {
            fieldStatus.setText("当前筛选结果没有数据库字段");
            return;
        }
        String sql = "select " + String.join(",", names) + " from " + selected.table + " where 1=1 ;";
        CopyPasteManager.getInstance().setContents(new StringSelection(sql));
        fieldStatus.setText("已复制 SELECT · " + names.size() + " 个字段");
    }

    private static void showError(JBLabel status, String text, Throwable error) {
        // 显示首行 JDBC 原因，完整异常保留在插件日志中。
        // Show the first line of the JDBC error and keep the full exception in the plugin log.
        String detail = error.getMessage();
        String summary = detail == null ? "" : detail.lines().findFirst().orElse("").trim();
        status.setText(summary.isEmpty() ? text : text + " · " + summary);
        status.setToolTipText(detail);
        LogUtil.error(text, error);
    }

    private static DefaultTableModel model(String... columns) {
        return new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }

    private static JPanel toolbar(SearchTextField search, JButton action) {
        JPanel toolbar = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        toolbar.add(search, BorderLayout.CENTER);
        toolbar.add(action, BorderLayout.EAST);
        return toolbar;
    }
}
