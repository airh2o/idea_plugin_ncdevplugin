package com.air.nc5dev.ui.searchnclogs;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.SearchTableFieldDialog;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.StackTraceNavigator;
import com.air.nc5dev.util.StringUtil;
import com.google.common.base.Joiner;
import com.google.common.base.Splitter;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.components.*;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.border.LineBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 搜索 NC 日志内容弹框。
 *
 * <p>优化点：默认目录跟随当前工程的 NCHOME（nclogs → u8clogs → biplogs）；配置持久化；
 * 正则只编译一次并修复原先匹配结果被覆盖的 Bug；文件按编码自动识别；结果批量节流刷新；
 * 支持结果过滤、排序、勾选、批量复制/导出/删除。</p>
 */
@Data
public class SearchNclogsDialog extends DialogWrapper {
    private static final String[] LOG_DIR_NAMES = new String[]{"nclogs", "u8clogs", "biplogs"};
    private static final String CFG_DIRS = "logs_search_dirs";
    private static final String CFG_DIRS_HOME = "logs_search_dirs_home";
    private static final String CFG_OUT = "logs_search_out";
    private static final String CFG_FILTER = "logs_search_file_filter";
    private static final String CFG_MATCH = "logs_search_match";
    private static final String CFG_REGEX = "logs_search_regex";
    private static final String CFG_CASE = "logs_search_case_sensitive";
    private static final String CFG_ENCODING = "logs_search_encoding";
    private static final String CFG_MAX = "logs_search_max_results";
    private static final String CFG_RECENT_DAYS = "logs_search_recent_days";
    private static final String CFG_SKIP_ERROR = "logs_search_skip_error";
    private static final String CFG_HISTORY = "logs_search_history";

    JComponent contentPane;
    Project project;
    JTextField textField_match;
    JTextField textField_sucessFile;
    JTextField textField_sqlFile;
    JTextField textField_filefilter;
    JTextField textField_resultFilter;
    JTextField textField_maxResults;
    JTextField textField_recentDays;
    JComboBox<String> comboBox_encoding;
    JBCheckBox checkBox_matchRex;
    JBCheckBox checkBox_caseSensitive;
    JBCheckBox checkBox_skipErrorLine;
    JProgressBar threadProgressBar;
    JLabel statusLabel;
    JBTable table_result;
    DefaultTableModel tableModel_result;
    JButton button_execute;
    JButton button_clearResult;
    JButton button_openlogfile;
    JTextArea textArea_msg;

    AtomicReference<ProgressIndicator> indicatorAtomicReference = new AtomicReference<>(null);
    public static volatile SearchNclogsDialog me = null;
    public static volatile String nclogs = "";
    public static volatile String match = "";
    public static volatile String fileFilter = "";
    public static volatile String outfile = "";

    private final AtomicInteger resultSeq = new AtomicInteger(0);
    private final List<LogResult> resultRows = Collections.synchronizedList(new ArrayList<>());
    private final List<LogResult> pendingResults = new ArrayList<>();
    private volatile long lastUiFlush = 0;
    private volatile long lastLogFlush = 0;
    private volatile long lastStatusFlush = 0;

