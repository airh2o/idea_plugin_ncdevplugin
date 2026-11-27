package com.air.nc5dev.ui.executesqlfile;

import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.ui.DialogForm;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.FileUtil;
import com.air.nc5dev.ui.SearchTableFieldDialog;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.ExceptionUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.util.searchfulldatabase.SearchResultVO;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.alibaba.fastjson.JSON;
import com.google.common.base.Joiner;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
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

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JSeparator;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.LineBorder;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.Vector;
import java.util.stream.Collectors;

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
public class ExecuteSqlFileDialog extends DialogWrapper {
    JComponent contentPane;
    Project project;
    JTextField textField_errorFile;
    JTextField textField_sucessFile;
    JTextArea textArea_msg;
    JTextField textField_sqlFile;
    JTextField textField_savePath;
    JBCheckBox checkBox_autoCommit;
    JBCheckBox checkBox_skipErrorLine;
    JProgressBar threadProgressBar;
    JBTable table_result;
    DefaultTableModel tableModel_result;
    JComboBox comboBox_dataSourceIndex;
    JComboBox comboBox_LikeType;
    JButton button_execute;
    JButton button_commit;
    Connection connection = null;
    public static volatile ExecuteSqlFileDialog me = null;

    public ExecuteSqlFileDialog(Project project) {
        super(project);
        this.project = project;
        init();
        setTitle("执行SQL脚本:(必须一个SQL一行!)文件必须UTF-8编码防止乱码！！！");
    }

    public JComponent getContentPane() {
        return createCenterPanel();
    }

    @Nullable
    @Override
    protected JComponent createCenterPanel() {
        if (contentPane == null) {
            contentPaneInit();
        }

        return this.contentPane;
    }

