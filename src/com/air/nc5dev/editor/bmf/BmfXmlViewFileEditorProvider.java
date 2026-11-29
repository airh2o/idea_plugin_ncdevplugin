package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.editor.bmf.languageinfo.BmfMDPFileType;
import com.intellij.codeInsight.folding.CodeFoldingManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.event.CaretEvent;
import com.intellij.openapi.editor.event.CaretListener;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.editor.markup.MarkupModel;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.fileEditor.*;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 为 .bmf 提供编辑器级独立"XML视图"页签，与"元数据画板"并列并双向联动。
 * 展示当前内存草稿（未保存的改动也会实时显示）；用户可直接编辑并应用回画板，
 * 但本页签自身从不写磁盘，保存仍由画板负责。
 * <p>
 * XML视图使用 IDEA 标准 XML 编辑器组件（语法高亮、行号、括号匹配、折叠），
 * 用 MarkupModel 高亮相对基线的变更行，并支持与画板的双向定位跳转。
 * Provides an editable, editor-level XML view tab backed by the standard IDEA XML editor.
 */
public final class BmfXmlViewFileEditorProvider implements FileEditorProvider, DumbAware {
    public static final String EDITOR_TYPE_ID = "nc-bmf-xml-view";

    @Override
    public boolean accept(@NotNull Project project, @NotNull VirtualFile file) {
        return BmfFileEditorProvider.isBmf(file);
    }

