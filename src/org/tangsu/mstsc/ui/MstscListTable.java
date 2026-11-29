package org.tangsu.mstsc.ui;

import com.air.nc5dev.util.StringUtil;
import com.intellij.lang.java.JavaDocumentationProvider;
import com.intellij.psi.impl.compiled.ClsClassImpl;
import com.intellij.psi.impl.java.stubs.JavaStubElementTypes;
import com.intellij.psi.impl.java.stubs.impl.PsiClassStubImpl;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.air.nc5dev.ui.compoment.TableColumnWidths;

import javax.swing.*;
import javax.swing.border.BevelBorder;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.Enumeration;

public class MstscListTable extends AutoFitJBTable {
    public MstscListTable(TableModel tableModel) {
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
