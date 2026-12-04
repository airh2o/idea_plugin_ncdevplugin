package com.air.nc5dev.acion.meta;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.exportbmf.ExportbmfDialog;
import com.intellij.openapi.actionSystem.AnActionEvent;

/**
 *
 */
public class TakeBmfFromDatabaseAction extends AbstractIdeaAction {

    @Override
    protected void doHandler(AnActionEvent e) {
        // 右键选中了文件/文件夹时，导出目录选择框默认落在它所在的文件夹。
        // Preselect the folder chosen in the Project tree as the default export directory.
        ExportbmfDialog dialog = new ExportbmfDialog(e.getProject(), getInvokedDirectory(e));
        dialog.setModal(false);
        dialog.show();
    }

}
