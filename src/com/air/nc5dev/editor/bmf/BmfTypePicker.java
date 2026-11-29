package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.meta.BmfReferenceLookup;
import com.air.nc5dev.util.NcSearchQuery;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.ui.table.JBTable;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBUI;
import org.dom4j.Element;
import org.jetbrains.annotations.NotNull;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.ListSelectionModel;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableModel;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Comparator;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;

final class BmfTypePicker extends DialogWrapper {
    private static final int TABLE_LIMIT = 500;
    private static final String[] SOURCES = {"当前 BMF", "工程", "数据库", "NC HOME"};
    private static final String[] KINDS = {"全部类型", "实体", "枚举", "业务接口"};
    private final Project project;
    private final VirtualFile bmf;
    private final List<Type> local = new ArrayList<>();
    private final List<Type> displayed = new ArrayList<>();
    private final SearchTextField search = new SearchTextField(false);
    private final JButton kind = new JButton(KINDS[0] + " ▾");
    private final JBLabel status = new JBLabel();
    private final DefaultTableModel model = new DefaultTableModel(new Object[]{"名称", "类型", "来源", "版本", "名称 / 表名 / ID"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JBTable table = new AutoFitJBTable(model);
    private final Tree tree = new Tree();
    private final Timer filterTimer = new Timer(180, event -> refresh());
    private BmfReferenceLookup.Result matches;
    private int request;
    private boolean loading;
    private boolean rebuilding;
    private int activeKind;
    private Type selected;
    private Runnable onOk = () -> { };

    BmfTypePicker(Project project, VirtualFile bmf, BmfCanvasDocument document) {
        super(project);
        setModal(false);
        this.project = project;
        this.bmf = bmf;
        for (Element node : document.nodes()) {
            String category = BmfCanvasDocument.isEntity(node) ? "实体" : BmfCanvasDocument.isEnum(node) ? "枚举"
                    : BmfCanvasDocument.isInterface(node)
                    ? "业务接口" : null;
            if (category != null) {
                local.add(new Type(attr(node, "id"), BmfCanvasDocument.label(node), category, SOURCES[0],
                        attr(document.root, "version"), bmf.getName(), attr(node, "name"), attr(node,
                        "fullClassName"), attr(node, "dataType")));
            }
        }
        setTitle("选择 BMF 字段引用类型");
        setOKButtonText("应用引用");
        filterTimer.setRepeats(false);
        init();
        refresh();
        loadSources();
    }

    @Override
    protected JComponent createCenterPanel() {
        search.getTextEditor().getEmptyText().setText("输入名称、编码、类名或 ID");
        search.getTextEditor().addActionListener(event -> applySearch());
        search.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent event) {
                filterTimer.restart();
            }
        });
        // 类型过滤和元数据重载都独立于数据库与 Swing ComboBox 弹窗。
        // Keep type filtering and source reload available without the database or Swing combo popups.
        kind.addActionListener(event -> {
            JPopupMenu menu = new JPopupMenu();
            for (int index = 0; index < KINDS.length; index++) {
                int selectedIndex = index;
                JRadioButtonMenuItem option = new JRadioButtonMenuItem(KINDS[index], index == activeKind);
                option.addActionListener(choice -> {
                    activeKind = selectedIndex;
                    kind.setText(KINDS[activeKind] + " ▾");
                    refresh();
                });
                menu.add(option);
            }
            menu.show(kind, 0, kind.getHeight());
        });
        JButton lookup = new JButton("搜索全部来源");
        lookup.addActionListener(event -> applySearch());
        JButton reload = new JButton("重新加载元数据");
        reload.addActionListener(event -> {
            filterTimer.stop();
            loadSources();
        });
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        actions.add(lookup);
        actions.add(reload);
        JPanel bar = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        bar.add(kind, BorderLayout.WEST);
        bar.add(search, BorderLayout.CENTER);
        bar.add(actions, BorderLayout.EAST);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(true);
        table.getEmptyText().setText("展开左侧来源或输入关键词");
        table.getSelectionModel().addListSelectionListener(event -> getOKAction().setEnabled(table.getSelectedRow() >= 0));
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1 && event.getClickCount() == 2) doOKAction();
            }
        });
        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);
        tree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected,
                                                          boolean expanded, boolean leaf, int row, boolean focus) {
                super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
                Object entry = ((DefaultMutableTreeNode) value).getUserObject();
                if (entry instanceof Type) setIcon("枚举".equals(((Type) entry).kind) ? AllIcons.Nodes.Enum
                        : "业务接口".equals(((Type) entry).kind) ? AllIcons.Nodes.Interface : AllIcons.Nodes.Class);
                else
                    setIcon(entry.toString().toLowerCase(Locale.ROOT).endsWith(".bmf") ? AllIcons.FileTypes.Xml :
                            AllIcons.Nodes.Folder);
                return this;
            }
        });
        tree.addTreeSelectionListener(event -> {
            if (!rebuilding) refreshTable();
        });
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                TreePath path = tree.getPathForLocation(event.getX(), event.getY());
                if (event.getButton() == MouseEvent.BUTTON1 && event.getClickCount() == 2 && path != null
                        && ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject() instanceof Type) {
                    doOKAction();
                }
            }
        });
        JBSplitter split = new JBSplitter(false, 0.31f);
        split.setFirstComponent(new JBScrollPane(tree));
        split.setSecondComponent(new JBScrollPane(table));
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.setPreferredSize(JBUI.size(1200, 660));
        panel.add(bar, BorderLayout.NORTH);
        panel.add(split, BorderLayout.CENTER);
        panel.add(status, BorderLayout.SOUTH);
        return panel;
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return search.getTextEditor();
    }

    private void applySearch() {
        filterTimer.stop();
        if (matches == null && !loading) loadSources();
        else refresh();
    }

    private void loadSources() {
        loading = true;
        int revision = ++request;
        status.setText("搜索工程、数据库和 NC HOME…");
        new Task.Backgroundable(project, "搜索 BMF 引用类型", true) {
            private BmfReferenceLookup.Result result;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    result = BmfReferenceLookup.search(project, bmf, "", indicator,
                            files -> SwingUtilities.invokeLater(() -> {
                        if (!isDisposed() && loading && revision == request) {
                            matches = files;
                            refresh();
                        }
                    }));
                } catch (com.intellij.openapi.progress.ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            @Override
            public void onSuccess() {
                if (isDisposed() || revision != request) return;
                loading = false;
                matches = result;
                refresh();
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                if (!isDisposed() && revision == request) {
                    loading = false;
                    status.setText("类型查询失败 · " + error.getMessage());
                }
            }

            @Override
            public void onCancel() {
                if (!isDisposed() && revision == request) {
                    loading = false;
                    status.setText("类型查询已取消");
                }
            }
        }.queue();
    }

    private void refresh() {
        // 树保留相同类型的不同来源，右侧全部结果按当前文件、工程、数据库、NC HOME 去重。
        // Preserve every origin in the tree and resolve duplicate IDs by source priority in the combined table.
        if (isDisposed()) return;
        List<Type> types = new ArrayList<>(local);
        if (matches != null) {
            for (String id : matches.ids()) {
                for (BmfReferenceLookup.Match source : matches.matches(id)) {
                    if ("工程".equals(source.source) && normalized(source.location).equalsIgnoreCase(normalized(bmf.getPath())))
                        continue;
                    types.add(new Type(id, source.name, source.kind, source.source, source.version, source.location,
                            source.code, source.className, source.enumReturnType()));
                }
            }
        }
        NcSearchQuery query = new NcSearchQuery(search.getText());
        types.removeIf(type -> (activeKind != 0 && !type.kind.equals(KINDS[activeKind]))
                || type.score(query) < 0);
        types.sort(Comparator.comparing((Type type) -> type.details, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(type -> type.name, String.CASE_INSENSITIVE_ORDER));
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("全部来源");
        Map<String, DefaultMutableTreeNode> branches = new LinkedHashMap<>();
        for (String source : SOURCES) {
            DefaultMutableTreeNode branch = new DefaultMutableTreeNode(source);
            root.add(branch);
            branches.put(source, branch);
        }
        for (Type type : types) {
            DefaultMutableTreeNode parent = branches.get(type.source);
            if (parent == null) continue;
            String path = type.source;
            for (String part : pathParts(type)) {
                if (part.isBlank()) continue;
                path += "/" + part;
                DefaultMutableTreeNode branch = branches.get(path);
                if (branch == null) {
                    branch = new DefaultMutableTreeNode(part);
                    parent.add(branch);
                    branches.put(path, branch);
                }
                parent = branch;
            }
            parent.add(new DefaultMutableTreeNode(type, false));
        }
        rebuilding = true;
        try {
            tree.setModel(new DefaultTreeModel(root));
            tree.setSelectionPath(new TreePath(root));
            tree.expandPath(new TreePath(root));
            tree.expandPath(new TreePath(branches.get(SOURCES[0]).getPath()));
            if (!search.getText().isBlank() && types.size() <= 24) {
                branches.values().forEach(branch -> tree.expandPath(new TreePath(branch.getPath())));
            }
        } finally {
            rebuilding = false;
        }
        refreshTable();
    }

    private String[] pathParts(Type type) {
        if (SOURCES[2].equals(type.source)) return type.details.split(" / ");
        String path = normalized(type.details);
        if (SOURCES[1].equals(type.source) && project.getBasePath() != null) {
            String base = normalized(project.getBasePath()) + "/";
            if (path.regionMatches(true, 0, base, 0, base.length())) path = path.substring(base.length());
        } else if (SOURCES[3].equals(type.source)) {
            int modules = path.toLowerCase(Locale.ROOT).indexOf("/modules/");
            if (modules >= 0) path = path.substring(modules + "/modules/".length());
        }
        return path.split("/");
    }

    private static String normalized(String path) {
        return path.replace('\\', '/');
    }

    /**
     * 最后一列的展示文本：名称 / 表名 / ID，ID 始终保留，表名缺失时只显示名称与 ID。
     */
    private static String referenceLabel(Type type) {
        String name = type.name == null || type.name.isBlank() ? "—" : type.name;
        String id = type.id == null || type.id.isBlank() ? "—" : type.id;
        String table = tableName(type);
        return table.isEmpty() ? name + " / " + id : name + " / " + table + " / " + id;
    }

    /**
     * 数据库来源的 details 为 "schema / table"，取最后一段作为表名；其它来源仅在类名片段
     * 明显是表名（如下划线形式的业务表名）时展示，避免把普通 Java 类名误当成表名。
     */
    private static String tableName(Type type) {
        if (SOURCES[2].equals(type.source)) {
            String[] parts = type.details.split(" / ");
            for (int index = parts.length - 1; index >= 0; index--) {
                String part = parts[index].trim();
                if (!part.isEmpty() && !part.equals(type.name)) return part;
            }
            return "";
        }
        String className = type.className == null ? "" : type.className.trim();
        int dot = className.lastIndexOf('.');
        String simpleName = dot < 0 ? className : className.substring(dot + 1);
        return simpleName.contains("_") && !simpleName.contains(" ") ? simpleName : "";
    }

    private void refreshTable() {
        Object selectedNode = tree.getLastSelectedPathComponent();
        if (!(selectedNode instanceof DefaultMutableTreeNode)) return;
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) selectedNode;
        Map<String, Type> rows = new LinkedHashMap<>();
        node.preorderEnumeration().asIterator().forEachRemaining(child -> {
            Object entry = ((DefaultMutableTreeNode) child).getUserObject();
            if (entry instanceof Type) {
                Type type = (Type) entry;
                rows.putIfAbsent(type.id, type);
            }
        });
        model.setRowCount(0);
        displayed.clear();
        List<Type> ranked = new ArrayList<>(rows.values());
        NcSearchQuery query = new NcSearchQuery(search.getText());
        if (!query.isEmpty()) ranked.sort(Comparator.comparingInt((Type type) -> type.score(query)).reversed());
        for (Type type : ranked) {
            if (displayed.size() == TABLE_LIMIT) break;
            displayed.add(type);
            model.addRow(new Object[]{type.name, type.kind, type.source,
                    type.version == null || type.version.isBlank() ? "未标注" : type.version,
                    referenceLabel(type)});
        }
        if (!displayed.isEmpty()) table.setRowSelectionInterval(0, 0);
        getOKAction().setEnabled(!displayed.isEmpty());
        status.setText("显示 " + displayed.size() + " 个类型"
                + (rows.size() > TABLE_LIMIT ? " / " + rows.size() + " · 可展开目录或搜索" : "")
                + (matches == null ? loading ? " · 正在加载其余来源…" : ""
                : matches.notes.isEmpty() ? "" : " · " + String.join(" · ", matches.notes)));
    }

    @Override
    protected void doOKAction() {
        if (table.getSelectedRow() < 0) return;
        selected = displayed.get(table.convertRowIndexToModel(table.getSelectedRow()));
        super.doOKAction();
        if (getExitCode() == OK_EXIT_CODE) onOk.run();
    }

    /** 注册非模态确认后的回调，替代 showAndGet() 的同步返回值。 */
    void setOnOk(Runnable onOk) {
        this.onOk = onOk != null ? onOk : () -> { };
    }

    Type selection() {
        return selected;
    }

    static final class Type {
        final String id;
        final String name;
        final String kind;
        final String source;
        final String version;
        final String details;
        final String className;
        final String code;
        final boolean local;
        final String enumReturnType;

        Type(String id, String name, String kind, String source, String version, String details, String code,
             String className) {
            this(id, name, kind, source, version, details, code, className, "");
        }

        Type(String id, String name, String kind, String source, String version, String details, String code,
             String className,
             String enumReturnType) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.source = source;
            this.version = version;
            this.details = details == null ? "" : details;
            this.className = className == null ? "" : className;
            this.code = code;
            this.local = SOURCES[0].equals(source);
            this.enumReturnType = enumReturnType == null ? "" : enumReturnType;
        }

        @Override
        public String toString() {
            return name;
        }

        int score(NcSearchQuery query) {
            // 表名既来自数据库 details，也从类名派生，仅用于展示；一并纳入检索输入，避免"看得到搜不到"。
            // Include the derived table name as a search input, not only as display text.
            return query.score(name, code, className, id, details, BmfTypePicker.tableName(this));
        }
    }
}
