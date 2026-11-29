package com.air.nc5dev.editor.bmf;

import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;

final class BmfGeneratedFilesDialog extends DialogWrapper {
    private final Project project;
    private final Map<String, String> files;
    private final BmfOracleDdl ddl;
    private final JComboBox<String> names;
    private final JBTextArea preview = new JBTextArea();

    BmfGeneratedFilesDialog(Project project, String title, Map<String, String> files) {
        this(project, title, files, null);
    }

    BmfGeneratedFilesDialog(Project project, String fileName, BmfOracleDdl ddl) {
        this(project, "生成 Oracle 建表语句", Map.of(fileName, ddl.script()), ddl);
    }

    private BmfGeneratedFilesDialog(Project project, String title, Map<String, String> files, BmfOracleDdl ddl) {
        super(project);
        setModal(false);
        this.project = project;
        this.files = files;
        this.ddl = ddl;
        names = files.size() > 1 ? new JComboBox<>(files.keySet().toArray(new String[0])) : null;
        setTitle(title);
        setOKButtonText("导出生成文件…");
        setCancelButtonText("关闭");
        init();
        showCurrentFile();
    }

    @Override
    protected Action[] createActions() {
        if (ddl == null) return super.createActions();
        // 建表预览添加单独的执行入口，仍保留原有导出和复制。
        // Add an execution action to DDL previews while keeping export and clipboard actions available.
        Action execute = new AbstractAction("直接执行") {
            @Override
            public void actionPerformed(ActionEvent event) {
                BmfOracleDdlDialog.open(project, ddl, this);
            }
        };
        return new Action[]{getOKAction(), execute, getCancelAction()};
    }

    @Override
    protected JComponent createCenterPanel() {
        preview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.scale(13)));
        preview.setEditable(false);
        if (names != null) names.addActionListener(event -> showCurrentFile());
        JButton copy = new JButton("复制当前内容");
        copy.addActionListener(event -> CopyPasteManager.getInstance().setContents(new StringSelection(preview.getText())));
        JPanel top = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        top.add(names == null ? new JBLabel(currentFileName()) : names, BorderLayout.CENTER);
        top.add(copy, BorderLayout.EAST);
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.add(top, BorderLayout.NORTH);
        panel.add(new JBScrollPane(preview), BorderLayout.CENTER);
        panel.setPreferredSize(JBUI.size(900, 580));
        return panel;
    }

    /** 非模态提示框：替代模态 Messages.showErrorDialog，不阻断流程。 */
    private void notice(String message, String title) {
        DialogWrapper dialog = new DialogWrapper(project) {
            {
                setModal(false);
                setTitle(title);
                setOKButtonText("确定");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
                JBTextArea area = new JBTextArea(message == null ? "" : message);
                area.setEditable(false);
                area.setLineWrap(true);
                area.setWrapStyleWord(true);
                panel.add(new JBScrollPane(area), BorderLayout.CENTER);
                return panel;
            }

            @Override
            protected Action[] createActions() {
                return new Action[]{getOKAction()};
            }
        };
        dialog.show();
    }

    private void showCurrentFile() {
        preview.setText(files.get(currentFileName()));
        preview.setCaretPosition(0);
    }

    private String currentFileName() {
        return names == null ? files.keySet().stream().findFirst().orElse("") : (String) names.getSelectedItem();
    }

    @Override
    protected void doOKAction() {
        JFileChooser chooser = new JFileChooser(project.getBasePath());
        chooser.setDialogTitle("选择生成文件的目录");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showSaveDialog(getContentPane()) != JFileChooser.APPROVE_OPTION) return;
        Path root = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        try {
            // 先检查所有目标，再用 CREATE_NEW 写出，保护同名源文件和 SQL。
            // Preflight all paths and use CREATE_NEW so existing sources and SQL files are preserved.
            for (String path : files.keySet()) {
                Path target = root.resolve(path).normalize();
                if (!target.startsWith(root) || Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    throw new IllegalArgumentException("目标文件已存在或路径无效：" + target);
                }
            }
            for (Map.Entry<String, String> entry : files.entrySet()) {
                Path target = root.resolve(entry.getKey());
                Files.createDirectories(target.getParent());
                Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            }
            super.doOKAction();
        } catch (Exception error) {
            notice(error.getMessage(), "生成文件导出失败");
        }
    }
}
