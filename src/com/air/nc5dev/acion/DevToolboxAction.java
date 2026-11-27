package com.air.nc5dev.acion;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.toolbox.DevToolboxDialog;
import com.intellij.openapi.actionSystem.AnActionEvent;

/**
 * 打开 NC 开发者工具箱。
 */
public class DevToolboxAction extends AbstractIdeaAction {
    @Override
    protected void doHandler(AnActionEvent e) {
        DevToolboxDialog dialog = DevToolboxDialog.me;
        if (dialog == null || dialog.isDisposed()) {
            dialog = new DevToolboxDialog(e.getProject());
        }
        dialog.show();
    }
}
