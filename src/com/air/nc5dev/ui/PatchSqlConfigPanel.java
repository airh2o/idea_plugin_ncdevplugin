package com.air.nc5dev.ui;

import com.air.nc5dev.util.IdeaProjectGenerateUtil;
import com.air.nc5dev.util.exportpatcher.SqlExportConfigFiles;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.vo.ItemsItemVO;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * 数据库直连导出的本次配置选择。 Per-export XML selection for direct database script generation.
 */
final class PatchSqlConfigPanel extends JPanel {
    private final Project project;
    private final BooleanSupplier dialogDisposed;
    private final List<Config> configs = new ArrayList<>();
    private final DefaultTableModel configModel = new DefaultTableModel(
            new Object[]{"导出", "模块", "XML 配置文件", "表数", "状态"}, 0) {
        @Override
        public Class<?> getColumnClass(int col) {
            return col == 0 ? Boolean.class : col == 3 ? Integer.class : String.class;
        }

        @Override
        public boolean isCellEditable(int row, int col) {
            return col == 0 && configs.get(row).isValid();
        }
    };
    private final DefaultTableModel detailModel = new DefaultTableModel(
            new Object[]{"表名（itemKey）", "说明", "WHERE 条件（fixedWhere）", "自定义查询（sql）"}, 0) {
        @Override
        public boolean isCellEditable(int row, int col) {
            return false;
        }
    };
    private final JBTable configTable = table(configModel, new int[]{56, 108, 470, 62, 150});
    private final JBTable detailTable = table(detailModel, new int[]{175, 160, 280, 280});
    private final JBLabel status = new JBLabel("读取所有模块的 SQL 配置...");
    private boolean loaded;
    private boolean loading;

