package com.air.nc5dev.editor.bpf;

import com.air.nc5dev.editor.common.BpfNotice;
import com.air.nc5dev.editor.common.BpfProjectGuard;
import com.intellij.ide.actions.SaveAllAction;
import com.intellij.ide.actions.SaveDocumentAction;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.AnActionListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorLocation;
import com.intellij.openapi.fileEditor.FileEditorState;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.fileEditor.FileEditorPolicy;
import com.intellij.openapi.fileEditor.FileEditorProvider;
import com.intellij.openapi.fileEditor.impl.EditorTabTitleProvider;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManagerListener;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** BPF canvas editor entry point and explicit-save/close integration. */
public final class BpfFileEditorProvider implements FileEditorProvider, DumbAware {
    @Override
    public boolean accept(@NotNull Project project, @NotNull VirtualFile file) {
        return isBpf(file);
    }

    @NotNull
    @Override
    public FileEditor createEditor(@NotNull Project project, @NotNull VirtualFile file) {
        return new BpfFileEditor(project, file);
    }

    @NotNull
    @Override
    public String getEditorTypeId() {
        return BpfContracts.EDITOR_TYPE_ID;
    }

    @NotNull
    @Override
    public FileEditorPolicy getPolicy() {
        return FileEditorPolicy.HIDE_DEFAULT_EDITOR;
    }

    /** True only for valid .bpf files. */
    public static boolean isBpf(VirtualFile file) {
        return file != null && file.isValid() && !file.isDirectory()
                && BpfContracts.EXT.equalsIgnoreCase(file.getExtension());
    }

    /** Returns the shared session source when the T03 factory has been installed. */
    public static BpfContracts.XmlSource source(Project project, VirtualFile file) {
        BpfContracts.XmlSourceFactory factory = BpfContracts.SOURCE_FACTORY;
        return factory == null ? null : factory.create(project, file);
    }

    /** Explicit IDE save listener. Non-BPF selected editors are always ignored. */
    public static final class ManualSave implements AnActionListener {
        @Override
        public void beforeActionPerformed(@NotNull AnAction action, @NotNull AnActionEvent event) {
            if (!(action instanceof SaveAllAction) && !(action instanceof SaveDocumentAction)) {
                return;
            }
            Project project = event.getProject();
            if (BpfProjectGuard.isClosingOrDisposed(project)) {
                return;
            }
            FileEditor selected = FileEditorManager.getInstance(project).getSelectedEditor();
            if (selected instanceof BpfXmlViewFileEditorProvider.BpfXmlViewFileEditor) {
                VirtualFile file = ((BpfXmlViewFileEditorProvider.BpfXmlViewFileEditor) selected).getFile();
                for (FileEditor candidate : FileEditorManager.getInstance(project).getAllEditors(file)) {
                    if (candidate instanceof BpfFileEditor) {
                        saveLater(project, (BpfFileEditor) candidate);
                        return;
                    }
                }
            } else if (selected instanceof BpfFileEditor) {
                saveLater(project, (BpfFileEditor) selected);
            }
        }

        private static void saveLater(Project project, BpfFileEditor editor) {
            ApplicationManager.getApplication().invokeLater(() -> {
                if (editor.isUsable()) {
                    editor.save();
                }
            }, ModalityState.NON_MODAL);
        }
    }

    /** Adds an asterisk only to modified BPF editor tabs. */
    public static final class UnsavedTabTitle implements EditorTabTitleProvider {
        @Override
        public String getEditorTabTitle(@NotNull Project project, @NotNull VirtualFile file) {
            if (!isBpf(file) || BpfProjectGuard.isClosingOrDisposed(project)) {
                return null;
            }
            boolean modified = Arrays.stream(FileEditorManager.getInstance(project).getAllEditors(file))
                    .anyMatch(editor -> editor instanceof BpfFileEditor && editor.isModified());
            return modified ? file.getName() + " *" : null;
        }
    }

