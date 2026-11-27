package com.air.nc5dev.ui;

import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.util.meta.database.TableMetadataImporter;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.air.nc5dev.vo.meta.PropertyDTO;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBTextField;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class ImportTableFieldsDialog extends DialogWrapper {
    private final Project project;
    private final JComboBox<NCDataSourceVO> connections = new JComboBox<>();
    private final JBTextField schema = new JBTextField(24);
    private final JBTextField table = new JBTextField(32);

    private ImportTableFieldsDialog(Project project, String tableName) {
        super(project);
        this.project = project;
        table.setText(tableName);
        try {
            List<NCDataSourceVO> configured = NCPropXmlUtil.readDataSources(project);
            if (configured != null) {
                configured.forEach(connections::addItem);
                connections.setSelectedIndex(NCPropXmlUtil.getDefaultDataSourceIndex(project, configured));
            }
        } catch (RuntimeException e) {
            LogUtil.error("无法加载 NC 配置的数据源", e);
        }
        setTitle("从数据库表导入字段");
        setOKButtonText("读取字段");
        init();
    }

    @Override
    protected JComponent createCenterPanel() {
        JPanel panel = new JPanel();
        DialogForm.install(panel);
        DialogForm.addControl(panel, new JLabel("数据库连接"), 0, 0, 1);
        DialogForm.addInput(panel, connections, 1, 0, 1);
        DialogForm.addControl(panel, TemporaryDatabaseDialog.selectorButton(project, connections), 2, 0, 0);
        DialogForm.addControl(panel, new JLabel("Schema（可选）"), 0, 1, 1);
        DialogForm.addInput(panel, schema, 1, 1, 0);
        DialogForm.addControl(panel, new JLabel("表名"), 0, 2, 1);
        DialogForm.addInput(panel, table, 1, 2, 0);
        return panel;
    }

    @Override
    protected ValidationInfo doValidate() {
        if (connections.getSelectedIndex() < 0) {
            return new ValidationInfo("请选择或录入数据库连接", connections);
        }
        if (table.getText().trim().isEmpty()) {
            return new ValidationInfo("请输入表名", table);
        }
        return null;
    }

    // 将字段读取安排到后台，返回后先预览，再将选中的结构应用到编辑模型。
    // Read columns in the background and preview them before applying the selected definitions to the editor.
    public static void importFields(Project project, String defaultTable, Consumer<List<PropertyDTO>> apply) {
        importFields(project, defaultTable, apply, error -> {
            String detail = error.getCause() == null ? error.getMessage() : error.getCause().getMessage();
            Messages.showErrorDialog(project, detail, "读取表字段失败");
        });
    }

    // 保存调用方的错误处理策略，画板可以只在状态栏提示而不打断编辑。
    // Let the canvas report errors in its status bar while existing callers retain their dialog.
    public static void importFields(Project project, String defaultTable, Consumer<List<PropertyDTO>> apply,
                                    Consumer<Throwable> onError) {
        ImportTableFieldsDialog options = new ImportTableFieldsDialog(project, defaultTable);
        if (!options.showAndGet()) {
            return;
        }
        NCDataSourceVO source = TemporaryDatabaseDialog.selected(options.connections, options.connections::getItemAt);
        ConnectionUtil.initDataSourceClass(source, project, options.connections);
        String schema = options.schema.getText();
        String table = options.table.getText();
        ProgressManager.getInstance().run(new Task.Backgroundable(project, "正在读取表字段", true) {
            private List<PropertyDTO> fields;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try (Connection connection = ConnectionUtil.getConn(source)) {
                    indicator.checkCanceled();
                    fields = TableMetadataImporter.readColumns(connection, schema, table);
                } catch (Exception e) {
                    throw new IllegalStateException("读取表 " + table + " 失败", e);
                }
            }

            @Override
            public void onSuccess() {
                if (fields.isEmpty()) {
                    Messages.showInfoMessage(project, "没有读到字段", "从数据库表导入字段");
                } else {
                    showPreview(project, fields, apply);
                }
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                LogUtil.error(error.getMessage(), error);
                onError.accept(error);
            }
        });
    }

    private static void showPreview(Project project, List<PropertyDTO> fields, Consumer<List<PropertyDTO>> apply) {
        DefaultTableModel model = new DefaultTableModel(
                new Object[]{"导入", "字段", "显示名称", "类型", "长度", "小数位", "可空", "主键"}, 0) {
            @Override
            public Class<?> getColumnClass(int column) {
                return column == 0 || column >= 6 ? Boolean.class : Object.class;
            }

            @Override
            public boolean isCellEditable(int row, int column) {
                return column == 0;
            }
        };
        for (PropertyDTO field : fields) {
            model.addRow(new Object[]{true, field.getFieldName(), field.getDisplayName(), field.getFieldType(),
                    field.getAttrLength(), field.getPrecise(), field.getNullable(), field.getIsKey()});
        }
        JBTable table = new AutoFitJBTable(model);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.setPreferredScrollableViewportSize(JBUI.size(680, 300));
        DialogWrapper preview = new DialogWrapper(project) {
            {
                setTitle("确认导入字段");
                setOKButtonText("导入到实体");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
                panel.add(new JLabel("取消勾选可跳过字段。导入后可在画板继续编辑，再保存到 BMF。"), BorderLayout.NORTH);
                panel.add(DialogForm.scroll(table), BorderLayout.CENTER);
                return panel;
            }
        };
        if (preview.showAndGet()) {
            if (table.isEditing()) {
                table.getCellEditor().stopCellEditing();
            }
            List<PropertyDTO> selected = new ArrayList<>();
            for (int row = 0; row < fields.size(); row++) {
                if (Boolean.TRUE.equals(model.getValueAt(row, 0))) {
                    selected.add(fields.get(row));
                }
            }
            apply.accept(selected);
        }
    }
}
