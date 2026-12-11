package com.air.nc5dev.editor.bmf.canvas;

import com.air.nc5dev.editor.bmf.validation.BmfSaveValidationDialog;

import com.air.nc5dev.util.BmfUtil;
import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.intellij.ide.actions.SaveAllAction;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.ide.actions.SaveDocumentAction;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.AnActionListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.fileEditor.*;
import com.intellij.openapi.fileEditor.impl.EditorTabTitleProvider;
import com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbAwareRunnable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManagerListener;
import com.intellij.openapi.startup.StartupManager;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.function.BooleanSupplier;

public final class BmfFileEditorProvider implements FileEditorProvider, DumbAware {
    public static final String EDITOR_TYPE_ID = "nc-bmf-metadata";
    private static final Key<Boolean> CLOSING_PROJECT = Key.create("nc.bmf.closing.project");
    /** 元数据画板首次打开提示的持久化 key（全局只显示一次）。用 v2 让已提示过旧状态栏的用户也能再看到一次顶部 banner。 */
    private static final String TIP_KEY = "nc.bmf.metadata.tip.shown.v2";

    /**
     * 项目是否已 dispose 或正在关闭。后台加载完成等异步回调必须用它守卫：
     * 在关闭中的 project 上提交 document 会重入 IDEA 的 dispose 树，
     * 触发 ProjectExImpl.dispose 断言并打断关闭/启动流程。
     */
    static boolean isProjectClosingOrDisposed(Project project) {
        return project == null || project.isDisposed()
                || Boolean.TRUE.equals(project.getUserData(CLOSING_PROJECT));
    }

    static boolean canUseProjectServices(Project project) {
        return !isProjectClosingOrDisposed(project) && (project.isInitialized() || project.isDefault());
    }

    static void afterProjectInitialization(Project project, BooleanSupplier expired, Runnable action) {
        if (isProjectClosingOrDisposed(project) || expired.getAsBoolean()) {
            return;
        }
        DumbAwareRunnable onEdt = () -> ApplicationManager.getApplication().invokeLater(() -> {
            if (canUseProjectServices(project) && !expired.getAsBoolean()) {
                action.run();
            }
        }, ModalityState.defaultModalityState(), ignored -> isProjectClosingOrDisposed(project) || expired.getAsBoolean());
        if (canUseProjectServices(project)) {
            onEdt.run();
        } else {
            StartupManager.getInstance(project).runWhenProjectIsInitialized(onEdt);
        }
    }

