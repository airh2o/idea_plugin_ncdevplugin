package com.air.nc5dev.editor.bmf;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.ui.components.JBTextField;

import javax.swing.AbstractCellEditor;
import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.event.CellEditorListener;
import javax.swing.event.ChangeEvent;
import javax.swing.plaf.basic.ComboPopup;
import javax.swing.table.TableCellEditor;
import java.awt.AWTError;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 只在编辑时创建下拉框，Swing 主题异常时保留原值或允许手工输入。
 * Create dropdowns only on edit and preserve the value or allow manual input if the look and feel fails.
 */
final class BmfLazyCellEditor extends AbstractCellEditor implements TableCellEditor, CellEditorListener {
    private static final Logger LOG = Logger.getInstance(BmfLazyCellEditor.class);
    private final Supplier<TableCellEditor> create;
    private final boolean allowText;
    private final Consumer<String> unavailable;
    private TableCellEditor delegate;

    BmfLazyCellEditor(Supplier<TableCellEditor> create, boolean allowText, Consumer<String> unavailable) {
        this.create = create;
        this.allowText = allowText;
        this.unavailable = unavailable;
    }

    @Override
    public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row, int column) {
        try {
            if (delegate == null) setDelegate(create.get());
            Component component = delegate.getTableCellEditorComponent(table, value, selected, row, column);
            checkDropdownUi(component);
            return component;
        } catch (ProcessCanceledException canceled) {
            throw canceled;
        } catch (RuntimeException | AWTError | LinkageError error) {
            return fallback(table, value, selected, row, column, error);
        } catch (Error error) {
            if (error.getClass() != Error.class || error.getMessage() == null
                    || !error.getMessage().startsWith("no ComponentUI class for")) throw error;
            return fallback(table, value, selected, row, column, error);
        }
    }

    private static void checkDropdownUi(Component component) {
        // Swing 有时只记录 UI 初始化错误并返回空委托，等展开弹窗才会再次失败。
        // Swing can log initialization errors and return null delegates, leaving a broken popup behind.
        if (component instanceof JComboBox<?>) {
            JComboBox<?> combo = (JComboBox<?>) component;
            if (combo.getUI() == null) throw new IllegalStateException("BMF dropdown has no ComboBoxUI");
            // 无界面测试不会实际打开弹窗。 Headless tests do not open a popup.
            if (GraphicsEnvironment.isHeadless()) return;
            var popup = combo.getUI().getAccessibleChild(combo, 0);
            if (popup instanceof ComboPopup) {
                JList<?> list = ((ComboPopup) popup).getList();
                JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, list);
                if (list.getUI() == null || (scroll != null && (scroll.getVerticalScrollBar().getUI() == null
                        || scroll.getHorizontalScrollBar().getUI() == null))) {
                    throw new IllegalStateException("BMF dropdown popup has no ListUI or ScrollBarUI");
                }
            }
        } else if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) checkDropdownUi(child);
        }
    }

    private Component fallback(JTable table, Object value, boolean selected, int row, int column, Throwable error) {
        LOG.warn("Unable to initialize BMF cell dropdown", error);
        unavailable.accept(allowText ? "下拉框不可用 · 可手动输入参照名称" : "此下拉框不可用 · 已保留原值");
        JBTextField field = new JBTextField();
        field.setEditable(allowText);
        setDelegate(new DefaultCellEditor(field) {
            @Override
            public Object getCellEditorValue() {
                return allowText ? super.getCellEditorValue() : null;
            }
        });
        return delegate.getTableCellEditorComponent(table, value, selected, row, column);
    }

    private void setDelegate(TableCellEditor editor) {
        if (delegate != null) delegate.removeCellEditorListener(this);
        delegate = editor;
        delegate.addCellEditorListener(this);
    }

    @Override
    public Object getCellEditorValue() {
        return delegate.getCellEditorValue();
    }

    @Override
    public boolean stopCellEditing() {
        return delegate.stopCellEditing();
    }

    @Override
    public void cancelCellEditing() {
        delegate.cancelCellEditing();
    }

    @Override
    public void editingStopped(ChangeEvent event) {
        fireEditingStopped();
    }

    @Override
    public void editingCanceled(ChangeEvent event) {
        fireEditingCanceled();
    }
}
