package com.air.nc5dev.acion;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.LocalNcProcessDialog;
import com.intellij.openapi.actionSystem.AnActionEvent;

public class ShowLocalNCProcessAction extends AbstractIdeaAction {
    @Override
    protected void doHandler(AnActionEvent e) {
        if (e.getProject() != null) new LocalNcProcessDialog(e.getProject()).show();
    }
}
