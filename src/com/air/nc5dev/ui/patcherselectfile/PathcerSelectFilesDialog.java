package com.air.nc5dev.ui.patcherselectfile;

import com.air.nc5dev.ui.PatcherDialog;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.vo.PatcherSelectFileVO;
import com.intellij.ide.projectView.ProjectView;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.tangsu.mstsc.ui.BaseSimpleListTable;

import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.RowFilter;
import javax.swing.event.DocumentEvent;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class PathcerSelectFilesDialog extends DialogWrapper {
    private final Project project;
    private final SearchTextField filter = new SearchTextField(false);
    private final JBLabel summary = new JBLabel();
    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"名称", "工程相对路径", "源文件路径", "备注", "优先级", "状态"}, 0) {
        @Override
        public Class<?> getColumnClass(int column) {
            return column == 4 ? Integer.class : String.class;
        }
    };
    private final BaseSimpleListTable table = new BaseSimpleListTable(model);
    private final JButton editMemo = new JButton("批量备注");
    private final JButton remove = new JButton("移出选中");
    private final JButton copy = new JButton("复制源路径");
    private final JButton export = new JButton("打开导出 / 预览");
    private List<PatcherSelectFileVO> entries = List.of();

    public PathcerSelectFilesDialog(Project project) {
        super(project);
        this.project = project;
        setTitle("指定补丁文件清单");
        setOKButtonText("关闭");
        init();
        reload();
    }

    @NotNull
    @Override
    protected Action[] createActions() {
        return new Action[]{getOKAction()};
    }

    @Override
    protected JComponent createCenterPanel() {
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);
        table.setAutoResizeMode(BaseSimpleListTable.AUTO_RESIZE_OFF);
        table.getEmptyText().setText("从项目树右键加入，或点击「添加文件 / 目录」");
        int[] widths = {155, 245, 300, 160, 70, 75};
        for (int i = 0; i < widths.length; i++)
            table.getColumnModel().getColumn(i).setPreferredWidth(JBUI.scale(widths[i]));
        table.getSelectionModel().addListSelectionListener(event -> refreshStatus());
        table.addMouseListener(new PatcherSelectFilesTableMouseListenerImpl(this));
        sorter.addRowSorterListener(event -> refreshStatus());
        filter.getTextEditor().getEmptyText().setText("筛选名称、路径、备注或状态");
        filter.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent event) {
                String text = filter.getText().trim();
                sorter.setRowFilter(text.isEmpty() ? null : RowFilter.regexFilter("(?iu)" + Pattern.quote(text)));
                table.getEmptyText().setText(text.isEmpty() ? "清单为空" : "没有匹配的文件");
            }
        });

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0));
        JButton add = new JButton("添加文件 / 目录");
        add.addActionListener(event -> addFiles());
        editMemo.addActionListener(event -> editMemo());
        remove.addActionListener(event -> removeSelected());
        copy.addActionListener(event -> copyPaths());
        export.addActionListener(event -> openExport());
        JButton reload = new JButton("刷新");
        reload.addActionListener(event -> reload());
        actions.add(add);
        actions.add(editMemo);
        actions.add(remove);
        actions.add(copy);
        actions.add(export);
        actions.add(reload);
        JPanel toolbar = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        toolbar.add(filter, BorderLayout.NORTH);
        toolbar.add(actions, BorderLayout.CENTER);
        JPanel body = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        body.setPreferredSize(JBUI.size(950, 450));
        body.add(toolbar, BorderLayout.NORTH);
        body.add(new JBScrollPane(table), BorderLayout.CENTER);
        body.add(summary, BorderLayout.SOUTH);
        return body;
    }

    @Override
    protected String getDimensionServiceKey() {
        return getClass().getName();
    }

    BaseSimpleListTable getTable() {
        return table;
    }

    Project getProject() {
        return project;
    }

    void reload() {
        try {
            entries = PatcherDialog.getForceAddSelectFiles(project);
            model.setRowCount(0);
            for (PatcherSelectFileVO entry : entries) {
                String path = entry.getPath();
                String relative = FileUtil.getRelativePath(project.getBasePath(), path, '/');
                model.addRow(new Object[]{new File(path).getName(), relative, path, entry.getMemo(), entry.getSort(),
                        status(path)});
            }
            refreshStatus();
        } catch (RuntimeException error) {
            LogUtil.error("无法读取指定补丁清单", error);
            summary.setText("清单读取失败，请查看插件日志");
        }
    }

    // 保留缺失文件对应的记录，并显示状态供用户筛查和移除。
    // Keep missing paths visible with a status so users can filter and remove them.
    private static String status(String path) {
        try {
            Path file = Path.of(path);
            if (Files.isDirectory(file)) return "目录";
            return Files.isRegularFile(file) ? "文件" : "源文件缺失";
        } catch (InvalidPathException unused) {
            return "路径无效";
        }
    }

    private void refreshStatus() {
        int count = table.getSelectedRowCount();
        editMemo.setEnabled(count > 0);
        remove.setEnabled(count > 0);
        copy.setEnabled(count > 0);
        export.setEnabled(!entries.isEmpty());
        summary.setText("共 " + entries.size() + " 项 · 当前显示 " + table.getRowCount() + " 项 · 已选 " + count + " 项");
    }

    private List<PatcherSelectFileVO> selectedFiles() {
        List<PatcherSelectFileVO> selected = new ArrayList<>();
        // 排序和筛选后的行号需映射回原记录。 Map sorted and filtered row indices back to the stored entries.
        for (int row : table.getSelectedRows()) {
            selected.add(entries.get(table.convertRowIndexToModel(row)));
        }
        return selected;
    }

    private void addFiles() {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, true, true, true, false, true);
        descriptor.setTitle("加入指定补丁清单");
        VirtualFile start = LocalFileSystem.getInstance().findFileByPath(project.getBasePath());
        VirtualFile[] files = FileChooser.chooseFiles(descriptor, project, start);
        if (files.length == 0) return;
        List<PatcherSelectFileVO> additions = Arrays.stream(files).filter(VirtualFile::isInLocalFileSystem)
                .map(file -> PatcherSelectFileVO.builder().file(file).path(file.getPath()).build())
                .collect(Collectors.toList());
        int added = PatcherDialog.addForceAddSelectFiles(project, additions);
        reload();
        summary.setText("已加入 " + added + " 项 · 已在清单中的 " + (additions.size() - added)
                + " 项已跳过 · 共 " + entries.size() + " 项");
    }

    void openSelected() {
        List<PatcherSelectFileVO> files = selectedFiles();
        if (files.isEmpty()) return;
        String path = files.get(0).getPath();
        VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByPath(path);
        if (file == null) {
            summary.setText("源文件缺失 · " + path);
        } else if (file.isDirectory()) {
            ProjectView.getInstance(project).select(file, file, true);
        } else {
            FileEditorManager.getInstance(project).openFile(file, true);
        }
    }

    void editMemo() {
        List<PatcherSelectFileVO> files = selectedFiles();
        if (files.isEmpty()) return;
        String memo = Messages.showInputDialog(project, "为选中的 " + files.size() + " 项设置备注",
                "编辑补丁备注", null, Objects.toString(files.get(0).getMemo(), ""), null);
        if (memo != null) editSelection(files, entry -> entry.setMemo(memo));
    }

    void setPriority() {
        List<PatcherSelectFileVO> files = selectedFiles();
        if (files.isEmpty()) return;
        String text = Messages.showInputDialog(project, "输入整数，数值大的条目排在前面", "设置补丁优先级",
                null, files.get(0).getSort().toString(), null);
        if (text == null) return;
        try {
            int priority = Integer.parseInt(text.trim());
            editSelection(files, entry -> entry.setSort(priority));
        } catch (NumberFormatException error) {
            Messages.showErrorDialog(project, "请输入有效整数", "设置补丁优先级");
        }
    }

    private void editSelection(List<PatcherSelectFileVO> selection, Consumer<PatcherSelectFileVO> change) {
        Set<String> paths =
                selection.stream().map(row -> PatcherDialog.patchSelectionKey(row.getPath())).collect(Collectors.toSet());
        List<PatcherSelectFileVO> current = PatcherDialog.getForceAddSelectFiles(project);
        current.stream().filter(row -> paths.contains(PatcherDialog.patchSelectionKey(row.getPath()))).forEach(change);
        PatcherDialog.setSelectFiles(project, current);
        reload();
    }

    void sortByMemo() {
        List<PatcherSelectFileVO> files = PatcherDialog.getForceAddSelectFiles(project);
        files.sort(Comparator.comparingInt(PatcherSelectFileVO::getSort).reversed()
                .thenComparing(file -> Objects.toString(file.getMemo(), "")));
        PatcherDialog.setSelectFiles(project, files);
        table.getRowSorter().setSortKeys(List.of());
        reload();
    }

    void removeSelected() {
        List<String> paths = selectedFiles().stream().map(PatcherSelectFileVO::getPath).collect(Collectors.toList());
        if (paths.isEmpty()) return;
        PatcherDialog.removeForceAddSelectPaths(project, paths);
        reload();
    }

    void clear() {
        if (Messages.showYesNoDialog(project, "清空此项目的指定补丁清单？", "清空补丁清单",
                Messages.getQuestionIcon()) == Messages.YES) {
            PatcherDialog.clearForceAddSelectFile(project);
            reload();
        }
    }

    void copyPaths() {
        String paths =
                selectedFiles().stream().map(PatcherSelectFileVO::getPath).collect(Collectors.joining(System.lineSeparator()));
        if (paths.isEmpty()) return;
        CopyPasteManager.getInstance().setContents(new StringSelection(paths));
        summary.setText("已复制 " + table.getSelectedRowCount() + " 项源路径");
    }

    private void openExport() {
        AnActionEvent event = AnActionEvent.createFromDataContext("PatchSelection", new Presentation(),
                SimpleDataContext.getProjectContext(project));
        PatcherDialog dialog = new PatcherDialog(event);
        if (dialog.showAndGet(true)) dialog.onOK();
    }
}
