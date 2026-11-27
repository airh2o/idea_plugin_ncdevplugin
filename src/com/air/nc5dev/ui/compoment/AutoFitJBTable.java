package com.air.nc5dev.ui.compoment;

import com.intellij.ui.table.JBTable;

import javax.swing.table.TableModel;

/**
 * 插件表格默认启用列宽适配。 Enable automatic column sizing for plugin tables.
 */
public class AutoFitJBTable extends JBTable {
    public AutoFitJBTable() {
        super();
        TableColumnWidths.install(this);
    }

    public AutoFitJBTable(TableModel model) {
        super(model);
        TableColumnWidths.install(this);
    }
}
