package com.air.nc5dev.ui.datadictionary;

import com.air.nc5dev.util.NcSearchQuery;
import com.air.nc5dev.editor.bmf.BmfFieldClipboard;
import com.intellij.ui.JBColor;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.util.ui.JBUI;

import javax.swing.AbstractAction;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 实时字典的字段树表，排序只在同级进行，展开的字段始终紧跟引用行。
 * Field tree for live lookup. Sort siblings together and keep expanded fields below their reference.
 */
final class DictionaryFieldsTable extends AutoFitJBTable {
    private static final String[] COLUMNS = {"字段", "属性", "显示名称", "类型", "长度", "可空", "默认值", "参照", "说明"};
    private static final Color ROOT_STRIPE = new JBColor(0xf5f7fa, 0x393c41);
    private static final Color CHILD_BASE = new JBColor(0xf0f7fb, 0x303d45);
    private static final Color CHILD_STRIPE = new JBColor(0xe8f2f8, 0x364650);
    private final List<Node> visible = new ArrayList<>();
    private List<Node> roots = List.of();
    private final FieldsModel model = new FieldsModel();
    private NcSearchQuery filter = new NcSearchQuery("");
    private int sortColumn = -1;
    private boolean descending;

    DictionaryFieldsTable(Consumer<Node> load) {
        setModel(model);
        setAutoResizeMode(AUTO_RESIZE_OFF);
        setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        getEmptyText().setText("字段显示在这里");
        int[] widths = {190, 130, 140, 100, 65, 65, 120, 160, 200};
        for (int i = 0; i < widths.length; i++) getColumnModel().getColumn(i).setPreferredWidth(JBUI.scale(widths[i]));
        getColumnModel().getColumn(0).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(javax.swing.JTable table, Object value,
                                                           boolean selected, boolean focused, int row, int column) {
                Node node = visible.get(row);
                String marker = node.loading ? "…  " : !node.canExpand() ? "    " : node.expanded ? "▾  " : "▸  ";
                super.getTableCellRendererComponent(table, marker + node.caption(), selected, focused, row, column);
                setBorder(JBUI.Borders.emptyLeft(8 + node.depth * 17));
                setToolTipText(node.canExpand() ? "展开或收起引用字段 · " + node.field.referenceTarget : node.caption());
                return this;
            }
        });
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent event) { prepareCopySelection(event); }
            @Override public void mouseReleased(MouseEvent event) { prepareCopySelection(event); }

            @Override
            public void mouseClicked(MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int column = columnAtPoint(event.getPoint());
                if (row >= 0 && column >= 0 && convertColumnIndexToModel(column) == 0
                        && event.getClickCount() == 1 && SwingUtilities.isLeftMouseButton(event)) {
                    toggle(visible.get(row), load);
                }
            }
        });
        getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "toggleReference");
        getActionMap().put("toggleReference", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (getSelectedRow() >= 0) toggle(visible.get(getSelectedRow()), load);
            }
        });
        TableCellRenderer header = getTableHeader().getDefaultRenderer();
        getTableHeader().setDefaultRenderer((table, value, selected, focused, row, column) -> {
            String label = Objects.toString(value, "");
            if (column >= 0 && convertColumnIndexToModel(column) == sortColumn) label += descending ? " ▼" : " ▲";
            return header.getTableCellRendererComponent(table, label, selected, focused, row, column);
        });
        getTableHeader().addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                int column = columnAtPoint(event.getPoint());
                if (column < 0 || !SwingUtilities.isLeftMouseButton(event)) return;
                int next = convertColumnIndexToModel(column);
                descending = next == sortColumn && !descending;
                sortColumn = next;
                refresh();
                getTableHeader().repaint();
            }
        });
    }

    private void prepareCopySelection(MouseEvent event) {
        if (!event.isPopupTrigger() && !SwingUtilities.isRightMouseButton(event)) return;
        int row = rowAtPoint(event.getPoint());
        if (row >= 0 && !isRowSelected(row)) setRowSelectionInterval(row, row);
    }

    @Override public JPopupMenu getComponentPopupMenu() {
        List<org.dom4j.Element> selected = new ArrayList<>();
        for (int row : getSelectedRows()) {
            org.dom4j.Element attribute = visible.get(row).field.bmfAttribute;
            if (attribute != null) selected.add(attribute);
        }
        if (selected.isEmpty()) return super.getComponentPopupMenu();
        // 复制原始元数据，保留引用 ID；画板粘贴时负责生成新的字段 UUID。
        // Copy raw metadata and reference IDs. The canvas assigns new UUIDs when pasting.
        JPopupMenu popup = new JPopupMenu();
        JMenuItem copy = new JMenuItem("复制字段（" + selected.size() + "）");
        copy.addActionListener(event -> BmfFieldClipboard.copy(selected));
        popup.add(copy);
        return popup;
    }

    @Override
    public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
        Component cell = super.prepareRenderer(renderer, row, column);
        if (!isCellSelected(row, column)) {
            boolean odd = row % 2 != 0;
            cell.setBackground(visible.get(row).depth > 0 ? (odd ? CHILD_STRIPE : CHILD_BASE)
                    : (odd ? ROOT_STRIPE : getBackground()));
        }
        return cell;
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int row = rowAtPoint(event.getPoint());
        int column = columnAtPoint(event.getPoint());
        if (row >= 0 && column >= 0 && convertColumnIndexToModel(column) == DictionaryBackend.FieldRow.DESCRIPTION) {
            String description = Objects.toString(getValueAt(row, column), "");
            if (!description.isBlank()) return "<html><div width='420'>"
                    + com.intellij.openapi.util.text.StringUtil.escapeXmlEntities(description) + "</div></html>";
        }
        return super.getToolTipText(event);
    }

    void setFields(DictionaryBackend.ObjectRow owner, List<DictionaryBackend.FieldRow> fields) {
        roots = fields.stream().map(field -> new Node(field, owner, null)).collect(java.util.stream.Collectors.toList());
        refresh();
    }

    void setFilter(String text) {
        filter = new NcSearchQuery(text);
        refresh();
    }

    List<DictionaryBackend.FieldRow> visibleRootFields() {
        List<DictionaryBackend.FieldRow> fields = new ArrayList<>();
        for (Node node : visible) {
            if (node.parent == null && matches(node)) fields.add(node.field);
        }
        return fields;
    }

    void finishLoading(Node node, DictionaryBackend.ObjectRow target, List<DictionaryBackend.FieldRow> fields) {
        node.loading = false;
        if (fields != null) {
            node.children = fields.stream().map(field -> new Node(field, target, node))
                    .collect(java.util.stream.Collectors.toList());
            node.expanded = !node.children.isEmpty();
        }
        refresh();
    }

    private void toggle(Node node, Consumer<Node> load) {
        if (!node.canExpand() || node.loading) return;
        if (node.children == null) {
            node.loading = true;
            refresh();
            load.accept(node);
        } else {
            node.expanded = !node.expanded;
            refresh();
        }
    }

    private void refresh() {
        int row = getSelectedRow();
        Node selected = row >= 0 && row < visible.size() ? visible.get(row) : null;
        visible.clear();
        appendVisible(roots, false);
        model.fireTableDataChanged();
        int index = visible.indexOf(selected);
        if (index >= 0) setRowSelectionInterval(index, index);
    }

    private void appendVisible(List<Node> nodes, boolean matchedParent) {
        List<Node> sorted = nodes;
        if (sortColumn >= 0 || !filter.isEmpty()) {
            sorted = new ArrayList<>(nodes);
            Comparator<Node> order = Comparator.comparingInt((Node node) -> filter.score(node.field.values)).reversed();
            if (sortColumn >= 0) {
                Comparator<Node> byColumn = Comparator.comparing(
                        node -> Objects.toString(node.field.values[sortColumn], ""), String.CASE_INSENSITIVE_ORDER);
                order = order.thenComparing(descending ? byColumn.reversed() : byColumn);
            }
            sorted.sort(order);
        }
        for (Node node : sorted) {
            boolean matched = matchedParent || matches(node);
            if (!matched && !matchesDescendant(node)) continue;
            visible.add(node);
            if (node.expanded) appendVisible(node.children, matched);
        }
    }

    private boolean matches(Node node) {
        return filter.score(node.field.values) >= 0;
    }

    private boolean matchesDescendant(Node node) {
        return node.expanded && node.children.stream().anyMatch(child -> matches(child) || matchesDescendant(child));
    }

    private final class FieldsModel extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return visible.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            return visible.get(row).field.values[column];
        }
    }

    static final class Node {
        final DictionaryBackend.FieldRow field;
        final DictionaryBackend.ObjectRow owner;
        final Node parent;
        final int depth;
        private List<Node> children;
        private boolean expanded;
        private boolean loading;

        Node(DictionaryBackend.FieldRow field, DictionaryBackend.ObjectRow owner, Node parent) {
            this.field = field;
            this.owner = owner;
            this.parent = parent;
            depth = parent == null ? 0 : parent.depth + 1;
        }

        boolean canExpand() {
            return field.referenceTarget != null && !field.referenceTarget.isBlank()
                    && !ancestorContains(field.referenceTarget) && (children == null || !children.isEmpty());
        }

        boolean ancestorContains(String target) {
            // 只截断当前分支中的循环，同一实体仍可由不同字段各自展开。
            // Stop cycles on this branch while allowing the same entity under different fields.
            for (Node node = this; node != null; node = node.parent) {
                if (target.equals(node.owner.id)) return true;
            }
            return false;
        }

        private String caption() {
            return field.name == null || field.name.isBlank() ? Objects.toString(field.values[1], "") : field.name;
        }
    }
}
