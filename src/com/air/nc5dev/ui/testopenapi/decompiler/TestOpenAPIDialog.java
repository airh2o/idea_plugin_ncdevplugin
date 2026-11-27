package com.air.nc5dev.ui.testopenapi.decompiler;

import com.air.nc5dev.ui.DialogForm;
import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.decompiler.DecompilerUtil;
import com.air.nc5dev.ui.MyTableCellEditor;
import com.air.nc5dev.ui.MyTableRenderer;
import com.air.nc5dev.ui.SearchTableFieldDialog;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.ui.table.JBTable;
import lombok.AllArgsConstructor;
import lombok.Data;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import java.awt.Checkbox;
import java.awt.Color;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.Enumeration;
import java.util.Set;
import java.util.Vector;

/***
 *     弹框UI        <br>
 *           <br>
 *           <br>
 *           <br>
 * @author air Email: 209308343@qq.com
 * @date 2019/12/25 0025 15:29
 * @Param
 * @return
 */
@Data
public class TestOpenAPIDialog extends DialogWrapper {
    JBTabbedPane contentPane;
    JBPanel panel_main;
    DefaultComboBoxModel<NCDataSourceVO> comboBoxModelDb;
    ComboBox comboBoxDb;
    JBTextArea textFieldSerach;
    JButton buttonSearch;
    JBLabel labelInfo;
    JBTextField home;
    JBTextField out;
    JBTextField encoding;
    JBCheckBox outlog;
    JBCheckBox jarname;
    JBTable paths;
    DefaultTableModel pathsTableModel;
    int height = 300;
    int width = 700;
    Project project;
    long start;

    public TestOpenAPIDialog(Project project) {
        super(project);
        this.project = project;
        createCenterPanel();
        init();
        setOKActionEnabled(false);
        setCancelButtonText("取消");
        setTitle("测试OPENAPI接口");
    }

