package org.tangsu.mstsc.ui;

import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.air.nc5dev.ui.compoment.TableColumnWidths;
import lombok.Getter;
import lombok.Setter;

import javax.swing.BorderFactory;
import javax.swing.JTable;
import javax.swing.border.BevelBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import java.awt.Color;
import java.awt.Component;
import java.awt.event.MouseEvent;
import java.util.Enumeration;

@Getter
@Setter
public class BaseSimpleListTable extends AutoFitJBTable {
    public BaseSimpleListTable() {
        super();
    }

    public BaseSimpleListTable(TableModel tableModel) {
        super(tableModel);
    }

    @Override
    public boolean isCellEditable(int row, int column) {
        return false;
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int row = rowAtPoint(event.getPoint());
        int column = columnAtPoint(event.getPoint());

        String txt = "";

        if (row > -1 && column > -1) {
            txt = StringUtil.getSafeString(getValueAt(row, column));
        }

        return txt;
    }

    /**
     * 列宽统一交给 TableColumnWidths 计算；旧实现遗留 resizingColumn 会彻底阻塞自适应。
     */
    public void fitTableColumns() {
        TableColumnWidths.install(this);
        TableColumnWidths.fitNow(this);
    }

    public static class MyDefaultTableCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            Color backgroundColor = null;
            if (row % 2 == 0) { // 偶数
                backgroundColor = new Color(245, 245, 245);//偶数行的背影色
            } else {
                backgroundColor = Color.white;
            }
            setBackground(backgroundColor);
            Color fontColor = new Color(51, 51, 51);
            setForeground(fontColor);
            Component cm = super.getTableCellRendererComponent(table, value, isSelected,
                    hasFocus, row, column);

            setBorder(BorderFactory.createBevelBorder(BevelBorder.RAISED));

            return cm;
        }
    }
}
