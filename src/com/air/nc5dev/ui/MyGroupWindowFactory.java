package com.air.nc5dev.ui;

import com.air.nc5dev.ui.actionurlsearch.NCCActionURLSearchWindowFactory;
import com.air.nc5dev.ui.logtail.LogTailWindowFactory;
import com.air.nc5dev.ui.nccjsondecode.NCCJsonDecodeWindowFactory;
import com.air.nc5dev.ui.searchdatabasefull.SearchFullDataBaseWindowFactory;
import com.air.nc5dev.util.idea.ProjectUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;

public class MyGroupWindowFactory extends ToolWindowFactory {
    @Override
    public void createToolWindowContent(Project project, ToolWindow toolWindow) {
        ProjectUtil.setProject(project);

        // 实时日志追踪放到该工具窗口所有 tab 的最前面（tab 顺序由添加顺序决定）。
        new LogTailWindowFactory().createToolWindowContent(project, toolWindow);

        new MstscManggerWindowFactory().createToolWindowContent(project, toolWindow);

        new SearchFullDataBaseWindowFactory().createToolWindowContent(project, toolWindow);

        new NCCActionURLSearchWindowFactory().createToolWindowContent(project, toolWindow);

        new NCCJsonDecodeWindowFactory().createToolWindowContent(project, toolWindow);

        new ToolWindowFactory().createToolWindowContent(project, toolWindow);

        // new NCDataDictionaryWindowFactory().createToolWindowContent(project, toolWindow);
    }
}