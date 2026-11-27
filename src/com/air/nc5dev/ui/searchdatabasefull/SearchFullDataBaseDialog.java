package com.air.nc5dev.ui.searchdatabasefull;

import com.air.nc5dev.ui.*;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.air.nc5dev.util.*;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.util.searchfulldatabase.DbConnectionFactory;
import com.air.nc5dev.util.searchfulldatabase.SearchFullDatabaseConfigVO;
import com.air.nc5dev.util.searchfulldatabase.SearchResultVO;
import com.air.nc5dev.util.searchfulldatabase.TaskFather;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.google.common.base.Joiner;
import com.google.common.base.Splitter;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.*;
import com.intellij.ui.table.JBTable;
import lombok.AllArgsConstructor;
import lombok.Data;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.border.LineBorder;
import javax.swing.plaf.basic.BasicPopupMenuSeparatorUI;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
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
    JBLabel statusLabel;
    JBTextField textField_resultFilter;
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
            // 状态栏：显示命中数、耗时等运行信息。
            // Status line: shows hit count, elapsed time and other run info.
            statusLabel = new JBLabel("就绪");
            DialogForm.addControl(jbxxp, statusLabel, 2, 0, 0);

            label = new JBLabel("搜索内容:");
            DialogForm.addControl(jbxxp, label, 0, 1, 1);
            textField_key = new JBTextField();
            DialogForm.addInput(jbxxp, textField_key, 1, 1, 0);
            // 历史搜索词按钮：点击弹出最近用过的关键词，省去重复输入。
            // History button: pops up recent search keywords to avoid retyping.
            JButton buttonHistory = new JButton("历史");
            buttonHistory.setToolTipText("最近搜索过的内容");
            buttonHistory.addActionListener(e -> {
                JPopupMenu historyMenu = new JPopupMenu();
                List<String> history = loadSearchHistory();
                if (history.isEmpty()) {
                    historyMenu.add(new JMenuItem("（暂无历史）")).setEnabled(false);
                } else {
                    for (String h : history) {
                        JMenuItem item = new JMenuItem(h.length() > 60 ? h.substring(0, 60) + "…" : h);
                        item.addActionListener(ev -> textField_key.setText(h));
                        historyMenu.add(item);
                    }
                }
                historyMenu.show(buttonHistory, 0, buttonHistory.getHeight());
            });
            DialogForm.addControl(jbxxp, buttonHistory, 2, 1, 1);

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
            comboBox_dataSourceIndex.setSelectedIndex(NCPropXmlUtil.getDefaultDataSourceIndex(getProject(),
                    dataSourceVOS));
            comboBox_dataSourceIndex.addActionListener(e -> {
                NCDataSourceVO dataSourceVO = TemporaryDatabaseDialog.selected(comboBox_dataSourceIndex,
                        dataSourceVOS::get);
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
                    () -> TemporaryDatabaseDialog.selected(comboBox_dataSourceIndex,
                            index -> NCPropXmlUtil.getDataSource(getProject(), index)));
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
            // 选中项在 initDefualtValues() 中按工程配置统一回填（原实现误读 data_source_index）。
            // Selection is restored from project config in initDefualtValues().
            DialogForm.addInput(jbxxp, comboBox_LikeType, 1, 7, 0);

            label = new JBLabel("是否快速查询(不分开查询每个列):");
            DialogForm.addControl(jbxxp, label, 0, 8, 1);
            checkBox_fastQuery = new JBCheckBox();
            DialogForm.addControl(jbxxp, checkBox_fastQuery, 1, 8, 0);

            label = new JBLabel("查询结果:");
            DialogForm.addControl(jbxxp, label, 0, 9, 1);
            // 结果过滤框：按表名/列名/SQL 文本实时过滤；列头可点击排序。
            // Result filter box: live-filters by table/field/SQL; column headers are sortable.
            textField_resultFilter = new JBTextField();
            textField_resultFilter.getEmptyText().setText("过滤结果（表名/列名/SQL）");
            // 过滤框占 col1-2，按钮放 col3/col4；原先搜索按钮也在 col1，导致两个组件重叠。
            DialogForm.addInput(jbxxp, textField_resultFilter, 1, 9, 2);
            Vector heads = new Vector();
            heads.add("选择");
            heads.add("序号");
            heads.add("表名");
            heads.add("列名");
            heads.add("SQL语句");
            // 用匿名子类覆盖 setValueAt：勾选“选择”列时同步回写 SearchResultVO.select，
            // 这样右键“复制/导出/删除选中项”才能读到真实的勾选状态。
            // Sync the "select" cell edits back into SearchResultVO so bulk actions can read them.
            defaultTableModel = new DefaultTableModel(heads, 0) {
                @Override
                public void setValueAt(Object value, int row, int column) {
                    super.setValueAt(value, row, column);
                    if (column == 0 && SearchResultVOs != null && row >= 0 && row < SearchResultVOs.size()) {
                        SearchResultVOs.get(row).setSelect(Boolean.TRUE.equals(value));
                    }
                }

                @Override
                public Class<?> getColumnClass(int column) {
                    return column == 0 ? Boolean.class : String.class;
                }
            };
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
            // 列头点击排序 + 文本过滤。首列“选择”不参与排序，避免勾选行跳动。
            // Sortable headers plus text filter; keep the "select" column out of sorting.
            javax.swing.table.TableRowSorter<DefaultTableModel> sorter =
                    new javax.swing.table.TableRowSorter<>(defaultTableModel);
            sorter.setComparator(1, (a, b) -> {
                try {
                    return Integer.compare(Integer.parseInt(String.valueOf(a)), Integer.parseInt(String.valueOf(b)));
                } catch (Exception e) {
                    return String.valueOf(a).compareTo(String.valueOf(b));
                }
            });
            selectTable.setRowSorter(sorter);
            textField_resultFilter.getDocument().addDocumentListener(new com.intellij.ui.DocumentAdapter() {
                @Override
                protected void textChanged(javax.swing.event.DocumentEvent e) {
                    applyResultFilter();
                }
            });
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
            DialogForm.addControl(jbxxp, button_Search, 3, 9, 1);

            JButton button_CloseDB = new JButton("关闭数据库");
            button_CloseDB.setToolTipText("释放本功能缓存的所有数据库连接");
            button_CloseDB.addActionListener(e -> {
                // 关闭连接属于写操作，用池对象直接关闭；后台线程与 UI 均可调用。
                // Closing connections mutates the shared pool; run it directly instead of a read action.
                try {
                    new DbConnectionFactory().closeDBAll();
                    updateStatus("已关闭全部数据库连接");
                } catch (Throwable t) {
                    updateStatus("关闭数据库出错: " + t.getMessage());
                }
            });
            DialogForm.addControl(jbxxp, button_CloseDB, 4, 9, 0);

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
        // 优先回填上次保存的配置；没有保存值则用默认值。
        // Restore last saved values first, falling back to defaults when absent.
        String key = ProjectNCConfigUtil.getConfigValue(project, "full_search_key", null);
        textField_key.setText(key == null ? "" : key);
        String tableSql = ProjectNCConfigUtil.getConfigValue(project, "full_search_table_sql", null);
        if (!StringUtil.isBlank(tableSql)) {
            textField_selectAllTableSql.setText(tableSql);
        }
        // 数据源监听器已按数据库类型设置了对应的表名 SQL；只在仍为空时补 Oracle 默认值，
        // 否则会把 mysql/sqlserver 的正确 SQL 覆盖成 Oracle 版。
        // Only fill the Oracle default when still empty, so the SQL set by the listener is preserved.
        if (StringUtil.isBlank(textField_selectAllTableSql.getText())) {
            textField_selectAllTableSql.setText(" select * from (select lower(table_name) name from user_tables) " +
                    "where " +
                    "name not like '%temp%' and name not like '%log%' ");
        }
        String skip = ProjectNCConfigUtil.getConfigValue(project, "full_search_skip_columns", null);
        textField_skipColumns.setText(StringUtil.isBlank(skip) ? "size,ts,dr,version," : skip);
        String thread = ProjectNCConfigUtil.getConfigValue(project, "full_search_thread_num", null);
        textField_threadNum.setText(StringUtil.isBlank(thread) ? "100" : thread);

        String like = ProjectNCConfigUtil.getConfigValue(project, "full_search_like_type", null);
        int likeIdx = ConvertUtil.toInt(like, 0);
        if (likeIdx < 0 || likeIdx > 3) likeIdx = 0;
        comboBox_LikeType.setSelectedIndex(likeIdx);

        String fast = ProjectNCConfigUtil.getConfigValue(project, "full_search_fast_query", null);
        checkBox_fastQuery.setSelected(fast == null || Boolean.parseBoolean(fast));
        String async = ProjectNCConfigUtil.getConfigValue(project, "full_search_async", null);
        checkBox_async.setSelected(Boolean.parseBoolean(async));
        textField_threadNum.setEnabled(checkBox_async.isSelected());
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
                // Like 匹配模式此前从未写入 config，导致界面选择无效，恒走默认的 %内容%。
                // Persist the selected Like mode; it was previously never copied into the config.
                .likeType(comboBox_LikeType.getSelectedIndex())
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
        re.setDataSource(TemporaryDatabaseDialog.selected(comboBox_dataSourceIndex,
                index -> NCPropXmlUtil.getDataSource(getProject(), index)));

        saveConfigToProject();
        return re;
    }

    /**
     * 把当前界面配置存到工程 nc.properties，下次打开自动回填，避免每次重输。
     * Persist current form values to the project config so they are restored next time.
     */
    private void saveConfigToProject() {
        try {
            ProjectNCConfigUtil.setNCConfigPropertice(project, "full_search_key", textField_key.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, "full_search_table_sql",
                    textField_selectAllTableSql.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, "full_search_skip_columns",
                    textField_skipColumns.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, "full_search_thread_num", textField_threadNum.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, "full_search_like_type",
                    String.valueOf(comboBox_LikeType.getSelectedIndex()));
            ProjectNCConfigUtil.setNCConfigPropertice(project, "full_search_fast_query",
                    String.valueOf(checkBox_fastQuery.isSelected()));
            ProjectNCConfigUtil.setNCConfigPropertice(project, "full_search_async",
                    String.valueOf(checkBox_async.isSelected()));
            // 记录关键词历史：去重、最多保留 10 条，最新的在最前。
            // Keep a de-duplicated keyword history, newest first, capped at 10 entries.
            String currentKey = StringUtil.trim(textField_key.getText());
            if (!StringUtil.isBlank(currentKey)) {
                List<String> history = new java.util.ArrayList<>(loadSearchHistory());
                history.remove(currentKey);
                history.add(0, currentKey);
                if (history.size() > 10) history = history.subList(0, 10);
                ProjectNCConfigUtil.setNCConfigPropertice(project, "full_search_history",
                        Joiner.on('\n').join(history));
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 读取最近搜索词历史（配置为换行分隔）。
     */
    private List<String> loadSearchHistory() {
        try {
            String raw = ProjectNCConfigUtil.getConfigValue(project, "full_search_history", null);
            if (StringUtil.isBlank(raw)) return new java.util.ArrayList<>();
            return Splitter.on('\n').omitEmptyStrings().trimResults().splitToList(raw);
        } catch (Throwable e) {
            return new java.util.ArrayList<>();
        }
    }

    public void fitTableColumns(JTable myTable) {
        if (myTable == null) {
            return;
        }
        JTableHeader header = myTable.getTableHeader();
        Enumeration columns = myTable.getColumnModel().getColumns();
        while (columns.hasMoreElements()) {
            TableColumn column = (TableColumn) columns.nextElement();
            int col = header.getColumnModel().getColumnIndex(column.getIdentifier());
            int width = (int) myTable.getTableHeader().getDefaultRenderer()
                    .getTableCellRendererComponent(myTable, column.getIdentifier()
                            , false, false, -1, col).getPreferredSize().getWidth();
            // 原实现在此逐行计算 preferedWidth 却从未使用，纯属 O(行数×列数) 浪费，已删除。
            // The old per-row preferred-width loop computed a value that was never used; removed.
            header.setResizingColumn(column); // 此行很重要
            column.setWidth(width + myTable.getIntercellSpacing().width + 5);
        }
    }

    volatile List<SearchResultVO> SearchResultVOs;

    public void setSelectTableDatas(List<SearchResultVO> rows) {
        setSearchResultVOs(rows);

        SwingUtilities.invokeLater(() -> {
            // setRowCount(0) 比循环 removeRow(0) 快得多，结果多时差异明显。
            // setRowCount(0) is much faster than repeatedly removeRow(0) for large results.
            defaultTableModel.setRowCount(0);
            for (SearchResultVO row : rows) {
                Object[] v = new Object[5];
                v[0] = row.isSelect();
                v[1] = row.getRow();
                v[2] = row.getTable();
                v[3] = row.getField();
                v[4] = row.getSql();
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

                    if (!taskFatherAtomicReference.compareAndSet(null, taskFather)) {
                        // 已被其它任务占用，放弃本次。
                        return;
                    }

                    // 看门线程只检测用户取消，不再直接访问 threadPool（同步模式其为 null）。
                    // The watchdog only checks cancellation; it must not touch threadPool (null in sync mode).
                    new Thread(() -> {
                        try {
                            while (taskFatherAtomicReference.get() == taskFather) {
                                taskFather.checkState();
                                TimeUnit.SECONDS.sleep(2);
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } catch (Exception ignored) {
                        }
                    }, "Search_Database_Full_watchStop").start();

                    long start = System.currentTimeMillis();
                    try {
                        if (checkBox_async.isSelected()) {
                            taskFather.start();
                        } else {
                            taskFather.syncRun();
                        }
                    } finally {
                        // 搜索用时写入状态栏（异步模式下 start() 立即返回，用时不代表全部完成时间）。
                        // Record elapsed time in the status bar (async start() returns before workers finish).
                        long elapsed = System.currentTimeMillis() - start;
                        SwingUtilities.invokeLater(() -> updateStatus("本次发起耗时 " + elapsed + " ms"));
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

    // 显式指定分隔线 UI，绕开部分 JBR/主题下 UIManager 缺 PopupMenuSeparatorUI 导致的
    // "no ComponentUI class for JPopupMenu$Separator"，构造期不查表且不覆盖平台 LAF。
    // Build the separator with an explicit Basic UI to skip the UIManager lookup that fails
    // as "no ComponentUI class for JPopupMenu$Separator" under some JBR/theme setups.
    private static JSeparator menuSeparator() {
        return new JSeparator(JSeparator.HORIZONTAL) {
            @Override
            public void updateUI() {
                setUI(new BasicPopupMenuSeparatorUI());
            }
        };
    }

    /**
     * 更新状态栏文本，确保从 EDT 调用。
     */
    public void updateStatus(String text) {
        if (statusLabel == null) return;
        Runnable r = () -> statusLabel.setText(text);
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    /**
     * 按输入文本过滤结果表的表名/列名/SQL 列。
     */
    private void applyResultFilter() {
        if (selectTable == null || textField_resultFilter == null) return;
        javax.swing.table.TableRowSorter<DefaultTableModel> sorter =
                (javax.swing.table.TableRowSorter<DefaultTableModel>) selectTable.getRowSorter();
        if (sorter == null) return;
        String text = textField_resultFilter.getText().trim();
        if (text.isEmpty()) {
            sorter.setRowFilter(null);
            return;
        }
        sorter.setRowFilter(javax.swing.RowFilter.regexFilter(java.util.regex.Pattern.quote(text)));
    }

    @Data
    @AllArgsConstructor
    public static class MySelectFileTableMouseAdpaterImpl extends MouseAdapter {
        SearchFullDataBaseDialog dialog;

        @Override
        public void mousePressed(MouseEvent me) {
            if (!SwingUtilities.isRightMouseButton(me)) return;
            final int viewRow = dialog.selectTable.rowAtPoint(me.getPoint());
            if (viewRow < 0) return;
            final int column = dialog.selectTable.columnAtPoint(me.getPoint());
            // 表格支持排序/过滤后，视图行与模型行不一致，必须转换后再访问 VO。
            // With sorting/filtering, view rows differ from model rows; convert before touching VOs.
            final int modelRow = dialog.selectTable.convertRowIndexToModel(viewRow);

            final JPopupMenu popup = new JPopupMenu();

            JMenuItem find = new JMenuItem("查找");
            find.addActionListener(event -> new SearchTableFieldDialog(dialog.getProject(), dialog.getSelectTable()).show());
            popup.add(find);

            JMenuItem selectAllOrNot = new JMenuItem("全选/全消");
            selectAllOrNot.addActionListener(e -> {
                List<SearchResultVO> ds = dialog.getSearchResultVOs();
                if (ds != null) {
                    for (SearchResultVO d : ds) d.setSelect(!d.isSelect());
                    dialog.setSelectTableDatas(ds);
                }
            });
            popup.add(selectAllOrNot);
            popup.add(menuSeparator());

            JMenuItem copyAll = new JMenuItem("复制全部 SQL");
            copyAll.addActionListener(e -> copyToClipboard(Joiner.on('\n').skipNulls().join(
                    dialog.getSearchResultVOs() == null ? java.util.Collections.emptyList()
                            :
                            dialog.getSearchResultVOs().stream().map(SearchResultVO::getSql).collect(Collectors.toSet()))));
            popup.add(copyAll);

            JMenuItem copySelected = new JMenuItem("复制选中行 SQL");
            copySelected.addActionListener(e -> {
                List<SearchResultVO> selected = selectedResults();
                if (selected.isEmpty()) {
                    dialog.updateStatus("请先勾选结果行");
                    return;
                }
                copyToClipboard(Joiner.on('\n').join(selected.stream().map(SearchResultVO::getSql).collect(Collectors.toList())));
                dialog.updateStatus("已复制 " + selected.size() + " 行 SQL");
            });
            popup.add(copySelected);
            popup.add(menuSeparator());

            JMenuItem exportSelected = new JMenuItem("导出选中到文件…");
            exportSelected.addActionListener(e -> exportSelected());
            popup.add(exportSelected);

            JMenuItem copy = new JMenuItem("复制本行 SQL");
            copy.addActionListener(e -> {
                List<SearchResultVO> ds = dialog.getSearchResultVOs();
                if (ds != null && modelRow >= 0 && modelRow < ds.size()) copyToClipboard(ds.get(modelRow).getSql());
            });
            popup.add(copy);

            JMenuItem edit = new JMenuItem("编辑");
            edit.addActionListener(e -> {
                dialog.selectTable.clearSelection();
                dialog.selectTable.editCellAt(viewRow, column);
            });
            popup.add(edit);
            popup.add(menuSeparator());

            JMenuItem deleteSelected = new JMenuItem("删除选中行");
            deleteSelected.addActionListener(e -> {
                List<SearchResultVO> ds = dialog.getSearchResultVOs();
                if (ds == null) return;
                int before = ds.size();
                ds.removeIf(SearchResultVO::isSelect);
                int removed = before - ds.size();
                dialog.setSelectTableDatas(ds);
                dialog.updateStatus("已删除 " + removed + " 行");
            });
            popup.add(deleteSelected);

            JMenuItem calcel = new JMenuItem("删本行");
            calcel.addActionListener(e -> {
                List<SearchResultVO> ds = dialog.getSearchResultVOs();
                if (ds != null && modelRow >= 0 && modelRow < ds.size()) {
                    ds.remove(modelRow);
                    dialog.setSelectTableDatas(ds);
                }
            });
            popup.add(calcel);

            popup.show(me.getComponent(), me.getX(), me.getY());
        }

        /**
         * 取当前勾选的结果行。
         */
        private java.util.List<SearchResultVO> selectedResults() {
            List<SearchResultVO> ds = dialog.getSearchResultVOs();
            if (ds == null) return java.util.Collections.emptyList();
            return ds.stream().filter(SearchResultVO::isSelect).collect(Collectors.toList());
        }

        /**
         * 复制文本到系统剪贴板。
         */
        private void copyToClipboard(String text) {
            try {
                Clipboard clip = Toolkit.getDefaultToolkit().getSystemClipboard();
                clip.setContents(new StringSelection(text), null);
            } catch (Throwable ignored) {
            }
        }

        /**
         * 将勾选结果导出为 UTF-8 文本文件。
         */
        private void exportSelected() {
            java.util.List<SearchResultVO> selected = selectedResults();
            if (selected.isEmpty()) {
                dialog.updateStatus("请先勾选要导出的结果行");
                return;
            }
            javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
            chooser.setDialogTitle("导出选中的搜索结果");
            chooser.setSelectedFile(new java.io.File("search_result.txt"));
            if (chooser.showSaveDialog(dialog.getContentPane()) != javax.swing.JFileChooser.APPROVE_OPTION) return;
            java.io.File file = chooser.getSelectedFile();
            StringBuilder sb = new StringBuilder();
            sb.append("序号\t表名\t列名\tSQL\n");
            for (SearchResultVO r : selected) {
                sb.append(r.getRow()).append('\t').append(r.getTable()).append('\t')
                        .append(r.getField()).append('\t').append(r.getSql()).append('\n');
            }
            try {
                java.nio.file.Files.write(file.toPath(),
                        sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                dialog.updateStatus("已导出 " + selected.size() + " 行到 " + file.getAbsolutePath());
            } catch (Throwable t) {
                dialog.updateStatus("导出失败: " + t.getMessage());
            }
        }
    }

}
