package com.air.nc5dev.ui;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

public class NC5HomeConfigDialogUI extends DialogWrapper {
    private NC5HomeConfigDiaLogPanel centerPanel;
    private final Project project;

    public NC5HomeConfigDialogUI(@Nullable Project project) {
        super(project);
        this.project = project;
        setTitle("配置 NC HOME");
        init();
    }

    @Override
    // 将销毁入口公开给外部配置 Action，由 DialogWrapper 释放窗口资源。
    // Expose disposal to the configuration action and let DialogWrapper release the dialog resources.
    public void dispose() {
        super.dispose();
    }

    @Nullable
    @Override
    protected JComponent createCenterPanel() {
        centerPanel = new NC5HomeConfigDiaLogPanel(project);
        return centerPanel;
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return "NC5HomeConfigDialogUI";
    }

    public NC5HomeConfigDiaLogPanel getCenterPanel() {
        return centerPanel;
    }
}
