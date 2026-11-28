package com.air.nc5dev.ui.logtail;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.searchnclogs.SearchNclogsDialog;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.StackTraceNavigator;
import com.intellij.execution.impl.ConsoleViewImpl;
import com.intellij.execution.ui.ConsoleViewContentType;
import com.intellij.icons.AllIcons;
import com.intellij.ide.actions.RevealFileAction;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.project.Project;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 目录级实时日志监控面板：输出区使用 IDEA 原生 ConsoleViewImpl，
 * 左侧为原生竖排 ActionToolbar，风格与 IDEA 运行控制台一致。
 *
 * <p>持续轮询一个目录下所有匹配 glob 的日志文件，按字节增量读取新增内容；
 * 支持级别过滤、SQL 语句单独着色、每行来源文件名前缀、异常堆栈超链接跳转、
 * 配置持久化。</p>
 */
public class LogTailPanel extends JBPanel {
    private static final String CFG_DIR = "logtail_dir";
    private static final String CFG_DIR_PATTERN = "logtail_dir_pattern";
    private static final String CFG_EXCLUDE = "logtail_exclude";
    private static final String CFG_RECURSIVE = "logtail_recursive";
    private static final String CFG_LEVEL = "logtail_level";
    private static final String CFG_KEYWORD = "logtail_keyword";
    private static final String CFG_KEYWORD_FILTER = "logtail_keyword_filter";
    private static final String CFG_WRAP = "logtail_wrap";
    private static final int MAX_LINES = 20000;
    private static final int MAX_BYTES_PER_ROUND = 4 * 1024 * 1024;
    private static final long POLL_INTERVAL_MS = 250L;

    /** 打印到控制台第一行的用法提示（纯文本，console 不渲染 HTML）。 */
    private static final String USAGE_TIP =
            "用法提示：关键字多个用 逗号(,，)/分号/空格 隔开，勾选“只显示含关键字的行”后命中任意一个即显示、未勾选仅高亮；\n"
                    + "排除文件填文件名 glob，多个用逗号/空格隔开，命中的日志不读取（默认已排除 nchc-*.log、pa-log.log、searchlogger-*.log、uapbdsearch-*.log）；\n"
                    + "文件名匹配多个 glob 用逗号/空格隔开，! 前缀表示排除。\n";

    /** SQL 语句识别：覆盖常见的 DML/DDL 与 CTE 开头。 */
    private static final Pattern SQL_PATTERN = Pattern.compile(
            "(?i)(select\\s|insert\\s+into|update\\s+\\w+\\s+set|delete\\s+from|"
                    + "create\\s+table|alter\\s+table|drop\\s+table|with\\s+\\w+\\s+as\\s*\\()");
    private static final char REPLACEMENT_CHAR = (char) 0xFFFD;

    /** 按统一分隔符拆分输入项，去空；大小写转换由调用方按需处理。 */
    private static List<String> splitTerms(String text) {
        List<String> terms = new ArrayList<>();
        if (text == null) return terms;
        for (String raw : TERM_SEPARATOR.split(text.trim())) {
            if (!raw.isEmpty()) terms.add(raw);
        }
        return terms;
    }

    /** 自定义 Console 内容类型（注册一次复用，避免每行 new）。 */
    private static final ConsoleViewContentType SQL_TYPE = new ConsoleViewContentType(
            "NC_SQL_OUTPUT", new TextAttributes(new Color(0x7B, 0x1F, 0xA2), null, null, null, Font.BOLD));
    private static final ConsoleViewContentType SOURCE_TYPE = new ConsoleViewContentType(
            "NC_LOG_SOURCE", new TextAttributes(new Color(0x90, 0x90, 0x90), null, null, null, Font.PLAIN));
    private static final ConsoleViewContentType KEYWORD_TYPE = new ConsoleViewContentType(
            "NC_LOG_KEYWORD", new TextAttributes(new Color(0x00, 0x60, 0x00), new Color(0xFF, 0xE0, 0x66),
                    null, null, Font.BOLD));

    /** 默认排除的超大日志文件（glob）。 */
    private static final String DEFAULT_EXCLUDE =
            "nchc-*.log,pa-log.log,searchlogger-*.log,uapbdsearch-*.log";
    /** 关键字/文件名匹配/排除项的统一分隔符：中英文逗号、分号与任意空白。 */
    private static final Pattern TERM_SEPARATOR = Pattern.compile("[，,;；\\s]+");

