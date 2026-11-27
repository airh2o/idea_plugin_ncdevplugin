package com.air.nc5dev.ui.logtail;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import org.jetbrains.annotations.NotNull;

/**
 * 把实时日志追踪面板注册为「NC 开发常用工具窗口」的一个 tab。
 */
public class LogTailWindowFactory implements ToolWindowFactory {
    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        LogTailPanel panel = new LogTailPanel(project);
        Content content = ContentFactory.SERVICE.getInstance()
                .createContent(panel, "实时日志追踪", true);
        toolWindow.getContentManager().addContent(content);
    }
}
