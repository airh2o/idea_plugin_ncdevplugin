package com.air.nc5dev.editor.bpf;

import com.intellij.ide.util.PropertiesComponent;
import com.air.nc5dev.editor.bpf.model.*;
import com.air.nc5dev.editor.bpf.util.BpfAttrs;
import com.air.nc5dev.editor.bpf.util.BpfCanvasLayout;
import com.air.nc5dev.editor.bpf.util.BpfGeometry;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.editor.common.CanvasSideRail;
import com.air.nc5dev.editor.common.PickerItem;
import com.air.nc5dev.editor.common.MetadataPublisher;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBUI;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** BPF diagram, outline and property editor with one shared XML draft. */
final class BpfWorkspace implements BpfContracts.Workspace {
    private static final Set<String> BOOLEANS = Set.of("needlog", "remote", "singleton", "isAuthorization",
            "isBusiActivity", "isBusiOperation", "isAggVOReturn", "isAggVO", "preLoad");
    /** 选项唯一常量源：BpfInterfaceView 的单元格与画布属性表共用。 */
    private static final String[] PARAM_TYPE_FOR_LOG_VALUES = {"0", "1", "2", "3", "4", "5", "6", "7"};
    private static final String[] PARAM_TYPE_FOR_LOG_LABELS = {
            "主实体VO", "子实体VO", "主实体主键", "子实体主键",
            "主实体差异VO", "子实体差异VO", "其他含主实体主键的结构", "无关联关系"
    };
    private static final Map<String, String[]> OPTIONS = Map.ofEntries(
            Map.entry("logtype", new String[]{"IGNORE", "ADD", "MODIFY", "DELETE", "OTHER"}),
            Map.entry("transprop", new String[]{"NONE", "CMT", "BMT"}),
            Map.entry("transKind", new String[]{"NEVER", "REQUIRED", "SUPPORTS", "MANDATORY", "REQUIRES_NEW", "NOT_SUPPORTED"}),
            Map.entry("dataTypeStyle", new String[]{"SINGLE", "ARRAY", "LIST", "REF"}),
            Map.entry("visibility", new String[]{"public", "protected", "default", "private"}),
            Map.entry("paramTypeForLog", PARAM_TYPE_FOR_LOG_LABELS),
            Map.entry("forBusinessEntity", new String[]{"Y", "N"}),
            Map.entry("implType", new String[]{"BusiOperation", "OpInterface"}));
    /** 一键自适应布局默认比例与持久化键前缀。 */
    static final float DEFAULT_CONTENT_PROPORTION = 0.72f;
    static final float DEFAULT_SPLIT_PROPORTION = 0.75f;
    static final float DEFAULT_MAIN_PROPORTION = 0.65f;
    static final float DEFAULT_OPERATIONS_PROPORTION = 0.62f;
    private static final String LAYOUT_KEY_PREFIX = "bpf.layout.";
    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("name", "编码"), Map.entry("displayName", "显示名称"), Map.entry("version", "版本"),
            Map.entry("description", "描述"), Map.entry("fullClassName", "类名"),
            Map.entry("implClsName", "实现类"), Map.entry("dataType", "数据类型 ID"),
            Map.entry("dataTypeStyle", "类型样式"), Map.entry("namespace", "命名空间"),
            Map.entry("ownModule", "所属模块"), Map.entry("remote", "远程调用"),
            Map.entry("singleton", "单例"), Map.entry("transprop", "事务属性"),
            Map.entry("transKind", "事务传播"), Map.entry("logtype", "日志类型"),
            Map.entry("needlog", "记录日志"), Map.entry("methodException", "方法异常"),
            Map.entry("isAuthorization", "授权"),
            Map.entry("defclassname", "返回类型类名"), Map.entry("paramdefclassname", "参数类型类名"),
            Map.entry("paramTypeForLog", "日志参数类型"));

    /** 返回选项副本，避免调用方修改唯一常量源。 */
    static String[] options(String key) {
        String[] values = OPTIONS.get(key);
        return values == null ? null : values.clone();
    }

    /** 把底层值转换为显示文本：日志参数类型是中文标签，其余选项 trim + 大小写归一展示。 */
    static String optionDisplay(String key, String raw) {
        if (raw == null) {
            return "";
        }
        if ("paramTypeForLog".equals(key)) {
            String value = raw.trim();
            for (int index = 0; index < PARAM_TYPE_FOR_LOG_VALUES.length; index++) {
                if (PARAM_TYPE_FOR_LOG_VALUES[index].equals(value)) {
                    return PARAM_TYPE_FOR_LOG_LABELS[index];
                }
            }
            return value;
        }
        String[] values = OPTIONS.get(key);
        if (values == null) {
            return raw;
        }
        String normalized = raw.trim();
        for (String option : values) {
            if (option.equalsIgnoreCase(normalized)) {
                return option;
            }
        }
        return normalized;
    }

    /** 把编辑器选中的显示文本转换回写入 XML 的底层值。 */
    static String optionValue(String key, String display) {
        if (display == null) {
            return "";
        }
        String value = display.trim();
        if ("paramTypeForLog".equals(key)) {
            for (int index = 0; index < PARAM_TYPE_FOR_LOG_LABELS.length; index++) {
                if (PARAM_TYPE_FOR_LOG_LABELS[index].equals(value)
                        || PARAM_TYPE_FOR_LOG_VALUES[index].equals(value)) {
                    return PARAM_TYPE_FOR_LOG_VALUES[index];
                }
            }
        }
        return value;
    }

    /** 未知历史值（尾空格、大小写、已下线选项）未被用户主动修改时不回写 XML。 */
    static boolean sameOptionValue(String key, String raw, String selected) {
        String previous = optionValue(key, raw == null ? "" : raw);
        String next = optionValue(key, selected);
        if ("paramTypeForLog".equals(key)) {
            return previous.equals(next);
        }
        String[] values = OPTIONS.get(key);
        if (values == null) {
            return previous.equals(next);
        }
        String previousOption = previous;
        String nextOption = next;
        for (String option : values) {
            if (option.equalsIgnoreCase(previous)) {
                previousOption = option;
            }
            if (option.equalsIgnoreCase(next)) {
                nextOption = option;
            }
        }
        return previousOption.equals(nextOption);
    }

    private final Project project;
    private final VirtualFile file;
    private final BpfDocument model;
    private final BpfSession session;
    private final JPanel panel = new JPanel(new BorderLayout());
    private final Tree outline = new Tree();
    private final JLabel status = new JLabel();
    /** 由 BpfFileEditor 注入的保存入口，右键"保存"与 Ctrl+S 共用，避免另写一套写盘逻辑。 */
    private Runnable saveAction;
    private final Diagram diagram = new Diagram();
    private final JButton zoom = new JButton("100% ▾");
    /** 工具栏与画板右键菜单共用的动作列表（JRebel：在构造器内初始化）。 */
    private final List<CanvasAction> canvasActions;
    private final BpfInterfaceView interfaceView;
    private final Properties properties = new Properties();
    private final JBTable table = new JBTable(properties) {
        @Override public TableCellEditor getCellEditor(int row, int column) {
            String key = properties.keys.get(convertRowIndexToModel(row));
            if (column == 1 && BOOLEANS.contains(key) && selection != null) {
                // 布尔属性（含业务操作授权列）用复选框编辑，与官方表格一致；
                // 预先读入当前值，避免 DefaultCellEditor 对字符串初值不勾选。
                JCheckBox check = new JCheckBox();
                check.setSelected(Boolean.parseBoolean(selection.attr(key)));
                return new DefaultCellEditor(check);
            }
            String[] choices = options(key);
            if (column != 1 || choices == null || selection == null) return super.getCellEditor(row, column);
            ComboBox<String> box = new ComboBox<>(choices);
            String current = optionDisplay(key, selection.attr(key));
            if (java.util.Arrays.stream(choices).noneMatch(current::equals)) box.addItem(current);
            return new DefaultCellEditor(box);
        }
    };
    // 一键自适应布局：四个 splitter 与可折叠面板提升为字段，便于记忆和恢复停靠状态。
    private JPanel canvasPanel;
    private JBSplitter contentSplitter;
    private JBSplitter splitSplitter;
    private JBSplitter mainSplitter;
    private JPanel navigationPanel;
    private JPanel inspectorPanel;
    private JPanel modelViewPanel;
    private JPanel toolsPanel;
    private JPanel navigationRail;
    private JPanel inspectorRail;
    private JPanel modelRail;
    private JPanel paletteRail;
    private boolean applyingLayout;
    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    private final ArrayDeque<String> undo = new ArrayDeque<>();
    private final ArrayDeque<String> redo = new ArrayDeque<>();
    private final PropertyChangeListener selectionListener = event -> reveal((String) event.getNewValue());
    private BpfXmlSupport.Image image;
    private BpfNode selection;
    private String baseline;
    private String baselineModel;
    private long savedVersion;
    private String appliedXml;
    private boolean selecting;
    private boolean disposed;
    private BpfNodeKind placementTool;
    private BpfRelationKind relationTool;
    private BpfNode relationStart;

    BpfWorkspace(Project project, VirtualFile file, BpfLoadResult result) {
        this.project = project;
        this.file = file;
        model = new BpfDocument(result.document(), result.sourceImage());
        image = (BpfXmlSupport.Image) result.sourceImage();
        baseline = result.text();
        baselineModel = model.canonical();
        savedVersion = model.component().version();
        session = BpfSession.get(project, file);
        interfaceView = new BpfInterfaceView(project, this::select, this::editField,
                owner -> addChild(owner, BpfNodeKind.OPERATION), method -> addChild(method, BpfNodeKind.PARAMETER),
                this::addImplementation, this::remove, this::move,
                this::businessOperationItems, this::applyBusinessOperations);
        // 工具栏与画板右键菜单共用同一批动作，避免两处逻辑漂移；
        // 工具栏用可换行布局，窄窗口下按钮自动折行，末尾的「发布元数据…」不再被裁掉。
        // 低频动作（新增/删除/关联/复制等）仅在右键菜单出现，工具栏构建时按 inToolbar 过滤。
        canvasActions = new ArrayList<>();
        canvasActions.add(new CanvasAction("新增业务操作", "在画板新建一个业务操作节点", () -> add(BpfNodeKind.BUSIOPERATION), false));
        canvasActions.add(new CanvasAction("新增操作接口", "在画板新建一个操作接口节点", () -> add(BpfNodeKind.OPINTERFACE), false));
        canvasActions.add(new CanvasAction("新增方法", "在选中的操作接口下新增方法", () -> add(BpfNodeKind.OPERATION), false));
        canvasActions.add(new CanvasAction("新增参数", "在选中的方法下新增参数", () -> add(BpfNodeKind.PARAMETER), false));
        canvasActions.add(new CanvasAction("关联方法", "把选中的业务操作关联到方法", this::link, false));
        canvasActions.add(new CanvasAction("删除", "删除选中的节点或关联", this::remove, false));
        canvasActions.add(new CanvasAction("参数上移", "把选中的参数上移一行", () -> move(true)));
        canvasActions.add(new CanvasAction("参数下移", "把选中的参数下移一行", () -> move(false)));
        canvasActions.add(new CanvasAction("撤销", "撤销上一步编辑", () -> restore(undo, redo)));
        canvasActions.add(new CanvasAction("重做", "重做上一步撤销", () -> restore(redo, undo)));
        // 保存只在右键菜单出现（inToolbar=false），点击走编辑器统一保存入口，与 Ctrl+S 完全一致。
        canvasActions.add(new CanvasAction("保存", "保存当前 BPF 的修改（等同 Ctrl+S）", this::saveDraft, false));
        canvasActions.add(new CanvasAction("复制 BPF 文件…", "从当前 BPF 创建独立副本", () -> BpfFileActions.duplicate(project, file), false));
        canvasActions.add(new CanvasAction("恢复默认布局", "恢复四块面板的默认比例、展开状态与停靠布局", this::resetLayout));
        canvasActions.add(new CanvasAction("重新自动布局", "按类型重新排列画板节点", this::autoLayout));
        canvasActions.add(new CanvasAction("发布元数据…", "把当前 BPF 按官方逻辑发布到数据库", this::publishMetadata));

        JPanel toolbar = new JPanel(new WrapLayout(FlowLayout.LEADING));
        for (CanvasAction action : canvasActions) {
            if (!action.inToolbar) continue;
            JButton button = new JButton(action.label);
            button.setToolTipText(action.tooltip);
            button.addActionListener(event -> action.run.run());
            toolbar.add(button);
        }
        zoom.setToolTipText("Ctrl + 滚轮缩放，拖动空白处平移画板");
        zoom.addActionListener(event -> showZoomMenu(zoom));
        toolbar.add(zoom);
        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(buildCanvasLayout(), BorderLayout.CENTER);
        panel.add(status, BorderLayout.SOUTH);
        outline.addTreeSelectionListener(event -> {
            if (selecting) return;
            if (!commitCell()) {
                select(selection);
                return;
            }
            Object path = outline.getLastSelectedPathComponent();
            if (path instanceof Item) select(((Item) path).node);
        });
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        panel.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "bpf.select");
        panel.getActionMap().put("bpf.select", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
                setTool(null, null);
            }
        });
        refresh(model.component());
        session.attach(this, result);
        session.addSelectionListener(selectionListener);
    }

    private JComponent buildCanvasLayout() {
        JPanel canvas = new JPanel(new BorderLayout());
        canvasPanel = canvas;
        contentSplitter = new JBSplitter(false, readProportion("content", DEFAULT_CONTENT_PROPORTION, 0.35f, 0.95f));
        splitSplitter = new JBSplitter(false, readProportion("split", DEFAULT_SPLIT_PROPORTION, 0.45f, 0.95f));
        navigationPanel = new JPanel(new BorderLayout());
        inspectorPanel = new JPanel(new BorderLayout());
        mainSplitter = new JBSplitter(true, readProportion("main", DEFAULT_MAIN_PROPORTION, 0.20f, 0.90f));
        modelViewPanel = new JPanel(new BorderLayout());
        JPanel palette = buildPalette();
        toolsPanel = new JPanel(new BorderLayout());
        interfaceView.setProportions(readProportion("operations", DEFAULT_OPERATIONS_PROPORTION, 0.20f, 0.90f));
        navigationRail = CanvasSideRail.create("‹", "展开模型对象", () -> {
            canvas.remove(contentSplitter);
            splitSplitter.setFirstComponent(contentSplitter);
            splitSplitter.setSecondComponent(navigationPanel);
            canvas.add(splitSplitter, BorderLayout.CENTER);
            canvas.revalidate();
            canvas.repaint();
        });
        inspectorRail = CanvasSideRail.create("‹", "展开属性", () -> {
            contentSplitter.setSecondComponent(inspectorPanel);
            canvas.revalidate();
            canvas.repaint();
        });
        modelRail = CanvasSideRail.create("⌃", "展开操作接口模型视图", () ->
                mainSplitter.setSecondComponent(modelViewPanel));
        paletteRail = CanvasSideRail.create("‹", "展开工具箱", () -> toolsPanel.setVisible(true));
        navigationPanel.add(sidebarHeader("模型对象", () -> {
            splitSplitter.setSecondComponent(null);
            splitSplitter.setFirstComponent(null);
            canvas.remove(splitSplitter);
            canvas.add(contentSplitter, BorderLayout.CENTER);
            navigationRail.setVisible(true);
            canvas.revalidate();
            canvas.repaint();
        }), BorderLayout.NORTH);
        inspectorPanel.add(sidebarHeader("属性", () -> {
            contentSplitter.setSecondComponent(null);
            inspectorRail.setVisible(true);
            canvas.revalidate();
            canvas.repaint();
        }), BorderLayout.NORTH);
        navigationPanel.add(new JBScrollPane(outline), BorderLayout.CENTER);
        inspectorPanel.add(new JBScrollPane(table), BorderLayout.CENTER);
        modelViewPanel.add(sidebarHeader("模型视图（操作接口）", () -> {
            mainSplitter.setSecondComponent(null);
            modelRail.setVisible(true);
        }), BorderLayout.NORTH);
        modelViewPanel.add(interfaceView, BorderLayout.CENTER);
        JPanel graphPanel = new JPanel(new BorderLayout());
        graphPanel.add(new JBScrollPane(diagram), BorderLayout.CENTER);
        toolsPanel.add(sidebarHeader("Palette", () -> {
            toolsPanel.setVisible(false);
            paletteRail.setVisible(true);
            setTool(null, null);
        }), BorderLayout.NORTH);
        toolsPanel.add(palette, BorderLayout.CENTER);
        graphPanel.add(toolsPanel, BorderLayout.EAST);
        mainSplitter.setFirstComponent(graphPanel);
        mainSplitter.setSecondComponent(modelViewPanel);
        contentSplitter.setFirstComponent(mainSplitter);
        contentSplitter.setSecondComponent(inspectorPanel);
        splitSplitter.setFirstComponent(contentSplitter);
        splitSplitter.setSecondComponent(navigationPanel);
        canvas.add(splitSplitter, BorderLayout.CENTER);
        canvas.add(CanvasSideRail.stack(navigationRail, inspectorRail, modelRail, paletteRail), BorderLayout.EAST);
        // JBSplitter 只触发 "proportion"；"dividerLocation" 属 JSplitPane，监听错会导致记忆失效。
        installProportionListener(contentSplitter, "content", 0.35f, 0.95f);
        installProportionListener(splitSplitter, "split", 0.45f, 0.95f);
        installProportionListener(mainSplitter, "main", 0.20f, 0.90f);
        interfaceView.installProportionListener(value -> saveProportion("operations", value));
        return canvas;
    }

    private void installProportionListener(JBSplitter splitter, String key, float min, float max) {
        splitter.addPropertyChangeListener("proportion",
                event -> updateSplitterProportion(splitter, key, min, max));
        splitter.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                updateSplitterProportion(splitter, key, min, max);
            }
        });
    }

    private void updateSplitterProportion(JBSplitter splitter, String key, float min, float max) {
        if (applyingLayout || disposed) {
            return;
        }
        float current = splitter.getProportion();
        if (!Float.isFinite(current) || current <= 0f || current > 1f) {
            return;
        }
        float clamped = Math.max(min, Math.min(max, current));
        saveProportion(key, clamped);
        if (Math.abs(current - clamped) >= 0.0001f) {
            applyingLayout = true;
            try {
                splitter.setProportion(clamped);
            } finally {
                applyingLayout = false;
            }
        }
    }

    private float readProportion(String key, float fallback, float min, float max) {
        try {
            String raw = PropertiesComponent.getInstance(project).getValue(
                    LAYOUT_KEY_PREFIX + key, Float.toString(fallback));
            float value = Float.parseFloat(raw);
            if (!Float.isFinite(value)) {
                return fallback;
            }
            return Math.max(min, Math.min(max, value));
        } catch (RuntimeException error) {
            return fallback;
        }
    }

    private void saveProportion(String key, float value) {
        if (applyingLayout || disposed || project == null || project.isDisposed()) {
            return;
        }
        try {
            PropertiesComponent.getInstance(project).setValue(
                    LAYOUT_KEY_PREFIX + key, Float.toString(value));
        } catch (Throwable ignored) {
            // 布局偏好写回失败不影响编辑器交互。
        }
    }

    private void clearLayoutPreferences() {
        try {
            PropertiesComponent settings = PropertiesComponent.getInstance(project);
            for (String key : new String[]{"content", "split", "main", "operations"}) {
                settings.unsetValue(LAYOUT_KEY_PREFIX + key);
            }
        } catch (Throwable ignored) {
            // 恢复默认布局时偏好不可用也不影响当前界面。
        }
    }

    /** 一键自适应布局：复位四个比例，清除记忆，并重新停靠所有被收起的面板。 */
    private void resetLayout() {
        if (!commitCell()) {
            return;
        }
        applyingLayout = true;
        try {
            contentSplitter.setProportion(DEFAULT_CONTENT_PROPORTION);
            splitSplitter.setProportion(DEFAULT_SPLIT_PROPORTION);
            mainSplitter.setProportion(DEFAULT_MAIN_PROPORTION);
            interfaceView.resetLayout();
        } finally {
            applyingLayout = false;
        }
        clearLayoutPreferences();
        restoreDefaultDocks();
        status.setText("已恢复默认布局");
    }

    /**
     * 重新自动布局：按节点类型排列画板并写回坐标。
     * BPF 连线没有 BMF 那种 points 子元素（只有 points 属性且画板不渲染折点），故无需清理折点。
     */
    private void autoLayout() {
        if (!commitCell()) return;
        String before = currentXml();
        boolean changed = BpfCanvasLayout.arrange(model);
        if (!changed) {
            status.setText("画板已按当前模型自动排列");
            return;
        }
        // edited 把布局前的 XML 压入撤销栈并刷新大纲/画板；before 必须在改坐标前取。
        edited(before, selection != null ? selection : model.component());
        status.setText("已重新自动布局");
    }

    private void restoreDefaultDocks() {
        if (splitSplitter.getFirstComponent() != contentSplitter) {
            splitSplitter.setFirstComponent(contentSplitter);
        }
        if (splitSplitter.getSecondComponent() != navigationPanel) {
            splitSplitter.setSecondComponent(navigationPanel);
        }
        BorderLayout canvasLayout = (BorderLayout) canvasPanel.getLayout();
        if (canvasLayout.getLayoutComponent(BorderLayout.CENTER) != splitSplitter) {
            Component detached = canvasLayout.getLayoutComponent(BorderLayout.CENTER);
            if (detached != null) {
                canvasPanel.remove(detached);
            }
            canvasPanel.add(splitSplitter, BorderLayout.CENTER);
        }
        if (contentSplitter.getSecondComponent() != inspectorPanel) {
            contentSplitter.setSecondComponent(inspectorPanel);
        }
        if (mainSplitter.getSecondComponent() != modelViewPanel) {
            mainSplitter.setSecondComponent(modelViewPanel);
        }
        toolsPanel.setVisible(true);
        navigationRail.setVisible(false);
        inspectorRail.setVisible(false);
        modelRail.setVisible(false);
        paletteRail.setVisible(false);
        canvasPanel.revalidate();
        canvasPanel.repaint();
    }

    private JPanel buildPalette() {
        JPanel palette = new JPanel();
        palette.setLayout(new BoxLayout(palette, BoxLayout.Y_AXIS));
        button(palette, "选择", () -> setTool(null, null));
        palette.add(new JLabel("业务组件"));
        button(palette, "接口", () -> setTool(BpfNodeKind.OPINTERFACE, null));
        button(palette, "业务操作", () -> setTool(BpfNodeKind.BUSIOPERATION, null));
        button(palette, "业务活动", () -> setTool(BpfNodeKind.ACTIVITY, null));
        button(palette, "注释", () -> setTool(BpfNodeKind.NOTE, null));
        palette.add(new JLabel("关联关系"));
        for (BpfRelationKind kind : BpfRelationKind.values()) {
            button(palette, kind.label, () -> setTool(null, kind));
        }
        return palette;
    }

    private void setTool(BpfNodeKind placement, BpfRelationKind relation) {
        placementTool = placement;
        relationTool = relation;
        relationStart = null;
        diagram.setCursor(Cursor.getPredefinedCursor(placement == null && relation == null
                ? Cursor.DEFAULT_CURSOR : Cursor.CROSSHAIR_CURSOR));
        if (placement != null) {
            status.setText("点击画板空白处放置节点，Esc 退出");
        } else if (relation != null) {
            status.setText("绘制" + relation.label + "：请先选择起点");
        } else {
            updateStatus();
        }
    }

    private JComponent sidebarHeader(String title, Runnable collapse) {
        JPanel header = new JPanel(new BorderLayout());
        JLabel label = new JLabel(title);
        label.setBorder(JBUI.Borders.emptyLeft(6));
        JButton button = new JButton("收起");
        button.setToolTipText("收起" + title);
        button.addActionListener(event -> {
            if (commitCell()) {
                collapse.run();
            }
        });
        header.add(label, BorderLayout.CENTER);
        header.add(button, BorderLayout.EAST);
        return header;
    }

    private static void button(JPanel panel, String text, Runnable run) {
        JButton button = new JButton(text);
        button.addActionListener(event -> run.run());
        panel.add(button);
    }

    /** 发布当前 BPF 到数据库（工具栏与右键菜单共用，校验逻辑只此一份）。 */
    private void publishMetadata() {
        if (!commitCell()) return;
        List<String> errors = validate();
        if (!errors.isEmpty()) {
            Messages.showErrorDialog(project, String.join("\n", errors), "BPF 发布校验");
            return;
        }
        MetadataPublisher.publishBusinessModel(project, file, model.component().label(),
                () -> !disposed && !project.isDisposed() && file.isValid(), this::isDirty, status::setText);
    }

    /** 缩放预设菜单，工具栏的缩放按钮与右键菜单共用。 */
    private void showZoomMenu(java.awt.Component anchor) {
        JPopupMenu presets = new JPopupMenu();
        for (int percent : new int[]{25, 50, 75, 100, 125, 150, 200, 300, 500}) {
            JMenuItem item = new JMenuItem(percent + "%");
            item.addActionListener(click -> diagram.setZoom(percent));
            presets.add(item);
        }
        presets.show(anchor, 0, anchor.getHeight());
    }

    /** 画板右键菜单：工具栏的全部动作 + 缩放子菜单。 */
    private JPopupMenu buildCanvasPopupMenu() {
        JPopupMenu menu = new JPopupMenu();
        for (CanvasAction action : canvasActions) {
            JMenuItem item = new JMenuItem(action.label);
            item.setToolTipText(action.tooltip);
            item.addActionListener(event -> action.run.run());
            menu.add(item);
        }
        menu.addSeparator();
        JMenu zoomMenu = new JMenu("缩放");
        for (int percent : new int[]{25, 50, 75, 100, 125, 150, 200, 300, 500}) {
            JMenuItem item = new JMenuItem(percent + "%");
            item.addActionListener(click -> diagram.setZoom(percent));
            zoomMenu.add(item);
        }
        menu.add(zoomMenu);
        return menu;
    }

    /** 工具栏与右键菜单共用的一个动作定义；inToolbar=false 时只出现在右键菜单。 */
    private static final class CanvasAction {
        final String label;
        final String tooltip;
        final Runnable run;
        final boolean inToolbar;

        CanvasAction(String label, String tooltip, Runnable run) {
            this(label, tooltip, run, true);
        }

        CanvasAction(String label, String tooltip, Runnable run, boolean inToolbar) {
            this.label = label;
            this.tooltip = tooltip;
            this.run = run;
            this.inToolbar = inToolbar;
        }
    }

    /** 可自动换行的 FlowLayout：窄窗口下按钮折到下一行，避免末尾按钮被裁掉。纯 JDK 实现。 */
    private static final class WrapLayout extends FlowLayout {
        WrapLayout(int align) {
            super(align, 4, 2);
        }

        @Override
        public Dimension preferredLayoutSize(Container target) {
            return layoutSize(target, true);
        }

        @Override
        public Dimension minimumLayoutSize(Container target) {
            return layoutSize(target, false);
        }

        private Dimension layoutSize(Container target, boolean preferred) {
            synchronized (target.getTreeLock()) {
                Insets insets = target.getInsets();
                int hgap = getHgap();
                int vgap = getVgap();
                // 绝不能调用 target.getPreferredSize()：target 自身就用这个 WrapLayout，
                // 会形成 preferredLayoutSize→layoutSize→getPreferredSize 的无限递归（StackOverflowError）。
                // 容器尚未布局(getWidth()==0)时，沿父容器链找一个可用宽度。
                int available = target.getWidth();
                if (available <= 0) {
                    for (Container parent = target.getParent();
                         parent != null && available <= 0;
                         parent = parent.getParent()) {
                        available = parent.getWidth();
                    }
                }
                int maxWidth = available - insets.left - insets.right;
                if (maxWidth <= 0) maxWidth = Integer.MAX_VALUE; // 完全拿不到宽度时按单行处理
                int shown = 0;
                int rowWidth = 0;
                int rowHeight = 0;
                int totalHeight = 0;
                int maxRowWidth = 0;
                for (int i = 0; i < target.getComponentCount(); i++) {
                    java.awt.Component c = target.getComponent(i);
                    if (!c.isVisible()) continue;
                    Dimension d = preferred ? c.getPreferredSize() : c.getMinimumSize();
                    if (shown > 0 && rowWidth + d.width > maxWidth) {
                        totalHeight += rowHeight + vgap;
                        maxRowWidth = Math.max(maxRowWidth, rowWidth - hgap);
                        rowWidth = 0;
                        rowHeight = 0;
                        shown = 0;
                    }
                    rowWidth += d.width + hgap;
                    rowHeight = Math.max(rowHeight, d.height);
                    shown++;
                }
                if (shown > 0) {
                    totalHeight += rowHeight;
                    maxRowWidth = Math.max(maxRowWidth, rowWidth - hgap);
                }
                // 宽度取内容实际最大行宽，而不是容器宽度，避免把按钮撑满整行；
                // 也不能用 maxWidth（拿不到宽度时是 Integer.MAX_VALUE）。
                return new Dimension(maxRowWidth + insets.left + insets.right,
                        totalHeight + insets.top + insets.bottom);
            }
        }
    }

    private void refresh(BpfNode preferred) {
        Item root = new Item(model.component());
        Map<String, String> methodNames = new HashMap<>();
        for (var owner : model.opInterfaces()) for (var method : model.operations(owner)) {
            methodNames.put(method.id(), owner.attr("name") + "." + method.attr("name"));
        }
        for (var node : model.busiOperations()) {
            Item item = new Item(node);
            root.add(item);
            for (var reference : model.refOperations(node)) {
                item.add(new Item(reference, "关联方法 · " + methodNames.getOrDefault(reference.id(), reference.id())));
            }
        }
        for (var node : model.opInterfaces()) {
            Item item = new Item(node);
            root.add(item);
            for (var method : model.operations(node)) {
                Item child = new Item(method);
                item.add(child);
                for (var parameter : model.parameters(method)) child.add(new Item(parameter));
            }
            for (var implementation : node.implementations()) {
                item.add(new Item(implementation));
            }
        }
        for (BpfNode node : model.diagramNodes()) {
            if (!(node instanceof BpfBusiOperation) && !(node instanceof BpfOpInterface)) {
                root.add(new Item(node));
            }
        }
        for (BpfDependConnection connection : model.connections()) {
            root.add(new Item(connection, BpfRelationKind.of(connection.element().getName()).label));
        }
        selecting = true;
        outline.setModel(new DefaultTreeModel(root));
        selecting = false;
        select(preferred);
        diagram.revalidate();
        updateStatus();
    }

    private void select(BpfNode node) {
        selecting = true;
        selection = node == null ? model.component() : node;
        var items = ((Item) outline.getModel().getRoot()).preorderEnumeration();
        while (items.hasMoreElements()) {
            Item item = (Item) items.nextElement();
            if (item.node.element() != selection.element()) continue;
            TreePath path = new TreePath(item.getPath());
            outline.setSelectionPath(path);
            outline.scrollPathToVisible(path);
            break;
        }
        properties.refresh();
        interfaceView.showSelection(selection);
        diagram.repaint();
        if (selection.kind() != BpfNodeKind.REFOPERATION && !selection.id().isBlank()) {
            session.setSelectedKey("id:" + selection.id());
        }
        selecting = false;
    }

    private void reveal(String key) {
        if (selecting || key == null || !key.startsWith("id:") || isEditing()) return;
        var items = ((Item) outline.getModel().getRoot()).preorderEnumeration();
        while (items.hasMoreElements()) {
            BpfNode node = ((Item) items.nextElement()).node;
            if (node.kind() != BpfNodeKind.REFOPERATION && key.equals("id:" + node.id())) {
                select(node);
                return;
            }
        }
    }

    private void add(BpfNodeKind kind) {
        if (!commitCell()) return;
        if ((kind == BpfNodeKind.OPERATION && !(selection instanceof BpfOpInterface))
                || (kind == BpfNodeKind.PARAMETER && !(selection instanceof BpfOperation))) {
            Messages.showInfoMessage(project, "请先在大纲中选择所属接口或方法。", "新增 BPF 对象");
            return;
        }
        if (kind == BpfNodeKind.OPERATION || kind == BpfNodeKind.PARAMETER) {
            addChild(selection, kind);
            return;
        }
        Point position = new Point(Math.max(24, (int) (diagram.getPreferredSize().width / diagram.scale()) - 12), 24);
        addDiagramNode(kind, position);
    }

    private void addChild(BpfNode owner, BpfNodeKind kind) {
        if (owner == null || !commitCell()) {
            return;
        }
        String name = Messages.showInputDialog(project, "输入对象编码", "新增 BPF 对象", null);
        if (name == null || name.isBlank()) return;
        String before = currentXml();
        BpfNode created = kind == BpfNodeKind.OPERATION ? model.addOperation((BpfOpInterface) owner, name.trim())
                : model.addParameter((BpfOperation) owner, name.trim());
        edited(before, created);
    }

    private void addDiagramNode(BpfNodeKind kind, Point position) {
        boolean note = kind == BpfNodeKind.NOTE;
        String name = Messages.showInputDialog(project, note ? "输入注释内容" : "输入对象编码", "新增 BPF 对象", null);
        if (name == null || name.isBlank()) {
            return;
        }
        String before = currentXml();
        BpfNode created = model.addDiagramNode(kind, name.trim(), position);
        BpfAttrs.set(created.element(), "versionType", "0");
        edited(before, created);
    }

    private void addImplementation(BpfNode owner) {
        if (!(owner instanceof BpfOpInterface) || !commitCell()) {
            return;
        }
        String name = Messages.showInputDialog(project, "输入实现类全名", "新增操作接口实现类", null);
        if (name != null && !name.isBlank()) {
            String before = currentXml();
            edited(before, model.addImplementation((BpfOpInterface) owner, name.trim()));
        }
    }

    private void link() {
        if (!commitCell() || !(selection instanceof BpfBusiOperation)) {
            Messages.showInfoMessage(project, "请先选择业务操作。", "关联接口方法");
            return;
        }
        List<BpfOperation> methods = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (var owner : model.opInterfaces()) for (var method : model.operations(owner)) {
            methods.add(method);
            names.add(owner.attr("name") + "." + method.attr("name") + "  ·  " + method.id());
        }
        if (methods.isEmpty()) return;
        int choice = Messages.showChooseDialog(project, "选择接口方法", "关联接口方法",
                null, names.toArray(new String[0]), names.get(0));
        if (choice < 0) return;
        String before = currentXml();
        String previousModel = model.canonical();
        BpfNode reference = model.link((BpfBusiOperation) selection, methods.get(choice));
        if (!previousModel.equals(model.canonical())) edited(before, reference);
    }

    /** 方法表业务操作树形多选的候选：当前草稿中的业务操作节点。 */
    private List<PickerItem> businessOperationItems() {
        List<PickerItem> items = new ArrayList<>();
        for (BpfBusiOperation operation : model.busiOperations()) {
            items.add(new PickerItem(operation.id(), operation.label(),
                    "业务操作 · " + operation.attr("name")));
        }
        return items;
    }

    /** 按树形弹框勾选结果增删 refoperation；未变化时不产生撤销记录或脏标记。 */
    private void applyBusinessOperations(BpfNode node, List<PickerItem> picked, boolean add) {
        if (!(node instanceof BpfOperation) || !commitCell()) {
            return;
        }
        BpfOperation method = (BpfOperation) node;
        Set<String> keys = new HashSet<>();
        for (PickerItem item : picked) {
            if (item != null && !item.key().isBlank()) {
                keys.add(item.key());
            }
        }
        String before = currentXml();
        boolean changed = false;
        for (BpfBusiOperation operation : model.busiOperations()) {
            if (!keys.contains(operation.id())) {
                continue;
            }
            if (add) {
                boolean linked = model.refOperations(operation).stream()
                        .anyMatch(ref -> method.id().equals(ref.id()));
                if (!linked) {
                    model.link(operation, method);
                    changed = true;
                }
            } else {
                for (BpfRefOperation ref : new ArrayList<>(model.refOperations(operation))) {
                    if (!method.id().equals(ref.id())) {
                        continue;
                    }
                    model.markChanged(ref.element(), true);
                    ref.element().getParent().remove(ref.element());
                    changed = true;
                }
            }
        }
        if (changed) {
            edited(before, method);
        }
    }

    private void remove() {
        remove(selection);
    }

    private void remove(BpfNode node) {
        if (node == null || !commitCell() || node.kind() == BpfNodeKind.COMPONENT
                || node.kind() == BpfNodeKind.UNKNOWN) {
            return;
        }
        if (Messages.showYesNoDialog(project, "删除「" + node.label() + "」及其下级和关联记录？",
                "删除 BPF 对象", Messages.getWarningIcon()) != Messages.YES) return;
        BpfNode parent = BpfNodeFactory.wrap(node.element().getParent().getParent());
        String before = currentXml();
        if (model.remove(node, true)) {
            edited(before, parent != null && parent.kind() != BpfNodeKind.UNKNOWN ? parent : model.component());
        }
    }

    private void move(boolean up) {
        move(selection, up);
    }

    private void move(BpfNode node, boolean up) {
        if (node == null || !commitCell()) {
            return;
        }
        String before = currentXml();
        if (up ? model.moveUp(node) : model.moveDown(node)) {
            edited(before, node);
        }
    }

    private void editField(BpfNode node, String key, String value) {
        String before = currentXml();
        boolean changed;
        if ("dataType".equalsIgnoreCase(key)) {
            // 官方 setReturnType(Type)/setParaType(Type) 同时维护 4 个属性：
            //   dataType         = BS0000 类型编码（如 BS000010000100001004）
            //   typeDisplayName  = 显示名（如 Integer）
            //   typeName         = 类型名（如 Integer）
            //   dbtype           = 数据库类型（如 int）
            // 与官方 XML 完全一致；未知的工程实体/自定义类型只回传单一标识，
            // 三属性写同一字符串、dbtype 置空，与官方常见情形一致。
            String safe = value == null ? "" : value;
            PropertyDataTypeEnum type = safe.isEmpty() ? null : PropertyDataTypeEnum.agest(safe, null);
            changed = node.setAttr("dataType", type == null ? safe : type.dataType);
            changed |= node.setAttr("typeName", type == null ? safe : type.typeName);
            changed |= node.setAttr("typeDisplayName", type == null ? safe : type.typeDisplayName);
            changed |= node.setAttr("dbtype", type == null ? "" : type.dbtype);
        } else {
            changed = node.setAttr(key, value);
        }
        if (changed) {
            if (node.kind() == BpfNodeKind.NOTE && "displayName".equals(key)) {
                var remark = node.element().element("remark");
                if (remark == null) {
                    remark = node.element().addElement("remark");
                }
                remark.setText(value);
            }
            model.markChanged(node.element(), false);
            edited(before, node);
        }
    }

    private void edited(String before, BpfNode preferred) {
        appliedXml = null;
        undo.push(before);
        if (undo.size() > 40) undo.removeLast();
        redo.clear();
        publish(preferred);
    }

    private void restore(ArrayDeque<String> from, ArrayDeque<String> to) {
        if (!commitCell() || from.isEmpty()) return;
        String before = currentXml();
        appliedXml = from.pop();
        model.restore(appliedXml);
        to.push(before);
        publish(model.component());
    }

    private void publish(BpfNode preferred) {
        refresh(preferred);
        changes.firePropertyChange("modified", null, isDirty());
        session.changed();
    }

    private void updateStatus() {
        status.setText("BPF 版本 " + model.component().version() + (isDirty() ? "  ·  未保存，Ctrl+S 保存" : "  ·  已保存"));
    }

    /** 由编辑器注入保存入口；右键菜单"保存"经此回调，走与 Ctrl+S 相同的 BpfFileEditor.save()。 */
    void setSaveAction(Runnable action) {
        this.saveAction = action;
    }

    /** 右键"保存"：先提交正在编辑的单元格，再调用编辑器保存入口（入口内部还会再提交一次，幂等）。 */
    private void saveDraft() {
        if (!commitCell()) {
            status.setText("请先完成当前单元格编辑");
            return;
        }
        Runnable action = saveAction;
        if (action == null) {
            status.setText("保存服务尚未就绪，请稍后重试");
            return;
        }
        action.run();
    }

    boolean isDirty() { return !currentXml().equals(baseline); }
    byte[] encode(String candidate) { return image.encode(candidate); }
    public JComponent component() { return panel; }
    public boolean commitCell() {
        return (!table.isEditing() || table.getCellEditor().stopCellEditing()) && interfaceView.commitCell();
    }
    public boolean isEditing() { return table.isEditing() || interfaceView.isEditing(); }
    public String currentXml() {
        if (appliedXml != null) return appliedXml;
        return baselineModel.equals(model.canonical()) ? baseline : image.fit(model.currentXml());
    }
    public String renderCandidate() {
        return BpfXmlSupport.withVersion(currentXml(), Math.addExact(savedVersion, 1));
    }

    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Map<String, String> owners = new HashMap<>();
        checkIdentity(model.component(), ids, errors);
        for (var owner : model.opInterfaces()) {
            checkIdentity(owner, ids, errors);
            for (var method : model.operations(owner)) {
                checkIdentity(method, ids, errors);
                owners.put(method.id(), owner.id());
                if (!owner.id().equals(method.attr("opItfID")) || !owner.id().equals(method.attr("ownerElementID"))) {
                    errors.add(method.label() + "：方法所属接口不一致");
                }
                Set<String> names = new HashSet<>();
                for (var parameter : model.parameters(method)) {
                    if (!method.id().equals(parameter.attr("operationID")) || parameter.attr("name").isBlank()
                            || !names.add(parameter.attr("name"))) errors.add(method.label() + "：参数编码或所属方法无效");
                }
            }
        }
        for (var operation : model.busiOperations()) {
            checkIdentity(operation, ids, errors);
            for (var ref : model.refOperations(operation)) {
                if (!operation.id().equals(ref.ownerElementID()) || !ref.opItfID().equals(owners.get(ref.id()))) {
                    errors.add(operation.label() + "：关联方法或所属接口不存在或不匹配（" + ref.id() + "）");
                }
            }
        }
        return errors;
    }

    private static void checkIdentity(BpfNode node, Set<String> ids, List<String> errors) {
        if (node.id().isBlank() || node.attr("name").isBlank() || !ids.add(node.id())) {
            errors.add(node.kind() + "「" + node.label() + "」：ID 或编码缺失，或 ID 重复");
        }
    }

    public String applyXmlFromView(String xml) {
        if (!commitCell()) return "请先完成当前单元格编辑";
        String before = currentXml();
        try {
            model.restore(xml);
        } catch (IllegalArgumentException error) {
            return error.getMessage();
        }
        appliedXml = xml;
        undo.push(before);
        redo.clear();
        publish(model.component());
        return null;
    }

    public void markSaved(String canonical, byte[] bytes) {
        model.restore(canonical);
        model.markSaved(canonical, bytes);
        try {
            image = new BpfXmlSupport.Image(bytes, image.charset());
        } catch (java.nio.charset.CharacterCodingException impossible) {
            throw new IllegalStateException(impossible);
        }
        baseline = canonical;
        baselineModel = model.canonical();
        savedVersion = model.component().version();
        appliedXml = null;
        undo.clear();
        redo.clear();
        refresh(model.component());
        session.changed();
    }

    public void addChangeListener(PropertyChangeListener listener) { changes.addPropertyChangeListener(listener); }
    public void removeChangeListener(PropertyChangeListener listener) { changes.removePropertyChangeListener(listener); }
    public void dispose() {
        disposed = true;
        session.removeSelectionListener(selectionListener);
        session.detach(this);
    }

    private static final class Item extends DefaultMutableTreeNode {
        final BpfNode node;
        private String title;
        Item(BpfNode node) { this.node = node; }
        Item(BpfNode node, String title) { this(node); this.title = title; }
        @Override public String toString() {
            if (title != null) return title;
            switch (node.kind()) {
                case BUSIOPERATION: return "业务操作 · " + node.label();
                case OPINTERFACE: return "操作接口 · " + node.label();
                default: return node.label();
            }
        }
    }

    private final class Properties extends AbstractTableModel {
        private final List<String> keys = new ArrayList<>();
        void refresh() {
            keys.clear();
            keys.add("name");
            keys.add("displayName");
            keys.add("description");
            if (selection instanceof BpfOpInterface) keys.addAll(List.of("fullClassName", "implClsName", "remote", "singleton", "transprop"));
            // 官方 BusiOPTableModifier 中业务操作仅 authorization 列可编辑，补上该布尔属性。
            if (selection instanceof BpfBusiOperation) keys.addAll(List.of("fullClassName", "dataType", "needlog", "logtype", "isAuthorization"));
            if (selection.kind() == BpfNodeKind.ACTIVITY) {
                keys.addAll(List.of("fullClassName", "dataType", "visibility", "isAuthorization", "isService"));
            }
            if (selection instanceof BpfOperation) keys.addAll(List.of("dataType", "defclassname", "methodException", "transKind"));
            if (selection instanceof BpfParameter) keys.addAll(List.of("dataType", "dataTypeStyle", "paramdefclassname", "isAggVO", "paramTypeForLog"));
            if (selection instanceof BpfComponent) keys.addAll(List.of("namespace", "ownModule", "preLoad", "version"));
            for (var attribute : selection.element().attributes()) {
                if (keys.stream().noneMatch(attribute.getName()::equalsIgnoreCase)) keys.add(attribute.getName());
            }
            fireTableDataChanged();
        }
        public int getRowCount() { return keys.size(); }
        public int getColumnCount() { return 2; }
        public String getColumnName(int column) { return column == 0 ? "属性" : "值"; }
        public Object getValueAt(int row, int column) {
            String key = keys.get(row);
            if (column == 0) {
                return LABELS.getOrDefault(key, key);
            }
            return BOOLEANS.contains(key) ? selection.attr(key) : optionDisplay(key, selection.attr(key));
        }
        public boolean isCellEditable(int row, int column) {
            String key = keys.get(row);
            return column == 1 && !(selection instanceof BpfRefOperation)
                    && selection.kind() != BpfNodeKind.UNKNOWN
                    && !Set.of("id", "version", "versiontype", "componentid", "opitfid", "ownerelementid",
                    "operationid", "sequence", "isbizmodel", "x", "y", "width", "height",
                    "source", "target", "realsource", "realtarget")
                    .contains(key.toLowerCase(java.util.Locale.ROOT));
        }
        public void setValueAt(Object value, int row, int column) {
            String key = keys.get(row);
            String next = BOOLEANS.contains(key) ? String.valueOf(value) : optionValue(key, String.valueOf(value));
            if (options(key) != null && sameOptionValue(key, selection.attr(key), next)) {
                return;
            }
            editField(selection, key, next);
        }
    }

    private final class Diagram extends JPanel {
        private BpfNode dragged;
        private Point start;
        private Rectangle preview;
        private Point panStart;
        private Point panOrigin;
        private int zoomPercent = 100;

        Diagram() {
            setBackground(JBColor.PanelBackground);
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent event) {
                    if (!SwingUtilities.isLeftMouseButton(event) || !commitCell()) {
                        return;
                    }
                    start = modelPoint(event.getPoint());
                    BpfNode hit = graphNodes().stream().filter(node -> bounds(node).contains(start))
                            .reduce((first, last) -> last).orElse(null);
                    if (placementTool != null || relationTool != null) {
                        useTool(hit, start);
                        return;
                    }
                    dragged = hit;
                    JViewport viewport = viewport();
                    if (dragged == null && viewport != null) {
                        panStart = event.getLocationOnScreen();
                        panOrigin = viewport.getViewPosition();
                        setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    }
                    select(dragged);
                }
                @Override
                public void mouseDragged(MouseEvent event) {
                    if (panStart != null) {
                        JViewport viewport = viewport();
                        if (viewport != null) {
                            Point screen = event.getLocationOnScreen();
                            moveViewport(viewport, panOrigin.x + panStart.x - screen.x,
                                    panOrigin.y + panStart.y - screen.y);
                        }
                        return;
                    }
                    if (dragged == null) {
                        return;
                    }
                    Point location = modelPoint(event.getPoint());
                    preview = BpfGeometry.of(dragged.element());
                    preview.x = Math.max(0, preview.x + location.x - start.x);
                    preview.y = Math.max(0, preview.y + location.y - start.y);
                    scrollRectToVisible(new Rectangle(event.getX(), event.getY(), 1, 1));
                    repaint();
                }
                @Override
                public void mouseReleased(MouseEvent event) {
                    if (!SwingUtilities.isLeftMouseButton(event)) {
                        return;
                    }
                    if (dragged != null && preview != null) {
                        String before = currentXml();
                        if (BpfGeometry.write(dragged.element(), preview)) {
                            model.markChanged(dragged.element(), false);
                            edited(before, dragged);
                        }
                    }
                    dragged = null;
                    preview = null;
                    panStart = null;
                    panOrigin = null;
                    if (placementTool == null && relationTool == null) {
                        setCursor(Cursor.getDefaultCursor());
                    }
                    repaint();
                }
            };
            addMouseListener(mouse);
            // 右键菜单：包含工具栏全部动作，窄窗口下工具栏按钮被裁也能从这里访问。
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent event) {
                    maybeShowPopup(event);
                }

                @Override
                public void mouseReleased(MouseEvent event) {
                    maybeShowPopup(event);
                }

                private void maybeShowPopup(MouseEvent event) {
                    if (!event.isPopupTrigger()) return;
                    select(graphNodes().stream()
                            .filter(node -> bounds(node).contains(modelPoint(event.getPoint())))
                            .reduce((first, last) -> last).orElse(null));
                    JPopupMenu menu = buildCanvasPopupMenu();
                    menu.show(event.getComponent(), event.getX(), event.getY());
                }
            });
            addMouseMotionListener(mouse);
            addMouseWheelListener(event -> {
                if (event.isControlDown()) {
                    setZoom(zoomPercent - event.getWheelRotation(), event.getPoint());
                    event.consume();
                } else if (getParent() instanceof JViewport && getParent().getParent() instanceof JScrollPane) {
                    JScrollPane pane = (JScrollPane) getParent().getParent();
                    pane.dispatchEvent(SwingUtilities.convertMouseEvent(this, event, pane));
                }
            });
        }

        private void useTool(BpfNode hit, Point position) {
            if (placementTool != null) {
                if (hit == null) {
                    BpfNodeKind kind = placementTool;
                    setTool(null, null);
                    addDiagramNode(kind, position);
                }
                return;
            }
            if (hit == null) {
                return;
            }
            if (relationStart == null) {
                relationStart = hit;
                select(hit);
                status.setText("绘制" + relationTool.label + "：请选择终点，Esc 退出");
                return;
            }
            try {
                String before = currentXml();
                var connection = model.connect(relationTool, relationStart, hit);
                setTool(null, null);
                edited(before, connection);
            } catch (IllegalArgumentException error) {
                status.setText(error.getMessage());
            }
        }

        private JViewport viewport() {
            return getParent() instanceof JViewport ? (JViewport) getParent() : null;
        }

        private double scale() {
            return zoomPercent / 100.0;
        }

        private Point modelPoint(Point point) {
            return new Point((int) Math.floor(point.x / scale()), (int) Math.floor(point.y / scale()));
        }

        private void setZoom(int percent) {
            Rectangle visible = getVisibleRect();
            setZoom(percent, new Point((int) visible.getCenterX(), (int) visible.getCenterY()));
        }

        private void setZoom(int percent, Point anchor) {
            int bounded = Math.max(10, Math.min(500, percent));
            if (bounded == zoomPercent || dragged != null || panStart != null) {
                return;
            }
            double ratio = (double) bounded / zoomPercent;
            zoomPercent = bounded;
            zoom.setText(zoomPercent + "% ▾");
            JViewport viewport = viewport();
            if (viewport != null) {
                Point origin = viewport.getViewPosition();
                viewport.setViewSize(getPreferredSize());
                moveViewport(viewport, origin.x + (int) Math.round(anchor.x * (ratio - 1)),
                        origin.y + (int) Math.round(anchor.y * (ratio - 1)));
            }
            revalidate();
            repaint();
        }

        private void moveViewport(JViewport viewport, int x, int y) {
            Dimension view = viewport.getViewSize();
            Dimension extent = viewport.getExtentSize();
            viewport.setViewPosition(new Point(Math.max(0, Math.min(x, view.width - extent.width)),
                    Math.max(0, Math.min(y, view.height - extent.height))));
        }

        private List<BpfNode> graphNodes() {
            return model.diagramNodes();
        }
        private Rectangle bounds(BpfNode node) {
            return dragged != null && node.element() == dragged.element() && preview != null
                    ? preview : BpfGeometry.of(node.element());
        }
        @Override public Dimension getPreferredSize() {
            int width = 160, height = 160;
            for (BpfNode node : graphNodes()) {
                Rectangle box = bounds(node);
                width = Math.max(width, box.x + box.width + 36);
                height = Math.max(height, box.y + box.height + 36);
            }
            return new Dimension((int) Math.ceil(width * scale()), (int) Math.ceil(height * scale()));
        }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            g.scale(scale(), scale());
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Map<String, Rectangle> positions = new HashMap<>();
            List<BpfNode> nodes = graphNodes();
            for (BpfNode node : nodes) positions.put(node.id(), bounds(node));
            g.setColor(JBColor.GRAY);
            for (var source : model.busiOperations()) for (var ref : model.refOperations(source)) {
                drawEdge(g, positions.get(source.id()), positions.get(ref.opItfID()));
            }
            for (var connection : model.connections()) {
                drawEdge(g, positions.get(connection.source()), positions.get(connection.target()));
            }
            for (BpfNode node : nodes) {
                Rectangle box = bounds(node);
                g.setColor(JBColor.PanelBackground);
                g.fillRoundRect(box.x, box.y, box.width, box.height, 10, 10);
                g.setColor(selection != null && node.element() == selection.element() ? JBColor.BLUE : JBColor.GRAY);
                g.drawRoundRect(box.x, box.y, box.width, box.height, 10, 10);
                Shape clip = g.getClip();
                g.clipRect(box.x + 4, box.y, Math.max(0, box.width - 8), box.height);
                g.setColor(JBColor.foreground());
                g.drawString(nodeTitle(node), box.x + 6, box.y + 20);
                g.drawString(node.label(), box.x + 6, box.y + 41);
                g.setClip(clip);
            }
            g.dispose();
        }

        private String nodeTitle(BpfNode node) {
            switch (node.kind()) {
                case OPINTERFACE:
                    return "操作接口";
                case BUSIOPERATION:
                    return "业务操作";
                case ACTIVITY:
                    return "业务活动";
                case NOTE:
                    return "注释";
                default:
                    return "外部引用";
            }
        }
        private void drawEdge(Graphics2D g, Rectangle from, Rectangle to) {
            if (from == null || to == null) return;
            g.drawLine((int) from.getCenterX(), (int) from.getCenterY(), (int) to.getCenterX(), (int) to.getCenterY());
        }
    }
}
