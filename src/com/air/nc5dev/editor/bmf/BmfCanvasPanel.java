package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.ImportTableFieldsDialog;
import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.NcSearchQuery;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.util.meta.BmfAttributePath;
import com.air.nc5dev.util.meta.BmfReferenceLookup;
import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.vo.meta.PropertyDTO;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.dom4j.Element;
import org.jetbrains.annotations.NotNull;

import javax.swing.AbstractCellEditor;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JMenuItem;
import javax.swing.JTable;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.Comparator;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isEntity;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isEnum;

/**
 * 编辑器画板直接操作独立文档模型，节点、属性和表格联动。
 * The canvas edits its own document model and keeps the graph, inspector, and table in sync.
 */
final class BmfCanvasPanel extends JPanel {
    private static final String[] FIELD_KEYS = BmfFieldEditing.KEYS;
    private static final String[] FIELD_HEADERS = BmfFieldEditing.LABELS;
    private static final String[] ENUM_KEYS = {"enumValue", "enumDisplay", "description", "hidden"};
    private static final String[] ENUM_HEADERS = {"枚举值", "显示名", "编码 / 描述", "隐藏"};

    private final Project project;
    private final VirtualFile file;
    private final BmfCanvasDocument document;
    private final Runnable changed;
    private final BooleanSupplier activeEditor;
    private final BmfCanvasGraph graph;
    private final DefaultListModel<Element> outlineModel = new DefaultListModel<>();
    private final JList<Element> outline = new JList<>(outlineModel);
    private final RowModel rowModel = new RowModel();
    private final SearchTextField filter = new SearchTextField(false);
    private final JBLabel detailTitle = new JBLabel("选择一个节点");
    private final JBLabel status = new JBLabel();
    private final JButton readTable = button("根据数据库表拉取字段…", this::importFields);
    private final JButton compareDatabase = button("对比数据库更新…", this::compareDatabase);
    private final JPanel properties = new JPanel(new BorderLayout());
    private final JPanel rowActions = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0));
    private final JPanel orderActions = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0));
    private final JTabbedPane detailTabs = new JTabbedPane();
    private final BmfCanvasDetails detailViews;
    private final JComponent referencesTab;
    private final JComponent objectsTab;
    private final JComponent serializedTab;
    private boolean replacingTabs;
    private NcSearchQuery fieldQuery = new NcSearchQuery("");
    private List<? extends RowSorter.SortKey> previousFieldSort = List.of();
    private final JBTable table = new JBTable(rowModel) {
        @Override public String getToolTipText(java.awt.event.MouseEvent event) {
            int row = rowAtPoint(event.getPoint());
            int column = columnAtPoint(event.getPoint());
            if (row < 0 || column < 0) return null;
            if (isFieldSelection() && convertColumnIndexToModel(column) == 3) {
                Element item = rowModel.items.get(convertRowIndexToModel(row));
                return referenceTooltip(attr(item, "dataType"));
            }
            Object value = getValueAt(row, column);
            return value == null ? null : value.toString();
        }
    };
    private Element selection;
    private BmfReferenceLookup.Result referenceMatches;
    private int referenceRequest;
    private Set<String> referenceIds = Set.of();
    private boolean syncingOutline;
    private BmfCanvasRelations.Tool relationTool;
    private Element relationSource;
    private List<Element> copiedFields = List.of();
    private List<BmfRefInfoCatalog.Entry> refInfo;
    private final List<Consumer<List<BmfRefInfoCatalog.Entry>>> refInfoListeners = new ArrayList<>();
    private boolean loadingRefInfo;
    private int refInfoRevision;

    BmfCanvasPanel(Project project, VirtualFile file, BmfCanvasDocument document, Runnable changed,
                   BooleanSupplier activeEditor) {
        super(new BorderLayout(0, JBUI.scale(8)));
        this.project = project;
        this.file = file;
        this.document = document;
        this.changed = changed;
        this.activeEditor = activeEditor;
        graph = new BmfCanvasGraph(document, node -> select(node, false), this::markChanged, this::nodeTooltip);
        detailViews = new BmfCanvasDetails(document, status::setText, () -> {
            markChanged();
            Element selected = selection;
            SwingUtilities.invokeLater(() -> {
                if (activeEditor.getAsBoolean() && isFieldSelection() && selection == selected) {
                    detailViewsForSelection();
                }
            });
        });
        referencesTab = detailViews.references();
        objectsTab = detailViews.objects();
        serializedTab = detailViews.source();

        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        tools.add(button("新增实体…", () -> newNode(false)));
        tools.add(button("新增枚举…", () -> newNode(true)));
        tools.add(readTable);
        tools.add(compareDatabase);
        tools.add(button("重新加载元数据信息", this::reloadMetadata));
        JComboBox<Integer> zoom = new JComboBox<>(new Integer[]{50, 65, 80, 100, 125, 150, 200});
        zoom.setSelectedItem(100);
        zoom.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                     boolean selected, boolean focused) {
                return super.getListCellRendererComponent(list, value + "%", index, selected, focused);
            }
        });
        zoom.addActionListener(event -> graph.setZoom((Integer) zoom.getSelectedItem()));
        tools.add(new JBLabel("缩放"));
        tools.add(zoom);
        tools.add(new JBLabel("Ctrl+S 保存"));
        add(tools, BorderLayout.NORTH);

        outline.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        outline.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                     boolean selected, boolean focused) {
                Element node = (Element) value;
                return super.getListCellRendererComponent(list, kind(node) + "  " + BmfCanvasDocument.label(node),
                        index, selected, focused);
            }
        });
        outline.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && !syncingOutline) select(outline.getSelectedValue(), true);
        });
        JPanel navigation = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        navigation.add(new JBLabel("模型对象"), BorderLayout.NORTH);
        navigation.add(new JBScrollPane(outline), BorderLayout.CENTER);

        filter.getTextEditor().getEmptyText().setText("筛选当前字段或枚举值");
        filter.addDocumentListener(new DocumentAdapter() {
            @Override protected void textChanged(@NotNull DocumentEvent event) { applyFilter(); }
        });
        JPanel gridTools = new JPanel(new BorderLayout(JBUI.scale(8), JBUI.scale(4)));
        gridTools.add(rowActions, BorderLayout.CENTER);
        gridTools.add(filter, BorderLayout.EAST);
        gridTools.add(orderActions, BorderLayout.SOUTH);
        JPanel grid = new JPanel(new BorderLayout(0, JBUI.scale(5)));
        grid.add(detailTitle, BorderLayout.NORTH);
        JPanel fields = new JPanel(new BorderLayout(0, JBUI.scale(5)));
        fields.add(gridTools, BorderLayout.NORTH);
        fields.add(new JBScrollPane(table), BorderLayout.CENTER);
        fieldTab = fields;
        grid.add(detailTabs, BorderLayout.CENTER);
        detailTabs.addChangeListener(event -> {
            if (!replacingTabs && detailTabs.getSelectedComponent() == serializedTab) detailViews.updateSource();
        });
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getEmptyText().setText("当前节点暂无字段或枚举值");

        JBSplitter vertical = new JBSplitter(true, 0.54f);
        vertical.setFirstComponent(graphWithTools());
        vertical.setSecondComponent(grid);
        JBSplitter details = new JBSplitter(false, 0.80f);
        details.setFirstComponent(vertical);
        JPanel wideDetails = withCollapsibleProperties(details);
        JBSplitter layout = new JBSplitter(false, 0.17f);
        layout.setFirstComponent(navigation);
        layout.setSecondComponent(wideDetails);
        add(layout, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        rebuildOutline();
        select(outlineModel.isEmpty() ? null : outlineModel.get(0), false);
        refreshReferences(false);
    }

    private JPanel withCollapsibleProperties(JBSplitter details) {
        JPanel inspector = new JPanel(new BorderLayout());
        JButton collapse = new JButton("收起属性 ›");
        collapse.setToolTipText("收起右侧属性");
        inspector.add(collapse, BorderLayout.NORTH);
        inspector.add(properties, BorderLayout.CENTER);
        details.setSecondComponent(inspector);
        JPanel container = new JPanel(new BorderLayout());
        container.add(details, BorderLayout.CENTER);
        JPanel rail = new JPanel(new BorderLayout());
        JButton expand = button("‹", () -> {
            details.setSecondComponent(inspector);
            rail.setVisible(false);
            container.revalidate();
            container.repaint();
        });
        expand.getAccessibleContext().setAccessibleName("展开属性");
        expand.setToolTipText("展开右侧属性");
        rail.add(expand, BorderLayout.NORTH);
        container.add(rail, BorderLayout.EAST);
        rail.setVisible(false);
        // 属性收起时把空间还给画板与字段表，恢复时保留上次的分隔比例。
        // Release the inspector width when collapsed and keep the split ratio for re-expansion.
        collapse.addActionListener(event -> {
            details.setSecondComponent(null);
            rail.setVisible(true);
            container.revalidate();
            container.repaint();
        });
        return container;
    }

    private JComponent graphWithTools() {
        JPanel palette = new JPanel();
        palette.setLayout(new BoxLayout(palette, BoxLayout.Y_AXIS));
        palette.setBorder(JBUI.Borders.empty(6, 5));
        palette.add(button("选择", () -> setRelationTool(null)));
        palette.add(button("添加注释…", () -> {
            String text = Messages.showInputDialog(project, "填写注释内容", "添加画板注释", null);
            if (text == null || text.isBlank()) return;
            Element note = document.addNote(text.trim(), graph.nextNodePosition());
            markChanged();
            rebuildOutline();
            select(note, true);
        }));
        palette.add(button("添加引用…", this::addGraphReference));
        palette.add(button("生成 Java…", () -> generateArtifacts(true)));
        palette.add(button("Oracle 建表 SQL…", () -> generateArtifacts(false)));
        palette.add(new JBLabel("关联关系"));
        for (BmfCanvasRelations.Tool tool : BmfCanvasRelations.Tool.values()) {
            palette.add(button(tool.label, () -> setRelationTool(tool)));
        }
        JPanel paletteArea = new JPanel(new BorderLayout());
        JButton collapse = new JButton("收起工具 ›");
        collapse.addActionListener(event -> {
            boolean expanded = !palette.isVisible();
            palette.setVisible(expanded);
            collapse.setText(expanded ? "收起工具 ›" : "‹");
            collapse.setToolTipText(expanded ? "收起画板工具" : "展开画板工具");
            collapse.getAccessibleContext().setAccessibleName(collapse.getToolTipText());
            paletteArea.revalidate();
        });
        collapse.setToolTipText("收起画板工具");
        paletteArea.add(collapse, BorderLayout.NORTH);
        paletteArea.add(palette, BorderLayout.CENTER);
        JPanel canvas = new JPanel(new BorderLayout());
        JPopupMenu menu = new JPopupMenu();
        JMenuItem generateJava = new JMenuItem("生成 Java 源代码…");
        generateJava.addActionListener(event -> generateArtifacts(true));
        menu.add(generateJava);
        JMenuItem generateSql = new JMenuItem("生成 Oracle 建表语句…");
        generateSql.addActionListener(event -> generateArtifacts(false));
        menu.add(generateSql);
        graph.setComponentPopupMenu(menu);
        canvas.add(new JBScrollPane(graph), BorderLayout.CENTER);
        canvas.add(paletteArea, BorderLayout.EAST);
        return canvas;
    }

    private void generateArtifacts(boolean generateJava) {
        if (!commitCell()) return;
        try {
            String validation = document.validateNodeProperties();
            if (validation != null) throw new IllegalArgumentException(validation);
            List<String> errors = BmfValidationUtil.validate(document.xml, document.referenceIds());
            if (!errors.isEmpty()) throw new IllegalArgumentException(errors.get(0));
            // 生成器从当前草稿读模型，产物预览和导出都不会提交 BMF。
            // Generate from the current draft without committing the BMF during preview or export.
            if (generateJava) {
                new BmfGeneratedFilesDialog(project, "生成 Java 源代码", BmfCanvasCodeGeneration.javaFiles(document)).showAndGet();
            } else {
                String name = attr(document.root, "name").replaceAll("[^A-Za-z0-9_-]", "_");
                String filename = (name.isBlank() ? "metadata" : name) + "_oracle.sql";
                new BmfGeneratedFilesDialog(project, "生成 Oracle 建表语句",
                        java.util.Map.of(filename, BmfCanvasCodeGeneration.oracleDdl(document))).showAndGet();
            }
        } catch (IllegalArgumentException error) {
            Messages.showErrorDialog(project, error.getMessage(), "生成失败");
        }
    }

    private void addGraphReference() {
        if (!commitCell()) return;
        BmfTypePicker picker = new BmfTypePicker(project, file, document);
        if (!picker.showAndGet() || picker.selection() == null) return;
        BmfTypePicker.Type type = picker.selection();
        int previous = document.nodes().size();
        Element node = document.addReference(type, graph.nextNodePosition());
        if (document.nodes().size() != previous) {
            markChanged();
            rebuildOutline();
            refreshReferences(false);
        }
        select(node, true);
    }

    private void setRelationTool(BmfCanvasRelations.Tool tool) {
        relationTool = tool;
        relationSource = null;
        graph.setConnectionTool(tool == null ? null : this::connectCanvasNode, null);
        if (tool != null) status.setText(tool.label + " · 先选起点，再选目标");
        else status.setText("选择节点查看属性，选择空白查看组件");
    }

    private void connectCanvasNode(Element target) {
        if (relationSource == null) {
            relationSource = target;
            graph.setConnectionTool(this::connectCanvasNode, target);
            status.setText(relationTool.label + " · 请选择目标节点");
            return;
        }
        if (!commitCell()) return;
        Element source = relationSource;
        BmfCanvasRelations.Tool tool = relationTool;
        String targetKind = kind(target);
        if (BmfCanvasDocument.isReference(target) && referenceMatches != null) {
            List<BmfReferenceLookup.Match> matches = referenceMatches.matches(attr(target, "refId"));
            if (!matches.isEmpty()) targetKind = matches.get(0).kind;
        }
        boolean hasField = tool == BmfCanvasRelations.Tool.AGGREGATE || tool == BmfCanvasRelations.Tool.ASSOCIATION;
        String field = null;
        String cardinality = "1";
        if (hasField) {
            JBTextField code = new JBTextField("rel_" + attr(target, "name").replaceAll("[^A-Za-z0-9_]", "_"), 20);
            JComboBox<String> multiplicity = new JComboBox<>(new String[]{"1", "0..1", "0..n", "1..n"});
            multiplicity.setSelectedItem(tool == BmfCanvasRelations.Tool.AGGREGATE ? "1..n" : "1");
            if (!new DialogWrapper(project) {
                {
                    setTitle("添加" + tool.label + "关系");
                    setOKButtonText("添加到草稿");
                    init();
                }
                @Override protected JComponent createCenterPanel() {
                    DialogForm form = new DialogForm();
                    form.addField("关系属性名", code);
                    form.addField("目标基数", multiplicity);
                    return form;
                }
                @Override protected ValidationInfo doValidate() {
                    return identifier(code.getText().trim()) ? null : new ValidationInfo("请输入有效的字段编码", code);
                }
            }.showAndGet()) return;
            field = code.getText().trim();
            cardinality = (String) multiplicity.getSelectedItem();
        }
        try {
            BmfCanvasRelations.connect(document, tool, source, target, targetKind, cardinality, field);
            setRelationTool(null);
            select(source, false);
            markChanged();
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
        }
    }

    boolean commitCell() {
        return (!table.isEditing() || table.getCellEditor().stopCellEditing()) && detailViews.commit();
    }

    boolean isEditing() {
        return table.isEditing() || detailViews.isEditing();
    }

    private void select(Element node, boolean reveal) {
        if (!commitCell()) return;
        selection = node;
        syncingOutline = true;
        try {
            outline.setSelectedValue(node, true);
        } finally {
            syncingOutline = false;
        }
        graph.select(node, reveal);
        refreshRows();
        refreshProperties();
    }

    private void refreshRows() {
        readTable.setEnabled(isFieldSelection());
        rowModel.items = selection == null ? List.of() : document.items(selection);
        rowModel.fireTableStructureChanged();
        table.removeColumn(table.getColumnModel().getColumn(rowModel.rankColumn()));
        TableRowSorter<RowModel> sorter = new TableRowSorter<>(rowModel);
        sorter.setSortsOnUpdates(true);
        table.setRowSorter(sorter);
        previousFieldSort = List.of();
        for (int col = 0; col < table.getColumnCount(); col++) {
            table.getColumnModel().getColumn(col).setPreferredWidth(JBUI.scale(col < 2 ? 155 : 115));
        }
        if (isFieldSelection()) {
            // 使用菜单式单元格，Swing 下拉框出错时用户仍可选择类型、引用和参照名称。
            // Use menu-based editors so broken Swing combo popups cannot remove type and reference choices.
            table.getColumnModel().getColumn(3).setCellEditor(new TypeEditor());
            table.getColumnModel().getColumn(2).setCellEditor(new ChoiceEditor<>(List.of(BmfFieldEditing.STYLES), Function.identity()));
            table.getColumnModel().getColumn(9).setCellEditor(new RefNameEditor());
        }
        applyFilter();
        detailTitle.setText(selection == null ? "组件 · " + BmfCanvasDocument.label(document.root)
                : kind(selection) + " · " + BmfCanvasDocument.label(selection));
        rowActions.removeAll();
        orderActions.removeAll();
        if (isFieldSelection()) {
            rowActions.add(button("新增字段…", this::addField));
            rowActions.add(button("批量新增…", this::addBatch));
            rowActions.add(button("新增自定义项", () -> addCustom("vdef", "自定义项", PropertyDataTypeEnum.BS000010000100001056)));
            rowActions.add(button("新增自由项", () -> addCustom("vfree", "自由项", PropertyDataTypeEnum.BS000010000100001059)));
            rowActions.add(button("选择引用类型…", () -> chooseReference(selectedItem())));
            rowActions.add(button("设为主键", this::setKey));
            rowActions.add(button("删除字段", this::deleteSelected));
            orderActions.add(button("上移", () -> moveItems(BmfFieldEditing.Order.UP)));
            orderActions.add(button("下移", () -> moveItems(BmfFieldEditing.Order.DOWN)));
            orderActions.add(button("移到顶部", () -> moveItems(BmfFieldEditing.Order.TOP)));
            orderActions.add(button("移到底部", () -> moveItems(BmfFieldEditing.Order.BOTTOM)));
            orderActions.add(button("按编码排序", () -> moveItems(BmfFieldEditing.Order.CODE)));
            orderActions.add(button("批量编辑…", this::editSelectedFields));
            orderActions.add(button("复制行", this::copySelectedFields));
            orderActions.add(button("粘贴行", this::pasteSelectedFields));
        } else if (selection != null && isEnum(selection)) {
            rowActions.add(button("新增枚举值…", this::addEnumItem));
            rowActions.add(button("上移", () -> moveItems(BmfFieldEditing.Order.UP)));
            rowActions.add(button("下移", () -> moveItems(BmfFieldEditing.Order.DOWN)));
            rowActions.add(button("删除枚举值", this::deleteSelected));
        }
        rowActions.revalidate();
        rowActions.repaint();
        orderActions.revalidate();
        orderActions.repaint();
        updateDetailTabs();
        detailViewsForSelection();
    }

    private JComponent fieldTab;

    private void updateDetailTabs() {
        // 节点切换决定下方内容，组件视图另提供当前草稿的序列化 XML。
        // Switch lower views with the selection and offer serialized draft XML at component level.
        JComponent old = (JComponent) detailTabs.getSelectedComponent();
        replacingTabs = true;
        try {
            detailTabs.removeAll();
            if (selection == null) {
                detailViews.showComponent();
                detailTabs.addTab("图元", objectsTab);
                detailTabs.addTab("序列化文件", serializedTab);
            } else {
                detailTabs.addTab(isEnum(selection) ? "枚举值" : "属性", fieldTab);
                if (isFieldSelection()) {
                    detailTabs.addTab("业务接口属性映射", detailViews.mappings());
                    detailTabs.addTab("参照", referencesTab);
                }
            }
            if (old != null && detailTabs.indexOfComponent(old) >= 0) detailTabs.setSelectedComponent(old);
        } finally {
            replacingTabs = false;
        }
        if (detailTabs.getSelectedComponent() == serializedTab) detailViews.updateSource();
    }

    private void detailViewsForSelection() {
        if (isFieldSelection()) detailViews.showEntity(selection, referenceMatches);
    }

    private void refreshProperties() {
        properties.removeAll();
        if (selection != null) {
            Element node = selection;
            DialogForm inspector = new DialogForm();
            inspector.addRow(new JBLabel(kind(node) + "属性"));
            JBTextField id = new JBTextField(attr(node, "id"), 12);
            id.setEditable(false);
            inspector.addField("ID", id);
            boolean editable = isEntity(node) || isEnum(node);
            addProperty(inspector, node, "名称", "name", editable);
            addProperty(inspector, node, "显示名", "displayName", editable);
            if (isEntity(node)) addProperty(inspector, node, "表名", "tableName", true);
            addProperty(inspector, node, "类名", "fullClassName", editable);
            if (BmfCanvasDocument.isReference(node)) {
                JBLabel sources = new JBLabel(nodeTooltip(node));
                inspector.addRow(sources);
            }
            JBScrollPane scroll = DialogForm.scroll(inspector.atTop());
            scroll.setHorizontalScrollBarPolicy(JBScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            properties.add(scroll, BorderLayout.CENTER);
        } else showComponentProperties();
        properties.revalidate();
        properties.repaint();
    }

    private void showComponentProperties() {
        // 选择空白区域时展示组件自身属性。版本和标识由保存流程维护。
        // Show component metadata on a blank-canvas selection and leave the ID and version to the save workflow.
        Element root = document.root;
        DialogForm form = new DialogForm();
        form.addRow(new JBLabel("组件属性"));
        addProperty(form, root, "ID", "id", false);
        addProperty(form, root, "版本号", "version", false);
        addProperty(form, root, "创建人", "creator", false);
        addProperty(form, root, "创建时间", "createTime", false);
        addProperty(form, root, "代码风格", "gencodestyle", false);
        addProperty(form, root, "多语资源 ID", "resid", true);
        addProperty(form, root, "多语资源模块", "resModuleName", true);
        addProperty(form, root, "连线路由", "conRouterType", false);
        addProperty(form, root, "描述", "description", true);
        addProperty(form, root, "名称", "name", true);
        addProperty(form, root, "命名空间", "namespace", true);
        addProperty(form, root, "是否预加载", "preLoad", false);
        addProperty(form, root, "所属模块", "ownModule", false);
        addProperty(form, root, "显示名", "displayName", true);
        addProperty(form, root, "行业", "industryName", false);
        addProperty(form, root, "修改人", "modifier", false);
        addProperty(form, root, "修改时间", "modifyTime", false);
        addProperty(form, root, "增量开发", "industryIncrease", false);
        String entity = document.nodes().stream().filter(node -> attr(node, "id").equals(attr(root, "mainEntity")))
                .map(BmfCanvasDocument::label).findFirst().orElse("");
        form.addField("主实体", new JBLabel(entity));
        properties.add(DialogForm.scroll(form.atTop()), BorderLayout.CENTER);
    }

    private void addProperty(DialogForm form, Element node, String caption, String key, boolean editable) {
        // 右侧表单直接写入内存模型，保留输入焦点并同步图形、目录和标题。
        // Bind the inspector to the in-memory model without rebuilding the focused input as the graph changes.
        JBTextField input = new JBTextField(attr(node, key), 12);
        input.setEditable(editable);
        if (editable) {
            input.getDocument().addDocumentListener(new DocumentAdapter() {
                @Override protected void textChanged(@NotNull DocumentEvent event) {
                    if (!document.editNodeProperty(node, key, input.getText().trim())) return;
                    detailTitle.setText(node == document.root ? "组件 · " + BmfCanvasDocument.label(node)
                            : kind(node) + " · " + BmfCanvasDocument.label(node));
                    outline.repaint();
                    table.repaint();
                    markChanged();
                }
            });
        }
        form.addField(caption, input);
    }

    private void applyFilter() {
        if (!(table.getRowSorter() instanceof TableRowSorter)) return;
        NcSearchQuery query = new NcSearchQuery(filter.getText());
        @SuppressWarnings("unchecked") TableRowSorter<RowModel> sorter = (TableRowSorter<RowModel>) table.getRowSorter();
        int rank = rowModel.rankColumn();
        // 相关度列只参与视图排序，BMF 内部字段顺序不受搜索影响。
        // Use a hidden relevance column to sort the view without changing BMF field order.
        if (sorter.getSortKeys().stream().noneMatch(key -> key.getColumn() == rank)) previousFieldSort = sorter.getSortKeys();
        fieldQuery = query;
        sorter.setSortKeys(query.isEmpty() ? previousFieldSort : List.of(new RowSorter.SortKey(rank, SortOrder.DESCENDING)));
        sorter.setRowFilter(query.isEmpty() ? null : new RowFilter<>() {
            @Override public boolean include(Entry<? extends RowModel, ? extends Integer> row) {
                return (Integer) row.getValue(rank) >= 0;
            }
        });
    }

    private void newNode(boolean enumeration) {
        if (!commitCell()) return;
        NodeForm form = new NodeForm(project, enumeration);
        if (!form.showAndGet()) return;
        try {
            Element node = document.addNode(enumeration, form.name(), form.label(), form.table(),
                    form.className(), graph.nextNodePosition(), form.primaryKey.isSelected());
            markChanged();
            rebuildOutline();
            select(node, true);
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
        }
    }

    private void rebuildOutline() {
        syncingOutline = true;
        try {
            outlineModel.clear();
            document.nodes().forEach(outlineModel::addElement);
        } finally {
            syncingOutline = false;
        }
    }

    private void addField() {
        if (!commitCell()) return;
        String name = Messages.showInputDialog(project, "输入字段编码", "新增字段", null);
        if (name == null) return;
        name = name.trim();
        if (!identifier(name)) {
            status.setText("字段编码需以字母或下划线开头");
            return;
        }
        addField(name, name, PropertyDataTypeEnum.BS000010000100001001);
    }

    private void addCustom(String prefix, String caption, PropertyDataTypeEnum type) {
        if (!commitCell()) return;
        int next = 1;
        List<Element> fields = document.items(selection);
        while (true) {
            String name = prefix + next;
            if (fields.stream().noneMatch(field -> attr(field, "name").equalsIgnoreCase(name))) {
                Element field = addField(name, caption + next, type);
                if (field != null) field.addAttribute("length", "101");
                return;
            }
            next++;
        }
    }

    private void addBatch() {
        if (!commitCell()) return;
        JBTextArea input = new JBTextArea(12, 54);
        DialogWrapper form = new DialogWrapper(project) {
            {
                setTitle("批量新增 BMF 字段");
                setOKButtonText("应用字段");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(5)));
                panel.add(new JBLabel("每行：字段名,显示名,类型,长度。也可从表格粘贴制表符分列。"), BorderLayout.NORTH);
                panel.add(new JBScrollPane(input), BorderLayout.CENTER);
                return panel;
            }
        };
        if (!form.showAndGet()) return;

        // 全部校验后再写入节点，防止一行格式错误导致半批字段写入。
        // Validate the whole batch before updating the model so a bad line cannot leave a partial import.
        List<String[]> definitions = new ArrayList<>();
        Set<String> names = existingFieldNames(selection);
        String[] lines = input.getText().lines().toArray(String[]::new);
        try {
            for (int line = 0; line < lines.length; line++) {
                if (lines[line].isBlank()) continue;
                String[] columns = lines[line].split(lines[line].contains("\t") ? "\t" : ",", -1);
                if (columns.length > 4) throw new IllegalArgumentException("第 " + (line + 1) + " 行列数超过 4 列");
                String name = columns[0].trim();
                if (!identifier(name) || !names.add(name.toLowerCase(Locale.ROOT))) {
                    throw new IllegalArgumentException("第 " + (line + 1) + " 行字段名无效或重复：" + name);
                }
                String length = columns.length > 3 ? columns[3].trim() : "";
                if (!length.isEmpty() && !length.matches("[1-9][0-9]{0,8}")) {
                    throw new IllegalArgumentException("第 " + (line + 1) + " 行长度必须为正整数");
                }
                PropertyDataTypeEnum type = scalarType(columns.length > 2 ? columns[2].trim() : "");
                definitions.add(new String[]{name, columns.length > 1 && !columns[1].isBlank() ? columns[1].trim() : name,
                        type.getDataType(), length});
            }
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
            return;
        }
        for (String[] definition : definitions) {
            Element field = document.addField(selection, definition[0], definition[1], PropertyDataTypeEnum.ofType(definition[2]));
            if (!definition[3].isEmpty()) field.addAttribute("length", definition[3]);
        }
        if (!definitions.isEmpty()) {
            markChanged();
            refreshRows();
            status.setText("已新增 " + definitions.size() + " 个字段");
        }
    }

    private void importFields() {
        if (!isFieldSelection() || !commitCell()) return;
        Element entity = selection;
        ImportTableFieldsDialog.importFields(project, attr(entity, "tableName"), fields -> {
            if (!activeEditor.getAsBoolean()) return;
            Set<String> names = existingFieldNames(entity);
            int count = 0;
            int keys = (int) fields.stream().filter(field -> Boolean.TRUE.equals(field.getIsKey())).count();
            for (PropertyDTO column : fields) {
                if (!names.add(column.getName().toLowerCase(Locale.ROOT))) continue;
                Element field = document.addField(entity, column.getName(), column.getDisplayName(),
                        PropertyDataTypeEnum.ofTypeDefualt(column.getDataType()));
                field.addAttribute("fieldName", column.getFieldName());
                field.addAttribute("fieldType", column.getFieldType());
                field.addAttribute("length", column.getAttrLength() == null ? null : column.getAttrLength().toString());
                field.addAttribute("precise", column.getPrecise() == null ? null : column.getPrecise().toString());
                field.addAttribute("isNullable", Boolean.toString(Boolean.TRUE.equals(column.getNullable())));
                field.addAttribute("defaultValue", column.getDefaultValue());
                field.addAttribute("description", column.getDescription());
                // BMF 实体只保存一个主属性；复合主键保留约束，交给用户选定主属性。
                // BMF stores one primary attribute. Preserve constraints and leave composite selection to the user.
                if (keys == 1 && attr(entity, "keyAttributeId").isBlank() && Boolean.TRUE.equals(column.getIsKey())) {
                    entity.addAttribute("keyAttributeId", attr(field, "id"));
                }
                count++;
            }
            if (count > 0) {
                markChanged();
                if (selection == entity) refreshRows();
            }
            status.setText("已加入草稿 " + count + " 个字段 · 跳过同名 " + (fields.size() - count)
                    + " 个" + (keys > 1 ? " · 请确认复合主键的主属性" : ""));
        }, error -> {
            if (activeEditor.getAsBoolean()) status.setText("暂未拉取数据库字段 · 当前草稿可继续编辑");
        });
    }

    private void compareDatabase() {
        if (!commitCell()) return;
        String id = attr(document.root, "id");
        long fileVersion;
        try {
            fileVersion = BmfDatabaseMetadata.versionNumber(attr(document.root, "version"), "文件");
            if (id.isBlank()) throw new IllegalArgumentException("BMF 未配置组件 ID");
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
            return;
        }
        JComboBox<NCDataSourceVO> connections = new JComboBox<>();
        List<NCDataSourceVO> configured = NCPropXmlUtil.readDataSources(project);
        configured.forEach(connections::addItem);
        connections.setSelectedIndex(NCPropXmlUtil.getDefaultDataSourceIndex(project, configured));
        if (!new DialogWrapper(project) {
            {
                setTitle("对比 BMF 数据库版本");
                setOKButtonText("查询并加入新增项");
                init();
            }
            @Override protected JComponent createCenterPanel() {
                DialogForm form = new DialogForm();
                form.addField("数据库", connections, TemporaryDatabaseDialog.selectorButton(project, connections));
                form.addRow(new JBLabel("文件版本 " + fileVersion + " · 更新先进入草稿"));
                return form;
            }
            @Override protected ValidationInfo doValidate() {
                return connections.getSelectedIndex() < 0 ? new ValidationInfo("请选择数据库连接", connections) : null;
            }
        }.showAndGet()) return;
        NCDataSourceVO source = TemporaryDatabaseDialog.selected(connections, connections::getItemAt);
        compareDatabase.setEnabled(false);
        status.setText("正在读取数据库组件版本和新增项…");
        // 比对期间允许继续编辑。应用结果时按当前草稿去重，避免覆盖比对期间的修改。
        // Keep editing during the query and merge against the current draft to preserve edits made while it was running.
        new Task.Backgroundable(project, "对比 BMF 与数据库", true) {
            private BmfDatabaseMetadata.Snapshot snapshot;
            @Override public void run(@NotNull ProgressIndicator indicator) {
                try {
                    indicator.checkCanceled();
                    snapshot = BmfDatabaseMetadata.newerSnapshot(project, source, id, fileVersion);
                    indicator.checkCanceled();
                } catch (ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }
            @Override public void onSuccess() {
                if (!activeEditor.getAsBoolean() || !commitCell()) return;
                long currentVersion = BmfDatabaseMetadata.versionNumber(attr(document.root, "version"), "文件");
                if (snapshot.document == null || snapshot.version <= currentVersion) {
                    status.setText("数据库版本 " + snapshot.version + " · 文件版本 " + currentVersion + " · 无更新");
                    return;
                }
                BmfCanvasDocument.Additions added = document.mergeDatabaseAdditions(snapshot.document, snapshot.version);
                if (added.hasChanges()) {
                    markChanged();
                    rebuildOutline();
                    select(selection == null && !outlineModel.isEmpty() ? outlineModel.get(0) : selection, false);
                    refreshReferences(false);
                }
                status.setText("数据库版本 " + snapshot.version + " · 实体 +" + added.entities + " · 枚举 +" + added.enums
                        + " · 字段 +" + added.fields + " · 枚举值 +" + added.enumValues
                        + (added.hasChanges() ? " · Ctrl+S 保存" : " · 无新增项"));
            }
            @Override public void onThrowable(@NotNull Throwable error) {
                LogUtil.error("对比数据库 BMF 失败", error);
                if (activeEditor.getAsBoolean()) status.setText("暂未完成数据库对比 · 当前草稿可继续编辑");
            }
            @Override public void onCancel() {
                if (activeEditor.getAsBoolean()) status.setText("已取消数据库对比");
            }
            @Override public void onFinished() {
                if (activeEditor.getAsBoolean()) compareDatabase.setEnabled(true);
            }
        }.queue();
    }

    private Set<String> existingFieldNames(Element entity) {
        return document.items(entity).stream().map(field -> attr(field, "name").toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private static PropertyDataTypeEnum scalarType(String value) {
        if (value.isEmpty()) return PropertyDataTypeEnum.BS000010000100001001;
        for (PropertyDataTypeEnum type : PropertyDataTypeEnum.values()) {
            if (value.equalsIgnoreCase(type.getTypeName()) || value.equalsIgnoreCase(type.getTypeDisplayName())
                    || value.equalsIgnoreCase(type.getDataType())) return type;
        }
        throw new IllegalArgumentException("无法识别的字段类型：" + value);
    }

    private Element addField(String name, String label, PropertyDataTypeEnum type) {
        try {
            Element field = document.addField(selection, name, label, type);
            markChanged();
            refreshRows();
            selectItem(field);
            return field;
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
            return null;
        }
    }

    private void addEnumItem() {
        if (!commitCell()) return;
        int value = 0;
        Set<String> existing = document.items(selection).stream().map(item -> attr(item, "enumValue"))
                .collect(java.util.stream.Collectors.toSet());
        while (existing.contains(Integer.toString(value))) value++;
        Element item = document.addEnumItem(selection, Integer.toString(value), "新枚举值 " + value, "");
        if (item == null) return;
        markChanged();
        refreshRows();
        selectItem(item);
        int row = table.convertRowIndexToView(rowModel.items.indexOf(item));
        if (row >= 0) table.editCellAt(row, 1);
    }

    private void moveItems(BmfFieldEditing.Order order) {
        if (!commitCell()) return;
        Set<Element> selected = selectedItems();
        if (!BmfFieldEditing.reorder(document.items(selection), selected, order)) return;
        markChanged();
        refreshRows();
        selectItems(selected);
    }

    private void editSelectedFields() {
        if (!isFieldSelection() || !commitCell()) return;
        Set<Element> selected = selectedItems();
        if (selected.isEmpty()) {
            status.setText("请先选中要编辑的字段");
            return;
        }
        BmfFieldBatchEditDialog dialog = new BmfFieldBatchEditDialog(project, file, document, document.items(selection),
                selected, this::loadRefInfo);
        if (!dialog.showAndGet() || !dialog.apply()) return;
        markChanged();
        refreshRows();
        selectItems(selected);
        refreshReferences(false);
    }

    private void copySelectedFields() {
        if (!isFieldSelection() || !commitCell()) return;
        Set<Element> selected = selectedItems();
        if (selected.isEmpty()) {
            status.setText("请先选中要复制的字段");
            return;
        }
        copiedFields = document.items(selection).stream().filter(selected::contains).map(Element::createCopy)
                .collect(java.util.stream.Collectors.toList());
        status.setText("已复制 " + copiedFields.size() + " 行 · 选择插入位置后点击粘贴行");
    }

    private void pasteSelectedFields() {
        if (!isFieldSelection() || !commitCell()) return;
        if (copiedFields.isEmpty()) {
            status.setText("请先复制字段行");
            return;
        }
        List<Element> rows = BmfFieldEditing.paste(document, selection, copiedFields, selectedItems());
        markChanged();
        refreshRows();
        selectItems(rows);
    }

    private void deleteSelected() {
        if (!commitCell()) return;
        Element row = selectedItem();
        if (row == null) return;
        if (isFieldSelection() && attr(selection, "keyAttributeId").equals(attr(row, "id"))) {
            status.setText("请另选主键后再删除当前主键字段");
            return;
        }
        if (Messages.showYesNoDialog(project, "删除选中的条目？", "删除条目", Messages.getQuestionIcon()) != Messages.YES) return;
        row.detach();
        markChanged();
        refreshRows();
    }

    private void setKey() {
        if (!commitCell()) return;
        Element field = selectedItem();
        if (field == null) return;
        selection.addAttribute("keyAttributeId", attr(field, "id"));
        field.addAttribute("isNullable", "false");
        markChanged();
        refreshRows();
        selectItem(field);
    }

    private Element selectedItem() {
        int index = table.getSelectedRow();
        return index < 0 ? null : rowModel.items.get(table.convertRowIndexToModel(index));
    }

    private Set<Element> selectedItems() {
        Set<Element> selected = new LinkedHashSet<>();
        for (int row : table.getSelectedRows()) selected.add(rowModel.items.get(table.convertRowIndexToModel(row)));
        return selected;
    }

    private void selectItems(java.util.Collection<Element> selected) {
        table.clearSelection();
        int first = -1;
        for (Element item : selected) {
            int index = rowModel.items.indexOf(item);
            if (index < 0) continue;
            int row = table.convertRowIndexToView(index);
            if (row < 0) continue;
            table.addRowSelectionInterval(row, row);
            if (first < 0 || row < first) first = row;
        }
        if (first >= 0) table.scrollRectToVisible(table.getCellRect(first, 0, true));
    }

    private void selectItem(Element item) {
        int modelRow = rowModel.items.indexOf(item);
        if (modelRow < 0) return;
        int row = table.convertRowIndexToView(modelRow);
        if (row >= 0) {
            table.setRowSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 0, true));
        }
    }

    private void chooseReference(Element field) {
        if (field == null || !commitCell()) {
            status.setText("先选择一个字段来设置引用类型");
            return;
        }
        BmfTypePicker picker = new BmfTypePicker(project, file, document);
        if (!picker.showAndGet()) return;
        BmfTypePicker.Type type = picker.selection();
        if (!BmfFieldEditing.changeType(document, field, type)) return;
        markChanged();
        refreshRows();
        selectItem(field);
        refreshReferences(false);
    }

    private void reloadMetadata() {
        // 刷新外部来源和参照目录，画板草稿继续保留。 Refresh external models and the reference catalog without replacing the draft.
        refInfoRevision++;
        refInfo = null;
        loadingRefInfo = false;
        refInfoListeners.clear();
        status.setText("正在重新加载元数据信息…");
        refreshReferences(true);
        loadRefInfo(items -> {});
    }

    private void refreshReferences(boolean force) {
        Set<String> ids = document.referenceIds();
        if (!force && ids.equals(referenceIds)) return;
        referenceIds = ids;
        int revision = ++referenceRequest;
        if (!force) referenceMatches = null;
        if (ids.isEmpty()) {
            if (force) status.setText("此模型暂无外部引用 · 已重新读取参照目录配置");
            return;
        }
        new Task.Backgroundable(project, "读取 BMF 引用来源", true) {
            private BmfReferenceLookup.Result result;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    result = BmfReferenceLookup.load(project, file, ids, indicator,
                            files -> SwingUtilities.invokeLater(() -> publishReferences(revision, files, force)));
                } catch (com.intellij.openapi.progress.ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            @Override
            public void onSuccess() {
                publishReferences(revision, result, force);
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                if (activeEditor.getAsBoolean() && revision == referenceRequest) {
                    status.setText("部分引用来源读取失败 · " + error.getMessage());
                }
            }
        }.queue();
    }

    private void publishReferences(int revision, BmfReferenceLookup.Result result, boolean explicitReload) {
        if (!activeEditor.getAsBoolean() || revision != referenceRequest) return;
        referenceMatches = result;
        table.repaint();
        if (selection != null && BmfCanvasDocument.isReference(selection)) refreshProperties();
        if (!detailViews.isEditing()) detailViewsForSelection();
        if (explicitReload) status.setText("已刷新元数据来源 · 找到 " + result.ids().size() + " 个引用对象");
    }

    private void loadRefInfo(Consumer<List<BmfRefInfoCatalog.Entry>> onReady) {
        if (refInfo != null) {
            onReady.accept(refInfo);
            return;
        }
        refInfoListeners.add(onReady);
        if (loadingRefInfo) return;
        loadingRefInfo = true;
        int revision = refInfoRevision;
        // 下拉框先保留现有值。只读目录查询在后台运行，连接不可用时仍可手动输入。
        // Show the current reference immediately and load the read-only directory in the background, with manual entry still available.
        new Task.Backgroundable(project, "读取参照目录 BD_REFINFO", true) {
            private List<BmfRefInfoCatalog.Entry> loaded;
            @Override public void run(@NotNull ProgressIndicator indicator) {
                try {
                    NCDataSourceVO source = BmfDatabaseMetadata.defaultSource(project);
                    if (source == null) return;
                    try (var connection = ConnectionUtil.getConn(source)) {
                        indicator.checkCanceled();
                        loaded = BmfRefInfoCatalog.read(connection, indicator);
                    }
                } catch (ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException("无法读取 BD_REFINFO", error);
                }
            }
            @Override public void onSuccess() {
                if (!activeEditor.getAsBoolean() || revision != refInfoRevision) return;
                if (loaded == null) return;
                refInfo = loaded;
                List.copyOf(refInfoListeners).forEach(listener -> listener.accept(refInfo));
            }
            @Override public void onThrowable(@NotNull Throwable error) {
                // 目录不可用时保留当前值和手输能力，诊断只写到 NC 插件日志。
                // Keep manual entry and the existing value; report an unavailable catalog to the NC log.
                LogUtil.error("参照目录暂不可用 · 可手动输入参照名称", error);
            }
            @Override public void onFinished() {
                if (revision == refInfoRevision) {
                    loadingRefInfo = false;
                    refInfoListeners.clear();
                }
            }
        }.queue();
    }

    private String nodeTooltip(Element node) {
        if (BmfCanvasDocument.isReference(node)) return referenceTooltip(attr(node, "refId"));
        return "<html>" + escape(kind(node) + " · " + BmfCanvasDocument.label(node)) + "<br>"
                + escape(attr(node, "fullClassName")) + "</html>";
    }

    private String referenceTooltip(String id) {
        PropertyDataTypeEnum primitive = PropertyDataTypeEnum.ofType(id);
        if (primitive != null) return primitive.getTypeDisplayName();
        if (id.isBlank()) return null;
        StringBuilder result = new StringBuilder("<html>");
        boolean found = false;
        for (Element local : document.nodes()) {
            if (attr(local, "id").equals(id)) {
                result.append("版本 ").append(escape(version(attr(document.root, "version"))))
                        .append(" · 当前 BMF（采用） · ").append(escape(BmfCanvasDocument.label(local)));
                found = true;
                break;
            }
        }
        if (referenceMatches == null) return found ? result.append("<br>正在查找其它来源</html>").toString() : "正在查找引用来源";
        for (BmfReferenceLookup.Match match : referenceMatches.matches(id)) {
            if (found && match.location.equals(file.getPath())) continue;
            if (found) result.append("<br>");
            result.append("版本 ").append(escape(version(match.version))).append(" · ").append(escape(match.source))
                    .append(found ? "" : "（采用）").append(" · ").append(escape(match.name))
                    .append("<br>").append(escape(match.location));
            found = true;
        }
        if (!found) result.append("未找到引用来源 · ").append(escape(id));
        for (String note : referenceMatches.notes) result.append("<br>").append(escape(note));
        return result.append("</html>").toString();
    }

    private String typeName(Element row) {
        String id = attr(row, "dataType");
        PropertyDataTypeEnum primitive = PropertyDataTypeEnum.ofType(id);
        if (primitive != null) return primitive.getTypeDisplayName();
        for (Element node : document.nodes()) {
            if (attr(node, "id").equals(id)) return BmfCanvasDocument.label(node);
        }
        if (referenceMatches != null && !referenceMatches.matches(id).isEmpty()) return referenceMatches.matches(id).get(0).name;
        String label = attr(row, "typeDisplayName");
        return label.isBlank() ? id : label;
    }

    private void markChanged() {
        changed.run();
        graph.revalidate();
        graph.repaint();
        status.setText("有未保存的修改 · Ctrl+S 保存");
    }

    void markSaved(long version) {
        status.setText("已保存 · BMF 版本 " + version);
        if (selection == null) refreshProperties();
        if (detailTabs.getSelectedComponent() == serializedTab) detailViews.updateSource();
    }

    private boolean isFieldSelection() {
        return selection != null && isEntity(selection);
    }

    private static String kind(Element node) {
        return isEntity(node) ? "实体" : isEnum(node) ? "枚举" : BmfCanvasDocument.isInterface(node) ? "业务接口"
                : BmfCanvasDocument.isReference(node) ? "引用" : BmfCanvasDocument.isNote(node) ? "注释" : node.getName();
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String version(String version) {
        return version == null || version.isBlank() ? "未标注" : version;
    }

    private static boolean identifier(String name) {
        return name.matches("[A-Za-z_][A-Za-z0-9_]*");
    }

    private static JButton button(String label, Runnable action) {
        JButton button = new JButton(label);
        button.addActionListener(event -> action.run());
        return button;
    }

    private final class RowModel extends AbstractTableModel {
        List<Element> items = List.of();

        private String[] keys() { return isFieldSelection() ? FIELD_KEYS : ENUM_KEYS; }
        private String[] headers() { return isFieldSelection() ? FIELD_HEADERS : ENUM_HEADERS; }

        @Override public int getRowCount() { return items.size(); }
        int rankColumn() { return headers().length; }
        @Override public int getColumnCount() { return rankColumn() + 1; }
        @Override public String getColumnName(int column) { return column == rankColumn() ? "" : headers()[column]; }
        @Override public boolean isCellEditable(int row, int column) {
            return selection != null && (isFieldSelection() || isEnum(selection));
        }
        @Override public Class<?> getColumnClass(int column) {
            if (column == rankColumn()) return Integer.class;
            String key = keys()[column];
            return "hidden".equals(key) || "isNullable".equals(key) ? Boolean.class : Object.class;
        }
        @Override public Object getValueAt(int row, int column) {
            if (column == rankColumn()) {
                if (fieldQuery.isEmpty()) return 0;
                Object[] values = new Object[rankColumn()];
                for (int i = 0; i < values.length; i++) values[i] = getValueAt(row, i);
                return fieldQuery.score(values);
            }
            String key = keys()[column];
            Element item = items.get(row);
            if ("dataType".equals(key)) return typeName(item);
            String value = attr(item, key);
            if ("isNullable".equals(key) && value.isBlank()) value = attr(item, "nullable");
            if (getColumnClass(column) == Boolean.class) return Boolean.parseBoolean(value);
            return value;
        }
        @Override public void setValueAt(Object value, int row, int column) {
            if (value == null) return;
            Element item = items.get(row);
            String key = keys()[column];
            if ("dataType".equals(key)) {
                if (!BmfFieldEditing.changeType(document, item, value)) return;
            } else {
                String text = value.toString().trim();
                if (text.equals(attr(item, key))) return;
                try {
                    if ("enumValue".equals(key)) document.checkEnumItem(selection, item, text);
                    if ("name".equals(key) && (!identifier(text) || items.stream().anyMatch(other ->
                            other != item && attr(other, key).equalsIgnoreCase(text)))) {
                        throw new IllegalArgumentException("字段编码无效或已存在：" + text);
                    }
                } catch (IllegalArgumentException error) {
                    status.setText(error.getMessage());
                    fireTableCellUpdated(row, column);
                    return;
                }
                item.addAttribute(key, text);
                if ("name".equals(key)) BmfAttributePath.refreshAfterRename(item);
            }
            markChanged();
            fireTableRowsUpdated(row, row);
        }
    }

    private static <T> JPopupMenu choiceMenu(List<T> choices, Function<T, String> label, Consumer<T> apply) {
        JPopupMenu menu = new JPopupMenu();
        for (T choice : choices) {
            JMenuItem item = new JMenuItem(label.apply(choice));
            item.addActionListener(event -> apply.accept(choice));
            menu.add(item);
        }
        return menu;
    }

    private final class RefNameEditor extends AbstractCellEditor implements TableCellEditor {
        private final JBTextField text = new JBTextField();
        private final JButton options = button("▾", this::showCandidates);
        private final JPanel editor = new JPanel(new BorderLayout());
        private List<BmfRefInfoCatalog.Entry> candidates = List.of();
        private String original;
        private int editRevision;

        RefNameEditor() {
            options.setToolTipText("从参照目录选择；可在左侧输入名称或编码筛选");
            text.addActionListener(event -> stopCellEditing());
            editor.add(text, BorderLayout.CENTER);
            editor.add(options, BorderLayout.EAST);
        }

        @Override public Object getCellEditorValue() { return text.getText(); }

        @Override public Component getTableCellEditorComponent(JTable owner, Object value, boolean selected, int row, int col) {
            Element field = rowModel.items.get(owner.convertRowIndexToModel(row));
            String type = attr(field, "dataType");
            original = Objects.toString(value, "");
            text.setText(original);
            candidates = List.of();
            int revision = ++editRevision;
            // 等 JTable 安装编辑控件后再加载，旧结果不能覆盖正在编辑的下一行。
            // Load once JTable has installed the editor and discard results from a previous edit.
            SwingUtilities.invokeLater(() -> {
                if (revision != editRevision || table.getEditorComponent() != editor) return;
                text.requestFocusInWindow();
                loadCandidates(field, type, revision);
            });
            return editor;
        }

        private void loadCandidates(Element field, String type, int revision) {
            loadRefInfo(items -> {
                if (revision != editRevision || table.getEditorComponent() != editor) return;
                Set<String> typeNames = new java.util.HashSet<>();
                for (String name : List.of(type, attr(field, "typeName"), attr(field, "typeDisplayName"))) {
                    if (!name.isBlank()) typeNames.add(name.toLowerCase(Locale.ROOT));
                }
                document.nodes().stream().filter(node -> type.equals(attr(node, "id"))).forEach(node -> {
                    if (!attr(node, "fullClassName").isBlank()) typeNames.add(attr(node, "fullClassName").toLowerCase(Locale.ROOT));
                    if (!attr(node, "name").isBlank()) typeNames.add(attr(node, "name").toLowerCase(Locale.ROOT));
                });
                if (referenceMatches != null) referenceMatches.matches(type).forEach(match -> {
                    if (match.className != null) typeNames.add(match.className.toLowerCase(Locale.ROOT));
                    if (match.code != null) typeNames.add(match.code.toLowerCase(Locale.ROOT));
                });
                candidates = BmfRefInfoCatalog.ordered(items, typeNames);
            });
        }

        private void showCandidates() {
            String input = text.getText();
            NcSearchQuery query = new NcSearchQuery(input.equals(original) ? "" : input);
            // 菜单限制候选数量，输入可以继续缩小范围。 Limit the menu to the best matches and allow further typing.
            List<BmfRefInfoCatalog.Entry> choices = candidates.stream()
                    .map(item -> Map.entry(item, query.score(item.name, item.code, item.module)))
                    .filter(scored -> scored.getValue() >= 0)
                    .sorted(Map.Entry.<BmfRefInfoCatalog.Entry, Integer>comparingByValue(Comparator.reverseOrder()))
                    .limit(16).map(Map.Entry::getKey).collect(java.util.stream.Collectors.toList());
            JPopupMenu menu = choiceMenu(choices, BmfRefInfoCatalog.Entry::toString, choice -> {
                text.setText(choice.name);
                stopCellEditing();
            });
            if (choices.isEmpty()) {
                JMenuItem empty = new JMenuItem(loadingRefInfo ? "正在读取参照目录…" : "没有匹配参照，可手动输入");
                empty.setEnabled(false);
                menu.add(empty);
            }
            menu.show(options, 0, options.getHeight());
        }
    }

    private static class ChoiceEditor<T> extends AbstractCellEditor implements TableCellEditor {
        final JButton choice = new JButton();
        private T value;

        ChoiceEditor(List<T> values, Function<T, String> label) {
            choice.setHorizontalAlignment(SwingConstants.LEFT);
            choice.addActionListener(event -> {
                JPopupMenu menu = choiceMenu(values, label, selected -> {
                    value = selected;
                    stopCellEditing();
                });
                menu.show(choice, 0, choice.getHeight());
            });
        }

        @Override public Object getCellEditorValue() { return value; }

        @Override public Component getTableCellEditorComponent(JTable owner, Object current, boolean selected, int row, int col) {
            value = null;
            choice.setText(Objects.toString(current, "") + "  ▾");
            return choice;
        }
    }

    private final class TypeEditor extends ChoiceEditor<PropertyDataTypeEnum> {
        private final JPanel editor = new JPanel(new BorderLayout());
        private Element field;

        TypeEditor() {
            super(List.of(PropertyDataTypeEnum.values()), PropertyDataTypeEnum::getTypeDisplayName);
            choice.setToolTipText("选择基础类型");
            editor.add(choice, BorderLayout.CENTER);
            JButton reference = button("…", () -> {
                Element selected = field;
                cancelCellEditing();
                SwingUtilities.invokeLater(() -> chooseReference(selected));
            });
            reference.getAccessibleContext().setAccessibleName("选择引用类型");
            reference.setToolTipText("搜索并选择实体、枚举或业务接口");
            editor.add(reference, BorderLayout.EAST);
        }

        @Override public Component getTableCellEditorComponent(JTable source, Object current, boolean selected, int row, int col) {
            super.getTableCellEditorComponent(source, current, selected, row, col);
            field = rowModel.items.get(source.convertRowIndexToModel(row));
            return editor;
        }
    }


    private static final class NodeForm extends DialogWrapper {
        private final boolean enumeration;
        private final JBTextField name = new JBTextField(28);
        private final JBTextField label = new JBTextField(28);
        private final JBTextField table = new JBTextField(28);
        private final JBTextField className = new JBTextField(36);
        private final JCheckBox primaryKey = new JCheckBox("同时建立主键字段", true);
        NodeForm(Project project, boolean enumeration) {
            super(project);
            this.enumeration = enumeration;
            setTitle("新增" + (enumeration ? "枚举" : "实体"));
            setOKButtonText("应用");
            init();
        }

        @Override protected JComponent createCenterPanel() {
            DialogForm form = new DialogForm();
            form.addField("名称", name);
            form.addField("显示名", label);
            if (!enumeration) form.addField("表名", table);
            form.addField("Java 类名", className);
            if (!enumeration) form.addRow(primaryKey);
            return form;
        }

        @Override protected ValidationInfo doValidate() {
            if (!identifier(name())) return new ValidationInfo("请输入有效的名称", name);
            if (label().isEmpty()) return new ValidationInfo("请输入显示名称", label);
            if (!enumeration && !identifier(table())) {
                return new ValidationInfo("请输入有效的表名", table);
            }
            if (!className().isEmpty() && !className().matches("[A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)*")) {
                return new ValidationInfo("请输入有效的 Java 类名", className);
            }
            return null;
        }

        String name() { return name.getText().trim(); }
        String label() { return label.getText().trim(); }
        String table() { return table.getText().trim(); }
        String className() { return className.getText().trim(); }
    }
}