    /** 非模态提示框：替代模态 Messages.showErrorDialog，不阻断流程。 */
    private static void notice(Project project, String message, String title) {
        com.intellij.openapi.ui.DialogWrapper dialog = new com.intellij.openapi.ui.DialogWrapper(project) {
            {
                setModal(false);
                setTitle(title);
                setOKButtonText("确定");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
                JTextArea area = new JTextArea(message == null ? "" : message);
                area.setEditable(false);
                area.setLineWrap(true);
                area.setWrapStyleWord(true);
                panel.add(new JScrollPane(area), BorderLayout.CENTER);
                return panel;
            }

            @Override
            protected Action[] createActions() {
                return new Action[]{getOKAction()};
            }
        };
        dialog.show();
    }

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
            // React to explicit IDE Save actions; editor switches, idle autosave, and project closing never write
            // the canvas.
            if (!(action instanceof SaveAllAction) && !(action instanceof SaveDocumentAction)) return;
            Project project = event.getProject();
            if (project == null || project.isDisposed()) return;
            FileEditor editor = FileEditorManager.getInstance(project).getSelectedEditor();
            if (editor instanceof BmfFileEditor) {
                // 当前就在画板页签：按原有流程保存画板草稿。
                saveCanvasWhenPossible((BmfFileEditor) editor);
            } else if (editor instanceof BmfXmlViewFileEditorProvider.BmfXmlViewFileEditor) {
                // 当前在可编辑 XML视图页签：找到同一个文件的画板编辑器，保存它的内存草稿。
                VirtualFile file = ((BmfXmlViewFileEditorProvider.BmfXmlViewFileEditor) editor).getFile();
                for (FileEditor candidate : FileEditorManager.getInstance(project).getAllEditors(file)) {
                    if (candidate instanceof BmfFileEditor) {
                        saveCanvasWhenPossible((BmfFileEditor) candidate);
                        break;
                    }
                }
            }
        }

        /** 以非模态 invokeLater 执行画板保存，与原有 Ctrl+S 行为保持一致。 */
        private static void saveCanvasWhenPossible(BmfFileEditor bmfEditor) {
            ApplicationManager.getApplication().invokeLater(() -> {
                if (!bmfEditor.project.isDisposed()) {
                    bmfEditor.save();
                }
            }, ModalityState.NON_MODAL);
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
                    // IDEA 2021.2 publishes this event before removing the tab. Cancelling keeps the canvas and its
                    // draft in place.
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

    static final class BmfFileEditor extends UserDataHolderBase implements FileEditor {
        private final Project project;
        private final VirtualFile file;
        /** 与独立 XML视图页签共享的内存草稿会话。 */
        private final BmfEditorSession session;
        private final JPanel component = new JPanel(new BorderLayout());
        /** 元数据加载提示条：用户关闭后置 null，之后不再显示。 */
        private JPanel tipBanner;
        private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
        private BmfCanvasDocument model;
        private BmfCanvasPanel canvas;
        private byte[] snapshot;
        private Set<String> loadedExternalTypes;
        private volatile boolean disposed;
        private volatile ProgressIndicator loading;
        private volatile boolean modified;
        /** 防止画板 Ctrl+S 与 IDEA 全局保存动作重复触发写盘/校验弹窗。 */
        private final java.util.concurrent.atomic.AtomicBoolean saving =
                new java.util.concurrent.atomic.AtomicBoolean(false);

        BmfFileEditor(Project project, VirtualFile file) {
            this.project = project;
            this.file = file;
            this.session = BmfEditorSession.get(file);
            initTipBanner();
            load();
        }

        /** 首次打开时构建可关闭的提示条，之后由 PropertiesComponent 记住不再显示。 */
        private void initTipBanner() {
            try {
                if (PropertiesComponent.getInstance(project).getBoolean(TIP_KEY, false)) return;
                JPanel banner = new JPanel(new BorderLayout(0, JBUI.scale(4)));
                banner.setBorder(JBUI.Borders.empty(6, 8));
                String html = "<html><div style='font-size:12px;'>"
                        + "<b>元数据设计提示</b><br>"
                        + "元数据设计功能：如果你发现属性列表等无法编辑、没有下拉框，"
                        + "是因为元数据全套信息（HOME 文件、数据库、工程等）还没有加载完。"
                        + "稍后重新打开元数据设计页签即可。"
                        + "</div></html>";
                banner.add(new JLabel(html), BorderLayout.CENTER);
                JButton close = new JButton("知道了");
                close.addActionListener(e -> dismissTipBanner());
                banner.add(close, BorderLayout.EAST);
                tipBanner = banner;
            } catch (Throwable ignored) {
                // 提示条构建失败不影响画板打开
            }
        }

        /** 关闭提示条并持久化，之后不再自动显示。 */
        private void dismissTipBanner() {
            JPanel banner = tipBanner;
            tipBanner = null;
            try {
                PropertiesComponent.getInstance(project).setValue(TIP_KEY, true);
            } catch (Throwable ignored) {
                // 持久化失败不影响本次关闭
            }
            if (banner != null) {
                component.remove(banner);
                component.revalidate();
                component.repaint();
            }
        }

        private void load() {
            replace(new JLabel("正在打开 BMF 元数据画板…", JLabel.CENTER));
            afterProjectInitialization(project, () -> disposed || !file.isValid(), this::queueLoad);
        }

        private void queueLoad() {
            BmfCanvasPanel.ensureSwingUiKeys();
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
                    // 项目已关闭/正在关闭时不再发布：否则会触发 XML视图刷新并对已关闭 project
                    // 提交 document，在 IDEA 内部 dispose 树里抛出断言（EDT 黑屏）。
                    if (disposed || !file.isValid() || !canUseProjectServices(project)) {
                        return;
                    }
                    BmfCanvasPanel.ensureSwingUiKeys();
                    snapshot = bytes;
                    model = loadedModel;
                    // 画板草稿就绪后发布给共享会话，让已经打开的 XML视图立即显示内容。
                    session.publish(model);
                    loadedExternalTypes = BmfValidationUtil.existingFieldTypes(model.xml);
                    // 属性编辑、粘贴、撤销重做都会走这个回调，统一广播给 XML视图刷新。
                    canvas = new BmfCanvasPanel(project, file, model, () -> {
                        setModified(true);
                        session.fireXmlChanged();
                    }, () -> !disposed, BmfFileEditor.this::isModified, BmfFileEditor.this::save);
                    // 登记画板，XML视图里的编辑才能反向应用回当前草稿。
                    session.registerCanvas(canvas);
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
            // 加载阶段 replace(waiting) → replace(canvas) 时保留提示条，不被冲掉。
            if (tipBanner != null) component.add(tipBanner, BorderLayout.NORTH);
            component.revalidate();
            component.repaint();
        }

        void save() {
            // 画板 Ctrl+S 与 IDEA 全局保存动作可能同时到达；串行化写盘，避免重复弹校验框。
            if (!saving.compareAndSet(false, true)) return;
            try {
                saveInternal();
            } finally {
                saving.set(false);
            }
        }

        /** 真正的保存流程：提交单元格、校验草稿、生成候选版本并写盘。 */
        private void saveInternal() {
            if (canvas == null || !canvas.commitCell()) return;
            // 在 XML视图页签按 Ctrl+S 时，先把尚未应用的 XML 编辑写回画板再保存，避免丢修改。
            // 应用成功会触发 changed 回调把 modified 置为 true，随后的保存判断即可通过。
            String err = session.applyPendingXml();
            if (err != null) {
                notice(project, err, "应用 XML 视图修改");
                return;
            }
            if (model == null) return;
            // modified 标志可能被某条界面路径漏置（草稿改了却没走 changed 回调），
            // 这里用"草稿 vs 最近一次加载/保存的基线"兜底：用户显式按 Ctrl+S 时不静默跳过已改内容。
            // The modified flag can be missed by a UI path; fall back to comparing the draft with the last
            // saved baseline so an explicit Ctrl+S never silently skips a changed draft.
            if (!modified && !draftChangedSinceBaseline()) return;
            try {
                checkUnchanged();
                String validatedDraft = session.currentXml();
                var errors = model.validateNodeProperties();
                // 在副本上生成候选版本，用户取消后草稿的版本和内容保持原样。
                // Generate the candidate version on a copy so cancel leaves the draft unchanged.
                var candidate = (org.dom4j.Document) model.xml.clone();
                try {
                    candidate.getRootElement().addAttribute("version", Long.toString(model.nextVersion()));
                } catch (IllegalArgumentException | ArithmeticException error) {
                    errors.add("无法生成下一版本：" + error.getMessage());
                }
                // 老字段缺的默认属性只在候选副本上补齐：用户取消预览时内存草稿完全不受影响。
                fillAllAttributeDefaults(candidate);
                String xml = candidate.asXML();
                var decision = BmfSaveValidationDialog.confirm(project, file, xml, loadedExternalTypes, errors);
                if (decision == BmfSaveValidationDialog.Decision.CANCEL) return;
                byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
                IOException[] failure = new IOException[1];
                // 通过 IDE 写命令通知 VFS 和文本编辑器，避免画板保存后其它视图仍看到旧内容。
                // Write through the IDE command model so the VFS and text editor observe the saved canvas changes.
                WriteCommandAction.runWriteCommandAction(project, () -> {
                    try {
                        checkUnchanged();
                        // 校验期间草稿若变化，旧候选版本不能覆盖它。
                        // A validated snapshot must not overwrite draft changes made during validation.
                        if (!java.util.Objects.equals(validatedDraft, session.currentXml()) || session.viewDraft() != null) {
                            throw new IOException("校验期间 BMF 草稿已变化，请再次按 Ctrl+S 保存最新内容");
                        }
                        file.setBinaryContent(bytes);
                    } catch (IOException error) {
                        failure[0] = error;
                    }
                });
                if (failure[0] != null) throw failure[0];
                String version = candidate.getRootElement().attributeValue("version");
                // 写盘成功后把同一批补全同步到内存草稿，保证 XML视图与磁盘一致。
                // 不用 model.restore：它会替换全部子节点，令画板/XML视图持有的 Element 引用失效。
                fillAllAttributeDefaults(model.xml);
                model.root.addAttribute("version", version);
                snapshot = bytes;
                if (decision == BmfSaveValidationDialog.Decision.VALID)
                    loadedExternalTypes = BmfValidationUtil.existingFieldTypes(model.xml);
                model.markSaved();
                setModified(false);
                canvas.markSaved(version);
                // 保存成功写入新 version：先归一草稿，再强制重载 XML视图到已保存内容，
                // 避免用户仍在 XML area 内按 Ctrl+S 时旧草稿在 focusLost 把内容/版本改回去。
                // 保存后的内容成为新的变更高亮基线，使已保存的改动不再显示为"变更"。
                // 这是纯视图状态，不触碰 model 的 version（version 已在 candidate 上算好并写回）。
                session.setBaseline(session.currentXml());
                session.fireXmlReloaded();
            } catch (IOException | IllegalArgumentException error) {
                notice(project, error.getMessage(), "保存 BMF");
            }
        }

        /** 补全整份 BMF 文档中所有 attribute 节点的默认属性；只补缺失/空值，不覆盖已有值。 */
        private static void fillAllAttributeDefaults(org.dom4j.Document doc) {
            if (doc != null) fillAllAttributeDefaults(doc.getRootElement());
        }

        private static void fillAllAttributeDefaults(org.dom4j.Element node) {
            if (node == null) return;
            if ("attribute".equalsIgnoreCase(node.getName())) BmfUtil.fillAttributeDefaults(node);
            for (org.dom4j.Element child : node.elements()) fillAllAttributeDefaults(child);
        }

        /**
         * 草稿是否与最近一次加载/保存的基线不同。用于兜住 modified 标志漏置的场景，
         * 比较的是 asXML() 归一后的文本，不会因磁盘排版与序列化差异误判。
         * Detect a changed draft against the last saved baseline so a missed modified flag cannot
         * silently swallow an explicit save.
         */
        private boolean draftChangedSinceBaseline() {
            String draft = session.currentXml();
            String baseline = session.baselineXml();
            return draft != null && baseline != null && !baseline.equals(draft);
        }

        private void checkUnchanged() throws IOException {
            var manager = FileDocumentManager.getInstance();
            var cached = manager.getCachedDocument(file);
            if (disposed || !file.isValid() || !file.isWritable() || !Arrays.equals(snapshot,
                    file.contentsToByteArray())
                    || (cached != null && manager.isDocumentUnsaved(cached))) {
                throw new IOException("BMF 已变化或不可写，请先处理文本编辑器中的改动并重新打开画板");
            }
        }

        private void setModified(boolean value) {
            boolean old = modified;
            if (old == value) return;
            modified = value;
            changes.firePropertyChange(PROP_MODIFIED, old, modified);
            FileEditorManager manager = FileEditorManager.getInstance(project);
            if (manager instanceof FileEditorManagerImpl)
                ((FileEditorManagerImpl) manager).updateFilePresentation(file);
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
            return modified || session.viewDraft() != null || (canvas != null && canvas.isEditing());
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
            if (canvas != null) {
                session.unregisterCanvas(canvas);
                canvas.dispose();
            }
            if (loading != null) loading.cancel();
        }
    }
}
