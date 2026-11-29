package com.air.nc5dev.ui;

import com.air.nc5dev.util.exportpatcher.PatchPreviewEntry;
import com.air.nc5dev.ui.compoment.TableColumnWidths;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.treeStructure.treetable.ListTreeTableModelOnColumns;
import com.intellij.ui.treeStructure.treetable.TreeTable;
import com.intellij.ui.treeStructure.treetable.TreeTableModel;
import com.intellij.util.ui.ColumnInfo;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.ThreeStateCheckBox;
import org.jetbrains.annotations.NotNull;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

final class PatchPreviewDialog extends DialogWrapper {
    private final Project project;
    private final Predicate<Map<String, String>> export;
    private final boolean sqlEnabled;
    private final boolean rebuildFrontend;
    private final List<PatchPreviewEntry> entries;
    private final Map<String, Long> countsByPath;
    private final Set<PatchPreviewEntry> checked = new LinkedHashSet<>();
    private final SearchTextField filter = new SearchTextField(false);
    private final JBLabel status = new JBLabel();
    private final ListTreeTableModelOnColumns model = new ListTreeTableModelOnColumns(Node.root(), columns());
    private final TreeTable table = new TreeTable(model) {
        @Override
        public String getToolTipText(MouseEvent event) {
            int row = rowAtPoint(event.getPoint());
            int column = columnAtPoint(event.getPoint());
            if (row < 0 || column < 0) return null;
            Object text = getValueAt(row, column);
            return text == null ? null : text.toString();
        }
    };
    private final Timer filterDelay = new Timer(160, event -> refreshTree());
    private final Action exportAction = new AbstractAction("按预览勾选导出补丁") {
        @Override
        public void actionPerformed(ActionEvent event) {
            exportChecked();
        }
    };
    private Set<String> expandedBeforeFilter;
    private int visibleEntries;

    PatchPreviewDialog(Project project, List<PatchPreviewEntry> entries, boolean sqlEnabled, boolean rebuildFrontend,
                       Predicate<Map<String, String>> export) {
        super(project);
        this.project = project;
        this.entries = entries;
        this.sqlEnabled = sqlEnabled;
        this.rebuildFrontend = rebuildFrontend;
        this.export = export;
        countsByPath = entries.stream().collect(Collectors.groupingBy(row -> row.path, LinkedHashMap::new,
                Collectors.counting()));
        // 普通文件默认勾选，冲突目标由用户选择一个来源，避免隐式覆盖。
        // Select ordinary files by default and require an explicit source for collisions to avoid silent overwrites.
        entries.stream().filter(PatchPreviewEntry::isSelectable).filter(row -> countsByPath.get(row.path) == 1)
                .forEach(checked::add);
        setTitle("补丁预览");
        setCancelButtonText("关闭");
        init();
        refreshTree();
    }

    @Override
    public void show() {
        Window window = getWindow();
        Window owner = getOwner();
        GraphicsConfiguration screen = owner == null ? (window == null ? null : window.getGraphicsConfiguration())
                : owner.getGraphicsConfiguration();
        if (window != null && screen != null) {
            // 使用导出窗口所在屏幕的工作区，保留系统任务栏并跳过上次的小窗口尺寸。
            // Use the export window's monitor work area and ignore previously saved smaller sizes.
            Rectangle bounds = new Rectangle(screen.getBounds());
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(screen);
            bounds.x += insets.left;
            bounds.y += insets.top;
            bounds.width -= insets.left + insets.right;
            bounds.height -= insets.top + insets.bottom;
            setSize(bounds.width, bounds.height);
            setLocation(bounds.x, bounds.y);
            window.addWindowListener(new WindowAdapter() {
                @Override
                public void windowOpened(WindowEvent event) {
                    window.removeWindowListener(this);
                    window.setBounds(bounds);
                }
            });
        }
        super.show();
        // 树表在 pack/show 之后才真正有表头与视口宽度，显示后立即重算一次列宽。
        // The tree table only has a real header/viewport after show; size columns then.
        TableColumnWidths.fitNow(table);
    }

