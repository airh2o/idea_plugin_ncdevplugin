package com.air.nc5dev.ui.compoment;

import com.intellij.util.ui.JBUI;

import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.TableColumnModelEvent;
import javax.swing.event.TableColumnModelListener;
import javax.swing.event.TableModelListener;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableModel;
import java.awt.Component;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.HashMap;
import java.util.Map;

/**
 * 根据表头和有限的样本行计算列宽。 Size columns from their headers and a bounded set of sample rows.
 */
public final class TableColumnWidths {
    private static final int SAMPLE_ROWS = 56;

    private TableColumnWidths() {
    }

    public static void install(JTable table) {
        if (table == null) return;
        if (table.getClientProperty(TableColumnWidths.class) == null) {
            table.putClientProperty(TableColumnWidths.class, new Sizing(table));
        }
    }

    /**
     * 立即按当前数据重算列宽。供弹框显示后主动触发一次，避免只在
     * 数据变更时才适配。Fit immediately after a dialog becomes visible.
     */
    public static void fitNow(JTable table) {
        if (table == null) return;
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> fitNow(table));
            return;
        }
        install(table);
        Sizing sizing = (Sizing) table.getClientProperty(TableColumnWidths.class);
        // 未显示时表头/视口尺寸尚不可用，交给 HierarchyListener 在显示后重算。
        // Wait for the hierarchy listener while the table is not showing yet.
        if (sizing != null && table.isShowing()) sizing.fit();
    }

    private static final class Sizing implements TableColumnModelListener {
        private final JTable table;
        private final TableModelListener dataChanged = event -> schedule();
        private final Map<String, Integer> manualWidths = new HashMap<>();
        private boolean pending;
        private JViewport viewport;
        private final ComponentAdapter viewportListener = new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                updateResizeMode();
            }
        };

        Sizing(JTable table) {
            this.table = table;
            table.getModel().addTableModelListener(dataChanged);
            table.getColumnModel().addColumnModelListener(this);
            table.addPropertyChangeListener("model", event -> {
                if (event.getOldValue() instanceof TableModel)
                    ((TableModel) event.getOldValue()).removeTableModelListener(dataChanged);
                table.getModel().addTableModelListener(dataChanged);
                schedule();
            });
            table.addPropertyChangeListener("columnModel", event -> {
                if (event.getOldValue() instanceof TableColumnModel) {
                    ((TableColumnModel) event.getOldValue()).removeColumnModelListener(this);
                }
                table.getColumnModel().addColumnModelListener(this);
                schedule();
            });
            table.addPropertyChangeListener("rowSorter", event -> {
                if (table.getRowSorter() != null) table.getRowSorter().addRowSorterListener(ignored -> schedule());
                schedule();
            });
            table.addPropertyChangeListener("font", event -> schedule());
            table.addHierarchyListener(event -> {
                JViewport parent = table.getParent() instanceof JViewport ? (JViewport) table.getParent() : null;
                if (parent != viewport) {
                    if (viewport != null) viewport.removeComponentListener(viewportListener);
                    viewport = parent;
                    if (viewport != null) viewport.addComponentListener(viewportListener);
                }
                schedule();
            });
            table.addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent event) {
                    updateResizeMode();
                }
            });
            schedule();
        }

        private void schedule() {
            if (!SwingUtilities.isEventDispatchThread()) {
                SwingUtilities.invokeLater(this::schedule);
                return;
            }
            if (pending || !table.isShowing()) return;
            // 合并同一轮的数据和结构事件；关闭窗口后没有定时器需要清理。
            // Coalesce data and structure events without leaving a timer behind when the window closes.
            pending = true;
            SwingUtilities.invokeLater(() -> {
                pending = false;
                if (table.isShowing()) fit();
            });
        }

        private void fit() {
            if (table.getTableHeader() == null || table.getTableHeader().getResizingColumn() != null) return;
            int rows = table.getRowCount();
            int samples = Math.min(rows, SAMPLE_ROWS);
            for (int col = 0; col < table.getColumnCount(); col++) {
                TableColumn column = table.getColumnModel().getColumn(col);
                if (column.getMaxWidth() <= column.getMinWidth() || !column.getResizable()) continue;
                Integer manual = manualWidths.get(key(column));
                if (manual != null) {
                    if (column.getPreferredWidth() != manual) column.setPreferredWidth(manual);
                    continue;
                }
                TableCellRenderer header = column.getHeaderRenderer();
                if (header == null) header = table.getTableHeader().getDefaultRenderer();
                int width = header == null ? JBUI.scale(56) : header.getTableCellRendererComponent(
                        table, column.getHeaderValue(), false, false, -1, col).getPreferredSize().width + JBUI.scale(16);
                int max = Math.min(column.getMaxWidth(), JBUI.scale(480));
                for (int i = 0; i < samples && width < max; i++) {
                    int row = samples <= 1 ? 0 : (int) ((long) i * (rows - 1) / (samples - 1));
                    Component rendered = table.prepareRenderer(table.getCellRenderer(row, col), row, col);
                    width = Math.max(width, rendered.getPreferredSize().width + JBUI.scale(16));
                }
                // 空表保留控件原有空间，数据就绪后再适配。 Keep the original widths until there are rows to measure.
                if (rows == 0) width = Math.max(width, column.getPreferredWidth());
                int preferred = Math.max(column.getMinWidth(), Math.min(width, max));
                if (column.getPreferredWidth() != preferred) column.setPreferredWidth(preferred);
            }
            updateResizeMode();
            table.revalidate();
        }

        private void updateResizeMode() {
            if (!(table.getParent() instanceof JViewport)
                    || table.getTableHeader() == null || table.getTableHeader().getResizingColumn() != null) return;
            int viewport = ((JViewport) table.getParent()).getExtentSize().width;
            if (viewport <= 0) return;
            int preferred = 0;
            for (int index = 0; index < table.getColumnCount(); index++) {
                preferred += table.getColumnModel().getColumn(index).getPreferredWidth();
            }
            int mode = preferred > viewport ? JTable.AUTO_RESIZE_OFF : JTable.AUTO_RESIZE_LAST_COLUMN;
            if (table.getAutoResizeMode() != mode) table.setAutoResizeMode(mode);
        }

        private static String key(TableColumn column) {
            return column.getModelIndex() + "/" + column.getIdentifier();
        }

        @Override
        public void columnAdded(TableColumnModelEvent event) {
            schedule();
        }

        @Override
        public void columnRemoved(TableColumnModelEvent event) {
            schedule();
        }

        @Override
        public void columnMoved(TableColumnModelEvent event) {
        }

        @Override
        public void columnSelectionChanged(ListSelectionEvent event) {
        }

        @Override
        public void columnMarginChanged(ChangeEvent event) {
            if (table.getTableHeader() == null) return;
            TableColumn resized = table.getTableHeader().getResizingColumn();
            // 保留用户拖动后的宽度，刷新结果时不会覆盖。 Keep widths dragged by the user across model refreshes.
            if (resized != null) {
                manualWidths.put(key(resized), resized.getWidth());
                schedule();
            }
        }
    }
}
