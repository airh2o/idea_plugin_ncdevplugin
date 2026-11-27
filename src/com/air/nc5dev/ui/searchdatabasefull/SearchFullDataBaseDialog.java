package com.air.nc5dev.ui.searchdatabasefull;

import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.MyTableCellEditor;
import com.air.nc5dev.ui.MyTableRenderer;
import com.air.nc5dev.ui.SearchTableFieldDialog;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.ConvertUtil;
import com.air.nc5dev.util.ExceptionUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.util.searchfulldatabase.DbConnectionFactory;
import com.air.nc5dev.util.searchfulldatabase.SearchFullDatabaseConfigVO;
import com.air.nc5dev.util.searchfulldatabase.SearchResultVO;
import com.air.nc5dev.util.searchfulldatabase.TaskFather;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.alibaba.fastjson.JSON;
import com.google.common.base.Joiner;
import com.google.common.base.Splitter;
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
import java.sql.Connection;
import java.util.Enumeration;
import java.util.List;
import java.util.Vector;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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
public class SearchFullDataBaseDialog extends DialogWrapper {
    JComponent contentPane;
    Project project;
    JTextField textField_selectAllTableSql;
    JTextField textField_key;
    JTextArea textArea_msg;
    JTextField textField_skipColumns;
    JTextField textField_threadNum;
    JTextField textField_hotwebsProject;
    JTextField textField_savePath;
    JBCheckBox checkBox_fastQuery;
    JBCheckBox checkBox_async;
    JProgressBar threadProgressBar;
    JBTable selectTable;
    DefaultTableModel defaultTableModel;
    JComboBox comboBox_dataSourceIndex;
    JComboBox comboBox_LikeType;
    JButton button_Search;
    AtomicReference<TaskFather> taskFatherAtomicReference = new AtomicReference<>();

    public static volatile SearchFullDataBaseDialog me = null;

