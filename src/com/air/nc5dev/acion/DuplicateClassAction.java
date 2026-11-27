package com.air.nc5dev.acion;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.dupclass.DuplicateClassDialog;
import com.intellij.openapi.actionSystem.AnActionEvent;

/**
 * 打开「重复类 / 类冲突检测」弹窗。
 */
public class DuplicateClassAction extends AbstractIdeaAction {
    @Override
    protected void doHandler(AnActionEvent e) {
        DuplicateClassDialog dialog = DuplicateClassDialog.me;
        if (dialog == null || dialog.isDisposed()) {
            dialog = new DuplicateClassDialog(e.getProject());
        }
        dialog.show();
    }
}