    private void createCenterPanel0() throws Exception {
        JBTabbedPane jtab = new JBTabbedPane();
        contentPane = jtab;
        {

            panel_main = new JBPanel();
            // 用共享布局组织 OpenAPI 参数和结果，避免高缩放下控件重叠。
            // Lay out OpenAPI inputs and results with the shared form to prevent overlap at higher display scaling.
            DialogForm.install(panel_main);
            jtab.addTab("选项", panel_main);

         /*   final List<NCDataSourceVO> dataSourceVOS = NCPropXmlUtil.getDataSourceVOS(getProject());
            comboBoxModelDb = new DefaultComboBoxModel<>(new Vector(
                    dataSourceVOS.stream()
                            .map(v -> v.getDataSourceName() + '/' + v.getUser())
                            .collect(Collectors.toList())
            ));

            JBLabel label = new JBLabel("数据源:");
            panel_main.add(label);
            comboBoxDb = new ComboBox(comboBoxModelDb);
            panel_main.add(comboBoxDb);*/

            labelInfo = new JBLabel();
            DialogForm.addControl(panel_main, labelInfo, 0, 0, 0);

            JBLabel label = new JBLabel();
            label.setText("NCHOME:");
            DialogForm.addControl(panel_main, label, 0, 1, 1);
            home = new JBTextField();
            home.setEditable(true);
            home.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    loadPaths();
                }
            });
            DialogForm.addInput(panel_main, home, 1, 1, 0);

            label = new JBLabel();
            label.setText("输出路径:");
            DialogForm.addControl(panel_main, label, 0, 2, 1);
            out = new JBTextField();
            out.setEditable(true);
            DialogForm.addInput(panel_main, out, 1, 2, 0);

            outlog = new JBCheckBox("输出日志文件");
            outlog.setEnabled(true);
            outlog.setSelected(false);
            DialogForm.addControl(panel_main, outlog, 0, 3, 1);

            jarname = new JBCheckBox("Jar文件名作为文件夹");
            jarname.setEnabled(true);
            jarname.setSelected(false);
            DialogForm.addInput(panel_main, jarname, 1, 3, 0);

            label = new JBLabel();
            label.setText("输出文件编码:");
            DialogForm.addControl(panel_main, label, 0, 4, 1);
            encoding = new JBTextField();
            encoding.setEditable(true);
            DialogForm.addInput(panel_main, encoding, 1, 4, 1);

            buttonSearch = new JButton("启动反编译");
            DialogForm.addControl(panel_main, buttonSearch, 2, 4, 0);
            buttonSearch.addActionListener(e -> execute());

            Vector heads = new Vector();
            heads.add("选择");
            heads.add("路径");
            heads.add("状态");
            pathsTableModel = new DefaultTableModel(heads, 0);
            paths = new AutoFitJBTable(pathsTableModel);
            paths.setBorder(LineBorder.createBlackLineBorder());
            paths.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
            paths.addMouseListener(new MySelectFileTableMouseAdpaterImpl(this, paths));
            // 对每一列设置单元格渲染器
            MyTableRenderer cellRenderer = new MyTableRenderer();
            cellRenderer.getSelectColorIndex().put(0, new Color(170, 200, 140));
            cellRenderer.getUnSelectColorIndex().put(0, new Color(150, 50, 50));
            cellRenderer.getColumn2ToolTipTextMap().put(0, "勾选的才会被反编译");
            for (int i = 0; i < paths.getColumnCount(); i++) {
                paths.getColumnModel().getColumn(i).setCellRenderer(cellRenderer);
            }
            paths.getColumnModel().getColumn(0).setCellEditor(new MyTableCellEditor(this, new JBCheckBox()));
            //textFieldSerach.setLineWrap(true);
            JBScrollPane jbScrollPane = new JBScrollPane(paths);
            DialogForm.addContent(panel_main, jbScrollPane, 5);

            textFieldSerach = new JBTextArea();
            textFieldSerach.setEditable(true);
            textFieldSerach.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getID() != MouseEvent.BUTTON1) {
                        final JPopupMenu popup = new JPopupMenu();
                        JMenuItem item = new JMenuItem((getDecompilerUtil().isAutoLogScr() ? "关闭" : "打开 ") + "自动滚动");
                        popup.add(item);
                        item.addActionListener(event -> {
                            getDecompilerUtil().setAutoLogScr(!getDecompilerUtil().isAutoLogScr());
                        });

                        popup.show(e.getComponent(), e.getX(), e.getY());
                    }
                }
            });
            //textFieldSerach.setLineWrap(true);
            JBScrollPane jbScrollPane2 = new JBScrollPane(textFieldSerach);
            DialogForm.addContent(panel_main, jbScrollPane2, 6);
        }

        //设置点默认值
        initDefualtValues();
    }

    public void loadPaths() {
        Set<File> ps = DecompilerUtil.loadPaths(home.getText());
        //   textFieldSerach.append("匹配到路径列表： \n");
        clearTable();
        for (File p : ps) {
            //  textFieldSerach.append(p.getPath() + "\n");
            Vector v = new Vector();
            v.add(true);
            v.add(p.getPath());
            v.add("待处理");
            pathsTableModel.addRow(v);
        }

        fitTableColumns(paths);
    }

    public void clearTable() {
        while (pathsTableModel.getRowCount() > 0) {
            pathsTableModel.removeRow(0);
        }
    }

    /**
     *
     */
    @Override
    protected void doOKAction() {
        try {
            execute();
        } finally {
            close(1);
        }
    }

    private void execute() {
        start = System.currentTimeMillis();
        Task.Backgroundable backgroundable = new Task.Backgroundable(project, "正在生成...耗时会比较长...完成后会自动打开...请耐心等待") {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    getButtonSearch().setEnabled(false);
                    //  getOKAction().setEnabled(false);
                    getCancelAction().setEnabled(false);

                    startTask(indicator);
                } catch (Throwable e) {
                    LogUtil.error(e.getMessage(), e);
                    decompilerUtil = null;
                } finally {
                    getButtonSearch().setEnabled(true);
                    //getOKAction().setEnabled(true);
                    getCancelAction().setEnabled(true);
                }
            }
        };
        backgroundable.setCancelText("停止任务");
        backgroundable.setCancelTooltipText("停止这个任务");
        ProgressManager.getInstance().run(backgroundable);
    }

    DecompilerUtil decompilerUtil;

    private void startTask(ProgressIndicator indicator) {

    }

    private void stopTask() {
        if (decompilerUtil != null) {
            decompilerUtil.getIndicator().cancel();
        }
    }

    @Override
    public void doCancelAction() {
        stopTask();
        super.doCancelAction();
    }

    @Override
    protected JComponent createCenterPanel() {
        if (contentPane == null) {
            try {
                createCenterPanel0();
            } catch (Exception e) {
                e.printStackTrace();
                LogUtil.error(e.getMessage(), e);
            }
        }

        return this.contentPane;
    }

    public void initDefualtValues() {
        try {
            home.setText(ProjectNCConfigUtil.getNCHomePath(getProject()));
            out.setText(home.getText() + File.separatorChar + "decom");
            encoding.setText("GBK");
            textFieldSerach.setText("");
            labelInfo.setText("点击启动反编译按钮，开始执行");

            loadPaths();
        } catch (Throwable e) {
            e.printStackTrace();
            LogUtil.error(e.getMessage(), e);
        }
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return this.getClass().getName();
    }

    private void onCancel() {
        dispose();
    }

    public void fitTableColumns(JTable myTable) {
        if (myTable == null) {
            return;
        }
        JTableHeader header = myTable.getTableHeader();
        int rowCount = myTable.getRowCount();
        Enumeration columns = myTable.getColumnModel().getColumns();
        while (columns.hasMoreElements()) {
            TableColumn column = (TableColumn) columns.nextElement();
            int col = header.getColumnModel().getColumnIndex(column.getIdentifier());
            int width = (int) myTable.getTableHeader().getDefaultRenderer()
                    .getTableCellRendererComponent(myTable, column.getIdentifier()
                            , false, false, -1, col).getPreferredSize().getWidth();
            for (int row = 0; row < rowCount; row++) {
                int preferedWidth = (int) myTable.getCellRenderer(row, col).getTableCellRendererComponent(myTable,
                        myTable.getValueAt(row, col), false, false, row, col).getPreferredSize().getWidth();
            }
            header.setResizingColumn(column); // 此行很重要
            column.setWidth(width + myTable.getIntercellSpacing().width + 5);
        }
    }

    @Data
    @AllArgsConstructor
    public static class MySelectFileTableMouseAdpaterImpl extends MouseAdapter {
        TestOpenAPIDialog patcherDialog;
        JTable table;

        @Override
        public void mousePressed(MouseEvent me) {
            if (SwingUtilities.isRightMouseButton(me)) {
                final int row = table.rowAtPoint(me.getPoint());
                if (row < 0) {
                    return;
                }

                final int column = table.columnAtPoint(me.getPoint());
                boolean isCheckbox = false;
                Component tableCellRendererComponent =
                        table.getColumnModel().getColumn(column).getCellRenderer().getTableCellRendererComponent(table
                                , table.getValueAt(row, column)
                                , true
                                , true
                                , row
                                , column);
                if (tableCellRendererComponent != null) {
                    if (JCheckBox.class.isAssignableFrom(tableCellRendererComponent.getClass())
                            || Checkbox.class.isAssignableFrom(tableCellRendererComponent.getClass())) {
                        isCheckbox = true;
                    }
                }

                final JPopupMenu popup = new JPopupMenu();
                JMenuItem item = new JMenuItem("查找");
                popup.add(item);
                item.addActionListener(event -> {
                    new SearchTableFieldDialog(getPatcherDialog().getProject(), table).show();
                });

                JMenuItem selectAllOrNot = new JMenuItem("反选");
                final boolean isCheckboxFinal = isCheckbox;
                selectAllOrNot.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        //高亮选择指定的行
                        DefaultTableModel tableModel = (DefaultTableModel) table.getModel();
                        for (int i = 0; i < tableModel.getRowCount(); i++) {
                            if ("true".equals(tableModel.getDataVector().get(i).get(column))
                                    || Boolean.TRUE.equals(tableModel.getDataVector().get(i).get(column))) {
                                table.setValueAt(false, i, isCheckboxFinal ? column : 0);
                            } else {
                                table.setValueAt(true, i, isCheckboxFinal ? column : 0);
                            }
                        }
                        // table.setRowSelectionInterval(row, row);
                    }
                });
                popup.add(selectAllOrNot);

                selectAllOrNot = new JMenuItem("全选/全消");
                selectAllOrNot.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        //高亮选择指定的行
                        DefaultTableModel tableModel = (DefaultTableModel) table.getModel();
                        boolean is = "true".equals(tableModel.getDataVector().get(0).get(column))
                                || Boolean.TRUE.equals(tableModel.getDataVector().get(0).get(column));
                        for (int i = 0; i < tableModel.getRowCount(); i++) {
                            table.setValueAt(!is, i, isCheckboxFinal ? column : 0);
                        }
                        // table.setRowSelectionInterval(row, row);
                    }
                });
                popup.add(selectAllOrNot);
                popup.add(new JSeparator());

                JMenuItem edit = new JMenuItem("编辑");
                popup.add(edit);
                edit.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        table.clearSelection(); //清除高亮选择状态
                        table.editCellAt(row, column); //设置某列为可编辑
                    }
                });

                JMenuItem calcel = new JMenuItem("删行");
                calcel.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        ((DefaultTableModel) table.getModel()).removeRow(row);
                    }
                });
                popup.add(new JSeparator());
                popup.add(calcel);
                popup.show(me.getComponent(), me.getX(), me.getY());
            }
        }
    }

}