    /** Protects unsaved drafts. Project closing marks the guard but never writes files. */
    public static final class UnsavedCloseGuard implements FileEditorManagerListener.Before, FileEditorManagerListener, ProjectManagerListener {
        @Override
        public void fileClosed(@NotNull FileEditorManager manager, @NotNull VirtualFile file) {
            if (BpfContracts.EXT.equalsIgnoreCase(file.getExtension())) BpfSession.forget(manager.getProject(), file);
        }
        @Override
        public void beforeFileClosed(@NotNull FileEditorManager manager, @NotNull VirtualFile file) {
            if (!isBpf(file) || !file.isValid()) {
                return;
            }
            for (FileEditor editor : manager.getAllEditors(file)) {
                if (!(editor instanceof BpfFileEditor) || !editor.isModified()) {
                    continue;
                }
                Project project = ((BpfFileEditor) editor).project;
                if (!BpfProjectGuard.isClosingOrDisposed(project) && !confirmDiscard(project, file.getName())) {
                    throw new ProcessCanceledException();
                }
                return;
            }
        }

        @Override
        public boolean canCloseProject(@NotNull Project project) {
            if (BpfProjectGuard.isClosingOrDisposed(project)) {
                return true;
            }
            Set<String> names = new LinkedHashSet<>();
            for (FileEditor editor : FileEditorManager.getInstance(project).getAllEditors()) {
                if (editor instanceof BpfFileEditor && editor.isModified()) {
                    names.add(((BpfFileEditor) editor).file.getName());
                }
            }
            return names.isEmpty() || confirmDiscard(project, String.join("、", names));
        }

        @Override
        public void projectClosing(@NotNull Project project) {
            BpfProjectGuard.markClosing(project);
        }

        private static boolean confirmDiscard(Project project, String names) {
            return Messages.showDialog(project, names + " 有未保存的修改。可返回画板按 Ctrl+S 保存。",
                    "关闭未保存的 BPF", new String[]{"返回画板", "放弃修改并关闭"}, 0,
                    Messages.getWarningIcon()) == 1;
        }
    }

    /** Canvas FileEditor. It never writes bytes itself; T03 SaveService owns that transaction. */
    public static final class BpfFileEditor extends UserDataHolderBase implements FileEditor {
        private final Project project;
        private final VirtualFile file;
        private final JPanel component;
        private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
        private final AtomicBoolean saving = new AtomicBoolean(false);
        private final PropertyChangeListener workspaceListener;
        private BpfContracts.XmlSource source;
        private BpfContracts.Workspace workspace;
        private BpfLoadResult result;
        private byte[] snapshot = new byte[0];
        private volatile ProgressIndicator loading;
        private volatile boolean disposed;
        private volatile boolean modified;
        private volatile String loadError;

        /** Constructs the waiting UI and starts background loading. */
        BpfFileEditor(Project project, VirtualFile file) {
            this.project = project;
            this.file = file;
            this.component = new JPanel(new BorderLayout());
            JLabel waiting = new JLabel("正在加载 BPF 元数据…", SwingConstants.CENTER);
            waiting.setBorder(JBUI.Borders.empty(20));
            component.add(waiting, BorderLayout.CENTER);
            this.workspaceListener = event -> onWorkspaceChanged(event);
            load();
        }