    @NotNull
    @Override
    protected Action[] createActions() {
        return new Action[]{exportAction, getCancelAction()};
    }

    @Override
    protected JComponent createCenterPanel() {
        table.setRootVisible(false);
        table.getTree().setShowsRootHandles(true);
        table.getTree().setCellRenderer(new DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                          boolean leaf, int row, boolean focus) {
                super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, focus);
                Node node = (Node) value;
                if (node.archive) setIcon(AllIcons.FileTypes.Archive);
                else if (node.folder) setIcon(AllIcons.Nodes.Folder);
                else setIcon(FileTypeManager.getInstance().getFileTypeByFileName(node.label).getIcon());
                return this;
            }
        });
        table.getEmptyText().setText("没有匹配的补丁项");
        table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        int[] widths = {335, 60, 380, 420, 165};
        for (int col = 0; col < widths.length; col++)
            table.getColumnModel().getColumn(col).setPreferredWidth(JBUI.scale(widths[col]));
        table.getColumnModel().getColumn(1).setMinWidth(JBUI.scale(50));
        table.getColumnModel().getColumn(1).setMaxWidth(JBUI.scale(75));
        TableColumnWidths.install(table);
        ThreeStateCheckBox checkBox = new ThreeStateCheckBox();
        checkBox.setHorizontalAlignment(ThreeStateCheckBox.CENTER);
        checkBox.setOpaque(true);
        table.getColumnModel().getColumn(1).setCellRenderer((treeTable, value, selected, focused, row, col) -> {
            Node node = nodeAt(row);
            checkBox.setBackground(selected ? treeTable.getSelectionBackground() : treeTable.getBackground());
            List<PatchPreviewEntry> selectable = node == null ? List.of() : node.selectable;
            if (selectable.isEmpty()) {
                checkBox.setVisible(false);
                return checkBox;
            }
            checkBox.setVisible(true);
            long count = selectable.stream().filter(checked::contains).count();
            checkBox.setState(count == 0 ? ThreeStateCheckBox.State.NOT_SELECTED
                    : count == selectable.size() ? ThreeStateCheckBox.State.SELECTED :
                    ThreeStateCheckBox.State.DONT_CARE);
            return checkBox;
        });
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                int column = table.columnAtPoint(event.getPoint());
                if (event.getButton() == MouseEvent.BUTTON1 && event.getClickCount() == 1 && column >= 0
                        && table.convertColumnIndexToModel(column) == 1) {
                    toggle(nodeAt(table.rowAtPoint(event.getPoint())));
                }
            }
        });
        table.getInputMap().put(KeyStroke.getKeyStroke("SPACE"), "patch-preview-toggle");
        table.getActionMap().put("patch-preview-toggle", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                toggle(nodeAt(table.getSelectedRow()));
            }
        });

        filter.getTextEditor().getEmptyText().setText("筛选文件名、源路径、补丁路径或状态");
        filterDelay.setRepeats(false);
        filter.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent event) {
                filterDelay.restart();
            }
        });
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(5), 0));
        actions.add(button("全部展开", () -> expandToDepth(Integer.MAX_VALUE)));
        actions.add(button("全部收起", this::collapseBranches));
        actions.add(button("勾选匹配项", () -> selectVisible(true)));
        actions.add(button("取消勾选匹配项", () -> selectVisible(false)));
        JPanel tools = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        tools.add(filter, BorderLayout.CENTER);
        tools.add(actions, BorderLayout.EAST);

        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.setPreferredSize(JBUI.size(1180, 650));
        panel.add(tools, BorderLayout.NORTH);
        panel.add(new JBScrollPane(table), BorderLayout.CENTER);
        panel.add(status, BorderLayout.SOUTH);
        if (rebuildFrontend) {
            status.setToolTipText("预测入口按构建后的实际文件名导出。构建产生的其他文件可在构建后重新预览。");
        }
        return panel;
    }

    @Override
    protected void dispose() {
        filterDelay.stop();
        super.dispose();
    }

    private void refreshTree() {
        String query = filter.getText().trim();
        if (!query.isEmpty() && expandedBeforeFilter == null) {
            expandedBeforeFilter = new LinkedHashSet<>();
            Enumeration<TreePath> paths = table.getTree().getExpandedDescendants(new TreePath(model.getRoot()));
            if (paths != null) while (paths.hasMoreElements()) {
                expandedBeforeFilter.add(((Node) paths.nextElement().getLastPathComponent()).path);
            }
        }
        String[] terms = query.isEmpty() ? new String[0] : query.toLowerCase(Locale.ROOT).split("\\s+");
        List<PatchPreviewEntry> matches = entries.stream().filter(entry -> {
            String haystack = (entry.path + " " + entry.source + " " + checkMessage(entry)).toLowerCase(Locale.ROOT);
            return Arrays.stream(terms).allMatch(haystack::contains);
        }).collect(Collectors.toList());
        visibleEntries = matches.size();
        Node root = buildTree(matches, countsByPath);
        model.setRoot(root);
        table.getTree().expandPath(new TreePath(root));
        if (!query.isEmpty()) {
            expandToDepth(Integer.MAX_VALUE);
        } else if (expandedBeforeFilter != null) {
            for (int row = 0; row < table.getTree().getRowCount(); row++) {
                Node node = nodeAt(row);
                if (node != null && expandedBeforeFilter.contains(node.path)) table.getTree().expandRow(row);
            }
            expandedBeforeFilter = null;
        } else {
            expandToDepth(2);
        }
        updateStatus();
    }

    private void expandToDepth(int depth) {
        JTree tree = table.getTree();
        for (int row = 0; row < tree.getRowCount(); row++) {
            TreePath path = tree.getPathForRow(row);
            if (path != null && path.getPathCount() <= (long) depth + 1) tree.expandPath(path);
        }
    }

    private void collapseBranches() {
        JTree tree = table.getTree();
        for (int row = tree.getRowCount() - 1; row >= 0; row--) tree.collapseRow(row);
    }

    private Node nodeAt(int row) {
        TreePath path = table.getTree().getPathForRow(row);
        return path == null ? null : (Node) path.getLastPathComponent();
    }

    private void selectVisible(boolean select) {
        List<PatchPreviewEntry> visible = ((Node) model.getRoot()).selectable;
        if (select) checked.addAll(visible);
        else checked.removeAll(visible);
        updateStatus();
    }

    private void toggle(Node node) {
        // 筛选期间按可见子项勾选，保留未显示条目的原选择。
        // Toggle only visible descendants while filtering and preserve the hidden selections.
        if (node == null || node.selectable.isEmpty()) return;
        if (checked.containsAll(node.selectable)) checked.removeAll(node.selectable);
        else checked.addAll(node.selectable);
        updateStatus();
    }

    private void updateStatus() {
        long conflicts = checked.stream().collect(Collectors.groupingBy(row -> row.path, Collectors.counting()))
                .values().stream().filter(count -> count > 1).count();
        status.setText("共 " + entries.size() + " 项 · 当前显示 " + visibleEntries + " 项 · 已勾选 " + checked.size()
                + " 项" + (conflicts > 0 ? " · " + conflicts + " 个目标需选择唯一来源" : "")
                + (sqlEnabled ? " · SQL 按导出选项单独生成" : "")
                + (rebuildFrontend ? " · 导出时重新构建前端" : ""));
        exportAction.setEnabled(conflicts == 0 && (!checked.isEmpty() || sqlEnabled));
        table.repaint();
    }

    private String checkMessage(PatchPreviewEntry entry) {
        if (countsByPath.get(entry.path) > 1) return "目标路径重复";
        if (entry.predicted) return "构建路径预测";
        return entry.isSelectable() ? "" : "按导出选项生成";
    }

    private void exportChecked() {
        Map<String, String> selection = new LinkedHashMap<>();
        for (PatchPreviewEntry row : checked) {
            if (selection.putIfAbsent(row.path, row.source) != null) {
                Messages.showWarningDialog(project, "同一目标请选择一个来源", "补丁预览");
                return;
            }
        }
        if (export.test(selection)) close(OK_EXIT_CODE);
    }

    static Node buildTree(List<PatchPreviewEntry> entries, Map<String, Long> countsByPath) {
        // 按最终路径建树。JAR 本身是容器，!/ 后的条目按包目录展开。
        // Build the tree from final paths, treating JARs as containers with package directories after !/.
        Node root = Node.root();
        Map<String, Node> folders = new LinkedHashMap<>();
        Map<String, Node> collisions = new LinkedHashMap<>();
        for (PatchPreviewEntry entry : entries) {
            String[] segments = entry.path.split("/");
            Node parent = root;
            String prefix = "";
            for (int index = 0; index < segments.length - 1; index++) {
                String segment = segments[index];
                prefix += segment + "/";
                Node folder = folders.get(prefix);
                if (folder == null) {
                    boolean archive = segment.endsWith("!");
                    String label = archive ? segment.substring(0, segment.length() - 1) : segment;
                    folder = new Node(label, prefix, true, archive, null, "", "");
                    folders.put(prefix, folder);
                    parent.add(folder);
                }
                parent = folder;
            }
            String name = segments[segments.length - 1];
            if (countsByPath.get(entry.path) > 1) {
                Node collision = collisions.get(entry.path);
                if (collision == null) {
                    collision = new Node(name, entry.path, false, false, null, "展开以选择来源", "目标路径重复");
                    collisions.put(entry.path, collision);
                    parent.add(collision);
                }
                parent = collision;
                String source = entry.source.replace('\\', '/');
                name = source.substring(source.lastIndexOf('/') + 1);
            }
            parent.add(new Node(name, entry.path, entry.path.endsWith("/"), false, entry, entry.source,
                    entry.predicted ? "构建路径预测" : entry.isSelectable() ? "" : "按导出选项生成"));
        }
        root.sortAndIndex();
        return root;
    }

    @SuppressWarnings("rawtypes")
    private static ColumnInfo[] columns() {
        return new ColumnInfo[]{column("补丁目录 / 文件", node -> node.label, TreeTableModel.class),
                column("勾选", node -> "", String.class), column("补丁内相对路径", node -> node.path, String.class),
                column("源文件 / 生成方式", node -> node.source, String.class), column("检查", node -> node.status,
                String.class)};
    }

    private static ColumnInfo<Node, String> column(String name, Function<Node, String> value, Class<?> type) {
        return new ColumnInfo<Node, String>(name) {
            @Override
            public String valueOf(Node node) {
                return value.apply(node);
            }

            @Override
            public Class<?> getColumnClass() {
                return type;
            }
        };
    }

    private static JButton button(String label, Runnable action) {
        JButton button = new JButton(label);
        button.addActionListener(event -> action.run());
        return button;
    }

    static final class Node extends DefaultMutableTreeNode {
        final String label;
        final String path;
        final boolean folder;
        final boolean archive;
        final PatchPreviewEntry entry;
        final String source;
        final String status;
        final List<PatchPreviewEntry> selectable = new ArrayList<>();

        Node(String label, String path, boolean folder, boolean archive, PatchPreviewEntry entry, String source,
             String status) {
            super(label);
            this.label = label;
            this.path = path;
            this.folder = folder;
            this.archive = archive;
            this.entry = entry;
            this.source = source;
            this.status = status;
        }

        static Node root() {
            return new Node("补丁根目录", "", true, false, null, "", "");
        }

        void sortAndIndex() {
            if (entry != null && entry.isSelectable()) selectable.add(entry);
            List<Node> childNodes = java.util.Collections.list(children()).stream().map(child -> (Node) child)
                    .sorted(Comparator.comparing((Node child) -> !child.folder)
                            .thenComparing(child -> child.label, String.CASE_INSENSITIVE_ORDER)
                            .thenComparing(child -> child.label).thenComparing(child -> child.source))
                    .collect(Collectors.toList());
            removeAllChildren();
            for (Node child : childNodes) {
                add(child);
                child.sortAndIndex();
                selectable.addAll(child.selectable);
            }
        }
    }
}
