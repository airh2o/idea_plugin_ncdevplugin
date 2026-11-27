package com.air.nc5dev.ui.patcherselectfile;

import com.air.nc5dev.ui.SearchTableFieldDialog;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

public class PatcherSelectFilesTableMouseListenerImpl extends MouseAdapter {
    private final PathcerSelectFilesDialog dialog;

    public PatcherSelectFilesTableMouseListenerImpl(PathcerSelectFilesDialog dialog) {
        this.dialog = dialog;
    }

    @Override
    public void mouseClicked(MouseEvent event) {
        if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2) dialog.openSelected();
    }

    @Override
    public void mousePressed(MouseEvent event) {
        showPopup(event);
    }

    @Override
    public void mouseReleased(MouseEvent event) {
        showPopup(event);
    }

    // 右键未选中的行时先定位该行，已建立的多选仍可用于批量操作。
    // Select a right-clicked row if needed and keep an existing multi-selection available for batch actions.
    private void showPopup(MouseEvent event) {
        if (!event.isPopupTrigger()) return;
        int row = dialog.getTable().rowAtPoint(event.getPoint());
        if (row >= 0 && !dialog.getTable().isRowSelected(row)) dialog.getTable().setRowSelectionInterval(row, row);
        boolean selected = dialog.getTable().getSelectedRowCount() > 0;
        JPopupMenu menu = new JPopupMenu();
        add(menu, "打开 / 定位", selected, dialog::openSelected);
        add(menu, "复制源路径", selected, dialog::copyPaths);
        add(menu, "编辑备注", selected, dialog::editMemo);
        add(menu, "设置优先级", selected, dialog::setPriority);
        add(menu, "根据备注排序", true, dialog::sortByMemo);
        add(menu, "查找", true, () -> new SearchTableFieldDialog(dialog.getProject(), dialog.getTable()).show());
        menu.addSeparator();
        add(menu, "删除选中行", selected, dialog::removeSelected);
        add(menu, "清空所有", true, dialog::clear);
        menu.show(event.getComponent(), event.getX(), event.getY());
    }

    private static void add(JPopupMenu menu, String title, boolean enabled, Runnable command) {
        JMenuItem item = new JMenuItem(title);
        item.setEnabled(enabled);
        item.addActionListener(event -> command.run());
        menu.add(item);
    }
}