        private void load() {
            if (disposed || BpfProjectGuard.isClosingOrDisposed(project)) {
                return;
            }
            new Task.Backgroundable(project, "加载 BPF 元数据", false) {
                @Override
                public void run(@NotNull ProgressIndicator indicator) {
                    if (!isUsable()) {
                        return;
                    }
                    loading = indicator;
                    byte[] raw = new byte[0];
                    try {
                        raw = file.contentsToByteArray();
                        BpfContracts.Loader loader = BpfContracts.LOADER;
                        if (loader == null) {
                            result = new BpfLoadResult(raw, decode(raw), null, "BPF 解析服务尚未初始化");
                            return;
                        }
                        result = loader.load(project, file);
                    } catch (Throwable error) {
                        result = new BpfLoadResult(raw, decode(raw), null, readable(error));
                    }
                }

                @Override
                public void onSuccess() {
                    if (!isUsable() || result == null) {
                        return;
                    }
                    snapshot = result.raw();
                    source = BpfFileEditorProvider.source(project, file);
                    if (!result.isOk()) {
                        loadError = result.error();
                        showLoadFailure(loadError);
                        return;
                    }
                    BpfContracts.WorkspaceFactory factory = BpfContracts.FACTORY;
                    if (factory == null) {
                        loadError = "BPF 画板尚未初始化";
                        showLoadFailure(loadError);
                        return;
                    }
                    try {
                        workspace = factory.create(project, file, result);
                        if (disposed || BpfProjectGuard.isClosingOrDisposed(project)) {
                            workspace.dispose();
                            workspace = null;
                            return;
                        }
                        // 注入保存入口：画板右键"保存"与 Ctrl+S 共用同一写盘逻辑，工厂签名保持不变。
                        if (workspace instanceof BpfWorkspace) {
                            ((BpfWorkspace) workspace).setSaveAction(BpfFileEditor.this::save);
                        }
                        workspace.addChangeListener(workspaceListener);
                        component.removeAll();
                        component.add(workspace.component(), BorderLayout.CENTER);
                        component.revalidate();
                        component.repaint();
                    } catch (Throwable error) {
                        loadError = readable(error);
                        showLoadFailure(loadError);
                    }
                }

                @Override
                public void onThrowable(@NotNull Throwable error) {
                    if (isUsable()) {
                        loadError = readable(error);
                        showLoadFailure(loadError);
                    }
                }

                @Override
                public void onCancel() {
                    if (isUsable()) {
                        BpfNotice.info(project, "已取消加载 BPF 元数据。");
                    }
                }

                @Override
                public void onFinished() {
                    if (isUsable()) {
                        loading = null;
                    }
                }
            }.queue();
        }

        private void onWorkspaceChanged(PropertyChangeEvent event) {
            if (disposed || BpfProjectGuard.isClosingOrDisposed(project)) {
                return;
            }
            if ("modified".equals(event.getPropertyName())) {
                setModified(Boolean.TRUE.equals(event.getNewValue()));
            }
        }

        private void showLoadFailure(String message) {
            if (disposed || BpfProjectGuard.isClosingOrDisposed(project)) {
                return;
            }
            component.removeAll();
            JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
            panel.setBorder(JBUI.Borders.empty(16));
            JTextArea error = new JTextArea(message == null ? "未知加载错误" : message);
            error.setEditable(false);
            error.setLineWrap(true);
            error.setRows(4);
            JButton xml = new JButton("打开 XML 视图排查");
            xml.addActionListener(event -> openXmlView());
            JButton retry = new JButton("重试");
            retry.addActionListener(event -> {
                component.removeAll();
                JLabel waiting = new JLabel("正在重新加载…", SwingConstants.CENTER);
                component.add(waiting, BorderLayout.CENTER);
                component.revalidate();
                result = null;
                loadError = null;
                load();
            });
            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
            buttons.add(xml);
            buttons.add(retry);
            panel.add(new JScrollPane(error), BorderLayout.CENTER);
            panel.add(buttons, BorderLayout.SOUTH);
            component.add(panel, BorderLayout.CENTER);
            component.revalidate();
            component.repaint();
            BpfNotice.error(project, message == null ? "未知加载错误" : message);
        }

        private void openXmlView() {
            if (!isUsable()) {
                return;
            }
            FileEditorManager manager = FileEditorManager.getInstance(project);
            for (FileEditor editor : manager.openFile(file, true)) {
                if (editor instanceof BpfXmlViewFileEditorProvider.BpfXmlViewFileEditor) {
                    manager.setSelectedEditor(file, BpfContracts.XML_VIEW_TYPE_ID);
                    return;
                }
            }
        }

