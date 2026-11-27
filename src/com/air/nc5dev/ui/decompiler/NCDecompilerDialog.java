package com.air.nc5dev.ui.decompiler;

import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.decompiler.DecompilerUtil;
import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.MyTableCellEditor;
import com.air.nc5dev.ui.MyTableRenderer;
import com.air.nc5dev.ui.SearchTableFieldDialog;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.google.common.collect.Sets;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.components.*;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import lombok.AllArgsConstructor;
import lombok.Data;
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
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.List;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * NC 目录一键反编译弹框。
 *
 * <p>统一使用 DialogForm 共享表单布局；路径扫描改为后台任务；表格列宽可伸缩；
 * 配置持久化；启动/停止按钮状态可见；结果表右键支持批量勾选和复制。</p>
 */
@Data
public class NCDecompilerDialog extends DialogWrapper {
    private static final String CFG_HOME = "decompiler_home";
    private static final String CFG_HOME_PROJECT = "decompiler_home_project";
    private static final String CFG_OUT = "decompiler_out";
    private static final String CFG_ENCODING = "decompiler_encoding";
    private static final String CFG_OUTLOG = "decompiler_outlog";
    private static final String CFG_JARNAME = "decompiler_jarname";
    private static final String CFG_THREADS = "decompiler_threads";
    private static final String CFG_AUTO_SCROLL = "decompiler_auto_scroll";
    private static final String CFG_DOUBLE_THREAD = "decompiler_double_thread";

    JBTabbedPane contentPane;
    JBPanel panel_main;
    JBTextArea textFieldSerach;
    JButton buttonStart;
    JButton buttonStop;
    JBLabel labelInfo;
    JBLabel statusLabel;
    JProgressBar progressBar;
    JBTextField home;
    JBTextField out;
    JBTextField encoding;
    JBTextField threadNumField;
    JBTextField resultFilter;
    JBCheckBox outlog;
    JBCheckBox jarname;
    JBTable paths;
    DefaultTableModel pathsTableModel;
    Project project;
    long start;
    AtomicInteger threadNum = new AtomicInteger(2);
    boolean autoLogScr = false;
    boolean doubleThread = false;

    private boolean settingOut = false;
    private boolean outUserEdited = false;
    private volatile boolean running = false;
    private final AtomicInteger loadGeneration = new AtomicInteger(0);
    private DecompilerUtil decompilerUtil;

    public NCDecompilerDialog(Project project) {
        super(project);
        this.project = project;
        createCenterPanel();
        init();
        setOKActionEnabled(false);
        setCancelButtonText("取消");
        setTitle("NC目录一键反编译代码(仅做学习测试用,请勿违法使用,本人不负任何责任!如果闪退 加大内存和日志窗口右键调小反编译线程数量)");
    }

    public JComponent getContentPane() {
        return createCenterPanel();
    }

