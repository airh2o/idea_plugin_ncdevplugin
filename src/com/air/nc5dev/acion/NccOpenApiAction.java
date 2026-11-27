package com.air.nc5dev.acion;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.testopenapi.NccOpenApiDialog;
import com.intellij.openapi.actionSystem.AnActionEvent;

// 独立的 NCC 调试入口，按当前工程管理连接配置。
// Open a dedicated NCC debugger with connection profiles scoped to the current project.
public final class NccOpenApiAction extends AbstractIdeaAction {
    @Override
    protected void doHandler(AnActionEvent event) {
        if (event.getProject() != null) new NccOpenApiDialog(event.getProject()).show();
    }
}