    @NotNull
    @Override
    public FileEditor createEditor(@NotNull Project project, @NotNull VirtualFile file) {
        return new BmfXmlViewFileEditor(project, file);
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

    /**
     * 匹配元素开始标签里的持久 id 属性，用于光标↔节点的双向定位。
     */
    private static final Pattern ID_ATTR = Pattern.compile("\\bid\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

    /**
     * 变更行高亮（浅黄背景），与导航定位行的蓝色区分。
     */
    private static final TextAttributes CHANGE_ATTRS = new TextAttributes(
            null, new JBColor(new Color(255, 246, 214), new Color(92, 78, 40)),
            null, null, Font.PLAIN);
    /**
     * 导航定位行高亮（蓝色）。
     */
    private static final TextAttributes NAV_ATTRS = new TextAttributes(
            null, new JBColor(new Color(198, 226, 255), new Color(48, 76, 110)),
            null, null, Font.PLAIN);

    /**
     * 可编辑的标准 XML 编辑器，与画板双向联动。
     */
    static final class BmfXmlViewFileEditor extends UserDataHolderBase implements FileEditor {
        private final Project project;
        private final VirtualFile file;
        private final JPanel component = new JPanel(new BorderLayout());
        private final BmfEditorSession session;
        private final Editor editor;
        private final Document document;
        private final JBLabel statusLabel = new JBLabel("可直接编辑 XML");

        /**
         * 差异行高亮，重算前先移除避免累积。
         */
        private final List<RangeHighlighter> changeHighlights = new ArrayList<>();
        /**
         * 导航定位行高亮，仅一条。
         */
        private RangeHighlighter navHighlight;

        /**
         * 抑制回环：程序化移动光标/回填文本期间，不把动作当成用户输入广播回去。
         */
        private final AtomicBoolean programmatic = new AtomicBoolean(false);
        private String renderedXml;
        private final Timer applyTimer = new Timer(150, event -> applyToCanvas());
        private volatile boolean disposed;

        /**
         * 草稿变化时刷新文本（EDT 上执行）。
         */
        private final PropertyChangeListener listener = e -> refresh();
        /**
         * 应用/保存成功后强制重载：不受焦点保护影响。
         */
        private final PropertyChangeListener reloadListener = e -> reloadFromCanvas();
        /**
         * 画板选中节点变化 → 定位并高亮对应元素。
         */
        private final PropertyChangeListener selectionListener = e -> revealSelectedNode();

        /**
         * 光标移动 → 解析光标所在元素 id，广播给画板反向定位。
         */
        private final CaretListener caretListener = new CaretListener() {
            @Override
            public void caretPositionChanged(@NotNull CaretEvent e) {
                if (disposed || programmatic.get()) return;
                String id = idAtCaret();
                if (id != null) session.setSelectedKey(BmfEditorSession.keyForId(id));
            }
        };

        /**
         * 焦点离开 XML 编辑区（例如切回画板页签）时自动应用草稿。
         */
        private final FocusListener focusListener = new FocusListener() {
            @Override
            public void focusGained(FocusEvent e) {
            }

            @Override
            public void focusLost(FocusEvent e) {
                applyToCanvas();
            }
        };

        /**
         * IDEA 原生文档监听：用户输入即记录草稿并刷新变更高亮。
         */
        private final com.intellij.openapi.editor.event.DocumentListener documentListener =
                new com.intellij.openapi.editor.event.DocumentListener() {
                    @Override
                    public void documentChanged(@NotNull com.intellij.openapi.editor.event.DocumentEvent e) {
                        if (disposed) return;
                        if (!programmatic.get()) {
                            session.recordViewEdit(document.getText(), renderedXml);
                            if (session.viewDraft() == null) renderedXml = session.currentXml();
                            applyTimer.restart();
                        }
                        updateChangeHighlights();
                        // 编辑后重算折叠区域。本 editor 不在 FileEditorManager 注册，daemon 驱动的
                        // scheduleAsyncFoldingUpdate 不会为它工作，故用同步 updateFoldRegions。
                        // updateFoldRegions(applyDefaultState=false) 只更新区域、不重置用户折叠状态。
                        // 延迟到写命令结束后执行，避免在 documentChanged 里重入 commitDocument。
                        ApplicationManager.getApplication().invokeLater(() -> {
                            if (!isUsable()) return;
                            try {
                                // commitDocument 需要写权限，先在写动作里提交 PSI；
                                // 提交后 updateFoldRegions 内部的 commitDocument 不再重复提交。
                                ApplicationManager.getApplication().runWriteAction(() ->
                                        PsiDocumentManager.getInstance(project).commitDocument(document));
                                CodeFoldingManager.getInstance(project).updateFoldRegions(editor);
                            } catch (Throwable ignored) {
                            }
                        });
                    }
                };

        private final PropertyChangeSupport changes = new PropertyChangeSupport(this);

        BmfXmlViewFileEditor(Project project, VirtualFile file) {
            this.project = project;
            this.file = file;
            this.session = BmfEditorSession.get(file);
            applyTimer.setRepeats(false);

            String initialText = session.viewDraft() == null ? session.currentXml() : session.viewDraft();
            if (initialText == null) initialText = "";
            renderedXml = session.viewDraft() == null ? session.currentXml() : session.viewBaseXml();
            final String initial = initialText;
            // 用轻量 PSI 文件承载草稿，使 document 与 PSI 关联：折叠、括号匹配、缩进定位线
            // 全部由 PSI + CodeFoldingManager 驱动，裸 Document 只有语法高亮。
            final PsiFile[] psiRef = new PsiFile[1];
            try {
                // 关键：用 eventSystemEnabled=true 的重载创建 PSI。
                // IDEA 的 CodeFoldingManagerImpl.buildInitialFoldings 对 viewProvider.isPhysical()==false
                // 的 PSI 直接 return null（非物理文件永不折叠）。三参数重载默认 eventSystemEnabled=false，
                // 这正是之前折叠一直不生效的根因。传 true 让 PSI 变为物理，折叠与缩进线才能生效。
                com.intellij.openapi.application.ReadAction.run(() ->
                        psiRef[0] = PsiFileFactory.getInstance(project).createFileFromText(
                                file.getName(), BmfMDPFileType.INSTANCE, initial,
                                com.intellij.util.LocalTimeCounter.currentTime(), true));
            } catch (Throwable ignored) {
                // 极端异常时回退到裸 Document，至少保证语法高亮与编辑可用。
            }
            PsiFile psi = psiRef[0];
            Document created = null;
            if (psi != null) {
                created = PsiDocumentManager.getInstance(project).getDocument(psi);
            }
            this.document = created != null ? created : EditorFactory.getInstance().createDocument(initial);
            // 优先用 PSI 的 LightVirtualFile 创建 editor，让 editor 关联真实文件上下文，
            // 折叠构建器与缩进参考线才能按 XMLLanguage 正确生效。
            VirtualFile psiVf = psi != null ? psi.getVirtualFile() : null;
            this.editor = psiVf != null
                    ? EditorFactory.getInstance().createEditor(document, project, psiVf, false)
                    : EditorFactory.getInstance().createEditor(document, project, BmfMDPFileType.INSTANCE, false);
            // 标准 XML 编辑器观感：显式打开左侧折叠轮廓与缩进参考线（定位线）。
            // 这两个方法在 2021.2 的 EditorSettings 接口里都存在（官方源码核实）。
            // 注意：正确方法名是 setIndentGuidesShown，不是 setShowIndentGuides。
            editor.getSettings().setFoldingOutlineShown(true);
            editor.getSettings().setIndentGuidesShown(true);

            JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(4)));
            toolbar.add(new JLabel("标准 XML 视图 · 蓝色=定位行，黄色=未保存的改动 · Ctrl+S 保存"));
            JButton applyButton = new JButton("应用到画板");
            applyButton.addActionListener(e -> applyToCanvas());
            toolbar.add(applyButton);
            JButton reloadButton = new JButton("从画板重新载入");
            reloadButton.addActionListener(e -> {
                applyTimer.stop();
                session.clearViewEdit();
                refresh();
            });
            toolbar.add(reloadButton);
            JButton copyButton = new JButton("复制全部");
            copyButton.addActionListener(e -> copyAll());
            toolbar.add(copyButton);

            component.add(toolbar, BorderLayout.NORTH);
            component.add(editor.getComponent(), BorderLayout.CENTER);
            component.add(statusLabel, BorderLayout.SOUTH);

            document.addDocumentListener(documentListener);
            editor.getCaretModel().addCaretListener(caretListener);
            editor.getContentComponent().addFocusListener(focusListener);
            session.addXmlListener(listener);
            session.addXmlReloadListener(reloadListener);
            session.addSelectionListener(selectionListener);
            // editor 组件已挂到界面后，再构建折叠并计算高亮/定位：
            // 过早调用 buildInitialFoldings（组件尚未 attach）会拿不到 FoldingModel，折叠不生效。
            runOnEdt(() -> {
                if (!isUsable()) return;
                try {
                    CodeFoldingManager.getInstance(project).buildInitialFoldings(editor);
                } catch (Throwable ignored) {
                }
                updateChangeHighlights();
                revealSelectedNode();
            });
        }

        /**
         * 从共享会话读取草稿 XML 刷新文本（EDT）。
         */
        void refresh() {
            if (!isUsable()) return;
            Runnable update = () -> {
                if (!isUsable()) return;
                // 保留未解析的用户输入；没有用户输入时，刷新始终读取最新共享草稿。
                // Preserve pending user input and read the latest shared model when the refresh actually runs.
                if (session.viewDraft() != null) return;
                String xml = session.currentXml();
                renderedXml = xml;
                setTextProgrammatically(xml == null ? "" : xml);
                updateChangeHighlights();
            };
            runOnEdt(update);
        }

        /**
         * 无条件重载画板内容并归一草稿；用于应用/保存成功之后。
         */
        private void reloadFromCanvas() {
            if (!isUsable()) return;
            Runnable r = () -> {
                if (!isUsable()) return;
                if (session.viewDraft() != null) return;
                String xml = session.currentXml();
                renderedXml = xml;
                setTextProgrammatically(xml == null ? "" : xml);
                updateChangeHighlights();
            };
            runOnEdt(r);
        }

        /**
         * 程序化设置文本：期间抑制 document 监听把内容当成用户输入回写。
         */
        private void setTextProgrammatically(String text) {
            if (!isUsable()) return;
            programmatic.set(true);
            try {
                // PSI-backed document 的文本改动必须在写命令内，否则 PSI 不同步、折叠/高亮会错乱。
                if (document.getText().length() == text.length() && document.getText().toString().equals(text)) {
                    return;
                }
                if (!project.isDisposed()) {
                    WriteCommandAction.runWriteCommandAction(project, () -> document.setText(text));
                } else {
                    document.setText(text);
                }
                // 文本整体替换后提交 PSI，使监听器里的折叠重建基于新结构计算。
                // 折叠调度由 documentListener 统一负责（setText 也会触发 documentChanged）。
                // 提交前再次确认 project 仍有效：setText 期间项目可能已被关闭/销毁，
                // 对已关闭 project 提交 document 会触发 IDEA 内部 dispose 断言（EDT 黑屏）。
                if (!isUsable()) return;
                try {
                    PsiDocumentManager.getInstance(project).commitDocument(document);
                } catch (Throwable ignored) {
                }
            } finally {
                programmatic.set(false);
            }
        }

        /**
         * 把 XML视图未应用的编辑应用回画板；成功与失败都在状态栏反馈。
         */
        private void applyToCanvas() {
            if (disposed) return;
            applyTimer.stop();
            if (session.viewDraft() == null) return;
            String err = session.applyPendingXml();
            if (err == null) {
                // 应用成功后归一到规范化 XML，避免旧草稿在 focusLost 时回退内容。
                statusLabel.setText("已应用到画板 · Ctrl+S 保存");
            } else {
                statusLabel.setText("未应用：" + err);
            }
        }

        private void copyAll() {
            String xml = document.getText().toString();
            if (xml.isEmpty()) xml = session.currentXml();
            if (xml == null) return;
            try {
                CopyPasteManager.getInstance().setContents(new StringSelection(xml));
            } catch (Throwable ignored) {
                // 剪贴板不可用时静默返回，不影响画板编辑流程。
            }
        }

        // ---------------------- 变更高亮 ----------------------

        /**
         * 对比基线 XML 与当前文本，逐行高亮新增/修改行。
         * 用"行多重集"比较：当前每行只要基线里还有未配对的相同行即视为未变，否则高亮。
         * 这样纯改顺序不会误报，纯新增/修改/删除均能标出变化行。
         */
        private void updateChangeHighlights() {
            if (!isUsable()) return;
            Runnable update = () -> {
                if (!isUsable()) return;
                MarkupModel markup = editor.getMarkupModel();
                for (RangeHighlighter h : changeHighlights) markup.removeHighlighter(h);
                changeHighlights.clear();
                String baseline = session.baselineXml();
                String current = document.getText().toString();
                if (baseline == null || current.isEmpty()) return;
                java.util.Map<String, Integer> remaining = new java.util.HashMap<>();
                for (String line : splitLines(baseline)) remaining.merge(line, 1, Integer::sum);
                List<String> currentLines = splitLines(current);
                for (int i = 0; i < currentLines.size(); i++) {
                    String line = currentLines.get(i);
                    Integer count = remaining.get(line);
                    if (count != null && count > 0) {
                        remaining.put(line, count - 1);
                    } else {
                        RangeHighlighter h = markup.addLineHighlighter(i, HighlighterLayer.WEAK_WARNING,
                                CHANGE_ATTRS);
                        if (h != null) changeHighlights.add(h);
                    }
                }
            };
            runOnEdt(update);
        }

        private static List<String> splitLines(String text) {
            String[] parts = text.split("\\r?\\n", -1);
            List<String> lines = new ArrayList<>(parts.length);
            for (String p : parts) lines.add(p.trim());
            return lines;
        }

        // ---------------------- 双向定位跳转 ----------------------

        /**
         * 返回光标所在（或最近的前一个）元素开始标签里的持久 id。
         */
        private String idAtCaret() {
            int offset = editor.getCaretModel().getOffset();
            CharSequence text = document.getCharsSequence();
            int from = Math.max(0, Math.min(offset, text.length()));
            int lt = -1;
            for (int i = from - 1; i >= 0 && i >= from - 512; i--) {
                char c = text.charAt(i);
                if (c == '>') break; // 光标在标签之间的文本区，不跨标签向前找。
                if (c == '<') {
                    if (i + 1 < text.length() && (text.charAt(i + 1) == '/' || text.charAt(i + 1) == '?'
                            || text.charAt(i + 1) == '!')) break;
                    lt = i;
                    break;
                }
            }
            if (lt < 0) return null;
            int gt = -1;
            int limit = Math.min(text.length(), lt + 1024);
            for (int i = lt; i < limit; i++) {
                if (text.charAt(i) == '>') {
                    gt = i;
                    break;
                }
            }
            if (gt < 0) gt = Math.min(text.length() - 1, lt + 1024);
            String tag = text.subSequence(lt, gt + 1).toString();
            Matcher m = ID_ATTR.matcher(tag);
            return m.find() ? idFromMatch(m) : null;
        }

        private static String idFromMatch(Matcher m) {
            String v = m.group(1);
            return v != null ? v : m.group(2);
        }

        /**
         * 画板选中节点变化 → 在 XML 中定位到该 id，移动光标并高亮该行。
         */
        private void revealSelectedNode() {
            if (!isUsable()) return;
            String id = BmfEditorSession.idFromKey(session.selectedKey());
            if (id == null) return;
            Runnable update = () -> {
                if (!isUsable()) return;
                int offset = findIdOffset(id);
                if (offset < 0) return;
                programmatic.set(true);
                try {
                    CaretModel caret = editor.getCaretModel();
                    caret.moveToOffset(offset);
                    editor.getScrollingModel().scrollToCaret(ScrollType.CENTER);
                } finally {
                    programmatic.set(false);
                }
                MarkupModel markup = editor.getMarkupModel();
                if (navHighlight != null) {
                    markup.removeHighlighter(navHighlight);
                    navHighlight = null;
                }
                int line = document.getLineNumber(offset);
                navHighlight = markup.addLineHighlighter(line, HighlighterLayer.SELECTION - 1, NAV_ATTRS);
                statusLabel.setText("已定位节点 · " + id);
            };
            runOnEdt(update);
        }

        /**
         * 在文档里查找指定持久 id 首次出现的位置（属性值起始偏移）。
         */
        private int findIdOffset(String id) {
            if (id == null || id.isEmpty()) return -1;
            Matcher m = ID_ATTR.matcher(document.getText().toString());
            while (m.find()) {
                if (id.equals(idFromMatch(m))) return m.start(1) >= 0 ? m.start(1) : m.start(2);
            }
            return -1;
        }

        /**
         * 项目/编辑器是否仍可用。项目关闭中或已 dispose 时禁止触碰 document/PSI：
         * 此时 commitDocument 会重入 IDEA 的 dispose 树，触发 ProjectExImpl.dispose 断言。
         */
        private boolean isUsable() {
            return !disposed && !editor.isDisposed()
                    && !BmfFileEditorProvider.isProjectClosingOrDisposed(project);
        }

        private static void runOnEdt(Runnable r) {
            if (ApplicationManager.getApplication().isDispatchThread()) {
                r.run();
            } else {
                ApplicationManager.getApplication().invokeLater(r);
            }
        }

        @NotNull
        @Override
        public JComponent getComponent() {
            return component;
        }

        @Override
        public JComponent getPreferredFocusedComponent() {
            return editor.getContentComponent();
        }

        @NotNull
        @Override
        public String getName() {
            return "XML视图";
        }

        @Override
        public boolean isModified() {
            // 应用后变脏的是画板草稿，由画板负责保存与标记；本页签自身不写盘。
            return false;
        }

        @Override
        public boolean isValid() {
            return file.isValid();
        }

        @Override
        public FileEditorLocation getCurrentLocation() {
            return null;
        }

        @NotNull
        @Override
        public FileEditorState getState(@NotNull FileEditorStateLevel level) {
            return FileEditorState.INSTANCE;
        }

        @Override
        public void setState(@NotNull FileEditorState state) {
        }

        @NotNull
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
            applyTimer.stop();
            session.removeXmlListener(listener);
            session.removeXmlReloadListener(reloadListener);
            session.removeSelectionListener(selectionListener);
            editor.getCaretModel().removeCaretListener(caretListener);
            editor.getContentComponent().removeFocusListener(focusListener);
            document.removeDocumentListener(documentListener);
            try {
                CodeFoldingManager.getInstance(project).releaseFoldings(editor);
            } catch (Throwable ignored) {
            }
            EditorFactory.getInstance().releaseEditor(editor);
        }
    }
}
