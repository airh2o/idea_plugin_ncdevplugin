package com.air.nc5dev.ui.datadictionary;

import com.air.nc5dev.ui.ToolWindowFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;

public class NCDataDictionaryWindowFactory extends ToolWindowFactory {
    @Override
    public void createToolWindowContent(Project project, ToolWindow toolWindow) {
        NCDataDictionaryDialog view = new NCDataDictionaryDialog(project);
        ContentFactory contentFactory = ContentFactory.SERVICE.getInstance();
        // 将完整的查询与连接区装入工具窗，保持与对话框相同的操作入口。
        // Embed the complete lookup and connection panel so the tool window exposes the same workflow as the dialog.
        Content content = contentFactory.createContent(view.createCenterPanel(), "NC数据字典", true);
        toolWindow.getContentManager().addContent(content);
    }
}