    public SearchFullDataBaseDialog(Project project) {
        super(project);
        this.project = project;
        init();
        setTitle("数据库表内容全局模糊搜索");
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
            // 将全库搜索的连接与匹配条件放在可伸缩结果区上方，多个结果面板保留各自滚动。
            // Place database and matching options above expandable results areas with independent scrolling.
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

            label = new JBLabel("搜索内容:");
            DialogForm.addControl(jbxxp, label, 0, 1, 1);
            textField_key = new JBTextField();
            DialogForm.addInput(jbxxp, textField_key, 1, 1, 0);

            label = new JBLabel("查询数据库所有表名称的sql:");
            DialogForm.addControl(jbxxp, label, 0, 2, 1);
            textField_selectAllTableSql = new JBTextField();
            DialogForm.addInput(jbxxp, textField_selectAllTableSql, 1, 2, 0);

            label = new JBLabel("跳过列名(列名的某部分contains判断)多个用英文,隔开:");
            DialogForm.addControl(jbxxp, label, 0, 3, 1);
            textField_skipColumns = new JBTextField();
            DialogForm.addInput(jbxxp, textField_skipColumns, 1, 3, 0);

            label = new JBLabel("数据源:");
            DialogForm.addControl(jbxxp, label, 0, 4, 1);
            final List<NCDataSourceVO> dataSourceVOS = NCPropXmlUtil.readDataSources(getProject());
            comboBox_dataSourceIndex = new JComboBox(new Vector(
                    dataSourceVOS.stream()
                            .map(v -> v.getDataSourceName() + '/' + v.getUser())
                            .collect(Collectors.toList())
            ));
            comboBox_dataSourceIndex.setSelectedIndex(NCPropXmlUtil.getDefaultDataSourceIndex(getProject(), dataSourceVOS));
            comboBox_dataSourceIndex.addActionListener(e -> {
                NCDataSourceVO dataSourceVO = TemporaryDatabaseDialog.selected(comboBox_dataSourceIndex, dataSourceVOS::get);
                if (dataSourceVO == null) {
                    return;
                }
                String databaseType = dataSourceVO.getDatabaseType() == null
                        ? dataSourceVO.getDatabaseUrl().toLowerCase(java.util.Locale.ROOT)
                        : dataSourceVO.getDatabaseType().toLowerCase(java.util.Locale.ROOT);
                if (databaseType.contains("oracle")) {
                    textField_selectAllTableSql.setText(" select * from (select lower(table_name) name from " +
                            "user_tables) where name not like '%temp%' and name not like '%log%' ");
                } else if (databaseType.contains("server")) {
                    textField_selectAllTableSql.setText(" select name from sys.objects where type='U' and name not " +
                            "like '%temp%' and name not like '%log%' ");
                } else if (databaseType.contains("mysql")) {
                    textField_selectAllTableSql.setText(" show tables ");
                }
            });
            DialogForm.addInput(jbxxp, comboBox_dataSourceIndex, 1, 4, 1);
            JButton button_TestDb = TemporaryDatabaseDialog.testButton(project,
                    () -> TemporaryDatabaseDialog.selected(comboBox_dataSourceIndex, index -> NCPropXmlUtil.getDataSource(getProject(), index)));
            DialogForm.addControl(jbxxp, button_TestDb, 2, 4, 1);
            DialogForm.addControl(jbxxp,
                    TemporaryDatabaseDialog.selectorButton(project, comboBox_dataSourceIndex), 3, 4, 0);

            label = new JBLabel("是否多线程查询(不建议):");
            DialogForm.addControl(jbxxp, label, 0, 5, 1);
            checkBox_async = new JBCheckBox();
            checkBox_async.setSelected(false);
            checkBox_async.addActionListener(e -> textField_threadNum.setEnabled(checkBox_async.isSelected()));
            DialogForm.addControl(jbxxp, checkBox_async, 1, 5, 0);

            label = new JBLabel("线程数量:");
            DialogForm.addControl(jbxxp, label, 0, 6, 1);
            textField_threadNum = new JBTextField();
            textField_threadNum.setEnabled(false);
            DialogForm.addInput(jbxxp, textField_threadNum, 1, 6, 0);
            textField_threadNum.setColumns(10);

            label = new JBLabel("Like语句匹配类型:");
            DialogForm.addControl(jbxxp, label, 0, 7, 1);
            comboBox_LikeType = new JComboBox(new Vector(
                    CollUtil.newArrayList("like '%内容%'", "like '内容%'", "like '%内容'", "='内容'")
            ));
            try {
                comboBox_LikeType.setSelectedIndex(ConvertUtil.toInt(ProjectNCConfigUtil.getConfigValue(
                        "data_source_index"), 0));
            } catch (Throwable e) {
            }
            DialogForm.addInput(jbxxp, comboBox_LikeType, 1, 7, 0);

            label = new JBLabel("是否快速查询(不分开查询每个列):");
            DialogForm.addControl(jbxxp, label, 0, 8, 1);
            checkBox_fastQuery = new JBCheckBox();
            DialogForm.addControl(jbxxp, checkBox_fastQuery, 1, 8, 0);

            label = new JBLabel("查询结果:");
            DialogForm.addControl(jbxxp, label, 0, 9, 1);
            Vector heads = new Vector();
            heads.add("选择");
            heads.add("序号");
            heads.add("表名");
            heads.add("列名");
            heads.add("SQL语句");
            defaultTableModel = new DefaultTableModel(heads, 0);
            selectTable = new AutoFitJBTable(defaultTableModel);
            JBScrollPane jbScrollPane = new JBScrollPane(selectTable);
            jbScrollPane.setAutoscrolls(true);
            selectTable.setBorder(LineBorder.createBlackLineBorder());
            selectTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
            selectTable.addMouseListener(new MySelectFileTableMouseAdpaterImpl(this));
            // 对每一列设置单元格渲染器
            for (int i = 0; i < selectTable.getColumnCount(); i++) {
                selectTable.getColumnModel().getColumn(i).setCellRenderer(new MyTableRenderer());
            }
            selectTable.getColumnModel().getColumn(0).setCellEditor(
                    new MyTableCellEditor(this, new JBCheckBox()));
            DialogForm.addContent(jbxxp, jbScrollPane, 10);

            button_Search = new JButton("开始搜索");
            button_Search.addActionListener(e -> {
                if (taskFatherAtomicReference.get() != null) {
                    taskFatherAtomicReference.get().stopAll();
                    taskFatherAtomicReference.compareAndSet(taskFatherAtomicReference.get(), null);
                } else {
                    onOK();
                }
            });
            DialogForm.addControl(jbxxp, button_Search, 1, 9, 1);

            JButton button_CloseDB = new JButton("关闭数据库");
            button_CloseDB.addActionListener(e -> {
                com.intellij.openapi.application.ApplicationManager.getApplication()
                        .runReadAction(() -> {
                            // new DbConnectionFactory().closeDBAll();
                        });
            });
            DialogForm.addControl(jbxxp, button_CloseDB, 2, 9, 0);

            label = new JBLabel("日志:");
            DialogForm.addControl(jbxxp, label, 0, 11, 0);
            textArea_msg = new JBTextArea();
            jbScrollPane = new JBScrollPane(textArea_msg);
            jbScrollPane.setAutoscrolls(true);
            textArea_msg.setEnabled(true);
            textArea_msg.setEditable(true);
            textArea_msg.setLineWrap(true);
            DialogForm.addContent(jbxxp, jbScrollPane, 12);
        }

