package com.air.nc5dev.ui.adddeffiled;

import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.vo.meta.PropertyDTO;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBUI;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import nc.vo.pub.VOStatus;

import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import java.awt.Color;
import java.awt.Component;
import java.awt.event.MouseEvent;

@Getter
@Setter
public class ProperteListTable extends AutoFitJBTable {
    MyDefaultTableCellRenderer myDefaultTableCellRenderer;
    AddDefField2BmfDialog addDefField2BmfDialog;

    public ProperteListTable(TableModel tableModel, AddDefField2BmfDialog addDefField2BmfDialog) {
        super(tableModel);
        this.addDefField2BmfDialog = addDefField2BmfDialog;
        this.myDefaultTableCellRenderer = new MyDefaultTableCellRenderer(addDefField2BmfDialog);
    }

    @Override
    public boolean isCellEditable(int row, int column) {
        PropertyDTO field = addDefField2BmfDialog.getRow(row);
        int index = convertColumnIndexToModel(column);
        return field != null && field.getState() != VOStatus.DELETED
                && index > 0;
    }

    @Override
    // 将可见行映射回实体字段，引用列展示该字段的完整来源。
    // Map the visible row back to its entity field and show the full source list for reference cells.
    public String getToolTipText(MouseEvent event) {
        int row = rowAtPoint(event.getPoint());
        int column = columnAtPoint(event.getPoint());

        String txt = "";

        if (row > -1 && column > -1) {
            int modelColumn = convertColumnIndexToModel(column);
            String id = AddDefField2BmfDialog.referenceId(addDefField2BmfDialog.getRow(row));
            if (id != null && (modelColumn == 4 || modelColumn == 7)) {
                return addDefField2BmfDialog.referenceTooltip(id);
            }
            txt = StringUtil.getSafeString(getValueAt(row, column));
        }

        return txt;
    }

    public void fitTableColumns() {
        JTableHeader header = getTableHeader();
        setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        for (int i = 0; i < getColumnCount(); i++) {
            TableColumn column = getColumnModel().getColumn(i);
            int width = header.getDefaultRenderer()
                    .getTableCellRendererComponent(this, column.getHeaderValue(), false, false, -1, i)
                    .getPreferredSize().width + JBUI.scale(16);
            column.setPreferredWidth(Math.max(width, JBUI.scale(i == 1 || i == 2 || i == 5 ? 130 : 80)));
        }
    }

    @Override
    public TableCellRenderer getCellRenderer(int row, int column) {
        return myDefaultTableCellRenderer;
    }

    @AllArgsConstructor
    public static class MyDefaultTableCellRenderer extends DefaultTableCellRenderer {
        AddDefField2BmfDialog addDefField2BmfDialog;

        @Override
        public Component getTableCellRendererComponent(JTable table
                , Object value
                , boolean isSelected
                , boolean hasFocus
                , int row
                , int column) {
            PropertyDTO field = addDefField2BmfDialog.getRow(row);
            if (table.convertColumnIndexToModel(column) == 4) {
                String id = AddDefField2BmfDialog.referenceId(field);
                value = addDefField2BmfDialog.preferredReferenceName(id, StringUtil.getSafeString(value));
            }
            setBackground(null);
            Component component = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (!isSelected && field != null && field.getState() != VOStatus.UNCHANGED) {
                component.setBackground(field.getState() == VOStatus.DELETED
                        ? new JBColor(new Color(255, 229, 229), new Color(89, 53, 53))
                        : new JBColor(new Color(222, 242, 227), new Color(49, 78, 59)));
            }
            return component;
        }
    }


}