    private final Project project;
    private final JBTextField textDir = new JBTextField();
    private final JBTextField textPattern = new JBTextField("*.log");
    private final JBTextField textExclude = new JBTextField(DEFAULT_EXCLUDE);
    private final JBCheckBox checkRecursive = new JBCheckBox("递归子目录", true);

    private final JComboBox<String> comboLevel = new JComboBox<>(new String[]{
            "全部", "ERROR", "WARN", "INFO", "DEBUG", "仅异常(Exception/错误)"});
    private final JBTextField textKeyword = new JBTextField();
    private final JBCheckBox checkKeywordFilter = new JBCheckBox("只显示含关键字的行", false);
    private final JBLabel status = new JBLabel("就绪");

    /** IDEA 原生控制台输出区。 */
    private final ConsoleViewImpl consoleView;

    /** 需要随状态切换图标的工具栏动作。 */
    private AnAction actionToggleStart;
    private AnAction actionTogglePause;
    private ToggleAction actionToggleWrap;

    private volatile DirectoryTailTask task;
    private volatile boolean paused;
    /** 关键字输入框原始文本（用于配置保存/回显），以及拆分后的小写关键字列表。 */
    private volatile String keywordText = "";
    private volatile List<String> keywords = Collections.emptyList();
    private volatile String level = "全部";
    private volatile long lastUiFlush = 0;
    private volatile long printedLines = 0;
    private final List<String> pendingLines = Collections.synchronizedList(new ArrayList<>());
    /** 文件名到来源文件的映射，供前缀超链接点击定位（同名文件以后扫到的为准）。 */
    private final ConcurrentHashMap<String, File> sourceFiles = new ConcurrentHashMap<>();

    public LogTailPanel(Project project) {
        super(new BorderLayout());
        this.project = project;
        this.consoleView = new ConsoleViewImpl(project, false);
        initUi();
        loadConfig();
        printUsageTip();
    }