    private void createCenterPanel0() {
        JBTabbedPane jtab = new JBTabbedPane();
        contentPane = jtab;

        panel_main = new JBPanel();
        DialogForm.install(panel_main);
        jtab.addTab("选项", new JBScrollPane(panel_main));

        int row = 0;
        labelInfo = new JBLabel("点击启动反编译按钮开始执行，日志窗口右键有更多菜单");
        DialogForm.addControl(panel_main, labelInfo, 0, row, 0);
        row++;

        home = new JBTextField();
        home.setToolTipText("当前工程配置的 NCHOME；切换工程后自动跟随");
        home.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                loadPathsAsync();
            }
        });
        DialogForm.addControl(panel_main, new JBLabel("NCHOME:"), 0, row, 1);
        DialogForm.addInput(panel_main, home, 1, row, 1);
        JButton buttonSelectHome = new JButton("选择…");
        buttonSelectHome.addActionListener(e -> chooseHome());
        DialogForm.addControl(panel_main, buttonSelectHome, 2, row, 1);
        JButton buttonUseProject = new JButton("使用工程 NCHOME");
        buttonUseProject.addActionListener(e -> useProjectHome());
        DialogForm.addControl(panel_main, buttonUseProject, 3, row, 0);
        row++;

        out = new JBTextField();
        out.setToolTipText("反编译输出目录，默认为 NCHOME 下的 decom");
        out.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                markOutEdited();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                markOutEdited();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                markOutEdited();
            }
        });
        DialogForm.addControl(panel_main, new JBLabel("输出路径:"), 0, row, 1);
        DialogForm.addInput(panel_main, out, 1, row, 1);
        JButton buttonSelectOut = new JButton("选择…");
        buttonSelectOut.addActionListener(e -> chooseOut());
        DialogForm.addControl(panel_main, buttonSelectOut, 2, row, 1);
        JButton buttonOpenOut = new JButton("打开输出目录");
        buttonOpenOut.addActionListener(e -> openOutputDir());
        DialogForm.addControl(panel_main, buttonOpenOut, 3, row, 0);
        row++;

        outlog = new JBCheckBox("输出日志文件(同时界面显示)");
        jarname = new JBCheckBox("非用友NC系列(Jar名做目录)");
        jarname.addActionListener(e -> {
            if (jarname.isSelected() && StrUtil.isBlank(cfg(CFG_ENCODING, null))) encoding.setText("UTF8");
            loadPathsAsync();
        });
        encoding = new JBTextField();
        encoding.setToolTipText("输出 Java 源码编码，NC 一般 GBK，非用友 Jar 一般 UTF8");
        threadNumField = new JBTextField();
        threadNumField.setToolTipText("并发反编译线程数，闪退时调小，建议 1~4");
        JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        options.add(outlog);
        options.add(jarname);
        options.add(new JBLabel("输出编码:"));
        options.add(encoding);
        options.add(new JBLabel("线程数:"));
        options.add(threadNumField);
        DialogForm.addControl(panel_main, new JBLabel("选项:"), 0, row, 1);
        DialogForm.addInput(panel_main, options, 1, row, 0);
        row++;

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 2));
        buttonStart = new JButton("启动反编译");
        buttonStart.addActionListener(e -> execute());
        buttonStop = new JButton("停止反编译");
        buttonStop.setEnabled(false);
        buttonStop.addActionListener(e -> stopTask());
        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setPreferredSize(JBUI.size(160, 22));
        statusLabel = new JBLabel("就绪");
        actions.add(buttonStart);
        actions.add(buttonStop);
        actions.add(progressBar);
        actions.add(statusLabel);
        DialogForm.addControl(panel_main, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(panel_main, actions, 1, row, 0);
        row++;

        resultFilter = new JBTextField();
        resultFilter.setToolTipText("过滤路径/状态（只影响显示，反编译仍按表格模型原始行处理）");
        resultFilter.getDocument().addDocumentListener(new DocumentListener() {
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
        DialogForm.addControl(panel_main, new JBLabel("结果过滤:"), 0, row, 1);
        DialogForm.addInput(panel_main, resultFilter, 1, row, 0);
        row++;

        Vector<String> heads = new Vector<>(Arrays.asList("选择", "路径", "状态"));
        pathsTableModel = new DefaultTableModel(heads, 0) {
            @Override
            public Class<?> getColumnClass(int columnIndex) {
                return columnIndex == 0 ? Boolean.class : String.class;
            }
        };
        paths = new AutoFitJBTable(pathsTableModel);
        paths.setRowSorter(new TableRowSorter<>(pathsTableModel));
        paths.setBorder(LineBorder.createBlackLineBorder());
        // 允许路径列吸收剩余宽度，避免表格只占左侧一小条。
        paths.setAutoResizeMode(JTable.AUTO_RESIZE_SUBSEQUENT_COLUMNS);
        TableColumn selectCol = paths.getColumnModel().getColumn(0);
        selectCol.setMinWidth(55);
        selectCol.setPreferredWidth(55);
        selectCol.setMaxWidth(55);
        TableColumn pathCol = paths.getColumnModel().getColumn(1);
        pathCol.setPreferredWidth(520);
        TableColumn statusCol = paths.getColumnModel().getColumn(2);
        statusCol.setPreferredWidth(120);
        statusCol.setMaxWidth(160);
        paths.addMouseListener(new MySelectFileTableMouseAdpaterImpl(this, paths));
        MyTableRenderer cellRenderer = new MyTableRenderer();
        cellRenderer.getSelectColorIndex().put(0, new Color(170, 200, 140));
        cellRenderer.getUnSelectColorIndex().put(0, new Color(150, 50, 50));
        cellRenderer.getColumn2ToolTipTextMap().put(0, "勾选的才会被反编译");
        for (int i = 0; i < paths.getColumnCount(); i++) {
            paths.getColumnModel().getColumn(i).setCellRenderer(cellRenderer);
        }
        paths.getColumnModel().getColumn(0).setCellEditor(new MyTableCellEditor(this, new JBCheckBox()));
        JBScrollPane tableScroll = new JBScrollPane(paths);
        DialogForm.addContent(panel_main, tableScroll, row);
        row++;

        textFieldSerach = new JBTextArea();
        textFieldSerach.setEditable(false);
        textFieldSerach.setLineWrap(true);
        textFieldSerach.setWrapStyleWord(true);
        textFieldSerach.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON1) return;
                JPopupMenu popup = new JPopupMenu();
                JMenuItem scroll = new JMenuItem(autoLogScr ? "关闭自动滚动" : "打开自动滚动");
                scroll.addActionListener(ev -> {
                    autoLogScr = !autoLogScr;
                    saveConfig();
                });
                popup.add(scroll);

                JMenuItem thread = new JMenuItem("设置反编译线程数量");
                thread.addActionListener(ev -> {
                    String input = Messages.showInputDialog(NCDecompilerDialog.this.getProject(),
                            "请输入反编译并发线程数量：", "设置线程数", Messages.getQuestionIcon(),
                            String.valueOf(threadNum.get()), null);
                    if (input == null) return;
                    int n = NumberUtil.parseInt(input);
                    n = n < 1 ? threadNum.get() : n;
                    if (n < 1) n = 1;
                    if (n > 64) n = 64;
                    threadNum.set(n);
                    threadNumField.setText(String.valueOf(n));
                    saveConfig();
                    updateStatus("反编译线程数: " + n);
                });
                popup.add(thread);

                JMenuItem dbl = new JMenuItem(doubleThread ? "关闭双重线程" : "打开双重线程(目录和文件都多线程)");
                dbl.addActionListener(ev -> {
                    doubleThread = !doubleThread;
                    saveConfig();
                    updateStatus(doubleThread ? "已打开双重线程" : "已关闭双重线程");
                });
                popup.add(dbl);

                JMenuItem clear = new JMenuItem("清空日志");
                clear.addActionListener(ev -> textFieldSerach.setText(""));
                popup.add(menuSeparator());
                popup.add(clear);

                JMenuItem openLogDir = new JMenuItem("打开输出目录");
                openLogDir.addActionListener(ev -> openOutputDir());
                popup.add(openLogDir);

                popup.show(e.getComponent(), e.getX(), e.getY());
            }
        });
        JBScrollPane logScroll = new JBScrollPane(textFieldSerach);
        DialogForm.addContent(panel_main, logScroll, row);

        initDefualtValues();
    }

    private void markOutEdited() {
        if (!settingOut) outUserEdited = true;
    }

    private void setOutText(String text) {
        settingOut = true;
        try {
            out.setText(text);
        } finally {
            settingOut = false;
        }
    }

    private String cfg(String key, String def) {
        try {
            return ProjectNCConfigUtil.getConfigValue(project, key, def);
        } catch (Throwable e) {
            return def;
        }
    }

    private void saveConfig() {
        try {
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_HOME, home.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_HOME_PROJECT,
                    project == null || project.getBasePath() == null ? "" : project.getBasePath());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_OUT, out.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_ENCODING, encoding.getText());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_OUTLOG, String.valueOf(outlog.isSelected()));
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_JARNAME, String.valueOf(jarname.isSelected()));
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_THREADS, String.valueOf(threadNum.get()));
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_AUTO_SCROLL, String.valueOf(autoLogScr));
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_DOUBLE_THREAD, String.valueOf(doubleThread));
        } catch (Throwable ignored) {
        }
    }

    private void chooseHome() {
        VirtualFile dir = chooseDir("选择 NCHOME 目录", home.getText());
        if (dir != null) {
            home.setText(dir.getPath());
            loadPathsAsync();
        }
    }

    private void chooseOut() {
        VirtualFile dir = chooseDir("选择反编译输出目录", out.getText());
        if (dir != null) {
            setOutText(dir.getPath());
            outUserEdited = true;
            saveConfig();
        }
    }

    private VirtualFile chooseDir(String title, String current) {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(false, true, false, false, false, false);
        descriptor.setTitle(title);
        VirtualFile initial = null;
        if (!StrUtil.isBlank(current)) {
            try {
                initial = LocalFileSystem.getInstance().findFileByIoFile(new File(current));
            } catch (Throwable ignored) {
            }
        }
        return FileChooser.chooseFile(descriptor, project, initial);
    }

    private void useProjectHome() {
        String path = ProjectNCConfigUtil.getNCHomePath(project);
        if (StrUtil.isBlank(path)) {
            Messages.showWarningDialog(project, "当前工程未配置 NCHOME。", "反编译");
            return;
        }
        home.setText(path);
        loadPathsAsync();
    }

    private void openOutputDir() {
        String path = out.getText();
        File dir = StrUtil.isBlank(path) ? null : new File(path);
        if (dir == null || !dir.isDirectory()) {
            updateStatus("输出目录尚不存在: " + path);
            return;
        }
        IoUtil.tryOpenFileExpolor(dir);
    }

    private void loadPathsAsync() {
        final int generation = loadGeneration.incrementAndGet();
        final String homeText = home.getText();
        final boolean byJarName = jarname.isSelected();
        updateStatus("正在扫描反编译目录…");
        Task.Backgroundable task = new Task.Backgroundable(project, "扫描反编译目录", true) {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicator.setText("扫描目录: " + homeText);
                List<File> paths = collectPaths(homeText, byJarName);
                if (generation != loadGeneration.get() || indicator.isCanceled()) return;
                SwingUtilities.invokeLater(() -> applyPaths(paths, generation));
            }
        };
        ProgressManager.getInstance().run(task);
    }

    private static List<File> collectPaths(String homeText, boolean byJarName) {
        Set<File> found;
        if (byJarName) {
            found = loadAllChildDir(new File(homeText));
        } else {
            found = DecompilerUtil.loadPaths(homeText);
        }
        if (found == null) return new ArrayList<>();
        List<File> result = new ArrayList<>();
        for (File f : found) {
            if (f != null && f.isDirectory()) result.add(f);
        }
        return result;
    }

    private void applyPaths(List<File> found, int generation) {
        if (generation != loadGeneration.get()) return;
        pathsTableModel.setRowCount(0);
        for (File p : found) {
            Vector<Object> row = new Vector<>();
            row.add(true);
            row.add(p.getPath());
            row.add("待处理");
            pathsTableModel.addRow(row);
        }
        if (!outUserEdited) setOutText(defaultOut(home.getText()));
        updateStatus("已扫描 " + found.size() + " 个待反编译目录");
        labelInfo.setText("共 " + found.size() + " 个目录可反编译，勾选后点启动；日志区右键可调线程数");
    }

    private static String defaultOut(String homeText) {
        return StrUtil.isBlank(homeText) ? "" : homeText + File.separatorChar + "decom";
    }

    public void loadPaths() {
        applyPaths(collectPaths(home.getText(), jarname.isSelected()), loadGeneration.incrementAndGet());
    }

    private static Set<File> loadAllChildDir(File dir) {
        LinkedHashSet<File> all = Sets.newLinkedHashSet();
        if (dir == null || !dir.isDirectory()) return all;
        File[] fs = dir.listFiles();
        if (fs == null) return all;
        for (File f : fs) {
            if (f.isDirectory()) {
                all.addAll(loadAllChildDir(f));
                continue;
            }
            String name = f.getName().toLowerCase();
            if (name.endsWith(".jar") || name.endsWith(".class")) {
                if (f.getParentFile() != null) all.add(f.getParentFile());
            }
        }
        return all;
    }

    public void clearTable() {
        pathsTableModel.setRowCount(0);
    }

    @Override
    protected void doOKAction() {
        execute();
    }

    private void execute() {
        if (running) {
            stopTask();
            return;
        }
        String homeText = StringUtilTrim(home.getText());
        if (StrUtil.isBlank(homeText) || !new File(homeText).isDirectory()) {
            Messages.showWarningDialog(project, "请先选择存在的 NCHOME 目录。", "反编译");
            return;
        }
        String outText = StringUtilTrim(out.getText());
        if (StrUtil.isBlank(outText)) {
            Messages.showWarningDialog(project, "请填写反编译输出目录。", "反编译");
            return;
        }
        File outDir = new File(outText);
        if (!outDir.isDirectory() && !outDir.mkdirs()) {
            Messages.showWarningDialog(project, "无法创建输出目录: " + outText, "反编译");
            return;
        }
        if (pathsTableModel.getRowCount() == 0) {
            Messages.showWarningDialog(project, "没有可反编译的目录，请检查 NCHOME 或切换扫描模式。", "反编译");
            return;
        }

        int n = NumberUtil.parseInt(threadNumField.getText());
        n = n < 1 ? threadNum.get() : n;
        if (n < 1) n = 1;
        if (n > 64) n = 64;
        threadNum.set(n);
        threadNumField.setText(String.valueOf(n));
        saveConfig();

        running = true;
        buttonStart.setEnabled(false);
        buttonStop.setEnabled(true);
        progressBar.setIndeterminate(true);
        updateStatus("正在准备反编译…");
        start = System.currentTimeMillis();

        Task.Backgroundable task = new Task.Backgroundable(project, "正在反编译，耗时较长，完成后会自动打开", true) {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    startTask(indicator);
                } catch (Throwable e) {
                    LogUtil.error(e.getMessage(), e);
                    decompilerUtil = null;
                } finally {
                    SwingUtilities.invokeLater(() -> {
                        running = false;
                        buttonStart.setEnabled(true);
                        buttonStop.setEnabled(false);
                        progressBar.setIndeterminate(false);
                        progressBar.setValue(0);
                        updateStatus("反编译任务结束，耗时 " + (System.currentTimeMillis() - start) + " ms");
                    });
                }
            }
        };
        task.setCancelText("停止任务");
        task.setCancelTooltipText("停止这个任务");
        ProgressManager.getInstance().run(task);
    }

    private static String StringUtilTrim(String text) {
        return StrUtil.isBlank(text) ? "" : text.trim();
    }

    private void startTask(ProgressIndicator indicator) {
        decompilerUtil = new DecompilerUtil()
                .setDialog(this)
                .setNchome(home.getText())
                .setOut(out.getText())
                .setENCODING(encoding.getText())
                .setOutlog(outlog.isSelected())
                .setJarNameUseOut(jarname.isSelected())
                .setIndicator(indicator)
                .setTextArea(getTextFieldSerach())
                .setAutoLogScr(autoLogScr)
                .setDoubleThread(doubleThread)
                .setThreadNum(threadNum.get());

        if (StrUtil.isBlank(decompilerUtil.getNchome())) {
            appendLog("请输入NCHOME文件夹路径");
            indicator.setText("请输入NCHOME文件夹路径");
            return;
        }
        if (StrUtil.isBlank(decompilerUtil.getOut())) {
            appendLog("请输入输出文件夹路径");
            indicator.setText("请输入输出文件夹路径");
            return;
        }
        decompilerUtil.run();
    }

    private void stopTask() {
        if (decompilerUtil != null && decompilerUtil.getIndicator() != null) {
            decompilerUtil.getIndicator().cancel();
            updateStatus("已请求停止，等待当前文件结束…");
        } else {
            updateStatus("当前没有运行中的反编译任务");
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
            String projectBase = project == null || project.getBasePath() == null ? "" : project.getBasePath();
            String savedHome = cfg(CFG_HOME, null);
            String savedProject = cfg(CFG_HOME_PROJECT, null);
            String defaultHome = ProjectNCConfigUtil.getNCHomePath(project);
            String homeValue = savedHome != null && savedProject != null && savedProject.equals(projectBase)
                    && StrUtil.isNotBlank(savedHome) ? savedHome : StrUtil.blankToDefault(defaultHome, "");
            home.setText(homeValue);

            jarname.setSelected(Boolean.parseBoolean(cfg(CFG_JARNAME, "false")));
            encoding.setText(cfg(CFG_ENCODING, jarname.isSelected() ? "UTF8" : "GBK"));
            setOutText(cfg(CFG_OUT, defaultOut(homeValue)));
            outUserEdited = false;
            outlog.setSelected(Boolean.parseBoolean(cfg(CFG_OUTLOG, "false")));
            threadNumField.setText(cfg(CFG_THREADS, String.valueOf(threadNum.get())));
            autoLogScr = Boolean.parseBoolean(cfg(CFG_AUTO_SCROLL, "false"));
            doubleThread = Boolean.parseBoolean(cfg(CFG_DOUBLE_THREAD, "false"));
            textFieldSerach.setText("");
            labelInfo.setText("点击启动反编译按钮开始执行，日志窗口右键有更多菜单");
            updateStatus("就绪");
            loadPaths();
        } catch (Throwable e) {
            e.printStackTrace();
            LogUtil.error(e.getMessage(), e);
        }
    }

    private void applyResultFilter() {
        if (paths == null || resultFilter == null) return;
        TableRowSorter<DefaultTableModel> sorter =
                (TableRowSorter<DefaultTableModel>) paths.getRowSorter();
        if (sorter == null) return;
        String text = StrUtil.trim(resultFilter.getText());
        if (StrUtil.isBlank(text)) {
            sorter.setRowFilter(null);
        } else {
            sorter.setRowFilter(RowFilter.regexFilter(java.util.regex.Pattern.quote(text), 1, 2));
        }
    }

    void updateStatus(String text) {
        Runnable r = () -> {
            if (statusLabel != null) statusLabel.setText(text);
        };
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    void appendLog(String text) {
        Runnable r = () -> {
            if (textFieldSerach == null) return;
            if (textFieldSerach.getDocument().getLength() > 40000) {
                try {
                    textFieldSerach.getDocument().remove(0, 20000);
                } catch (Throwable ignored) {
                    textFieldSerach.setText("");
                }
            }
            textFieldSerach.append(text.endsWith("\n") ? text : text + "\n");
            if (autoLogScr) textFieldSerach.setCaretPosition(textFieldSerach.getDocument().getLength());
        };
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    // 显式分隔线 UI，规避 JBR/主题下 JPopupMenu$Separator 的 UIManager 缺项。
    private static JSeparator menuSeparator() {
        return new JSeparator(JSeparator.HORIZONTAL) {
            @Override
            public void updateUI() {
                setUI(new javax.swing.plaf.basic.BasicPopupMenuSeparatorUI());
            }
        };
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
        private NCDecompilerDialog dialog;
        private JTable table;

        @Override
        public void mousePressed(MouseEvent me) {
            if (!SwingUtilities.isRightMouseButton(me)) return;
            int viewRow = table.rowAtPoint(me.getPoint());
            if (viewRow < 0) return;
            int column = table.columnAtPoint(me.getPoint());
            final int row = table.convertRowIndexToModel(viewRow);

            JPopupMenu popup = new JPopupMenu();
            JMenuItem find = new JMenuItem("查找");
            find.addActionListener(e -> new SearchTableFieldDialog(dialog.getProject(), table).show());
            popup.add(find);

            final int modelCount = dialog.pathsTableModel.getRowCount();
            JMenuItem invert = new JMenuItem("反选");
            invert.addActionListener(e -> {
                for (int i = 0; i < modelCount; i++) {
                    dialog.pathsTableModel.setValueAt(!Boolean.TRUE.equals(dialog.pathsTableModel.getValueAt(i, 0)),
                            i, 0);
                }
            });
            popup.add(invert);

            JMenuItem selectAll = new JMenuItem("全选");
            selectAll.addActionListener(e -> {
                for (int i = 0; i < modelCount; i++) dialog.pathsTableModel.setValueAt(true, i, 0);
            });
            popup.add(selectAll);

            JMenuItem selectNone = new JMenuItem("全消");
            selectNone.addActionListener(e -> {
                for (int i = 0; i < modelCount; i++) dialog.pathsTableModel.setValueAt(false, i, 0);
            });
            popup.add(selectNone);

            JMenuItem invertSelected = new JMenuItem("选中行反选");
            invertSelected.addActionListener(e -> {
                int[] viewRows = table.getSelectedRows();
                Set<Integer> set = new LinkedHashSet<>();
                for (int r : viewRows) set.add(table.convertRowIndexToModel(r));
                for (int i = 0; i < modelCount; i++) {
                    if (set.contains(i)) {
                        dialog.pathsTableModel.setValueAt(!Boolean.TRUE.equals(dialog.pathsTableModel.getValueAt(i,
                                0)), i, 0);
                    }
                }
            });
            popup.add(invertSelected);
            popup.add(menuSeparator());

            JMenuItem copySelected = new JMenuItem("复制勾选目录");
            copySelected.addActionListener(e -> {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < modelCount; i++) {
                    if (Boolean.TRUE.equals(dialog.pathsTableModel.getValueAt(i, 0))) {
                        sb.append(dialog.pathsTableModel.getValueAt(i, 1)).append('\n');
                    }
                }
                copyToClipboard(sb.toString());
                dialog.updateStatus("已复制勾选目录");
            });
            popup.add(copySelected);

            JMenuItem copyRow = new JMenuItem("复制本行路径");
            copyRow.addActionListener(e -> copyToClipboard(String.valueOf(dialog.pathsTableModel.getValueAt(row, 1))));
            popup.add(copyRow);
            popup.add(menuSeparator());

            JMenuItem edit = new JMenuItem("编辑");
            edit.addActionListener(e -> {
                table.clearSelection();
                table.editCellAt(viewRow, column);
            });
            popup.add(edit);

            JMenuItem delete = new JMenuItem("删行");
            delete.addActionListener(e -> dialog.pathsTableModel.removeRow(row));
            popup.add(delete);

            JMenuItem openDir = new JMenuItem("打开此目录");
            openDir.addActionListener(e -> {
                File dir = new File(String.valueOf(dialog.pathsTableModel.getValueAt(row, 1)));
                if (dir.isDirectory()) IoUtil.tryOpenFileExpolor(dir);
            });
            popup.add(openDir);

            popup.show(me.getComponent(), me.getX(), me.getY());
        }

        private void copyToClipboard(String text) {
            try {
                Clipboard clip = Toolkit.getDefaultToolkit().getSystemClipboard();
                Transferable t = new StringSelection(text);
                clip.setContents(t, null);
            } catch (Throwable ignored) {
            }
        }
    }
}
