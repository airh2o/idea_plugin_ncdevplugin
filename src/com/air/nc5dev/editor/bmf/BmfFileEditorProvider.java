package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.intellij.ide.actions.SaveAllAction;
import com.intellij.ide.actions.SaveDocumentAction;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.AnActionListener;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorLocation;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.fileEditor.FileEditorPolicy;
import com.intellij.openapi.fileEditor.FileEditorProvider;
import com.intellij.openapi.fileEditor.FileEditorState;
import com.intellij.openapi.fileEditor.impl.EditorTabTitleProvider;
import com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManagerListener;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import java.awt.BorderLayout;
import java.awt.GridBagLayout;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;

public final class BmfFileEditorProvider implements FileEditorProvider, DumbAware {
    public static final String EDITOR_TYPE_ID = "nc-bmf-metadata";
    private static final Key<Boolean> CLOSING_PROJECT = Key.create("nc.bmf.closing.project");

    // 画板在后台读取 BMF，不依赖 Java 索引；索引期间也可从双击或菜单进入。
    // BMF loading runs in the background without Java indexes, keeping both entry points available during indexing.
    public static boolean isBmf(VirtualFile file) {
        return file != null && file.isValid() && !file.isDirectory() && "bmf".equalsIgnoreCase(file.getExtension());
    }

    @Override
    public boolean accept(@NotNull Project project, @NotNull VirtualFile file) {
        return isBmf(file);
    }

    @NotNull
    @Override
    public FileEditor createEditor(@NotNull Project project, @NotNull VirtualFile file) {
        return new BmfFileEditor(project, file);
    }

    @NotNull
    @Override
    public String getEditorTypeId() {
        return EDITOR_TYPE_ID;
    }

    @NotNull
    @Override
    public FileEditorPolicy getPolicy() {
        return FileEditorPolicy.PLACE_BEFORE_DEFAULT_EDITOR;
    }

    public static final class ManualSave implements AnActionListener {
        @Override
        public void beforeActionPerformed(@NotNull AnAction action, @NotNull AnActionEvent event) {
            // 仅响应用户调用的 IDE 保存动作。切页、空闲保存和项目关闭都不写画板。
            // React to explicit IDE Save actions; editor switches, idle autosave, and project closing never write the canvas.
            if (!(action instanceof SaveAllAction) && !(action instanceof SaveDocumentAction)) return;
            Project project = event.getProject();
            if (project == null || project.isDisposed()) return;
            FileEditor editor = FileEditorManager.getInstance(project).getSelectedEditor();
            if (editor instanceof BmfFileEditor) ((BmfFileEditor) editor).save();
        }
    }

    public static final class UnsavedTabTitle implements EditorTabTitleProvider {
        @Override
        public String getEditorTabTitle(@NotNull Project project, @NotNull VirtualFile file) {
            if (!"bmf".equalsIgnoreCase(file.getExtension()) || project.isDisposed()) return null;
            return Arrays.stream(FileEditorManager.getInstance(project).getAllEditors(file))
                    .anyMatch(editor -> editor instanceof BmfFileEditor && ((BmfFileEditor) editor).modified)
                    ? file.getName() + " *" : null;
        }
    }

    public static final class UnsavedCloseGuard implements FileEditorManagerListener.Before, ProjectManagerListener {
        @Override
        public void beforeFileClosed(@NotNull FileEditorManager manager, @NotNull VirtualFile file) {
            if (!"bmf".equalsIgnoreCase(file.getExtension()) || !file.isValid()) return;
            FileEditor[] editors = manager.getAllEditors(file);
            for (FileEditor editor : editors) {
                if (!(editor instanceof BmfFileEditor) || !editor.isModified()) continue;
                Project project = ((BmfFileEditor) editor).project;
                if (!Boolean.TRUE.equals(project.getUserData(CLOSING_PROJECT))
                        && !confirmDiscard(project, file.getName())) {
                    // IDEA 2021.2 在移除标签前同步发布关闭事件，取消操作可保留原来的画板和草稿。
                    // IDEA 2021.2 publishes this event before removing the tab. Cancelling keeps the canvas and its draft in place.
                    throw new ProcessCanceledException();
                }
                return;
            }
        }