        /** Runs the registered save handler once. Errors never mutate the draft here. */
        public void save() {
            if (!isUsable() || !saving.compareAndSet(false, true)) {
                return;
            }
            try {
                BpfContracts.SaveHandler handler = BpfContracts.SAVER;
                if (handler == null) {
                    BpfNotice.error(project, "BPF 保存服务尚未初始化。");
                    return;
                }
                String error = handler.save(this);
                if (error != null && !error.trim().isEmpty()) {
                    BpfNotice.error(project, error);
                }
            } catch (Throwable error) {
                if (isUsable()) {
                    BpfNotice.error(project, "保存失败：" + readable(error));
                }
            } finally {
                saving.set(false);
            }
        }

        /** Commits any active cell editor before applying XML or saving. */
        public boolean commitCell() {
            return workspace == null || workspace.commitCell();
        }

        /** Applies pending XML text through the workspace, returning an error or null. */
        public String applyXmlFromView(String text) {
            if (!isUsable() || workspace == null) {
                return "BPF 画板不可用";
            }
            return workspace.applyXmlFromView(text);
        }

        /** Returns the last successful load result for T03 session publication. */
        public BpfLoadResult loadResult() {
            return result;
        }

        public byte[] snapshot() {
            return snapshot.clone();
        }

        public BpfContracts.Workspace workspace() {
            return workspace;
        }

        public BpfContracts.XmlSource xmlSource() {
            return source;
        }

        public Project project() {
            return project;
        }

        public VirtualFile file() {
            return file;
        }

        public String loadError() {
            return loadError;
        }

        /** Three-state dirty check: explicit canvas edits, pending XML text or active editing. */
        @Override
        public boolean isModified() {
            if (disposed) {
                return false;
            }
            return modified || (workspace != null && workspace.isEditing())
                    || (source != null && source.hasPendingXml());
        }

        private void setModified(boolean value) {
            boolean old = modified;
            modified = value;
            if (old != value) {
                changes.firePropertyChange("modified", old, value);
            }
        }

        /** Called by the save service only after successful disk commit. */
        public void markSaved(boolean saved) {
            setModified(!saved);
        }

        public boolean isUsable() {
            return !disposed && !BpfProjectGuard.isClosingOrDisposed(project);
        }

        @NotNull
        @Override
        public JComponent getComponent() {
            return component;
        }

        @Nullable
        @Override
        public JComponent getPreferredFocusedComponent() {
            return null;
        }

        @Override public String getName() { return "业务接口设计"; }
        @Override public boolean isValid() { return isUsable() && file.isValid(); }
        @Override public VirtualFile getFile() { return file; }
        @Override public FileEditorLocation getCurrentLocation() { return null; }
        @Override public void setState(@NotNull FileEditorState state) {}
        @Override public void addPropertyChangeListener(@NotNull PropertyChangeListener listener) {
            changes.addPropertyChangeListener(listener);
        }
        @Override public void removePropertyChangeListener(@NotNull PropertyChangeListener listener) {
            changes.removePropertyChangeListener(listener);
        }

        @Override
        public void selectNotify() {
        }

        @Override
        public void deselectNotify() {
            if (workspace != null && isUsable()) {
                workspace.commitCell();
            }
        }

        @Override
        public void dispose() {
            if (disposed) {
                return;
            }
            disposed = true;
            ProgressIndicator indicator = loading;
            if (indicator != null) {
                indicator.cancel();
            }
            BpfContracts.Workspace current = workspace;
            workspace = null;
            if (current != null) {
                current.removeChangeListener(workspaceListener);
                try {
                    current.dispose();
                } catch (Throwable ignored) {
                    // Disposal must not interrupt IDEA's editor teardown.
                }
            }
            component.removeAll();
        }

        private static String decode(byte[] bytes) {
            String text = new String(bytes, StandardCharsets.UTF_8);
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        }

        private static String readable(Throwable error) {
            Throwable current = error;
            while (current.getCause() != null && current.getMessage() == null) {
                current = current.getCause();
            }
            String message = current.getMessage();
            return message == null || message.trim().isEmpty() ? current.getClass().getSimpleName() : message;
        }
    }
}