    PatchSqlConfigPanel(Project project, BooleanSupplier dialogDisposed) {
        super(new BorderLayout(0, JBUI.scale(8)));
        this.project = project;
        this.dialogDisposed = dialogDisposed;
        setBorder(JBUI.Borders.empty(8));
        configTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        configTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) showConfig();
        });
        configModel.addTableModelListener(event -> updateStatus());
        configTable.getEmptyText().setText("没有发现脚本配置 XML");
        detailTable.getEmptyText().setText("选择上方的 XML 查看表和查询条件");
        JBSplitter tables = new JBSplitter(true, 0.49f);
        tables.setFirstComponent(new JBScrollPane(configTable));
        tables.setSecondComponent(new JBScrollPane(detailTable));
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(6), 0));
        tools.add(button("全选", () -> setChecked(true)));
        tools.add(button("全不选", () -> setChecked(false)));
        tools.add(button("重新扫描", this::load));
        tools.add(new JBLabel("只在「导出 SQL」及「通过 IDEA 连接数据库导出 SQL」启用时生效"));
        add(tools, BorderLayout.NORTH);
        add(tables, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
    }

    void loadOnce() {
        if (!loaded) load();
    }

    private void load() {
        if (loading) return;
        Set<String> checked = checkedConfigs();
        Set<String> known = new LinkedHashSet<>();
        for (Config config : configs) if (config.isValid()) known.add(config.selectionKey());
        Module[] modules = IdeaProjectGenerateUtil.getProjectModules(project);
        Arrays.sort(modules, Comparator.comparing(Module::getName, String.CASE_INSENSITIVE_ORDER));
        loading = true;
        status.setText("正在读取模块脚本配置…");
        configTable.setEnabled(false);
        ProgressManager.getInstance().run(new Task.Backgroundable(project, "扫描模块数据库脚本配置", true) {
            private final List<Config> found = new ArrayList<>();

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                for (Module module : modules) {
                    indicator.checkCanceled();
                    if (module.isDisposed()) continue;
                    for (File xml : SqlExportConfigFiles.find(module)) {
                        indicator.checkCanceled();
                        indicator.setText2(xml.getPath());
                        try {
                            found.add(new Config(module.getName(), SqlExportConfigFiles.key(xml),
                                    ItemsItemVO.readDeclared(xml), ""));
                        } catch (IOException | RuntimeException error) {
                            found.add(new Config(module.getName(), SqlExportConfigFiles.key(xml), List.of(),
                                    error.getMessage()));
                        }
                    }
                }
            }

            @Override
            public void onSuccess() {
                if (dialogDisposed.getAsBoolean()) return;
                configTable.clearSelection();
                detailModel.setRowCount(0);
                configModel.setRowCount(0);
                configs.clear();
                configs.addAll(found);
                for (Config config : configs) {
                    String key = config.selectionKey();
                    boolean enabled =
                            config.isValid() && (checked == null || !known.contains(key) || checked.contains(key));
                    configModel.addRow(new Object[]{enabled, config.module, config.path, config.items.size(),
                            config.status()});
                }
                loaded = true;
                if (configTable.getRowCount() > 0) configTable.setRowSelectionInterval(0, 0);
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                LogUtil.error("扫描模块数据库脚本配置失败", error);
            }

            @Override
            public void onFinished() {
                loading = false;
                if (dialogDisposed.getAsBoolean()) return;
                configTable.setEnabled(true);
                updateStatus();
            }
        });
    }

    Set<String> checkedConfigs() {
        if (!loaded) return null;
        if (configTable.isEditing()) configTable.getCellEditor().stopCellEditing();
        Set<String> paths = new LinkedHashSet<>();
        for (int row = 0; row < configModel.getRowCount(); row++) {
            if (Boolean.TRUE.equals(configModel.getValueAt(row, 0))) paths.add(configs.get(row).selectionKey());
        }
        return paths;
    }

    boolean isLoading() {
        return loading;
    }

    private void setChecked(boolean checked) {
        if (loading) return;
        if (configTable.isEditing()) configTable.getCellEditor().stopCellEditing();
        for (int row = 0; row < configs.size(); row++) {
            if (configs.get(row).isValid()) configModel.setValueAt(checked, row, 0);
        }
    }

    private void showConfig() {
        detailModel.setRowCount(0);
        int row = configTable.getSelectedRow();
        if (row < 0) return;
        Config config = configs.get(configTable.convertRowIndexToModel(row));
        for (ItemsItemVO item : config.items) {
            detailModel.addRow(new Object[]{item.getItemKey(), item.getItemName(), item.getFixedWhere(),
                    item.getSql()});
        }
    }

    private void updateStatus() {
        if (loading) return;
        if (!loaded) {
            status.setText("尚未读取配置，可点击「重新扫描」");
            return;
        }
        int checked = 0;
        for (int i = 0; i < configModel.getRowCount(); i++)
            if (Boolean.TRUE.equals(configModel.getValueAt(i, 0))) checked++;
        status.setText("已勾选 " + checked + " / " + configs.size() + " 个 XML · 变量在实际导出时解析");
    }

    private static JButton button(String text, Runnable click) {
        JButton button = new JButton(text);
        button.addActionListener(event -> click.run());
        return button;
    }

    private static JBTable table(DefaultTableModel model, int[] widths) {
        JBTable table = new AutoFitJBTable(model) {
            @Override
            public String getToolTipText(MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int col = columnAtPoint(event.getPoint());
                if (row < 0 || col < 0) return null;
                Object value = getValueAt(row, col);
                return value instanceof String && !((String) value).isBlank() ? (String) value : null;
            }
        };
        table.setAutoCreateRowSorter(true);
        for (int col = 0; col < widths.length; col++)
            table.getColumnModel().getColumn(col).setPreferredWidth(JBUI.scale(widths[col]));
        table.getColumnModel().getColumn(0).setMinWidth(JBUI.scale(widths[0]));
        return table;
    }

    private static final class Config {
        final String module;
        final String path;
        final List<ItemsItemVO> items;
        final String error;

        Config(String module, String path, List<ItemsItemVO> items, String error) {
            this.module = module;
            this.path = path;
            this.items = items;
            this.error = error == null ? "读取失败" : error;
        }

        boolean isValid() {
            return error.isEmpty() && !items.isEmpty();
        }

        String selectionKey() {
            return SqlExportConfigFiles.selectionKey(module, path);
        }

        String status() {
            return !error.isEmpty() ? error : items.isEmpty() ? "无表配置" : "可导出";
        }
    }
}