        @Override
        public boolean canCloseProject(@NotNull Project project) {
            String files = Arrays.stream(FileEditorManager.getInstance(project).getAllEditors())
                    .filter(editor -> editor instanceof BmfFileEditor && editor.isModified())
                    .map(editor -> ((BmfFileEditor) editor).file.getName()).distinct()
                    .collect(java.util.stream.Collectors.joining("、"));
            return files.isEmpty() || confirmDiscard(project, files);
        }

        @Override
        public void projectClosing(@NotNull Project project) {
            project.putUserData(CLOSING_PROJECT, true);
        }

        private static boolean confirmDiscard(Project project, String files) {
            return Messages.showDialog(project, files + " 有未保存的修改。可返回画板按 Ctrl+S 保存。",
                    "关闭未保存的 BMF", new String[]{"返回画板", "放弃修改并关闭"}, 0, Messages.getWarningIcon()) == 1;
        }
    }

    private static final class BmfFileEditor extends UserDataHolderBase implements FileEditor {
        private final Project project;
        private final VirtualFile file;
        private final JPanel component = new JPanel(new BorderLayout());
        private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
        private BmfCanvasDocument model;
        private BmfCanvasPanel canvas;
        private byte[] snapshot;
        private Set<String> loadedExternalTypes;
        private volatile boolean disposed;
        private volatile ProgressIndicator loading;
        private volatile boolean modified;

        BmfFileEditor(Project project, VirtualFile file) {
            this.project = project;
            this.file = file;
            load();
        }

        private void load() {
            // 独立画板先显示等待界面，后台读完 XML 后再创建节点和表格。
            // Show loading immediately and create the independent canvas only after parsing XML in the background.
            JPanel waiting = new JPanel(new GridBagLayout());
            JPanel message = new JPanel(new BorderLayout(0, JBUI.scale(8)));
            message.add(new JLabel("正在打开 BMF 元数据画板…"), BorderLayout.NORTH);
            JProgressBar progress = new JProgressBar();
            progress.setIndeterminate(true);
            message.add(progress, BorderLayout.CENTER);
            waiting.add(message);
            replace(waiting);
            new Task.Backgroundable(project, "读取 BMF 画板", true) {
                private BmfCanvasDocument loadedModel;
                private byte[] bytes;

                @Override
                public void run(@NotNull ProgressIndicator indicator) {
                    loading = indicator;
                    if (disposed) indicator.cancel();
                    indicator.checkCanceled();
                    try {
                        bytes = file.contentsToByteArray();
                        String xml = new String(bytes, StandardCharsets.UTF_8);
                        if (xml.startsWith("\uFEFF")) xml = xml.substring(1);
                        loadedModel = BmfCanvasDocument.read(xml);
                    } catch (Exception error) {
                        throw new IllegalStateException(error.getMessage(), error);
                    }
                }

                @Override
                public void onSuccess() {
                    if (disposed) return;
                    snapshot = bytes;
                    model = loadedModel;
                    loadedExternalTypes = BmfValidationUtil.existingFieldTypes(model.xml);
                    canvas = new BmfCanvasPanel(project, file, model, () -> setModified(true), () -> !disposed);
                    replace(canvas);
                }

                @Override
                public void onThrowable(@NotNull Throwable error) {
                    if (!disposed) replace(new JLabel("读取 BMF 失败 · " + error.getMessage(), JLabel.CENTER));
                }

                @Override
                public void onCancel() {
                    if (!disposed) replace(new JLabel("已取消加载。关闭此编辑器后可重新打开。", JLabel.CENTER));
                }

                @Override
                public void onFinished() {
                    loading = null;
                }
            }.queue();
        }

