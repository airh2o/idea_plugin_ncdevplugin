package com.air.nc5dev.acion;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.logtail.LogTailDialog;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;

/**
 * 打开实时日志追踪：优先激活底部工具窗口的「实时日志追踪」tab，
 * 工具窗口不可用时回退到独立弹窗。
 */
public class LogTailAction extends AbstractIdeaAction {
    private static final String TOOL_WINDOW_ID = "NC 开发常用工具窗口";
    private static final String TAB_NAME = "实时日志追踪";

    @Override
    protected void doHandler(AnActionEvent e) {
        Project project = e.getProject();
        if (project != null) {
            try {
                ToolWindow toolWindow = ToolWindowManager.getInstance(project)
                        .getToolWindow(TOOL_WINDOW_ID);
                if (toolWindow != null) {
                    toolWindow.activate(null, true, true);
                    ContentManager manager = toolWindow.getContentManager();
                    for (Content content : manager.getContents()) {
                        if (TAB_NAME.equals(content.getDisplayName())) {
                            manager.setSelectedContent(content, true);
                            return;
                        }
                    }
                }
            } catch (Throwable ignored) {
                // 工具窗口 API 不可用时回退到弹窗
            }
        }
        LogTailDialog dialog = LogTailDialog.me;
        if (dialog == null || dialog.isDisposed()) {
            dialog = new LogTailDialog(project);
        }
        dialog.show();
    }
}
