package com.air.nc5dev.acion.meta;

import com.air.nc5dev.editor.bmf.BmfFileEditorProvider;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

public final class OpenBmfDesignerAction extends DumbAwareAction {
    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setEnabledAndVisible(event.getProject() != null
                && BmfFileEditorProvider.isBmf(event.getData(CommonDataKeys.VIRTUAL_FILE)));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        Project project = event.getProject();
        VirtualFile file = event.getData(CommonDataKeys.VIRTUAL_FILE);
        if (project == null || !BmfFileEditorProvider.isBmf(file)) return;
        FileEditorManager editors = FileEditorManager.getInstance(project);
        // 显式选择画板，避免 IDEA 恢复上次使用的 XML 页签时仍停留在源码编辑器。
        // Select the designer explicitly even when the IDE restores a previously selected XML editor.
        editors.openFile(file, true);
        editors.setSelectedEditor(file, BmfFileEditorProvider.EDITOR_TYPE_ID);
    }
}
