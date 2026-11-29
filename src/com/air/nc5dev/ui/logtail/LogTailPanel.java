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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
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
    /** 旧版“只显示含关键字的行”布尔配置，仅用于迁移读取，不再写入。 */
    private static final String CFG_KEYWORD_FILTER_LEGACY = "logtail_keyword_filter";
    private static final String CFG_KEYWORD_MODE = "logtail_keyword_mode";
    private static final String CFG_TIME_FROM = "logtail_time_from";
    private static final String CFG_TIME_TO = "logtail_time_to";
    private static final String CFG_WRAP = "logtail_wrap";
    private static final int MAX_LINES = 20000;
    private static final int MAX_BYTES_PER_ROUND = 4 * 1024 * 1024;
    private static final long POLL_INTERVAL_MS = 250L;

    /** 关键字过滤三态选项文字（同时作为持久化值，界面固定显示这三档）。 */
    private static final String KEYWORD_MODE_ALL = "全部";
    private static final String KEYWORD_MODE_ONLY = "只显示包含关键字行";
    private static final String KEYWORD_MODE_EXCLUDE = "不显示包含关键字行";

    /** 打印到控制台第一行的用法提示（纯文本，console 不渲染 HTML）。 */
    private static final String USAGE_TIP =
            "用法提示：\n"
                    + "1) 关键字多个用 逗号(,，)/分号/空格 隔开；支持通配符 * (任意长) 和 ? (单个字符)，如 err*、*timeout*、?xception；不含通配符即按包含匹配。\n"
                    + "2) 关键字模式：全部=仅高亮不过滤；只显示包含关键字行=命中任意一个才显示；不显示包含关键字行=命中任意一个就隐藏（关键字为空时三种模式都不过滤）。\n"
                    + "3) 时间过滤：填“时间从/到”按 $$ts 过滤，闭区间，一端留空即不限；可直接输入/粘贴任意格式时间戳；支持 yyyy-MM-dd HH:mm:ss（如 2026-08-05 01:02:05）、yyyy-MM-dd'T'HH:mm:ss.SSS、yyyyMMddHHmmss 等，解析失败按数字字典序比较；无 $$ts 的行不受时间过滤影响。\n"
                    + "4) 排除文件填文件名 glob，多个用逗号/空格隔开，命中的日志不读取（默认已排除 nchc-*.log、pa-log.log、searchlogger-*.log、uapbdsearch-*.log）。\n"
                    + "5) 文件名匹配多个 glob 用逗号/空格隔开，! 前缀表示排除。\n"
                    + "6) 颜色图例：SQL 语句=紫色加粗；文件名前缀=灰色可点击；关键字命中=绿字黄底；$$callid=青色加粗、$$thread=深蓝、$$host=深青、$$userid=橙棕、$$ts=灰蓝、$$debuglevel=按级别(ERROR红/WARN橙/INFO蓝/DEBUG灰)、$$msg=内容按 SQL/关键字/级别着色。\n";

    /** SQL 语句识别：覆盖常见的 DML/DDL 与 CTE 开头。 */
    private static final Pattern SQL_PATTERN = Pattern.compile(
            "(?i)(select\\s|insert\\s+into|update\\s+\\w+\\s+set|delete\\s+from|"
                    + "create\\s+table|alter\\s+table|drop\\s+table|with\\s+\\w+\\s+as\\s*\\()");
    private static final char REPLACEMENT_CHAR = (char) 0xFFFD;

    /** $$ 变量分隔符：捕获组保留 $$key= 本身，split 后得到「普通段, 变量前缀, 普通段, ...」交替序列。 */
    private static final Pattern VAR_SPLIT_PATTERN = Pattern.compile(
            "(\\$\\$(?:callid|thread|host|userid|ts|debuglevel|msg)=)");
    /** 提取 $$ts= 的时间值：基于 $$ts=([^\s$]+) 放宽为允许空格，兼容 "yyyy-MM-dd HH:mm:ss"。 */
    private static final Pattern TS_PATTERN = Pattern.compile("\\$\\$ts=([^$]+)");
    /** 支持的时间格式：优先按这些模式解析为毫秒时间戳。 */
    private static final DateTimeFormatter[] TS_FORMATTERS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss"),
            DateTimeFormatter.ofPattern("yyyyMMdd HHmmss")
    };
    /** 仅日期的格式：解析为当天 00:00:00。 */
    private static final DateTimeFormatter[] TS_DATE_FORMATTERS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("yyyyMMdd")
    };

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

    /** $$ 变量分段着色：每类变量一个固定类型，注册一次复用。 */
    private static final ConsoleViewContentType CALLID_TYPE = new ConsoleViewContentType(
            "NC_LOG_CALLID", new TextAttributes(new Color(0x00, 0x95, 0x95), null, null, null, Font.BOLD));
    private static final ConsoleViewContentType THREAD_TYPE = new ConsoleViewContentType(
            "NC_LOG_THREAD", new TextAttributes(new Color(0x1A, 0x3C, 0x8C), null, null, null, Font.PLAIN));
    private static final ConsoleViewContentType HOST_TYPE = new ConsoleViewContentType(
            "NC_LOG_HOST", new TextAttributes(new Color(0x00, 0x64, 0x64), null, null, null, Font.PLAIN));
    private static final ConsoleViewContentType USERID_TYPE = new ConsoleViewContentType(
            "NC_LOG_USERID", new TextAttributes(new Color(0xB5, 0x60, 0x00), null, null, null, Font.PLAIN));
    private static final ConsoleViewContentType TS_TYPE = new ConsoleViewContentType(
            "NC_LOG_TS", new TextAttributes(new Color(0x5A, 0x74, 0x94), null, null, null, Font.PLAIN));
    private static final ConsoleViewContentType MSG_KEY_TYPE = new ConsoleViewContentType(
            "NC_LOG_MSG_KEY", new TextAttributes(new Color(0x50, 0x50, 0x50), null, null, null, Font.BOLD));
    private static final ConsoleViewContentType LEVEL_ERROR_TYPE = new ConsoleViewContentType(
            "NC_LOG_LEVEL_ERROR", new TextAttributes(new Color(0xC0, 0x00, 0x00), null, null, null, Font.BOLD));
    private static final ConsoleViewContentType LEVEL_WARN_TYPE = new ConsoleViewContentType(
            "NC_LOG_LEVEL_WARN", new TextAttributes(new Color(0xD0, 0x70, 0x00), null, null, null, Font.BOLD));
    private static final ConsoleViewContentType LEVEL_INFO_TYPE = new ConsoleViewContentType(
            "NC_LOG_LEVEL_INFO", new TextAttributes(new Color(0x00, 0x70, 0xC0), null, null, null, Font.PLAIN));
    private static final ConsoleViewContentType LEVEL_DEBUG_TYPE = new ConsoleViewContentType(
            "NC_LOG_LEVEL_DEBUG", new TextAttributes(new Color(0x80, 0x80, 0x80), null, null, null, Font.PLAIN));
    private static final ConsoleViewContentType LEVEL_DEFAULT_TYPE = new ConsoleViewContentType(
            "NC_LOG_LEVEL_DEFAULT", new TextAttributes(new Color(0x40, 0x40, 0x40), null, null, null, Font.PLAIN));

    /** 默认排除的超大日志文件（glob）。 */
    private static final String DEFAULT_EXCLUDE =
            "nchc-*.log,pa-log.log,searchlogger-*.log,uapbdsearch-*.log";
    /** 关键字/文件名匹配/排除项的统一分隔符：中英文逗号、分号与任意空白。 */
    private static final Pattern TERM_SEPARATOR = Pattern.compile("[，,;；\\s]+");

    /** 关键字项：小写文本 + 预编译 glob 匹配器（非法 glob 时 matcher 为 null，回退 contains）。 */
    private static final class KeywordTerm {
        final String lower;
        final PathMatcher matcher;

        KeywordTerm(String lower, PathMatcher matcher) {
            this.lower = lower;
            this.matcher = matcher;
        }
    }

    private final Project project;
    private final JBTextField textDir = new JBTextField();
    private final JBTextField textPattern = new JBTextField("*.log");
    private final JBTextField textExclude = new JBTextField(DEFAULT_EXCLUDE);
    private final JBCheckBox checkRecursive = new JBCheckBox("递归子目录", true);

    private final JComboBox<String> comboLevel = new JComboBox<>(new String[]{
            "全部", "ERROR", "WARN", "INFO", "DEBUG", "仅异常(Exception/错误)"});
    private final JBTextField textKeyword = new JBTextField();
    // 关键字过滤模式：三个互斥复选框。在 initUi() 方法体内构造（JRebel 热替换不会重跑字段初始化器）。
    private JBCheckBox chkModeAll;
    private JBCheckBox chkModeOnly;
    private JBCheckBox chkModeExclude;
    private final JBTextField textTimeFrom = new JBTextField();
    private final JBTextField textTimeTo = new JBTextField();
    private final JBLabel status = new JBLabel("就绪");

    /** IDEA 原生控制台输出区。 */
    private final ConsoleViewImpl consoleView;

    /** 需要随状态切换图标的工具栏动作。 */
    private AnAction actionToggleStart;
    private AnAction actionTogglePause;
    private ToggleAction actionToggleWrap;

    private volatile DirectoryTailTask task;
    private volatile boolean paused;
    /** 关键字输入框原始文本（用于配置保存/回显），以及拆分+预编译后的关键字项列表。 */
    private volatile String keywordText = "";
    private volatile List<KeywordTerm> keywords = Collections.emptyList();
    private volatile String keywordMode = KEYWORD_MODE_ALL;
    private volatile String level = "全部";
    /** loadConfig 期间抑制 saveConfig，避免各输入框的 DocumentListener 用默认值覆盖已恢复的配置。 */
    private volatile boolean loadingConfig = false;
    private volatile long lastUiFlush = 0;
    private volatile long printedLines = 0;
    private final List<String> pendingLines = Collections.synchronizedList(new ArrayList<>());
    /**
     * 进入过刷新批次的原始行（过滤之前）缓存，供三个关键字模式复选框切换时重绘历史输出。
     * 只在 EDT 访问；行数上限与控制台一致，避免无界增长。
     */
    private final List<String> renderedLines = new ArrayList<>();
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

        // 行0：日志目录 + 浏览/恢复默认 + 级别过滤，内联同一行。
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
        DialogForm.addInput(form, dirPanel, 1, row, 0);
        row++;

        // 行1：关键字高亮 + 三个互斥复选框 + $$ts 时间范围。
        // 用 WrapLayout（自动换行）：工具窗口够宽时保持单行；窄时自动折行，容器高度随行数自适应，
        // 任何组件文字（尤其复选框）都不会被压缩/裁切。此前 GridBagLayout 在窄宽度下强行压缩组件，
        // 给输入框加 minimumSize 又把压力转嫁给复选框，导致复选框文字被遮住。
        // 标签与输入框在同一个 panel 内相邻排列，避免外层 gridx=0 列被“文件名匹配:”撑开留下空白。
        JPanel filterPanel = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(2)));
        // 面板宽度变化（工具窗口缩放）时让外层重新分配高度，否则折行的第二行会被裁掉。
        filterPanel.addComponentListener(new java.awt.event.ComponentAdapter() {
            private int lastWidth = -1;

            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                int w = filterPanel.getWidth();
                if (w != lastWidth) {
                    lastWidth = w;
                    Container parent = filterPanel.getParent();
                    if (parent != null) parent.revalidate();
                }
            }
        });
        filterPanel.add(new JBLabel("关键字高亮:"));

        textKeyword.setColumns(20);
        textKeyword.setToolTipText("命中的关键字用醒目的绿字黄底标出（支持 * 和 ? 通配符）");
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
        filterPanel.add(textKeyword);

        // 三个复选框在方法体内构造（JRebel 热替换不重跑字段初始化器），互斥由 onModeCheck 保证。
        // 显示文字用短标签；完整语义放 tooltip。持久化与过滤判断仍用 KEYWORD_MODE_* 常量。
        chkModeAll = new JBCheckBox("全部");
        chkModeAll.setToolTipText("全部：仅高亮关键字，不过滤日志行");
        chkModeAll.addActionListener(e -> onModeCheck(KEYWORD_MODE_ALL));
        filterPanel.add(chkModeAll);

        chkModeOnly = new JBCheckBox("仅包含");
        chkModeOnly.setToolTipText("只显示包含关键字的日志行");
        chkModeOnly.addActionListener(e -> onModeCheck(KEYWORD_MODE_ONLY));
        filterPanel.add(chkModeOnly);

        chkModeExclude = new JBCheckBox("仅排除");
        chkModeExclude.setToolTipText("不显示包含关键字的日志行");
        chkModeExclude.addActionListener(e -> onModeCheck(KEYWORD_MODE_EXCLUDE));
        filterPanel.add(chkModeExclude);

        filterPanel.add(new JBLabel("时间从:"));
        textTimeFrom.setColumns(15);
        textTimeFrom.setToolTipText("按 $$ts 过滤起始时间（闭区间），格式 yyyy-MM-dd HH:mm:ss，留空不限");
        textTimeFrom.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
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
        filterPanel.add(textTimeFrom);

        filterPanel.add(new JBLabel("到:"));
        textTimeTo.setColumns(15);
        textTimeTo.setToolTipText("按 $$ts 过滤结束时间（闭区间），格式 yyyy-MM-dd HH:mm:ss，留空不限");
        textTimeTo.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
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
        filterPanel.add(textTimeTo);

        DialogForm.addInput(form, filterPanel, 0, row, 0);
        row++;

        // 行2：文件名匹配 + 递归/刷新 + 排除文件，内联到同一行。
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

        // 行3：状态行保持原样。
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
        renderedLines.clear();
        printUsageTip();
        setStatus("输出已清空");
    }

    private void openCurrentDir() {
        File dir = new File(textDir.getText().trim());
        if (dir.isDirectory()) IoUtil.tryOpenFileExpolor(dir);
        else setStatus("目录不存在");
    }

    /** 三个互斥复选框：选中一个时清掉另两个，并让过滤/追踪立即按新模式生效。 */
    private void onModeCheck(String mode) {
        if (chkModeAll == null || chkModeOnly == null || chkModeExclude == null) return;
        // 互斥：setSelected 会触发 ItemListener 但我们用的是 ActionListener，不会递归。
        chkModeAll.setSelected(KEYWORD_MODE_ALL.equals(mode));
        chkModeOnly.setSelected(KEYWORD_MODE_ONLY.equals(mode));
        chkModeExclude.setSelected(KEYWORD_MODE_EXCLUDE.equals(mode));
        keywordMode = normalizeKeywordMode(mode);
        updateFilter();
        flushOnEdt();
        // 仅三个模式复选框切换时，用新条件重绘已输出的历史行；关键字文本/级别/时间变化不触发重绘。
        // Only the three mode checkboxes re-render history; keyword text/level/time changes do not.
        if (!loadingConfig) {
            rerenderHistory();
            setStatus("关键字模式已切换为：" + keywordMode + "（历史输出已重新过滤）");
        }
    }

    private void updateFilter() {
        keywordText = textKeyword.getText() == null ? "" : textKeyword.getText().trim();
        // 拆分后统一转小写并预编译 glob 匹配器，供过滤与高亮共用。
        keywords = compileKeywords(keywordText);
        Object selected = comboLevel.getSelectedItem();
        level = selected == null ? "全部" : String.valueOf(selected);
        // 模式由互斥复选框决定；keywordMode 已在 onModeCheck/loadConfig 中同步，此处不再读下拉框。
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
        renderedLines.clear();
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
        loadingConfig = true;
        try {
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
            keywords = compileKeywords(keywordText);

            // 关键字模式：优先新配置；兼容旧版 boolean "true"/"false"。
            String savedMode = cfg(CFG_KEYWORD_MODE, null);
            if (savedMode == null) {
                savedMode = Boolean.parseBoolean(cfg(CFG_KEYWORD_FILTER_LEGACY, "false"))
                        ? KEYWORD_MODE_ONLY : KEYWORD_MODE_ALL;
            }
            keywordMode = normalizeKeywordMode(savedMode);
            // 恢复配置时只勾选对应复选框；此时 loadingConfig=true，onModeCheck 不触发动作。
            if (chkModeAll != null && chkModeOnly != null && chkModeExclude != null) {
                chkModeAll.setSelected(KEYWORD_MODE_ALL.equals(keywordMode));
                chkModeOnly.setSelected(KEYWORD_MODE_ONLY.equals(keywordMode));
                chkModeExclude.setSelected(KEYWORD_MODE_EXCLUDE.equals(keywordMode));
            }

            textTimeFrom.setText(cfg(CFG_TIME_FROM, ""));
            textTimeTo.setText(cfg(CFG_TIME_TO, ""));

            boolean wrapSaved = Boolean.parseBoolean(cfg(CFG_WRAP, "false"));
            Editor editor = consoleView.getEditor();
            if (editor != null && editor.getSettings() != null) {
                editor.getSettings().setUseSoftWraps(wrapSaved);
            }
            refreshFiles();
        } finally {
            loadingConfig = false;
        }
    }

    private void saveConfig() {
        if (loadingConfig) return;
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
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_KEYWORD_MODE, keywordMode);
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_TIME_FROM,
                    textTimeFrom.getText() == null ? "" : textTimeFrom.getText().trim());
            ProjectNCConfigUtil.setNCConfigPropertice(project, CFG_TIME_TO,
                    textTimeTo.getText() == null ? "" : textTimeTo.getText().trim());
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
            // 缓存过滤前的原始行，供三个模式复选框切换时按新条件重绘历史输出。
            // Cache raw (unfiltered) lines so switching keyword mode can re-render history.
            // 到上限时批量丢弃最旧的一批（而非逐行 remove(0)），避免持续 tail 时反复搬移数组。
            if (renderedLines.size() >= MAX_LINES) {
                renderedLines.subList(0, Math.min(2000, renderedLines.size())).clear();
            }
            renderedLines.add(line);
            if (!passesLevel(line)) continue;
            if (!passesKeywordFilter(line)) continue;
            if (!passesTime(line)) continue;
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

    /**
     * 三个关键字模式复选框切换时，用当前过滤条件重绘已输出的历史行。
     * ConsoleViewImpl 已打印的行是静态的，只能清空后从缓存的原始行重新过滤打印。
     * 只在 EDT 调用（由 onModeCheck 的 ActionListener 触发）。
     */
    private void rerenderHistory() {
        consoleView.clear();
        printedLines = 0;
        printUsageTip();
        if (renderedLines.isEmpty()) return;
        for (String line : renderedLines) {
            if (!passesLevel(line)) continue;
            if (!passesKeywordFilter(line)) continue;
            if (!passesTime(line)) continue;
            printLine(line);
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

    /** 拆分关键字、转小写并预编译为包含式 glob（**term**），非法 pattern 保留 null 以回退 contains。 */
    private static List<KeywordTerm> compileKeywords(String text) {
        List<KeywordTerm> terms = new ArrayList<>();
        for (String raw : splitTerms(text)) {
            String lower = raw.toLowerCase(Locale.ROOT);
            PathMatcher matcher = null;
            try {
                matcher = FileSystems.getDefault().getPathMatcher("glob:**" + lower + "**");
            } catch (Throwable ignored) {
                matcher = null;
            }
            terms.add(new KeywordTerm(lower, matcher));
        }
        return terms;
    }

    /** 归一化关键字模式，未知值一律当作“全部”。 */
    private static String normalizeKeywordMode(Object selected) {
        String mode = selected == null ? "" : String.valueOf(selected);
        if (KEYWORD_MODE_ONLY.equals(mode) || KEYWORD_MODE_EXCLUDE.equals(mode)) return mode;
        return KEYWORD_MODE_ALL;
    }

    /** 大小写不敏感的关键字命中判断：glob 与字面 contains 口径统一，供过滤与高亮复用。 */
    private boolean matchesKeyword(String line) {
        List<KeywordTerm> terms = keywords;
        if (terms == null || terms.isEmpty()) return false;
        String lower = line == null ? "" : line.toLowerCase(Locale.ROOT);
        for (KeywordTerm term : terms) {
            if (term.matcher != null) {
                try {
                    if (term.matcher.matches(java.nio.file.Paths.get(lower))) return true;
                } catch (Throwable ignored) {
                    // 路径非法（含控制字符等）时回退字面匹配
                    if (!term.lower.isEmpty() && lower.contains(term.lower)) return true;
                }
            } else if (!term.lower.isEmpty() && lower.contains(term.lower)) {
                return true;
            }
        }
        return false;
    }

    /** 三态关键字过滤：全部=不过滤；只显示包含关键字行=命中任一关键字才显示；不显示包含关键字行=命中则隐藏。 */
    private boolean passesKeywordFilter(String line) {
        String mode = keywordMode;
        if (KEYWORD_MODE_ALL.equals(mode)) return true;
        List<KeywordTerm> terms = keywords;
        if (terms == null || terms.isEmpty()) return true; // 关键字为空时三种模式都不过滤，避免误隐藏全部
        boolean hit = matchesKeyword(line);
        return KEYWORD_MODE_EXCLUDE.equals(mode) ? !hit : hit;
    }

    /** 从日志行提取 $$ts= 的时间值；基于 $$ts=([^\s$]+) 放宽为允许空格，兼容 "yyyy-MM-dd HH:mm:ss"。 */
    private static String extractTs(String line) {
        if (line == null) return null;
        Matcher m = TS_PATTERN.matcher(line);
        if (!m.find()) return null;
        String v = m.group(1) == null ? "" : m.group(1).trim();
        return v.isEmpty() ? null : v;
    }

    /** 尝试多种格式解析为毫秒时间戳；解析失败返回 null 以走字典序比较。 */
    private static Long parseTsMillis(String text) {
        if (text == null || text.isEmpty()) return null;
        String v = text.trim();
        for (DateTimeFormatter formatter : TS_FORMATTERS) {
            try {
                return LocalDateTime.parse(v, formatter)
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            } catch (Throwable ignored) {
                // 尝试下一种格式
            }
        }
        for (DateTimeFormatter formatter : TS_DATE_FORMATTERS) {
            try {
                return LocalDate.parse(v, formatter)
                        .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            } catch (Throwable ignored) {
                // 尝试下一种格式
            }
        }
        return null;
    }

    /** 解析失败时的兜底：只保留数字并补齐到 14 位（yyyyMMddHHmmss）后按字典序比较。 */
    private static int compareTsText(String a, String b) {
        return normalize14(a).compareTo(normalize14(b));
    }

    private static String normalize14(String text) {
        StringBuilder digits = new StringBuilder();
        if (text != null) {
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c >= '0' && c <= '9') digits.append(c);
            }
        }
        String value = digits.length() >= 14 ? digits.substring(0, 14) : digits.toString();
        StringBuilder padded = new StringBuilder(value);
        while (padded.length() < 14) padded.append('0');
        return padded.toString();
    }

    /** $$ts 时间范围过滤：闭区间，空边界不限；无 $$ts 的行在时间过滤启用时仍显示。 */
    private boolean passesTime(String line) {
        String from = textTimeFrom.getText() == null ? "" : textTimeFrom.getText().trim();
        String to = textTimeTo.getText() == null ? "" : textTimeTo.getText().trim();
        if (from.isEmpty() && to.isEmpty()) return true;
        String ts = extractTs(line);
        if (ts == null) return true; // 没有 ts 的行不因时间过滤而隐藏，避免误杀
        Long tsMillis = parseTsMillis(ts);
        if (!from.isEmpty()) {
            Long fromMillis = parseTsMillis(from);
            if (tsMillis != null && fromMillis != null) {
                if (tsMillis < fromMillis) return false;
            } else if (compareTsText(ts, from) < 0) {
                return false;
            }
        }
        if (!to.isEmpty()) {
            Long toMillis = parseTsMillis(to);
            if (tsMillis != null && toMillis != null) {
                if (tsMillis > toMillis) return false;
            } else if (compareTsText(ts, to) > 0) {
                return false;
            }
        }
        return true;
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
            // 异常堆栈行：整行渲染为可点击超链接，点击跳转到对应源码，不做 $$ 分段。
            final StackTraceNavigator.Frame target = frame;
            consoleView.printHyperlink(line, p -> {
                if (!StackTraceNavigator.navigate(p, target)) {
                    setStatus("未找到源码：" + target.className + "（可能只有 class 没有源码）");
                } else {
                    setStatus("已跳转到 " + target.display());
                }
            });
        } else {
            // $$ 变量分段着色：普通段与 $$msg= 内容走 contentTypeOf（含 SQL/关键字/级别），
            // 其余 $$key=value 段按字段固定颜色整段输出，优先保留变量色不被高亮覆盖。
            // 用 Matcher 的绝对下标切段，不依赖 Pattern.split 对捕获组的处理差异。
            Matcher matcher = VAR_SPLIT_PATTERN.matcher(line);
            if (!matcher.find()) {
                consoleView.print(line, contentTypeOf(line));
            } else {
                int cursor = 0;
                while (true) {
                    int start = matcher.start();
                    int end = matcher.end();
                    if (start > cursor) {
                        String plain = line.substring(cursor, start);
                        consoleView.print(plain, contentTypeOf(plain));
                    }
                    boolean hasNext = matcher.find(); // 定位下一个 $$key= 作为本段变量值的终点
                    int valueEnd = hasNext ? matcher.start() : line.length();
                    String key = line.substring(start, end);
                    String value = line.substring(end, valueEnd);
                    if ("$$msg=".equals(key)) {
                        consoleView.print(key, MSG_KEY_TYPE);
                        if (!value.isEmpty()) consoleView.print(value, contentTypeOf(value));
                    } else {
                        consoleView.print(key + value, variableTypeOf(key, value));
                    }
                    cursor = valueEnd;
                    if (!hasNext) break;
                }
            }
        }
        consoleView.print("\n", ConsoleViewContentType.NORMAL_OUTPUT);
        printedLines++;
    }

    /** $$key= 前缀到 ConsoleViewContentType 的映射；debuglevel 值按级别语义着色。 */
    private static ConsoleViewContentType variableTypeOf(String key, String value) {
        switch (key) {
            case "$$callid=":
                return CALLID_TYPE;
            case "$$thread=":
                return THREAD_TYPE;
            case "$$host=":
                return HOST_TYPE;
            case "$$userid=":
                return USERID_TYPE;
            case "$$ts=":
                return TS_TYPE;
            case "$$msg=":
                return MSG_KEY_TYPE;
            case "$$debuglevel=": {
                String v = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
                if (v.startsWith("ERROR") || v.startsWith("FATAL")) return LEVEL_ERROR_TYPE;
                if (v.startsWith("WARN")) return LEVEL_WARN_TYPE;
                if (v.startsWith("INFO")) return LEVEL_INFO_TYPE;
                if (v.startsWith("DEBUG")) return LEVEL_DEBUG_TYPE;
                return LEVEL_DEFAULT_TYPE;
            }
            default:
                return ConsoleViewContentType.NORMAL_OUTPUT;
        }
    }

    /** 按内容选择 ConsoleViewContentType：SQL/关键字优先，其次级别；颜色跟随 IDEA 主题。 */
    private ConsoleViewContentType contentTypeOf(String line) {
        if (SQL_PATTERN.matcher(line).find()) return SQL_TYPE;
        if (matchesKeyword(line)) return KEYWORD_TYPE; // OR 语义高亮，过滤与高亮共用 matchesKeyword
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

    /**
     * 自动换行流式布局：宽度够时一行排下，不够时折到下一行，容器高度随行数自适应。
     * preferredLayoutSize 按容器“当前宽度”计算行数，并缓存结果（宽度为 0 的构造期不算数）；
     * 面板宽度变化时由外部 ComponentListener 触发父级 revalidate，从而拿到新宽度并重算高度，
     * 这样折行的组件不会被外层 GridBagLayout 裁掉。
     */
    private static class WrapLayout extends FlowLayout {
        private Dimension cached;
        private int cachedWidth = -1;

        WrapLayout(int align, int hgap, int vgap) {
            super(align, hgap, vgap);
        }

        @Override
        public Dimension preferredLayoutSize(Container target) {
            int w = target.getWidth();
            if (cached == null || w != cachedWidth) {
                cached = layoutSize(target, true);
                cachedWidth = w;
            }
            return new Dimension(cached);
        }

        @Override
        public Dimension minimumLayoutSize(Container target) {
            Dimension min = layoutSize(target, false);
            min.width -= (getHgap() + 1);
            return min;
        }

        private Dimension layoutSize(Container target, boolean preferred) {
            synchronized (target.getTreeLock()) {
                int targetWidth = target.getWidth();
                if (targetWidth <= 0) targetWidth = Integer.MAX_VALUE;
                int hgap = getHgap();
                int vgap = getVgap();
                Insets insets = target.getInsets();
                int horizontalInsetsAndGap = insets.left + insets.right + (hgap * 2);
                int maxWidth = targetWidth - horizontalInsetsAndGap;

                Dimension dim = new Dimension(0, 0);
                int rowWidth = 0;
                int rowHeight = 0;
                for (int i = 0; i < target.getComponentCount(); i++) {
                    Component m = target.getComponent(i);
                    if (!m.isVisible()) continue;
                    Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
                    if (rowWidth + d.width > maxWidth && rowWidth != 0) {
                        dim.width = Math.max(dim.width, rowWidth);
                        dim.height += rowHeight + vgap;
                        rowWidth = 0;
                        rowHeight = 0;
                    }
                    if (rowWidth != 0) rowWidth += hgap;
                    rowWidth += d.width;
                    rowHeight = Math.max(rowHeight, d.height);
                }
                dim.width = Math.max(dim.width, rowWidth);
                dim.height += rowHeight;
                dim.width += horizontalInsetsAndGap;
                dim.height += insets.top + insets.bottom + vgap;
                return dim;
            }
        }
    }
}