    public SearchNclogsDialog(Project project) {
        super(project);
        this.project = project;
        init();
        setTitle("搜索日志内容");
        me = this;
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

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        jtab.addTab("配置", new JBScrollPane(form));

        int row = 0;

        JPanel progressPanel = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        threadProgressBar = new JProgressBar();
        threadProgressBar.setStringPainted(true);
        statusLabel = new JBLabel("就绪");
        progressPanel.add(threadProgressBar, BorderLayout.CENTER);
        progressPanel.add(statusLabel, BorderLayout.EAST);
        DialogForm.addControl(form, new JBLabel("进度:"), 0, row, 1);
        DialogForm.addInput(form, progressPanel, 1, row, 0);
        row++;

        textField_sqlFile = new JBTextField();
        textField_sqlFile.setToolTipText("支持多个目录，用 ? 、; 、换行隔开；支持通配符目录名");
        DialogForm.addControl(form, new JBLabel("要搜索的文件夹路径:"), 0, row, 1);
        DialogForm.addInput(form, textField_sqlFile, 1, row, 1);
        JButton buttonSelectDir = new JButton("选择目录…");
        buttonSelectDir.addActionListener(e -> selectDirs());
        DialogForm.addControl(form, buttonSelectDir, 2, row, 0);
        row++;

        JPanel dirButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        JButton buttonResetDir = new JButton("恢复默认日志目录");
        buttonResetDir.setToolTipText("按当前工程 NCHOME 下的 nclogs / u8clogs / biplogs 自动选择");
        buttonResetDir.addActionListener(e -> textField_sqlFile.setText(resolveDefaultLogDir(project)));
        JButton buttonTestDir = new JButton("校验目录");
        buttonTestDir.addActionListener(e -> validateDirs());
        dirButtons.add(buttonResetDir);
        dirButtons.add(buttonTestDir);
        DialogForm.addControl(form, new JBLabel(""), 0, row, 1);
        DialogForm.addInput(form, dirButtons, 1, row, 0);
        row++;

        textField_sucessFile = new JBTextField();
        textField_sucessFile.setToolTipText("双击输入框或点右侧按钮打开结果文件");
        textField_sucessFile.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() > 1 && !StrUtil.isBlank(textField_sucessFile.getText())) {
                    IoUtil.tryOpenFileExpolor(new File(textField_sucessFile.getText()));
                }
            }
        });
        DialogForm.addControl(form, new JBLabel("输出的结果文件:"), 0, row, 1);
        DialogForm.addInput(form, textField_sucessFile, 1, row, 1);
        button_openlogfile = new JButton("打开结果文件");
        button_openlogfile.addActionListener(e -> {
            String path = textField_sucessFile.getText();
            if (StrUtil.isBlank(path)) {
                updateStatus("请先设置输出文件");
                return;
            }
            File f = new File(path);
            if (!f.exists()) {
                updateStatus("结果文件尚不存在: " + path);
                return;
            }
            IoUtil.tryOpenFileExpolor(f);
        });
        DialogForm.addControl(form, button_openlogfile, 2, row, 0);
        row++;

        textField_filefilter = new JBTextField();
        textField_filefilter.setToolTipText("逗号分隔多个规则，如 *.log,*.txt；! 开头表示排除；re: 开头表示正则；留空搜全部文件");
        DialogForm.addControl(form, new JBLabel("文件名过滤:"), 0, row, 1);
        DialogForm.addInput(form, textField_filefilter, 1, row, 0);
        row++;

        textField_match = new JBTextField();
        textField_match.setToolTipText("要搜索的文本或正则表达式，支持历史记录");
        DialogForm.addControl(form, new JBLabel("匹配文本:"), 0, row, 1);
        DialogForm.addInput(form, textField_match, 1, row, 1);
        JButton buttonHistory = new JButton("历史");
        buttonHistory.addActionListener(e -> showMatchHistory());
        DialogForm.addControl(form, buttonHistory, 2, row, 0);
        row++;

        JPanel matchOptions = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(10), 0));
        checkBox_matchRex = new JBCheckBox("支持正则");
        checkBox_caseSensitive = new JBCheckBox("区分大小写");
        checkBox_skipErrorLine = new JBCheckBox("忽略读取失败的文件");
        matchOptions.add(checkBox_matchRex);
        matchOptions.add(checkBox_caseSensitive);
        matchOptions.add(checkBox_skipErrorLine);
        DialogForm.addControl(form, new JBLabel("匹配选项:"), 0, row, 1);
        DialogForm.addInput(form, matchOptions, 1, row, 0);
        row++;

        comboBox_encoding = new JComboBox<>(new String[]{
                "自动识别(UTF-8/GBK)", "UTF-8", "GBK", "ISO-8859-1"});
        textField_maxResults = new JBTextField();
        textField_maxResults.setToolTipText("结果条数上限，防止大日志把界面卡死");
        textField_recentDays = new JBTextField();
        textField_recentDays.setToolTipText("只搜最近 N 天修改过的文件，0 表示不限制");
        JPanel advanced = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        advanced.add(new JBLabel("编码:"));
        advanced.add(comboBox_encoding);
        advanced.add(new JBLabel("最大结果:"));
        advanced.add(textField_maxResults);
        advanced.add(new JBLabel("最近天数:"));
        advanced.add(textField_recentDays);
        DialogForm.addControl(form, new JBLabel("搜索范围:"), 0, row, 1);
        DialogForm.addInput(form, advanced, 1, row, 0);
        row++;

        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 2));
        button_execute = new JButton("执行");
        button_execute.addActionListener(e -> onExecute());
        button_clearResult = new JButton("清空结果");
        button_clearResult.addActionListener(e -> clearResults());
        JButton buttonOpenOutDir = new JButton("打开输出目录");
        buttonOpenOutDir.addActionListener(e -> openOutputDir());
        actionPanel.add(button_execute);
        actionPanel.add(button_clearResult);
        actionPanel.add(buttonOpenOutDir);
        DialogForm.addControl(form, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(form, actionPanel, 1, row, 0);
        row++;

        textField_resultFilter = new JBTextField();
        textField_resultFilter.setToolTipText("结果即时过滤，匹配文件路径/行号/内容");
        textField_resultFilter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyResultFilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyResultFilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyResultFilter();
            }
        });
        DialogForm.addControl(form, new JBLabel("结果过滤:"), 0, row, 1);
        DialogForm.addInput(form, textField_resultFilter, 1, row, 0);
        row++;

        DialogForm.addControl(form, new JBLabel("查询结果:"), 0, row, 1);
        row++;

        tableModel_result = new DefaultTableModel(new Object[]{
                "选择", "序号", "结果", "文件路径", "行号", "行内容"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return column == 0;
            }

            @Override
            public void setValueAt(Object value, int row, int column) {
                super.setValueAt(value, row, column);
                if (column == 0 && row >= 0 && row < resultRows.size()) {
                    resultRows.get(row).setSelected(Boolean.TRUE.equals(value));
                }
            }
        };
        table_result = new AutoFitJBTable(tableModel_result);
        table_result.setRowSorter(new TableRowSorter<>(tableModel_result));
        table_result.setBorder(LineBorder.createBlackLineBorder());
        table_result.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table_result.addMouseListener(new MySelectFileTableMouseAdpaterImpl(this));
        setFixedColumnWidths();
        JBScrollPane tableScroll = new JBScrollPane(table_result);
        tableScroll.setAutoscrolls(true);
        DialogForm.addContent(form, tableScroll, row);
        row++;

        DialogForm.addControl(form, new JBLabel("日志:"), 0, row, 1);
        row++;

        textArea_msg = new JBTextArea();
        textArea_msg.setEditable(false);
        textArea_msg.setLineWrap(true);
        textArea_msg.setWrapStyleWord(true);
        JBScrollPane logScroll = new JBScrollPane(textArea_msg);
        logScroll.setAutoscrolls(true);
        DialogForm.addContent(form, logScroll, row);

        initDefualtValues();
    }

    private void setFixedColumnWidths() {
        int[] widths = new int[]{55, 60, 70, 320, 60, 520};
        for (int i = 0; i < widths.length && i < table_result.getColumnCount(); i++) {
            TableColumn column = table_result.getColumnModel().getColumn(i);
            column.setPreferredWidth(JBUI.scale(widths[i]));
        }
    }

    private void selectDirs() {
        JFileChooser chooser = new JFileChooser(getProject().getBasePath());
        chooser.setDialogTitle("选择日志文件夹(可多选):");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setMultiSelectionEnabled(true);
        String current = textField_sqlFile.getText();
        if (!StrUtil.isBlank(current)) {
            File first = new File(splitPaths(current).get(0));
            if (first.isDirectory()) chooser.setCurrentDirectory(first);
        }
        if (chooser.showOpenDialog(this.getContentPane()) != JFileChooser.APPROVE_OPTION) return;
        File[] fs = chooser.getSelectedFiles();
        if (fs == null || fs.length == 0) return;
        textField_sqlFile.setText(Arrays.stream(fs).map(File::getPath).collect(Collectors.joining("?")));
    }

    private void validateDirs() {
        List<String> paths = splitPaths(textField_sqlFile.getText());
        if (paths.isEmpty()) {
            updateStatus("请先填写要搜索的目录");
            return;
        }
        List<String> missing = paths.stream().filter(p -> !new File(p).isDirectory()).collect(Collectors.toList());
        if (missing.isEmpty()) {
            updateStatus("目录校验通过，共 " + paths.size() + " 个目录");
        } else {
            updateStatus("以下目录不存在或不是文件夹: " + Joiner.on("?").join(missing));
        }
    }

    private void showMatchHistory() {
        List<String> history = loadMatchHistory();
        if (history.isEmpty()) {
            updateStatus("暂无匹配历史");
            return;
        }
        JPopupMenu popup = new JPopupMenu();
        for (String h : history) {
            JMenuItem item = new JMenuItem(h);
            item.addActionListener(e -> textField_match.setText(h));
            popup.add(item);
        }
        popup.show(textField_match, 0, textField_match.getHeight());
    }

    private void openOutputDir() {
        String path = textField_sucessFile.getText();
        if (StrUtil.isBlank(path)) {
            updateStatus("请先设置输出文件");
            return;
        }
        File dir = new File(path).getParentFile();
        if (dir == null || !dir.isDirectory()) {
            updateStatus("输出目录不存在: " + (dir == null ? path : dir.getPath()));
            return;
        }
        IoUtil.tryOpenFileExpolor(dir);
    }

    public void initDefualtValues() {
        textField_sqlFile.setText(configuredLogDirs(project));
        textField_sucessFile.setText(cfg(CFG_OUT, defaultOutputFile()));
        textField_filefilter.setText(cfg(CFG_FILTER, "*.log"));
        textField_match.setText(cfg(CFG_MATCH, "callid="));
        checkBox_matchRex.setSelected(Boolean.parseBoolean(cfg(CFG_REGEX, "true")));
        checkBox_caseSensitive.setSelected(Boolean.parseBoolean(cfg(CFG_CASE, "false")));
        checkBox_skipErrorLine.setSelected(Boolean.parseBoolean(cfg(CFG_SKIP_ERROR, "true")));
        textField_maxResults.setText(cfg(CFG_MAX, "5000"));
        textField_recentDays.setText(cfg(CFG_RECENT_DAYS, "0"));
        String encoding = cfg(CFG_ENCODING, comboBox_encoding.getItemAt(0));
        for (int i = 0; i < comboBox_encoding.getItemCount(); i++) {
            if (comboBox_encoding.getItemAt(i).equals(encoding)) {
                comboBox_encoding.setSelectedIndex(i);
                break;
            }
        }
        textField_resultFilter.setText("");
        threadProgressBar.setMinimum(0);
        threadProgressBar.setMaximum(100);
        threadProgressBar.setValue(0);
        updateStatus("就绪");
    }

    private String cfg(String key, String def) {
        try {
            return ProjectNCConfigUtil.getConfigValue(project, key, def);
        } catch (Throwable e) {
            return def;
        }
    }

    private String defaultOutputFile() {
        String base = project != null && !StrUtil.isBlank(project.getBasePath())
                ? project.getBasePath() : System.getProperty("user.home");
        return new File(base, "匹配结果_" + StringUtil.replaceAll(DateUtil.now(), ":", "-") + ".log").getPath();
    }

    /**
     * 默认日志目录：当前工程配置的 NCHOME 下 nclogs，其次 u8clogs，再次 biplogs。
     */
    public static String resolveDefaultLogDir(Project project) {
        String home = null;
        try {
            home = ProjectNCConfigUtil.getNCHomePath(project);
        } catch (Throwable ignored) {
        }
        if (StrUtil.isBlank(home)) return "";
        for (String name : LOG_DIR_NAMES) {
            File dir = new File(home, name);
            if (dir.isDirectory()) return dir.getPath();
        }
        return new File(home, LOG_DIR_NAMES[0]).getPath();
    }

    /**
     * 已保存目录绑定了当时的 NCHOME；工程切换后自动重新推导，避免沿用上个工程的路径。
     */
    private String configuredLogDirs(Project project) {
        String currentHome = null;
        try {
            currentHome = ProjectNCConfigUtil.getNCHomePath(project);
        } catch (Throwable ignored) {
        }
        String savedHome = cfg(CFG_DIRS_HOME, null);
        String saved = cfg(CFG_DIRS, null);
        if (!StrUtil.isBlank(saved) && Objects.equals(currentHome, savedHome)) {
            List<String> existing = splitPaths(saved).stream()
                    .filter(p -> new File(p).isDirectory())
                    .collect(Collectors.toList());
            if (!existing.isEmpty()) return Joiner.on("?").join(existing);
        }
        return resolveDefaultLogDir(project);
    }

    static List<String> splitPaths(String text) {
        if (StrUtil.isBlank(text)) return Collections.emptyList();
        return Splitter.onPattern("[?;；\\r\\n|]").omitEmptyStrings().trimResults().splitToList(text);
    }

    private void saveConfigToProject() {
        try {
            String home = ProjectNCConfigUtil.getNCHomePath(project);
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_DIRS, textField_sqlFile.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_DIRS_HOME, home == null ? "" : home);
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_OUT, textField_sucessFile.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_FILTER, textField_filefilter.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_MATCH, textField_match.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_REGEX,
                    String.valueOf(checkBox_matchRex.isSelected()));
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_CASE,
                    String.valueOf(checkBox_caseSensitive.isSelected()));
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_ENCODING,
                    String.valueOf(comboBox_encoding.getSelectedItem()));
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_MAX, textField_maxResults.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_RECENT_DAYS, textField_recentDays.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_SKIP_ERROR,
                    String.valueOf(checkBox_skipErrorLine.isSelected()));
            String current = StringUtil.trim(textField_match.getText());
            if (!StrUtil.isBlank(current)) {
                List<String> history = new ArrayList<>(loadMatchHistory());
                history.remove(current);
                history.add(0, current);
                if (history.size() > 10) history = history.subList(0, 10);
                ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_HISTORY, Joiner.on('\n').join(history));
            }
        } catch (Throwable ignored) {
        }
    }

    private List<String> loadMatchHistory() {
        String raw = cfg(CFG_HISTORY, null);
        if (StrUtil.isBlank(raw)) return new ArrayList<>();
        return Splitter.on('\n').omitEmptyStrings().trimResults().splitToList(raw);
    }

    /**
     * 更新状态栏，可从后台线程调用。
     */
    void updateStatus(String text) {
        Runnable r = () -> {
            if (statusLabel != null) statusLabel.setText(text);
        };
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    /**
     * 追加日志并限制长度，避免长时间搜索把内存撑爆。
     */
    void appendLog(String text) {
        Runnable r = () -> {
            if (textArea_msg == null) return;
            if (textArea_msg.getDocument().getLength() > 40000) {
                try {
                    textArea_msg.getDocument().remove(0, 20000);
                } catch (Throwable ignored) {
                    textArea_msg.setText("");
                }
            }
            textArea_msg.append(text.endsWith("\n") ? text : text + "\n");
            textArea_msg.setCaretPosition(textArea_msg.getDocument().getLength());
        };
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    private void logThrottled(String text) {
        long now = System.currentTimeMillis();
        if (now - lastLogFlush >= 300) {
            lastLogFlush = now;
            appendLog(text);
        }
    }

    public void onExecute() {
        ProgressIndicator running = indicatorAtomicReference.get();
        if (running != null && !running.isCanceled()) {
            running.cancel();
            button_execute.setText("执行");
            updateStatus("已请求停止，等待当前文件结束…");
            return;
        }

        List<File> roots = splitPaths(textField_sqlFile.getText()).stream()
                .map(File::new)
                .filter(File::isDirectory)
                .collect(Collectors.toList());
        if (roots.isEmpty()) {
            Messages.showWarningDialog(project, "请填写至少一个存在的日志目录。\n默认目录会按当前工程 NCHOME 下的 nclogs / u8clogs / biplogs " +
                    "自动选择。", "搜索日志");
            return;
        }
        String matchText = textField_match.getText();
        if (StrUtil.isBlank(matchText)) {
            Messages.showWarningDialog(project, "请填写要搜索的文本或正则表达式。", "搜索日志");
            return;
        }

        int maxResults = parseInt(textField_maxResults.getText(), 5000);
        if (maxResults <= 0) maxResults = 5000;
        int recentDays = Math.max(0, parseInt(textField_recentDays.getText(), 0));
        String outPath = StringUtil.trim(textField_sucessFile.getText());
        File outFile = StrUtil.isBlank(outPath) ? null : new File(outPath);

        nclogs = textField_sqlFile.getText();
        match = matchText;
        fileFilter = textField_filefilter.getText();
        outfile = outPath;
        saveConfigToProject();

        if (Messages.showYesNoDialog(project,
                "开始搜索 " + roots.size() + " 个目录？\n结果最多保留 " + maxResults + " 条。",
                "搜索日志", Messages.getQuestionIcon()) != Messages.OK) {
            return;
        }

        clearResults();
        SearchSpec spec = new SearchSpec(roots, matchText, checkBox_matchRex.isSelected(),
                checkBox_caseSensitive.isSelected(), maxResults, recentDays,
                checkBox_skipErrorLine.isSelected(), textField_filefilter.getText(),
                String.valueOf(comboBox_encoding.getSelectedItem()), outFile);
        run0(spec);
    }

    private static int parseInt(String text, int def) {
        try {
            return Integer.parseInt(StringUtil.trim(text));
        } catch (Throwable e) {
            return def;
        }
    }

    private void run0(SearchSpec spec) {
        button_execute.setText("停止执行");
        Task.Backgroundable task = new Task.Backgroundable(project, "搜索日志内容", true) {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicatorAtomicReference.set(indicator);
                long start = System.currentTimeMillis();
                indicator.setText("正在扫描日志文件…");
                indicator.setIndeterminate(true);

                Pattern compiledRegex = null;
                int flags = spec.caseSensitive ? 0 : Pattern.CASE_INSENSITIVE;
                if (spec.regex) {
                    try {
                        compiledRegex = Pattern.compile(spec.matchText, flags);
                    } catch (PatternSyntaxException e) {
                        appendLog("正则表达式无效，已按普通文本搜索: " + e.getDescription());
                    }
                }
                final Pattern regex = compiledRegex;
                String literalText = spec.matchText;
                if (regex == null && !spec.caseSensitive) literalText = literalText.toLowerCase(Locale.ROOT);
                final String literal = literalText;

                FileNameMatcher nameMatcher = new FileNameMatcher(spec.fileFilter);
                List<File> files = new ArrayList<>();
                for (File root : spec.roots) {
                    if (indicator.isCanceled()) break;
                    collectFiles(root, nameMatcher, spec.recentDays, files);
                }
                files.sort(Comparator.comparing(File::getPath));
                if (files.isEmpty()) {
                    appendLog("没有找到符合条件的日志文件，请检查目录和文件名过滤规则。");
                    updateStatus("没有匹配的文件");
                    SwingUtilities.invokeLater(() -> {
                        button_execute.setText("执行");
                        indicatorAtomicReference.set(null);
                    });
                    return;
                }

                indicator.setIndeterminate(false);
                appendLog("共找到 " + files.size() + " 个文件，开始读取内容。文件过滤: "
                        + (StrUtil.isBlank(spec.fileFilter) ? "*" : spec.fileFilter));

                Writer writer = null;
                Charset outputCharset = "GBK".equals(spec.encoding) ? Charset.forName("GBK") : StandardCharsets.UTF_8;
                if (spec.outFile != null) {
                    try {
                        File parent = spec.outFile.getParentFile();
                        if (parent != null && !parent.isDirectory()) parent.mkdirs();
                        writer = new BufferedWriter(new OutputStreamWriter(
                                new FileOutputStream(spec.outFile, true), outputCharset));
                        appendLog("结果将追加写入: " + spec.outFile.getPath() + " (" + outputCharset + ")");
                    } catch (Throwable e) {
                        appendLog("无法打开结果文件，仅显示搜索结果: " + e.getMessage());
                        writer = null;
                    }
                }

                int processed = 0;
                int hits = 0;
                int errors = 0;
                boolean reachedLimit = false;
                try {
                    for (File file : files) {
                        if (indicator.isCanceled()) break;
                        processed++;
                        final int current = processed;
                        indicator.setFraction((double) current / files.size());
                        indicator.setText("(" + current + "/" + files.size() + ") " + file.getName());
                        long now = System.currentTimeMillis();
                        if (now - lastStatusFlush >= 200) {
                            lastStatusFlush = now;
                            updateStatus("文件 " + current + "/" + files.size() + "，匹配 " + hits
                                    + "，上限 " + spec.maxResults);
                        }
                        logThrottled("读取: " + file.getPath());

                        final List<LogResult> fileHits = new ArrayList<>();
                        Throwable readError = null;
                        for (Charset charset : candidateCharsets(spec.encoding)) {
                            fileHits.clear();
                            try {
                                scanFile(file, charset, (line, lineNo) -> {
                                    boolean matched = regex != null
                                            ? regex.matcher(line).find()
                                            : (spec.caseSensitive
                                            ? line.contains(literal)
                                            : line.toLowerCase(Locale.ROOT).contains(literal));
                                    if (matched) {
                                        fileHits.add(new LogResult(true, 0,
                                                true, file.getPath(), lineNo, line, ""));
                                    }
                                });
                                readError = null;
                                break;
                            } catch (MalformedInputException e) {
                                readError = e;
                            } catch (Throwable e) {
                                readError = e;
                                break;
                            }
                        }

                        if (readError != null) {
                            errors++;
                            appendLog("读取失败: " + file.getPath() + " -> " + readError.getMessage());
                            if (!spec.skipError) break;
                            continue;
                        }

                        for (LogResult hit : fileHits) {
                            addPending(hit);
                            hits++;
                            if (writer != null) {
                                try {
                                    writer.write(hit.getFile() + ":" + hit.getLineNo() + ":" + hit.getContent() + "\n");
                                } catch (Throwable e) {
                                    appendLog("写结果文件失败: " + e.getMessage());
                                }
                            }
                            if (hits >= spec.maxResults) {
                                reachedLimit = true;
                                break;
                            }
                        }
                        if (reachedLimit) break;
                    }
                } finally {
                    if (writer != null) {
                        try {
                            writer.flush();
                        } catch (Throwable ignored) {
                        } finally {
                            try {
                                writer.close();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    flushResults();
                    boolean canceled = indicator.isCanceled();
                    long cost = System.currentTimeMillis() - start;
                    String summary = (canceled ? "已停止" : "执行结束") + "，扫描 " + processed + "/"
                            + files.size() + " 文件，匹配 " + hits + " 条，读取失败 " + errors
                            + " 个，耗时 " + cost + " ms";
                    if (reachedLimit) summary += "（已达到结果上限 " + spec.maxResults + " 条）";
                    appendLog(summary);
                    updateStatus(summary);
                    SwingUtilities.invokeLater(() -> {
                        button_execute.setText("执行");
                        indicatorAtomicReference.set(null);
                    });
                }
            }
        };
        task.setCancelText("停止");
        task.setCancelTooltipText("停止搜索");
        ProgressManager.getInstance().run(task);
    }

    private static List<Charset> candidateCharsets(String choice) {
        Charset gbk = Charset.forName("GBK");
        if ("UTF-8".equals(choice)) return Collections.singletonList(StandardCharsets.UTF_8);
        if ("GBK".equals(choice)) return Collections.singletonList(gbk);
        if ("ISO-8859-1".equals(choice)) return Collections.singletonList(StandardCharsets.ISO_8859_1);
        return Arrays.asList(StandardCharsets.UTF_8, gbk, StandardCharsets.ISO_8859_1);
    }

    private static void scanFile(File file, Charset charset, LineConsumer consumer) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(file.toPath(), charset)) {
            String line;
            int lineNo = 1;
            while ((line = reader.readLine()) != null) {
                consumer.accept(line, lineNo++);
            }
        }
    }

    private static void collectFiles(File root, FileNameMatcher matcher, int recentDays, List<File> out) {
        long cutoff = recentDays > 0 ? System.currentTimeMillis() - recentDays * 86400000L : 0;
        try (Stream<Path> stream = Files.walk(root.toPath())) {
            stream.filter(Files::isRegularFile).forEach(p -> {
                File f = p.toFile();
                if (cutoff > 0 && f.lastModified() < cutoff) return;
                if (matcher.accept(f)) out.add(f);
            });
        } catch (Throwable e) {
            appendLogStatic("遍历目录失败: " + root.getPath() + " -> " + e.getMessage());
        }
    }

    private static void appendLogStatic(String text) {
        if (me != null) me.appendLog(text);
    }

    private interface LineConsumer {
        void accept(String line, int lineNo);
    }

    /**
     * 文件名过滤：支持 *.log,*.txt 通配、!排除、re:正则。
     */
    static class FileNameMatcher {
        private final List<Pattern> includes = new ArrayList<>();
        private final List<Pattern> excludes = new ArrayList<>();

        FileNameMatcher(String ruleText) {
            String text = StrUtil.isBlank(ruleText) ? "*.log" : ruleText;
            for (String raw : Splitter.onPattern("[,;，；\\n]").omitEmptyStrings().trimResults().split(text)) {
                boolean negative = raw.startsWith("!");
                String rule = negative ? raw.substring(1) : raw;
                Pattern pattern = compileRule(rule);
                if (pattern == null) continue;
                (negative ? excludes : includes).add(pattern);
            }
        }

        boolean accept(File file) {
            String name = file.getName().toLowerCase(Locale.ROOT);
            for (Pattern p : excludes) if (p.matcher(name).matches()) return false;
            if (includes.isEmpty()) return true;
            for (Pattern p : includes) if (p.matcher(name).matches()) return true;
            return false;
        }

        private static Pattern compileRule(String rule) {
            if (rule.startsWith("re:")) {
                try {
                    return Pattern.compile(rule.substring(3), Pattern.CASE_INSENSITIVE);
                } catch (Throwable ignored) {
                    return null;
                }
            }
            StringBuilder sb = new StringBuilder();
            String lower = rule.toLowerCase(Locale.ROOT);
            for (int i = 0; i < lower.length(); i++) {
                char c = lower.charAt(i);
                if (c == '*') sb.append(".*");
                else if (c == '?') sb.append('.');
                else {
                    if ("\\.[](){}|^$+".indexOf(c) >= 0) sb.append('\\');
                    sb.append(c);
                }
            }
            try {
                return Pattern.compile(sb.toString());
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    @Data
    @AllArgsConstructor
    private static class SearchSpec {
        List<File> roots;
        String matchText;
        boolean regex;
        boolean caseSensitive;
        int maxResults;
        int recentDays;
        boolean skipError;
        String fileFilter;
        String encoding;
        File outFile;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LogResult {
        private boolean selected = true;
        private int index;
        private boolean success;
        private String file;
        private int lineNo;
        private String content;
        private String message;
    }

    private void addPending(LogResult row) {
        row.setIndex(resultSeq.incrementAndGet());
        synchronized (pendingResults) {
            pendingResults.add(row);
            if (pendingResults.size() >= 50) flushResults();
        }
    }

    /**
     * 后台积累结果后批量刷新，避免每条匹配都触发一次 EDT 事件。
     */
    private void flushResults() {
        Runnable r = () -> {
            List<LogResult> batch;
            synchronized (pendingResults) {
                if (pendingResults.isEmpty()) return;
                batch = new ArrayList<>(pendingResults);
                pendingResults.clear();
            }
            for (LogResult row : batch) {
                resultRows.add(row);
                tableModel_result.addRow(toVector(row));
            }
            lastUiFlush = System.currentTimeMillis();
        };
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    private Vector<Object> toVector(LogResult row) {
        Vector<Object> v = new Vector<>();
        v.add(row.isSelected());
        v.add(row.getIndex());
        v.add(row.isSuccess() ? "成功" : "失败");
        v.add(row.getFile());
        v.add(row.getLineNo());
        v.add(row.getContent());
        return v;
    }

    private void clearResults() {
        synchronized (pendingResults) {
            pendingResults.clear();
        }
        resultRows.clear();
        while (tableModel_result.getRowCount() > 0) {
            tableModel_result.removeRow(0);
        }
        resultSeq.set(0);
        if (textField_resultFilter != null) textField_resultFilter.setText("");
        updateStatus("结果已清空");
    }

    public void setSelectTableDatas(List<LogResult> rows) {
        while (tableModel_result.getRowCount() > 0) {
            tableModel_result.removeRow(0);
        }
        for (LogResult row : rows) {
            tableModel_result.addRow(toVector(row));
        }
    }

    private void applyResultFilter() {
        if (table_result == null || textField_resultFilter == null) return;
        TableRowSorter<DefaultTableModel> sorter =
                (TableRowSorter<DefaultTableModel>) table_result.getRowSorter();
        if (sorter == null) return;
        String text = StringUtil.trim(textField_resultFilter.getText());
        if (StrUtil.isBlank(text)) {
            sorter.setRowFilter(null);
        } else {
            sorter.setRowFilter(RowFilter.regexFilter(Pattern.quote(text), 1, 2, 3, 4, 5));
        }
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return this.getClass().getName();
    }

    @Override
    public void dispose() {
        ProgressIndicator indicator = indicatorAtomicReference.get();
        if (indicator != null && !indicator.isCanceled()) indicator.cancel();
        if (me == this) me = null;
        super.dispose();
    }

    private void onCancel() {
        dispose();
    }

    // 显式指定分隔线 UI，绕开部分 JBR/主题下 UIManager 缺 PopupMenuSeparatorUI 的问题。
    private static JSeparator menuSeparator() {
        return new JSeparator(JSeparator.HORIZONTAL) {
            @Override
            public void updateUI() {
                setUI(new javax.swing.plaf.basic.BasicPopupMenuSeparatorUI());
            }
        };
    }

    @Data
    @AllArgsConstructor
    public static class MySelectFileTableMouseAdpaterImpl extends MouseAdapter {
        private SearchNclogsDialog dialog;

        @Override
        public void mousePressed(MouseEvent me) {
            if (!SwingUtilities.isRightMouseButton(me)) return;
            int viewRow = dialog.table_result.rowAtPoint(me.getPoint());
            if (viewRow < 0) return;
            int modelRow = dialog.table_result.convertRowIndexToModel(viewRow);
            int column = dialog.table_result.columnAtPoint(me.getPoint());
            final LogResult clicked = modelRow >= 0 && modelRow < dialog.resultRows.size()
                    ? dialog.resultRows.get(modelRow) : null;

            JPopupMenu popup = new JPopupMenu();

            JMenuItem find = new JMenuItem("查找");
            find.addActionListener(e -> new SearchTableFieldDialog(dialog.getProject(), dialog.table_result).show());
            popup.add(find);

            JMenuItem jumpSource = new JMenuItem("跳转到源码（异常堆栈行）");
            jumpSource.setToolTipText("选中结果是 at xxx.Yyy.method(Yyy.java:123) 形式的堆栈行时可直接跳转");
            jumpSource.addActionListener(e -> {
                String text = clicked == null ? null : clicked.getContent();
                StackTraceNavigator.Frame frame = StackTraceNavigator.parse(text);
                if (frame == null) {
                    dialog.updateStatus("该行不是可识别的异常堆栈行");
                    return;
                }
                if (StackTraceNavigator.navigate(dialog.getProject(), frame)) {
                    dialog.updateStatus("已跳转到 " + frame.display());
                } else {
                    dialog.updateStatus("未找到源码：" + frame.className);
                }
            });
            popup.add(jumpSource);
            popup.add(menuSeparator());

            JMenuItem selectAll = new JMenuItem("全选/全消");
            selectAll.addActionListener(e -> {
                boolean target = dialog.resultRows.stream().noneMatch(LogResult::isSelected);
                for (LogResult r : dialog.resultRows) r.setSelected(target);
                dialog.setSelectTableDatas(new ArrayList<>(dialog.resultRows));
            });
            popup.add(selectAll);
            popup.add(menuSeparator());

            JMenuItem copySelected = new JMenuItem("复制选中行内容");
            copySelected.addActionListener(e -> {
                List<LogResult> selected = selectedResults();
                if (selected.isEmpty()) {
                    dialog.updateStatus("请先勾选结果行");
                    return;
                }
                copyToClipboard(Joiner.on('\n').join(selected.stream()
                        .map(LogResult::getContent).collect(Collectors.toList())));
                dialog.updateStatus("已复制 " + selected.size() + " 行内容");
            });
            popup.add(copySelected);

            JMenuItem copySelectedDetail = new JMenuItem("复制选中行(文件:行号:内容)");
            copySelectedDetail.addActionListener(e -> {
                List<LogResult> selected = selectedResults();
                if (selected.isEmpty()) {
                    dialog.updateStatus("请先勾选结果行");
                    return;
                }
                copyToClipboard(Joiner.on('\n').join(selected.stream()
                        .map(r -> r.getFile() + ":" + r.getLineNo() + ":" + r.getContent())
                        .collect(Collectors.toList())));
                dialog.updateStatus("已复制 " + selected.size() + " 行详情");
            });
            popup.add(copySelectedDetail);

            JMenuItem copyAll = new JMenuItem("复制全部内容");
            copyAll.addActionListener(e -> copyToClipboard(Joiner.on('\n').join(
                    dialog.resultRows.stream().map(LogResult::getContent).collect(Collectors.toList()))));
            popup.add(copyAll);
            popup.add(menuSeparator());

            JMenuItem exportSelected = new JMenuItem("导出选中到文件…");
            exportSelected.addActionListener(e -> exportSelected());
            popup.add(exportSelected);

            JMenuItem openDir = new JMenuItem("打开所在文件夹");
            openDir.addActionListener(e -> {
                if (clicked == null) return;
                File dir = new File(clicked.getFile()).getParentFile();
                if (dir != null && dir.isDirectory()) IoUtil.tryOpenFileExpolor(dir);
            });
            popup.add(openDir);
            popup.add(menuSeparator());

            JMenuItem edit = new JMenuItem("编辑");
            edit.addActionListener(e -> {
                dialog.table_result.clearSelection();
                dialog.table_result.editCellAt(viewRow, column);
            });
            popup.add(edit);

            JMenuItem deleteSelected = new JMenuItem("删除选中行");
            deleteSelected.addActionListener(e -> {
                int before = dialog.resultRows.size();
                dialog.resultRows.removeIf(LogResult::isSelected);
                dialog.setSelectTableDatas(new ArrayList<>(dialog.resultRows));
                dialog.updateStatus("已删除 " + (before - dialog.resultRows.size()) + " 行");
            });
            popup.add(deleteSelected);

            JMenuItem deleteOne = new JMenuItem("删本行");
            deleteOne.addActionListener(e -> {
                if (clicked == null) return;
                dialog.resultRows.remove(clicked);
                dialog.setSelectTableDatas(new ArrayList<>(dialog.resultRows));
            });
            popup.add(deleteOne);

            popup.show(me.getComponent(), me.getX(), me.getY());
        }

        private List<LogResult> selectedResults() {
            return dialog.resultRows.stream().filter(LogResult::isSelected).collect(Collectors.toList());
        }

        private void copyToClipboard(String text) {
            try {
                Clipboard clip = Toolkit.getDefaultToolkit().getSystemClipboard();
                Transferable tText = new StringSelection(text);
                clip.setContents(tText, null);
            } catch (Throwable ignored) {
            }
        }

        private void exportSelected() {
            List<LogResult> selected = selectedResults();
            if (selected.isEmpty()) {
                dialog.updateStatus("请先勾选要导出的结果行");
                return;
            }
            JFileChooser chooser = new JFileChooser(dialog.project == null ? null : dialog.project.getBasePath());
            chooser.setDialogTitle("导出选中的日志搜索结果");
            chooser.setSelectedFile(new File("日志搜索结果_" + DateUtil.format(DateUtil.date(), "yyyyMMdd_HHmmss") + ".txt"));
            if (chooser.showSaveDialog(dialog.getContentPane()) != JFileChooser.APPROVE_OPTION) return;
            File file = chooser.getSelectedFile();
            StringBuilder sb = new StringBuilder("序号\t文件路径\t行号\t内容\n");
            for (LogResult r : selected) {
                sb.append(r.getIndex()).append('\t').append(r.getFile()).append('\t')
                        .append(r.getLineNo()).append('\t').append(r.getContent()).append('\n');
            }
            try {
                Files.write(file.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
                dialog.updateStatus("已导出 " + selected.size() + " 行到 " + file.getAbsolutePath());
            } catch (Throwable t) {
                dialog.updateStatus("导出失败: " + t.getMessage());
            }
        }
    }
}