    private void contentPaneInit() {
        JBTabbedPane jtab = new JBTabbedPane();
        contentPane = jtab;
        JBLabel label_2;
        JBPanel panel2;
        JBPanel panel5;
        JLabel label_6;
        {

            JBPanel jbxxp = new JBPanel();
            // 让文件选择、连接和结果区随窗体布局，长路径可在扩展后的控件内查看。
            // Resize file selection, connection controls, and results with the dialog so longer paths fit.
            DialogForm.install(jbxxp);
            JBScrollPane jbxx = new JBScrollPane(jbxxp);
            jbxx.setAutoscrolls(true);
            jtab.addTab("配置", jbxx);

            JLabel label = new JBLabel("进度:");
            DialogForm.addControl(jbxxp, label, 0, 0, 1);
            threadProgressBar = new JProgressBar();
            // threadProgressBar.setForeground(Color.BLACK);
            threadProgressBar.setStringPainted(true);
            DialogForm.addInput(jbxxp, threadProgressBar, 1, 0, 0);

            label = new JBLabel("要执行的SQL文件:");
            DialogForm.addControl(jbxxp, label, 0, 1, 1);
            textField_sqlFile = new JBTextField();
            DialogForm.addInput(jbxxp, textField_sqlFile, 1, 1, 1);
            JButton button_selectSqlFile = new JButton("选择文件");
            button_selectSqlFile.addActionListener(new ActionListener() {
                public void actionPerformed(ActionEvent e) {
                    JFileChooser fileChooser = new JFileChooser(getProject().getBasePath());
                    fileChooser.setDialogTitle("选择SQL文件(可多选):");
                    fileChooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
                    fileChooser.setMultiSelectionEnabled(true);
                    int flag = fileChooser.showOpenDialog(null);
                    if (flag != JFileChooser.APPROVE_OPTION) {
                        return;
                    }

                    File[] fs = fileChooser.getSelectedFiles();
                    if (CollUtil.isEmpty(fs)) {
                        return;
                    }

                    textField_sqlFile.setText(Arrays.stream(fs).map(f -> f.getPath()).collect(Collectors.joining("?")));
                }
            });
            DialogForm.addControl(jbxxp, button_selectSqlFile, 2, 1, 0);

            label = new JBLabel("执行成功SQL语句记录文件:");
            DialogForm.addControl(jbxxp, label, 0, 2, 1);
            textField_sucessFile = new JBTextField();
            textField_sucessFile.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() > 1) {
                        IoUtil.tryOpenFileExpolor(new File(textField_sucessFile.getText()));
                    }
                }
            });
            DialogForm.addInput(jbxxp, textField_sucessFile, 1, 2, 0);

            label = new JBLabel("执行失败SQL语句记录文件:");
            DialogForm.addControl(jbxxp, label, 0, 3, 1);
            textField_errorFile = new JBTextField();
            textField_errorFile.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() > 1) {
                        IoUtil.tryOpenFileExpolor(new File(textField_errorFile.getText()));
                    }
                }
            });
            DialogForm.addInput(jbxxp, textField_errorFile, 1, 3, 0);

            label = new JBLabel("数据源:");
            DialogForm.addControl(jbxxp, label, 0, 4, 1);
            final List<NCDataSourceVO> dataSourceVOS = NCPropXmlUtil.readDataSources(getProject());
            comboBox_dataSourceIndex = new JComboBox(new Vector(
                    dataSourceVOS.stream()
                            .map(v -> v.getDataSourceName() + '/' + v.getUser())
                            .collect(Collectors.toList())
            ));
            comboBox_dataSourceIndex.setSelectedIndex(NCPropXmlUtil.getDefaultDataSourceIndex(getProject(),
                    dataSourceVOS));
            DialogForm.addInput(jbxxp, comboBox_dataSourceIndex, 1, 4, 1);
            JButton button_TestDb = TemporaryDatabaseDialog.testButton(project,
                    () -> TemporaryDatabaseDialog.selected(comboBox_dataSourceIndex,
                            index -> NCPropXmlUtil.getDataSource(getProject(), index)));
            DialogForm.addControl(jbxxp, button_TestDb, 2, 4, 1);
            DialogForm.addControl(jbxxp,
                    TemporaryDatabaseDialog.selectorButton(project, comboBox_dataSourceIndex), 3, 4, 0);

            label = new JBLabel("是否忽略错误行:");
            DialogForm.addControl(jbxxp, label, 0, 5, 1);
            checkBox_skipErrorLine = new JBCheckBox();
            checkBox_skipErrorLine.setSelected(true);
            DialogForm.addControl(jbxxp, checkBox_skipErrorLine, 1, 5, 0);

            label = new JBLabel("是否自动提交:");
            DialogForm.addControl(jbxxp, label, 0, 6, 1);
            checkBox_autoCommit = new JBCheckBox();
            checkBox_autoCommit.setSelected(false);
            DialogForm.addControl(jbxxp, checkBox_autoCommit, 1, 6, 0);

            label = new JBLabel("查询结果:");
            DialogForm.addControl(jbxxp, label, 0, 7, 1);
            tableModel_result = new DefaultTableModel(new Object[]{"序号", "是否成功", "影响行数", "SQL"}, 0);
            table_result = new AutoFitJBTable(tableModel_result);
            JBScrollPane jbScrollPane = new JBScrollPane(table_result);
            jbScrollPane.setAutoscrolls(true);
            table_result.setBorder(LineBorder.createBlackLineBorder());
            table_result.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
            table_result.addMouseListener(new MySelectFileTableMouseAdpaterImpl(this));
            DialogForm.addContent(jbxxp, jbScrollPane, 8);

            button_execute = new JButton("执行");
            button_execute.addActionListener(e -> {
                onExecute();
            });
            DialogForm.addControl(jbxxp, button_execute, 1, 7, 1);

            button_commit = new JButton("结束事务(关闭连接)");
            button_commit.addActionListener(e -> {
                boolean commit = Messages.showYesNoDialog("确定 提交事务, 取消 回滚事务!"
                        , "请选择提交还是回滚:", Messages.getQuestionIcon()) != Messages.OK;

                try {
                    if (connection != null) {
                        if (commit) {
                            connection.commit();
                            textArea_msg.append("提交事务完成!!\n");
                        } else {
                            connection.rollback();
                            textArea_msg.append("回滚事务完成!!\n");
                        }
                    }
                } catch (Throwable ex) {
                    ex.printStackTrace();
                    LogUtil.error("数据库出错:" + ex.toString(), ex);
                    RuntimeException e2 = new RuntimeException(
                            "数据库出错:" + ex.toString()
                                    + "，错误栈:" + ExceptionUtil.toString(ExceptionUtil.getTopCase(ex))
                            , ex);
                    e2.setStackTrace(ex.getStackTrace());
                    throw e2;
                }
                IoUtil.close(connection);
                button_commit.setEnabled(false);
            });
            button_commit.setEnabled(false);
            DialogForm.addControl(jbxxp, button_commit, 2, 7, 0);

            label = new JBLabel("日志:");
            DialogForm.addControl(jbxxp, label, 0, 9, 0);
            textArea_msg = new JBTextArea();
            jbScrollPane = new JBScrollPane(textArea_msg);
            jbScrollPane.setAutoscrolls(true);
            textArea_msg.setEnabled(true);
            textArea_msg.setEditable(true);
            textArea_msg.setLineWrap(true);
            DialogForm.addContent(jbxxp, jbScrollPane, 10);
        }

        //设置点默认值
        initDefualtValues();
    }

    public void initDefualtValues() {
        checkBox_autoCommit.setSelected(false);
        textField_errorFile.setText(new File(System.getProperty("user.dir") + File.separator + "错误sql_"
                + StringUtil.replaceAll(DateUtil.now(), ":", "-") + ".sql").getPath());
        textField_sucessFile.setText(new File(System.getProperty("user.dir") + File.separator + "成功sql_"
                + StringUtil.replaceAll(DateUtil.now(), ":", "-") + ".sql").getPath());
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

    volatile List<SearchResultVO> SearchResultVOs;

    public void setSelectTableDatas(List<SearchResultVO> rows) {
        setSearchResultVOs(rows);

        SwingUtilities.invokeLater(() -> {
            while (tableModel_result.getRowCount() > 0) {
                tableModel_result.removeRow(0);
            }

            for (SearchResultVO row : rows) {
                Vector v = new Vector();
                v.add(row.isSelect());
                v.add(row.getRow());
                v.add(row.getTable());
                v.add(row.getField());
                v.add(row.getSql());
                tableModel_result.addRow(v);
            }

            fitTableColumns(table_result);
        });
    }

    /***
     *   点击了确认，开始导出补丁包        <br>
     *           <br>
     *           <br>
     * @author air Email: 209308343@qq.com
     * @date 2019/12/25 0025 16:17
     * @Param []
     * @return void
     */
    public void onExecute() {
        String ps = textField_sqlFile.getText();
        if (StringUtil.isBlank(ps)) {
            return;
        }

        List<File> sqls = StringUtil.split(ps, '?').stream()
                .filter(s -> StringUtil.isNotBlank(s))
                .map(s -> new File(s))
                .collect(Collectors.toList());
        if (CollUtil.isEmpty(sqls)) {
            return;
        }

        if (Messages.showYesNoDialog("你确定开始执行脚本?"
                , "警告", Messages.getQuestionIcon()) != Messages.OK) {
            return;
        }

        // 执行时读取当前选中的连接，使临时连接和默认源走同一个 SQL 执行入口。
        // Resolve the connection at execution time so both temporary and default sources use the same SQL execution
        // path.
        final NCDataSourceVO dataSourceVO = TemporaryDatabaseDialog.selected(comboBox_dataSourceIndex,
                index -> NCPropXmlUtil.getDataSource(getProject(), index));
        if (dataSourceVO == null) {
            Messages.showErrorDialog(getProject(), "请选择 NC 数据源或录入临时连接", "执行 SQL");
            return;
        }
        ConnectionUtil.initDataSourceClass(
                dataSourceVO
                , project
                , contentPane);

        button_execute.setText("停止执行");
        Task.Backgroundable backgroundable = new Task.Backgroundable(project, "执行中...请稍后...") {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicator.setText("正在搜索数据库...");
                indicator.setIndeterminate(true);
                long s = System.currentTimeMillis();
                Statement statement = null;
                List<String> sqlStrs = new LinkedList<>();
                Set<Integer> okIndexs = new HashSet<>();
                IoUtil.close(connection);

                try {
                    button_execute.setEnabled(false);

                    indicator.setText("读取SQL文件内容中...");
                    for (File f : sqls) {
                        List<String> ls = FileUtil.readUtf8Lines(f);
                        indicator.setText("读取SQL文件内容中:" + f.getPath() + " ,行数:" + ls.size());
                        if (CollUtil.isEmpty(ls)) {
                            continue;
                        }

                        sqlStrs.addAll(ls);
                    }

                    indicator.setText("读取SQL文件内容完成行数:" + sqlStrs.size());
                    if (CollUtil.isEmpty(sqlStrs)) {
                        return;
                    }
                    SwingUtilities.invokeLater(() -> {
                        threadProgressBar.setMinimum(0);
                        threadProgressBar.setValue(0);
                        threadProgressBar.setMaximum(sqlStrs.size() - 1);
                    });

                    connection = ConnectionUtil.getConn(dataSourceVO);
                    connection.setAutoCommit(checkBox_autoCommit.isSelected());
                    statement = connection.createStatement();
                    for (int i = 0; i < sqlStrs.size(); i++) {
                        final int ii = i;
                        SwingUtilities.invokeLater(() -> {
                            threadProgressBar.setValue(ii);
                            textArea_msg.append(String.format("一共 %s 行, 当前 %s 行, 剩余 %s 行\n"
                                    , sqlStrs.size(), ii + 1, sqlStrs.size() - ii - 1));
                        });

                        String sqlOrgin = sqlStrs.get(i);
                        if (sqlOrgin.charAt(sqlOrgin.length() - 1) == ';') {
                            sqlOrgin = sqlOrgin.substring(0, sqlOrgin.length() - 1);
                        }
                        String sql = sqlOrgin;
                        indicator.setText(sql);
                        try {
                            int x = statement.executeUpdate(sql);
                            okIndexs.add(i);
                            Vector v = new Vector();
                            v.add(tableModel_result.getRowCount() + 1);
                            v.add("成功");
                            v.add("" + x);
                            v.add(sql);
                            SwingUtilities.invokeLater(() -> {
                                tableModel_result.addRow(v);
                                fitTableColumns(table_result);
                            });
                        } catch (Throwable e) {
                            String msg = "执行sql出错:" + e.getMessage() + " ,SQL=" + sql + "\n";
                            indicator.setText(msg);

                            Vector v = new Vector();
                            v.add(tableModel_result.getRowCount() + 1);
                            v.add("失败");
                            v.add(e.toString());
                            v.add(sql);

                            SwingUtilities.invokeLater(() -> {
                                textArea_msg.append(msg);
                                tableModel_result.addRow(v);
                                fitTableColumns(table_result);
                            });

                            if (!checkBox_skipErrorLine.isSelected()) {
                                RuntimeException ex = new RuntimeException(
                                        "执行sql出错:" + e.toString()
                                                + "，错误栈:" + ExceptionUtil.toString(ExceptionUtil.getTopCase(e))
                                        , e);
                                ex.setStackTrace(e.getStackTrace());
                                throw ex;
                            }
                        }
                    }


                } catch (Throwable e) {
                    e.printStackTrace();
                    String msg =
                            "执行sql出错:" + e.toString() + "，错误栈:" + ExceptionUtil.toString(ExceptionUtil.getTopCase(e));
                    LogUtil.error(msg, e);
                    RuntimeException ex = new RuntimeException(msg, e);
                    indicator.setText(msg);

                    ex.setStackTrace(e.getStackTrace());
                    throw ex;
                } finally {
                    IoUtil.close(statement);
                    button_execute.setEnabled(true);
                    button_execute.setText("执行");

                    if (checkBox_autoCommit.isSelected()) {
                        try {
                            connection.commit();
                        } catch (Throwable ex) {
                            ex.printStackTrace();
                            String msg = "数据库出错:" + ex.toString()
                                    + "，错误栈:" + ExceptionUtil.toString(ExceptionUtil.getTopCase(ex));
                            LogUtil.error(msg, ex);
                            RuntimeException e2 = new RuntimeException(msg, ex);
                            indicator.setText(msg);
                            e2.setStackTrace(ex.getStackTrace());
                            throw e2;
                        }
                        IoUtil.close(connection);
                        button_commit.setEnabled(false);
                        return;
                    }
                    button_commit.setEnabled(true);

                    try {
                        File ok = null;
                        File err = null;
                        if (StringUtil.isNotBlank(textField_sucessFile.getText())) {
                            ok = new File(textField_sucessFile.getText());
                        }
                        if (StringUtil.isNotBlank(textField_errorFile.getText())) {
                            err = new File(textField_errorFile.getText());
                        }
                        for (int i = 0; i < sqlStrs.size(); i++) {
                            if (okIndexs.contains(i)) {
                                if (ok != null) {
                                    FileUtil.appendUtf8String(sqlStrs.get(i), ok);
                                }
                            } else {
                                if (err != null) {
                                    FileUtil.appendUtf8String(sqlStrs.get(i), err);
                                }
                            }
                        }
                    } catch (Throwable e) {
                    }

                    textArea_msg.append("执行结束\n");
                }
            }
        };
        backgroundable.setCancelText("停止");
        backgroundable.setCancelTooltipText("停止");
        ProgressManager.getInstance().run(backgroundable);
    }


    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return this.getClass().getName();
    }

    private void onCancel() {
        dispose();
    }

    @Data
    @AllArgsConstructor
    public static class MySelectFileTableMouseAdpaterImpl extends MouseAdapter {
        ExecuteSqlFileDialog dialog;

        @Override
        public void mousePressed(MouseEvent me) {
            if (SwingUtilities.isRightMouseButton(me)) {
                final int row = dialog.table_result.rowAtPoint(me.getPoint());
                System.out.println("row:" + row);
                if (row != -1) {
                    final int column = dialog.table_result.columnAtPoint(me.getPoint());

                    final JPopupMenu popup = new JPopupMenu();

                    JMenuItem item = new JMenuItem("查找");
                    popup.add(item);
                    item.addActionListener(event -> {
                        new SearchTableFieldDialog(dialog.getProject(), dialog.getTable_result()).show();
                    });

                    JMenuItem selectAllOrNot = new JMenuItem("全选/全消");

                    selectAllOrNot.addActionListener(new ActionListener() {
                        public void actionPerformed(ActionEvent e) {
                            //高亮选择指定的行
                            List<SearchResultVO> ds = dialog.getSearchResultVOs();
                            if (ds != null) {
                                for (SearchResultVO d : ds) {
                                    d.setSelect(!d.isSelect());
                                }
                                dialog.setSelectTableDatas(ds);
                            }
                            // patcherDialog.selectTable.setRowSelectionInterval(row, row);
                        }
                    });
                    popup.add(selectAllOrNot);
                    popup.add(new JSeparator());

                    JMenuItem copyAll = new JMenuItem("复制全部");
                    popup.add(copyAll);
                    copyAll.addActionListener(new ActionListener() {
                        public void actionPerformed(ActionEvent e) {
                            System.out.println("复制全部");
                            setSysClipboardText(Joiner.on('\n').skipNulls().join(
                                    dialog.getSearchResultVOs().stream()
                                            .map(r -> r.getSql())
                                            .collect(Collectors.toSet())
                            ));
                        }

                        /**
                         * 将字符串复制到剪切板。
                         */
                        public void setSysClipboardText(String writeMe) {
                            try {
                                Clipboard clip = Toolkit.getDefaultToolkit().getSystemClipboard();
                                Transferable tText = new StringSelection(writeMe);
                                clip.setContents(tText, null);
                            } catch (Throwable e) {
                            }
                        }
                    });

                    JMenuItem copy = new JMenuItem("复制行");
                    popup.add(copy);
                    copy.addActionListener(new ActionListener() {
                        public void actionPerformed(ActionEvent e) {
                            System.out.println("复制行");
                            setSysClipboardText(dialog.getSearchResultVOs().get(row).getSql());
                        }

                        /**
                         * 将字符串复制到剪切板。
                         */
                        public void setSysClipboardText(String writeMe) {
                            try {
                                Clipboard clip = Toolkit.getDefaultToolkit().getSystemClipboard();
                                Transferable tText = new StringSelection(writeMe);
                                clip.setContents(tText, null);
                            } catch (Throwable e) {
                            }
                        }
                    });

                    JMenuItem edit = new JMenuItem("编辑");
                    popup.add(edit);
                    edit.addActionListener(new ActionListener() {
                        public void actionPerformed(ActionEvent e) {
                            System.out.println("编辑");
                            dialog.table_result.clearSelection(); //清除高亮选择状态
                            dialog.table_result.editCellAt(row, column); //设置某列为可编辑
                        }
                    });

                    JMenuItem calcel = new JMenuItem("删行");
                    calcel.addActionListener(new ActionListener() {
                        public void actionPerformed(ActionEvent e) {
                            List<SearchResultVO> ds = dialog.getSearchResultVOs();
                            if (ds != null && ds.size() > row) {
                                ds.remove(row);
                                dialog.setSelectTableDatas(ds);
                            }
                        }
                    });
                    popup.add(new JSeparator());
                    popup.add(calcel);
                    popup.show(me.getComponent(), me.getX(), me.getY());
                }
            }
        }
    }

}
