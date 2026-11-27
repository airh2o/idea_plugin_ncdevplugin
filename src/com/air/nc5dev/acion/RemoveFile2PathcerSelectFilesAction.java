package com.air.nc5dev.acion;

import com.air.nc5dev.ui.PatcherDialog;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.vfs.VirtualFile;

import java.util.stream.Collectors;

public class RemoveFile2PathcerSelectFilesAction extends AddFile2PathcerSelectFilesAction {
    @Override
    // 批量按路径移出条目，即使备注或优先级变过也能找到原记录。
    // Remove the selection by path so changes to notes or priorities do not prevent matching the stored entry.
    protected void doHandler(AnActionEvent event) {
        PatcherDialog.removeForceAddSelectPaths(event.getProject(), getSelectedFile(event).stream()
                .map(VirtualFile::getPath).collect(Collectors.toList()));
    }

    @Override
    public boolean showConform() {
        return true;
    }

    @Override
    protected boolean requiresExistingSelection() {
        return true;
    }
}
