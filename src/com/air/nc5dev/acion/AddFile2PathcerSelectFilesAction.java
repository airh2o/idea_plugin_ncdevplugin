package com.air.nc5dev.acion;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.PatcherDialog;
import com.air.nc5dev.ui.patcherselectfile.PathcerSelectFilesDialog;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.vo.PatcherSelectFileVO;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AddFile2PathcerSelectFilesAction extends AbstractIdeaAction {
    @Override
    // 一次提交整个项目树选区，便于准确反馈新增和已存在的条目。
    // Save the project selection as one batch so the notification can report added and existing entries accurately.
    protected void doHandler(AnActionEvent event) {
        Project project = event.getProject();
        List<VirtualFile> selected = getSelectedFile(event);
        Set<String> existing = PatcherDialog.getForceAddSelectPaths(project);
        List<PatcherSelectFileVO> entries = new ArrayList<>();
        for (VirtualFile file : selected) {
            if (!existing.contains(PatcherDialog.patchSelectionKey(file.getPath()))) {
                entries.add(PatcherSelectFileVO.builder().file(file).path(file.getPath()).build());
            }
        }
        if (!entries.isEmpty()) {
            String memo = StringUtil.get(Messages.showInputDialog(project, "备注可留空，应用于本次加入的 " + entries.size()
                    + " 项", "加入指定补丁清单", null));
            entries.forEach(entry -> entry.setMemo(memo));
        }
        if (selected.isEmpty()) return;

        int added = PatcherDialog.addForceAddSelectFiles(project, entries);
        Notification notification = new Notification("com.air.nc5dev.tool.plugin.nc5devtool", "指定补丁清单",
                "已加入 " + added + " 项，已在清单中的 " + (selected.size() - added) + " 项已跳过", NotificationType.INFORMATION);
        notification.addAction(NotificationAction.createSimple("查看清单", () -> {
            if (project == null || project.isDisposed()) return;
            PathcerSelectFilesDialog dialog = new PathcerSelectFilesDialog(project);
            dialog.setModal(false);
            dialog.show();
        }));
        notification.notify(project);
    }

    public List<VirtualFile> getSelectedFile(AnActionEvent event) {
        Project project = event.getProject();
        if (project == null) return Collections.emptyList();
        // 优先用右键所在位置的选区。 Prefer the selection from the action's context over open editor tabs.
        VirtualFile[] contextFiles = event.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        if (contextFiles == null || contextFiles.length == 0) {
            VirtualFile contextFile = event.getData(CommonDataKeys.VIRTUAL_FILE);
            if (contextFile == null) {
                Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
                if (editor != null) contextFile = FileDocumentManager.getInstance().getFile(editor.getDocument());
            }
            contextFiles = contextFile == null ? FileEditorManager.getInstance(project).getSelectedFiles()
                    : new VirtualFile[]{contextFile};
        }
        Map<String, VirtualFile> files = new LinkedHashMap<>();
        for (VirtualFile file : contextFiles) {
            if (file != null && file.isValid() && file.isInLocalFileSystem()) {
                files.putIfAbsent(PatcherDialog.patchSelectionKey(file.getPath()), file);
            }
        }
        return new ArrayList<>(files.values());
    }

    protected boolean requiresExistingSelection() {
        return false;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        super.update(event);
        List<VirtualFile> selected = getSelectedFile(event);
        Set<String> existing = PatcherDialog.getForceAddSelectPaths(event.getProject());
        event.getPresentation().setEnabled(selected.stream().anyMatch(file ->
                existing.contains(PatcherDialog.patchSelectionKey(file.getPath())) == requiresExistingSelection()));
    }
}