        //设置点默认值
        initDefualtValues();
    }

    public void initDefualtValues() {
        textField_selectAllTableSql.setText(" select * from (select lower(table_name) name from user_tables) where " +
                "name not like '%temp%' and name not like '%log%' ");
        textField_threadNum.setText("100");
        checkBox_fastQuery.setSelected(true);
        textField_skipColumns.setText("size,ts,dr,version,");
    }

    public void set2UI(SearchFullDatabaseConfigVO c) {
        textField_selectAllTableSql.setText(c.getTableListSql());
        textField_threadNum.setText(c.getThreadNum() + "");
        checkBox_fastQuery.setSelected(c.isFastQuery());

        if (c.getSkipColumns() != null) {
            textField_skipColumns.setText(Joiner.on(',').skipNulls().join(c.getSkipColumns()));
        }
    }

    public SearchFullDatabaseConfigVO getFromUI() {
        SearchFullDatabaseConfigVO re = SearchFullDatabaseConfigVO.builder()
                .fastQuery(checkBox_fastQuery.isSelected())
                .tableListSql(textField_selectAllTableSql.getText())
                .threadNum(Integer.parseInt(textField_threadNum.getText().trim()))
                .key(StringUtil.trim(textField_key.getText()))
                .build();
        if (textField_skipColumns.getText() != null && !textField_skipColumns.getText().trim().isEmpty()) {
            re.getSkipColumns().addAll(
                    Splitter.on(',')
                            .omitEmptyStrings()
                            .trimResults()
                            .splitToList(textField_skipColumns.getText().toLowerCase())
            );
        }
        // 将本次选中的连接交给搜索任务，使后台查询和界面显示的数据源一致。
        // Pass the selected connection to the search task so background queries use the source shown in the UI.
        re.setDataSource(TemporaryDatabaseDialog.selected(comboBox_dataSourceIndex, index -> NCPropXmlUtil.getDataSource(getProject(), index)));

        return re;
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
            while (defaultTableModel.getRowCount() > 0) {
                defaultTableModel.removeRow(0);
            }

            for (SearchResultVO row : rows) {
                Vector v = new Vector();
                v.add(row.isSelect());
                v.add(row.getRow());
                v.add(row.getTable());
                v.add(row.getField());
                v.add(row.getSql());
                defaultTableModel.addRow(v);
            }

            fitTableColumns(selectTable);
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
    public void onOK() {
        final SearchFullDatabaseConfigVO config = getFromUI();
        if (config == null
                || StringUtil.isBlank(config.getKey())
                || config.getDataSource() == null) {
            return;
        }

        ConnectionUtil.initDataSourceClass(
                config.getDataSource()
                , project
                , contentPane);

        button_Search.setText("停止搜索");
        Task.Backgroundable backgroundable = new Task.Backgroundable(project, "数据库全局搜索中...请稍后...") {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicator.setText("正在搜索数据库...");
                indicator.setIndeterminate(true);
                long s = System.currentTimeMillis();
                config.indicator = indicator;
                config.dialog = SearchFullDataBaseDialog.this;
                TaskFather taskFather = new TaskFather(config);
                try {
                    if (taskFatherAtomicReference.get() != null) {
                        taskFatherAtomicReference.get().setStop(true);
                        button_Search.setEnabled(false);
                        return;
                    }

                    taskFatherAtomicReference.compareAndSet(null, taskFather);

                    new Thread(() -> {
                        try {
                            while (taskFather.getThreadPool().getActiveCount() > 0) {
                                taskFather.checkState();
                                TimeUnit.SECONDS.sleep(5);
                            }
                        } catch (Exception e) {
                        }
                    }, "Search_Database_Full_watchStop").start();


                    if (checkBox_async.isSelected()) {
                        taskFather.start();
                    } else {
                        try {
                            taskFather.syncRun();
                        } finally {
                            button_Search.setText("开始搜索");
                            button_Search.setEnabled(true);
                        }
                    }
                } catch (Exception e) {
                    taskFather.stopAll();
                    e.printStackTrace();
                } finally {
                }
            }
        };
        backgroundable.setCancelText("停止搜素");
        backgroundable.setCancelTooltipText("停止搜索");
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
        SearchFullDataBaseDialog dialog;

        @Override
        public void mousePressed(MouseEvent me) {
            if (SwingUtilities.isRightMouseButton(me)) {
                final int row = dialog.selectTable.rowAtPoint(me.getPoint());
                System.out.println("row:" + row);
                if (row != -1) {
                    final int column = dialog.selectTable.columnAtPoint(me.getPoint());

                    final JPopupMenu popup = new JPopupMenu();

                    JMenuItem item = new JMenuItem("查找");
                    popup.add(item);
                    item.addActionListener(event -> {
                        new SearchTableFieldDialog(dialog.getProject(), dialog.getSelectTable()).show();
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
                            dialog.selectTable.clearSelection(); //清除高亮选择状态
                            dialog.selectTable.editCellAt(row, column); //设置某列为可编辑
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