    private void initUi() {
        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;

        // 行0：日志目录 + 浏览/恢复默认 + 级别过滤/关键字高亮，全部内联到同一行以压缩表单高度。
        textDir.setColumns(24);
        DialogForm.addControl(form, new JBLabel("日志目录:"), 0, row, 1);
        JPanel dirPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        dirPanel.add(textDir);
        JButton buttonBrowse = new JButton("浏览…");
        buttonBrowse.setToolTipText("选择要监控的日志目录");
        buttonBrowse.addActionListener(e -> chooseDir());
        dirPanel.add(buttonBrowse);
        JButton buttonDefault = new JButton("恢复默认");
        buttonDefault.setToolTipText("恢复为当前工程 NCHOME 下的默认日志目录");
        buttonDefault.addActionListener(e -> restoreDefaultDir());
        dirPanel.add(buttonDefault);
        dirPanel.add(new JBLabel("级别过滤:"));
        dirPanel.add(comboLevel);
        dirPanel.add(new JBLabel("关键字高亮:"));
        textKeyword.setColumns(14);
        textKeyword.setToolTipText("命中的关键字用醒目的绿字黄底标出（不影响显示）");
        textKeyword.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                updateFilter();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                updateFilter();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                updateFilter();
            }
        });
        dirPanel.add(textKeyword);
        checkKeywordFilter.setToolTipText("勾选后只显示包含上方关键字的日志行（关键字为空时不过滤）");
        checkKeywordFilter.addActionListener(e -> saveConfig());
        dirPanel.add(checkKeywordFilter);
        dirPanel.add(new JBLabel("SQL=紫色加粗"));
        DialogForm.addInput(form, dirPanel, 1, row, 0);
        row++;

        // 行1：文件名匹配 + 递归/刷新 + 排除文件，全部内联到同一行。
        textPattern.setColumns(20);
        textPattern.setToolTipText("逗号或分号分隔多个 glob；! 前缀表示排除，如 *.log,*.txt,!*error*");
        DialogForm.addControl(form, new JBLabel("文件名匹配:"), 0, row, 1);
        JPanel patternPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        patternPanel.add(textPattern);
        checkRecursive.setToolTipText("同时扫描所有子目录中的匹配文件");
        patternPanel.add(checkRecursive);
        JButton buttonRefresh = new JButton("刷新文件列表");
        buttonRefresh.addActionListener(e -> refreshFiles());
        patternPanel.add(buttonRefresh);
        patternPanel.add(new JBLabel("排除文件:"));
        textExclude.setColumns(40);
        textExclude.setToolTipText("命中的日志文件不会被读取；多个 glob 用逗号/空格隔开");
        textExclude.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                saveConfig();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                saveConfig();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                saveConfig();
            }
        });
        patternPanel.add(textExclude);
        DialogForm.addInput(form, patternPanel, 1, row, 0);
        row++;

        // 行2：状态行保持原样。
        JPanel statusPanel = new JPanel(new BorderLayout());
        statusPanel.add(status, BorderLayout.WEST);
        DialogForm.addControl(form, new JBLabel("状态:"), 0, row, 1);
        DialogForm.addInput(form, statusPanel, 1, row, 0);

        add(form, BorderLayout.NORTH);
        add(createToolbar(), BorderLayout.WEST);
        add(consoleView.getComponent(), BorderLayout.CENTER);
    }

    /** 左侧竖排原生 ActionToolbar（控制台风格）。 */
    private JComponent createToolbar() {
        DefaultActionGroup group = new DefaultActionGroup();
        actionToggleStart = new AnAction("开始/停止监控", "开始或停止目录日志监控", AllIcons.Actions.Execute) {
            @Override
            public void actionPerformed(AnActionEvent e) {
                toggleStart();
            }
        };
        group.add(actionToggleStart);
        actionTogglePause = new AnAction("暂停/继续显示", "暂停或继续控制台输出", AllIcons.Actions.Pause) {
            @Override
            public void actionPerformed(AnActionEvent e) {
                togglePause();
            }
        };
        group.add(actionTogglePause);
        actionToggleWrap = new ToggleAction("自动折行", "切换控制台自动折行/软换行",
                AllIcons.Actions.ToggleSoftWrap) {
            @Override
            public boolean isSelected(AnActionEvent e) {
                Editor ed = consoleView.getEditor();
                return ed != null && ed.getSettings() != null && ed.getSettings().isUseSoftWraps();
            }

            @Override
            public void setSelected(AnActionEvent e, boolean state) {
                Editor ed = consoleView.getEditor();
                if (ed == null || ed.getSettings() == null) {
                    setStatus("控制台尚未就绪，请稍后再试");
                    return;
                }
                ed.getSettings().setUseSoftWraps(state);
                setStatus(state ? "已开启自动折行" : "已关闭自动折行");
                saveConfig();
            }
        };
        group.add(actionToggleWrap);
        group.add(new AnAction("清空输出", "清空当前控制台输出", AllIcons.Actions.DeleteTag) {
            @Override
            public void actionPerformed(AnActionEvent e) {
                clearOutput();
            }
        });
        group.add(new Separator());
        group.add(new AnAction("滚动到顶部", "滚动到最早一行", AllIcons.General.ArrowUp) {
            @Override
            public void actionPerformed(AnActionEvent e) {
                consoleView.scrollTo(0);
            }
        });
        group.add(new AnAction("滚动到底部", "滚动到最新一行", AllIcons.General.ArrowDown) {
            @Override
            public void actionPerformed(AnActionEvent e) {
                consoleView.scrollToEnd();
            }
        });
        group.add(new Separator());
        group.add(new AnAction("打开监控目录", "在系统文件管理器中打开日志目录", AllIcons.General.OpenDisk) {
            @Override
            public void actionPerformed(AnActionEvent e) {
                openCurrentDir();
            }
        });
        ActionToolbar toolbar = ActionManager.getInstance()
                .createActionToolbar("NC.LogTail.Toolbar", group, false);
        toolbar.setTargetComponent(consoleView.getComponent());
        return toolbar.getComponent();
    }

    private void togglePause() {
        paused = !paused;
        consoleView.setOutputPaused(paused);
        if (actionTogglePause != null) {
            actionTogglePause.getTemplatePresentation().setIcon(
                    paused ? AllIcons.Actions.Resume : AllIcons.Actions.Pause);
        }
        setStatus(paused ? "已暂停显示（后台仍读取文件）" : "继续显示");
    }

    /** 把用法提示打印到控制台第一行；不计入 printedLines，避免占用输出行数上限。 */
    private void printUsageTip() {
        consoleView.print(USAGE_TIP, ConsoleViewContentType.SYSTEM_OUTPUT);
    }

    private void clearOutput() {
        consoleView.clear();
        printedLines = 0;
        printUsageTip();
        setStatus("输出已清空");
    }

    private void openCurrentDir() {
        File dir = new File(textDir.getText().trim());
        if (dir.isDirectory()) IoUtil.tryOpenFileExpolor(dir);
        else setStatus("目录不存在");
    }

    private void updateFilter() {
        keywordText = textKeyword.getText() == null ? "" : textKeyword.getText().trim();
        // 拆分后统一转小写，供过滤与高亮做大小写不敏感匹配。
        List<String> parsed = new ArrayList<>();
        for (String term : splitTerms(keywordText)) {
            parsed.add(term.toLowerCase(Locale.ROOT));
        }
        keywords = parsed;
        Object selected = comboLevel.getSelectedItem();
        level = selected == null ? "全部" : String.valueOf(selected);
        saveConfig();
    }

    private void chooseDir() {
        String start = textDir.getText().trim();
        if (start.isEmpty() || !new File(start).isDirectory()) {
            start = project == null || project.getBasePath() == null
                    ? System.getProperty("user.home") : project.getBasePath();
        }
        JFileChooser chooser = new JFileChooser(start);
        chooser.setDialogTitle("选择要监控的日志目录");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = chooser.getSelectedFile();
        if (f == null) return;
        textDir.setText(f.getAbsolutePath());
        saveConfig();
        refreshFiles();
    }

    private void restoreDefaultDir() {
        String def = SearchNclogsDialog.resolveDefaultLogDir(project);
        if (def != null && !def.isEmpty()) {
            textDir.setText(def);
            saveConfig();
            refreshFiles();
            setStatus("已恢复默认目录：" + def);
        } else {
            setStatus("未能确定默认日志目录");
        }
    }

    /** 按当前目录/匹配规则扫描文件，把匹配数量显示到状态栏。 */
    private void refreshFiles() {
        File dir = new File(textDir.getText().trim());
        int count = dir.isDirectory() ? collectFiles(dir).size() : 0;
        setStatus(dir.isDirectory()
                ? "匹配到 " + count + " 个日志文件（点击“开始监控”跟踪新增内容）"
                : "日志目录不存在，请重新选择");
    }

    private List<PathMatcher> buildMatchers() {
        List<PathMatcher> include = new ArrayList<>();
        String spec = textPattern.getText() == null ? "" : textPattern.getText();
        for (String raw : splitTerms(spec)) {
            String pattern = raw.toLowerCase(Locale.ROOT);
            if (pattern.startsWith("!")) continue;
            try {
                include.add(FileSystems.getDefault().getPathMatcher("glob:" + pattern));
            } catch (Throwable ignored) {
                // 非法 glob 直接跳过
            }
        }
        if (include.isEmpty()) {
            include.add(FileSystems.getDefault().getPathMatcher("glob:*.log"));
        }
        return include;
    }

    private List<PathMatcher> buildExcludeMatchers() {
        List<PathMatcher> exclude = new ArrayList<>();
        // 独立的“排除文件”输入框：每一项都作为 glob 排除规则。
        String excludeSpec = textExclude.getText() == null ? "" : textExclude.getText();
        for (String raw : splitTerms(excludeSpec)) {
            try {
                exclude.add(FileSystems.getDefault().getPathMatcher(
                        "glob:" + raw.toLowerCase(Locale.ROOT)));
            } catch (Throwable ignored) {
                // 非法 glob 直接跳过
            }
        }
        // 向后兼容：文件名匹配框里 ! 前缀的排除项。
        String spec = textPattern.getText() == null ? "" : textPattern.getText();
        for (String raw : splitTerms(spec)) {
            String pattern = raw.toLowerCase(Locale.ROOT);
            if (pattern.startsWith("!") && pattern.length() > 1) {
                try {
                    exclude.add(FileSystems.getDefault().getPathMatcher(
                            "glob:" + pattern.substring(1)));
                } catch (Throwable ignored) {
                    // 非法 glob 直接跳过
                }
            }
        }
        return exclude;
    }

    private boolean matches(File file, List<PathMatcher> include, List<PathMatcher> exclude) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        for (PathMatcher m : exclude) {
            if (m.matches(java.nio.file.Paths.get(name))) return false;
        }
        for (PathMatcher m : include) {
            if (m.matches(java.nio.file.Paths.get(name))) return true;
        }
        return false;
    }

    private List<File> collectFiles(File dir) {
        List<PathMatcher> include = buildMatchers();
        List<PathMatcher> exclude = buildExcludeMatchers();
        Set<String> paths = new LinkedHashSet<>();
        collectFilesRecursive(dir, include, exclude, checkRecursive.isSelected(), paths, 0);
        List<File> files = new ArrayList<>();
        for (String path : paths) files.add(new File(path));
        Collections.sort(files);
        return files;
    }

    private void collectFilesRecursive(File dir, List<PathMatcher> include,
                                       List<PathMatcher> exclude, boolean recursive,
                                       Set<String> out, int depth) {
        if (depth > 16) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) {
                if (recursive) collectFilesRecursive(f, include, exclude, true, out, depth + 1);
            } else if (f.isFile() && matches(f, include, exclude)) {
                out.add(f.getAbsolutePath());
            }
        }
    }

    private void toggleStart() {
        if (task != null && task.isRunning()) {
            task.stop();
            task = null;
            if (actionToggleStart != null) {
                actionToggleStart.getTemplatePresentation().setIcon(AllIcons.Actions.Execute);
            }
            setStatus("已停止监控");
            saveConfig();
            return;
        }
        File dir = new File(textDir.getText().trim());
        if (!dir.isDirectory()) {
            setStatus("请先选择一个存在的日志目录");
            return;
        }
        paused = false;
        consoleView.setOutputPaused(false);
        consoleView.clear();
        printedLines = 0;
        printUsageTip();
        task = new DirectoryTailTask(dir);
        if (actionToggleStart != null) {
            actionToggleStart.getTemplatePresentation().setIcon(AllIcons.Actions.Suspend);
        }
        if (actionTogglePause != null) {
            actionTogglePause.getTemplatePresentation().setIcon(AllIcons.Actions.Pause);
        }
        new Thread(task, "nc-logtail-dir").start();
        setStatus("正在启动目录监控：" + dir.getAbsolutePath());
        saveConfig();
    }

    private void updateStatus(String text) {
        Runnable r = () -> status.setText(text);
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    private void setStatus(String text) {
        updateStatus(text);
    }

    private void loadConfig() {
        String dir = cfg(CFG_DIR, null);
        if (dir == null) {
            String defaultDir = SearchNclogsDialog.resolveDefaultLogDir(project);
            if (defaultDir != null && !defaultDir.isEmpty()) dir = defaultDir;
        }
        if (dir != null) textDir.setText(dir);
        textPattern.setText(cfg(CFG_DIR_PATTERN, "*.log"));
        textExclude.setText(cfg(CFG_EXCLUDE, DEFAULT_EXCLUDE));
        checkRecursive.setSelected(Boolean.parseBoolean(cfg(CFG_RECURSIVE, "true")));
        String savedLevel = cfg(CFG_LEVEL, "全部");
        comboLevel.setSelectedItem(savedLevel);
        level = savedLevel;
        keywordText = cfg(CFG_KEYWORD, "");
        textKeyword.setText(keywordText);
        List<String> parsed = new ArrayList<>();
        for (String term : splitTerms(keywordText)) {
            parsed.add(term.toLowerCase(Locale.ROOT));
        }
        keywords = parsed;
        checkKeywordFilter.setSelected(Boolean.parseBoolean(cfg(CFG_KEYWORD_FILTER, "false")));
        boolean wrapSaved = Boolean.parseBoolean(cfg(CFG_WRAP, "false"));
        Editor editor = consoleView.getEditor();
        if (editor != null && editor.getSettings() != null) {
            editor.getSettings().setUseSoftWraps(wrapSaved);
        }
        refreshFiles();
    }

    private void saveConfig() {
        try {
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_DIR, textDir.getText().trim());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_DIR_PATTERN,
                    textPattern.getText().trim());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_EXCLUDE,
                    textExclude.getText().trim());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_RECURSIVE,
                    String.valueOf(checkRecursive.isSelected()));
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_LEVEL, level);
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_KEYWORD, keywordText);
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_KEYWORD_FILTER,
                    String.valueOf(checkKeywordFilter.isSelected()));
            Editor editor = consoleView.getEditor();
            boolean wrapOn = editor != null && editor.getSettings() != null
                    && editor.getSettings().isUseSoftWraps();
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_WRAP, String.valueOf(wrapOn));
        } catch (Throwable ignored) {
        }
    }

    private String cfg(String key, String def) {
        try {
            String v = ProjectNCConfigUtil.getConfigValue(project, key, def);
            return v == null || v.isEmpty() ? def : v;
        } catch (Throwable e) {
            return def;
        }
    }

    /** 后台目录轮询任务：维护每个文件的已读字节位置，按增量读取新增行。 */
    private class DirectoryTailTask implements Runnable {
        private final File dir;
        private final Map<String, Long> positions = new HashMap<>();
        private volatile boolean running = true;

        DirectoryTailTask(File dir) {
            this.dir = dir;
            // 启动时已存在的文件从末尾开始，避免一次性刷屏历史日志。
            for (File f : collectFiles(dir)) {
                positions.put(f.getAbsolutePath(), f.length());
            }
        }

        boolean isRunning() {
            return running;
        }

        void stop() {
            running = false;
        }

        @Override
        public void run() {
            while (running && !project.isDisposed()) {
                try {
                    List<File> files = collectFiles(dir);
                    Set<String> alive = new LinkedHashSet<>();
                    for (File file : files) {
                        if (!running) break;
                        String key = file.getAbsolutePath();
                        alive.add(key);
                        long len = file.length();
                        Long old = positions.get(key);
                        long pos;
                        if (old == null) {
                            // 运行期间新出现的文件：从头读。
                            pos = 0L;
                        } else {
                            pos = old;
                        }
                        if (len < pos) pos = 0L; // 文件轮转/截断
                        if (len > pos) {
                            pos = readNewBytes(file, pos, len);
                        }
                        positions.put(key, pos);
                    }
                    positions.keySet().retainAll(alive);
                    updateStatus("正在监控 " + files.size() + " 个文件 · 已输出 "
                            + printedLines + " 行");
                    flushPending();
                    Thread.sleep(POLL_INTERVAL_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Throwable e) {
                    updateStatus("读取异常: " + e.getMessage());
                    try {
                        Thread.sleep(600L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            flushPending();
        }

        private long readNewBytes(File file, long start, long len) {
            long limit = Math.min(len - start, (long) MAX_BYTES_PER_ROUND);
            try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
                raf.seek(start);
                byte[] bytes = new byte[(int) limit];
                int read = raf.read(bytes);
                if (read <= 0) return start;
                String chunk = decode(bytes, read);
                String[] lines = chunk.split("\\r?\\n", -1);
                String fileName = file.getName();
                // 记录来源文件，供行首文件名前缀超链接点击定位。
                sourceFiles.put(fileName, file);
                String prefix = "[" + fileName + "] ";
                for (String line : lines) {
                    if (!running) break;
                    if (!line.isEmpty()) pendingLines.add(prefix + line);
                }
                return start + read;
            } catch (Throwable e) {
                updateStatus("读取文件失败 " + file.getName() + ": " + e.getMessage());
                return start;
            }
        }

        /** 先按 UTF-8 解码；若出现大量替换符则按 GBK 重解（NC 日志常见 GBK）。 */
        private String decode(byte[] bytes, int read) {
            String text = new String(bytes, 0, read, StandardCharsets.UTF_8);
            int bad = 0;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == REPLACEMENT_CHAR) bad++;
            }
            if (bad > Math.max(1, text.length() / 100)) {
                try {
                    Charset gbk = Charset.forName("GBK");
                    text = new String(bytes, 0, read, gbk);
                } catch (Throwable ignored) {
                    // GBK 不可用时保留 UTF-8 结果
                }
            }
            return text;
        }
    }

    /** 节流批量刷新到 EDT，避免每条日志一次事件。 */
    private void flushPending() {
        long now = System.currentTimeMillis();
        if (now - lastUiFlush < 180) return;
        lastUiFlush = now;
        SwingUtilities.invokeLater(this::flushOnEdt);
    }

    private void flushOnEdt() {
        List<String> batch;
        synchronized (pendingLines) {
            if (pendingLines.isEmpty()) return;
            batch = new ArrayList<>(pendingLines);
            pendingLines.clear();
        }
        for (String line : batch) {
            if (paused) continue;
            if (!passesLevel(line)) continue;
            if (!passesKeywordFilter(line)) continue;
            printLine(line);
        }
        if (printedLines > MAX_LINES) {
            consoleView.clear();
            printedLines = 0;
            printUsageTip();
            consoleView.print("【输出已达 " + MAX_LINES + " 行上限，已自动清空，请重新查看】\n",
                    ConsoleViewContentType.SYSTEM_OUTPUT);
        }
    }

    private boolean passesLevel(String line) {
        String l = line.toUpperCase(Locale.ROOT);
        switch (level) {
            case "ERROR":
                return l.contains("ERROR") || l.contains("错误") || l.contains("FATAL");
            case "WARN":
                return l.contains("WARN") || l.contains("警告");
            case "INFO":
                return l.contains("INFO");
            case "DEBUG":
                return l.contains("DEBUG");
            case "仅异常(Exception/错误)":
                return l.contains("EXCEPTION") || l.contains("错误") || l.contains("ERROR") || l.contains("CAUSED BY");
            default:
                return true;
        }
    }

    /** 关键字过滤显示：仅勾选且关键字非空时才隐藏不含关键字的行。 */
    private boolean passesKeywordFilter(String line) {
        if (!checkKeywordFilter.isSelected()) return true;
        List<String> terms = keywords;
        if (terms == null || terms.isEmpty()) return true; // 关键字为空时不过滤，避免误隐藏全部
        String lower = line.toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (lower.contains(term)) return true; // 命中任意一个即显示（OR 语义）
        }
        return false;
    }

    /** 把一行打印到原生控制台：灰色文件名前缀 + 按内容着色的正文 + 换行。 */
    private void printLine(String rawLine) {
        String prefix = "";
        String line = rawLine;
        int split = rawLine.indexOf("] ");
        if (rawLine.startsWith("[") && split > 0) {
            prefix = rawLine.substring(0, split + 2);
            line = rawLine.substring(split + 2);
        }
        if (!prefix.isEmpty()) {
            // 行首文件名前缀渲染为可点击超链接：点击在系统文件管理器中定位该日志文件。
            final String name = prefix.substring(1, prefix.length() - 2);
            final File target = sourceFiles.get(name);
            consoleView.printHyperlink(prefix, p -> {
                File f = target != null ? target : sourceFiles.get(name);
                if (f == null || !f.exists()) {
                    setStatus("日志文件已不存在：" + name);
                    return;
                }
                try {
                    RevealFileAction.openFile(f);
                } catch (Throwable ignored) {
                    IoUtil.tryOpenFileExpolor(f);
                }
                setStatus("已定位到 " + f.getAbsolutePath());
            });
        }

        StackTraceNavigator.Frame frame = StackTraceNavigator.parse(line);
        if (frame != null) {
            // 异常堆栈行：整行渲染为可点击超链接，点击跳转到对应源码。
            final StackTraceNavigator.Frame target = frame;
            consoleView.printHyperlink(line, p -> {
                if (!StackTraceNavigator.navigate(p, target)) {
                    setStatus("未找到源码：" + target.className + "（可能只有 class 没有源码）");
                } else {
                    setStatus("已跳转到 " + target.display());
                }
            });
        } else {
            consoleView.print(line, contentTypeOf(line));
        }
        consoleView.print("\n", ConsoleViewContentType.NORMAL_OUTPUT);
        printedLines++;
    }

    /** 按内容选择 ConsoleViewContentType：SQL/关键字优先，其次级别；颜色跟随 IDEA 主题。 */
    private ConsoleViewContentType contentTypeOf(String line) {
        if (SQL_PATTERN.matcher(line).find()) return SQL_TYPE;
        String lower = line.toLowerCase(Locale.ROOT);
        List<String> terms = keywords;
        if (terms != null) {
            for (String term : terms) {
                if (!term.isEmpty() && lower.contains(term)) return KEYWORD_TYPE; // OR 语义高亮
            }
        }
        String l = line.toUpperCase(Locale.ROOT);
        if (l.contains("ERROR") || l.contains("FATAL") || l.contains("错误")) {
            return ConsoleViewContentType.ERROR_OUTPUT;
        }
        if (l.contains("WARN") || l.contains("警告")) {
            return ConsoleViewContentType.LOG_WARNING_OUTPUT;
        }
        if (l.contains("DEBUG")) return ConsoleViewContentType.LOG_DEBUG_OUTPUT;
        if (l.contains("INFO")) return ConsoleViewContentType.LOG_INFO_OUTPUT;
        return ConsoleViewContentType.NORMAL_OUTPUT;
    }

    public void dispose() {
        if (task != null) {
            task.stop();
            task = null;
        }
        saveConfig();
        consoleView.dispose();
    }
}