        private void replace(JComponent view) {
            component.removeAll();
            component.add(view, BorderLayout.CENTER);
            component.revalidate();
            component.repaint();
        }

        private void save() {
            if (canvas == null || !canvas.commitCell()) return;
            if (!modified || model == null) return;
            String validation = model.validateNodeProperties();
            if (validation != null) {
                Messages.showErrorDialog(project, validation, "BMF 校验失败 · 文件未保存");
                return;
            }
            try {
                var cached = FileDocumentManager.getInstance().getCachedDocument(file);
                if (!file.isValid() || !file.isWritable() || !Arrays.equals(snapshot, file.contentsToByteArray())
                        || (cached != null && FileDocumentManager.getInstance().isDocumentUnsaved(cached))) {
                    Messages.showErrorDialog(project, "BMF 已变化或不可写，请先处理文本编辑器中的改动并重新打开画板", "保存 BMF");
                    return;
                }
                String priorVersion = model.root.attributeValue("version");
                long version = model.nextVersion();
                model.root.addAttribute("version", Long.toString(version));
                String xml = model.xml.asXML();
                try {
                    // 按实际序列化结果重新解析，确保控制字符或 XML 写出错误不会污染磁盘上的 BMF。
                    // Reparse the serialized result to catch invalid XML or control characters before any disk write.
                    BmfValidationUtil.requireValidXml(xml, loadedExternalTypes);
                } catch (IllegalArgumentException error) {
                    model.root.addAttribute("version", priorVersion);
                    Messages.showErrorDialog(project, error.getMessage(), "BMF 序列化校验失败 · 文件未保存");
                    return;
                }
                byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
                IOException[] failure = new IOException[1];
                // 通过 IDE 写命令通知 VFS 和文本编辑器，避免画板保存后其它视图仍看到旧内容。
                // Write through the IDE command model so the VFS and text editor observe the saved canvas changes.
                WriteCommandAction.runWriteCommandAction(project, () -> {
                    try {
                        file.setBinaryContent(bytes);
                    } catch (IOException error) {
                        failure[0] = error;
                    }
                });
                if (failure[0] != null) {
                    model.root.addAttribute("version", priorVersion);
                    throw failure[0];
                }
                snapshot = bytes;
                loadedExternalTypes = BmfValidationUtil.existingFieldTypes(model.xml);
                model.markSaved();
                setModified(false);
                canvas.markSaved(version);
            } catch (IOException | IllegalArgumentException error) {
                Messages.showErrorDialog(project, error.getMessage(), "保存 BMF");
            }
        }

        private void setModified(boolean value) {
            boolean old = modified;
            if (old == value) return;
            modified = value;
            changes.firePropertyChange(PROP_MODIFIED, old, modified);
            FileEditorManager manager = FileEditorManager.getInstance(project);
            if (manager instanceof FileEditorManagerImpl) ((FileEditorManagerImpl) manager).updateFilePresentation(file);
        }

        @NotNull
        @Override
        public JComponent getComponent() {
            return component;
        }

        @Override
        public JComponent getPreferredFocusedComponent() {
            return component;
        }

        @NotNull
        @Override
        public String getName() {
            return "元数据画板";
        }

        @Override
        public void setState(@NotNull FileEditorState state) {
        }

        @Override
        public boolean isModified() {
            return modified || (canvas != null && canvas.isEditing());
        }

        @Override
        public boolean isValid() {
            return file.isValid();
        }

        @Override
        public FileEditorLocation getCurrentLocation() {
            return null;
        }

        @Override
        public VirtualFile getFile() {
            return file;
        }

        @Override
        public void addPropertyChangeListener(@NotNull PropertyChangeListener listener) {
            changes.addPropertyChangeListener(listener);
        }

        @Override
        public void removePropertyChangeListener(@NotNull PropertyChangeListener listener) {
            changes.removePropertyChangeListener(listener);
        }

        @Override
        public void dispose() {
            disposed = true;
            if (loading != null) loading.cancel();
        }
    }
}
