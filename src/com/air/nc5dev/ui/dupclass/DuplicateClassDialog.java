package com.air.nc5dev.ui.dupclass;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.air.nc5dev.util.DuplicateClassScanner;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.*;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.JComponent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 全限定名重复类检测弹窗。
 */
public class DuplicateClassDialog extends DialogWrapper {
    public static volatile DuplicateClassDialog me;
    private static final String CFG_EXCLUDE_DIRS = "nc.dupclass.excludeDirs";

    private final Project project;
    private final JBTextField textRoot = new JBTextField();
    private final JBTextField textFilter = new JBTextField();
    private final JBTextField textExcludeDirs = new JBTextField();
    private final JBCheckBox checkRealOnly = new JBCheckBox("只看真正源码重复（≥2 份在 src 树）", true);
    private final JButton buttonScan = new JButton("开始扫描");
    private final JBLabel status = new JBLabel("就绪");
    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"序号", "全限定类名", "份数", "内容", "路径", "行数", "类型"}, 0) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final AutoFitJBTable table = new AutoFitJBTable(model);

    private DuplicateClassScanner.Result result;
    private final List<Object[]> rows = new ArrayList<>();
    private volatile boolean closed;

    public DuplicateClassDialog(Project project) {
        super(project, false);
        this.project = project;
        setTitle("重复类 / 类冲突检测");
        init();
        me = this;
        initDefaults();
    }

    private void initDefaults() {
        String base = project != null && project.getBasePath() != null
                ? project.getBasePath() : System.getProperty("user.home");
        textRoot.setText(base);
        textFilter.getEmptyText().setText("过滤类名/路径（支持中文、拼音、首字母）");
        textExcludeDirs.setText(PropertiesComponent.getInstance().getValue(CFG_EXCLUDE_DIRS, ""));
    }

    @Nullable
    @Override
    protected JComponent createCenterPanel() {
        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;

        DialogForm.addControl(form, new JBLabel("扫描根目录:"), 0, row, 1);
        JPanel rootPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        textRoot.setColumns(38);
        rootPanel.add(textRoot);
        JButton buttonChoose = new JButton("选择…");
        buttonChoose.addActionListener(e -> chooseRoot());
        rootPanel.add(buttonChoose);
        DialogForm.addInput(form, rootPanel, 1, row, 0);
        row++;

        DialogForm.addControl(form, new JBLabel("过滤:"), 0, row, 1);
        textFilter.setColumns(24);
        textFilter.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) {
                applyFilter();
            }

            public void removeUpdate(DocumentEvent e) {
                applyFilter();
            }

            public void changedUpdate(DocumentEvent e) {
                applyFilter();
            }
        });
        JPanel filterPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        filterPanel.add(textFilter);
        filterPanel.add(checkRealOnly);
        DialogForm.addInput(form, filterPanel, 1, row, 0);
        row++;

        DialogForm.addControl(form, new JBLabel("排除文件夹:"), 0, row, 1);
        textExcludeDirs.setColumns(24);
        textExcludeDirs.getEmptyText().setText("多个用 ; 或 ； 隔开，按文件夹名/路径排除，如 target;build;test");
        JPanel excludePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        excludePanel.add(textExcludeDirs);
        DialogForm.addInput(form, excludePanel, 1, row, 0);
        row++;

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttonScan.addActionListener(e -> startScan());
        actions.add(buttonScan);
        JButton buttonExport = new JButton("导出 Markdown 报告…");
        buttonExport.addActionListener(e -> exportReport());
        actions.add(buttonExport);
        JButton buttonCopy = new JButton("复制选中类名");
        buttonCopy.addActionListener(e -> copySelected());
        actions.add(buttonCopy);
        DialogForm.addControl(form, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(form, actions, 1, row, 0);
        row++;

        DialogForm.addControl(form, new JBLabel("状态:"), 0, row, 1);
        DialogForm.addInput(form, status, 1, row, 0);
        row++;

        DialogForm.addControl(form, new JBLabel("重复类列表:"), 0, row, 1);
        row++;

        table.setRowSorter(new TableRowSorter<>(model));
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] widths = {55, 320, 55, 100, 420, 60, 80};
        for (int i = 0; i < widths.length && i < model.getColumnCount(); i++) {
            TableColumn c = table.getColumnModel().getColumn(i);
            c.setPreferredWidth(JBUI.scale(widths[i]));
        }
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (!javax.swing.SwingUtilities.isRightMouseButton(e)) return;
                int vr = table.rowAtPoint(e.getPoint());
                if (vr < 0) return;
                table.setRowSelectionInterval(vr, vr);
                JPopupMenu menu = new JPopupMenu();
                JMenuItem open = new JMenuItem("打开源码/文件");
                open.addActionListener(ev -> openRow(table.convertRowIndexToModel(vr)));
                menu.add(open);
                JMenuItem copy = new JMenuItem("复制类名");
                copy.addActionListener(ev -> copySelected());
                menu.add(copy);
                menu.show(e.getComponent(), e.getX(), e.getY());
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    int vr = table.rowAtPoint(e.getPoint());
                    if (vr >= 0) openRow(table.convertRowIndexToModel(vr));
                }
            }
        });
        JBScrollPane scroll = DialogForm.scroll(table);

        JBPanel root = new JBPanel(new BorderLayout());
        root.add(form, BorderLayout.NORTH);
        root.add(scroll, BorderLayout.CENTER);
        return root;
    }

    private void chooseRoot() {
        JFileChooser chooser = new JFileChooser(textRoot.getText());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(getContentPane()) != JFileChooser.APPROVE_OPTION) return;
        textRoot.setText(chooser.getSelectedFile().getAbsolutePath());
    }

    /** 解析排除文件夹：中英文分号分隔，去空、去首尾斜杠、转小写。 */
    private java.util.Set<String> parseExcludeDirs(String text) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        if (text == null || text.isEmpty()) return out;
        for (String part : text.split("[;；]")) {
            String item = part.trim();
            while (item.startsWith("/") || item.startsWith("\\")) item = item.substring(1);
            while (item.endsWith("/") || item.endsWith("\\")) item = item.substring(0, item.length() - 1);
            if (!item.isEmpty()) out.add(item.toLowerCase(java.util.Locale.ROOT));
        }
        return out;
    }

    private void startScan() {
        String rootText = textRoot.getText().trim();
        File root = new File(rootText);
        if (!root.isDirectory()) {
            setStatus("扫描根目录不存在或不是文件夹");
            return;
        }
        java.util.Set<String> excludes = parseExcludeDirs(textExcludeDirs.getText());
        PropertiesComponent.getInstance().setValue(CFG_EXCLUDE_DIRS, textExcludeDirs.getText());
        final java.util.Set<String> excludesForScan = excludes;
        buttonScan.setEnabled(false);
        setStatus("正在扫描…");
        ProgressManager.getInstance().run(new Task.Backgroundable(project, "重复类检测", true) {
            private DuplicateClassScanner.Result scanned;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                scanned = DuplicateClassScanner.scan(root, indicator, excludesForScan);
            }

            @Override
            public void onSuccess() {
                result = scanned;
                refreshRows();
                buttonScan.setEnabled(true);
                setStatus("扫描完成：Java " + result.totalJava + " 个，重复类 "
                        + result.duplicates.size() + " 个，真正源码重复 "
                        + DuplicateClassScanner.realSourceDuplicates(result).size() + " 个"
                        + (excludesForScan.isEmpty() ? "" : "，已排除 " + excludesForScan.size() + " 个文件夹"));
            }

            @Override
            public void onCancel() {
                buttonScan.setEnabled(true);
                setStatus("已取消扫描");
            }
        });
    }

    private void refreshRows() {
        rows.clear();
        if (result != null) {
            Map<String, List<DuplicateClassScanner.Occurrence>> data = checkRealOnly.isSelected()
                    ? DuplicateClassScanner.realSourceDuplicates(result) : result.duplicates;
            List<String> keys = new ArrayList<>(data.keySet());
            Collections.sort(keys);
            for (String key : keys) {
                List<DuplicateClassScanner.Occurrence> occs = data.get(key);
                boolean same = occs.stream().map(o -> o.md5).distinct().count() <= 1;
                for (DuplicateClassScanner.Occurrence o : occs) {
                    rows.add(new Object[]{rows.size() + 1, key, occs.size(),
                            same ? "内容相同" : "内容不同", o.path, o.lines, o.kind});
                }
            }
        }
        SwingUtilities.invokeLater(this::applyFilter);
    }

    private void applyFilter() {
        String q = textFilter.getText() == null ? "" : textFilter.getText().trim().toLowerCase();
        model.setRowCount(0);
        for (Object[] r : rows) {
            String key = String.valueOf(r[1]);
            String path = String.valueOf(r[4]);
            boolean hit = q.isEmpty()
                    || key.toLowerCase().contains(q)
                    || path.toLowerCase().contains(q)
                    || com.air.nc5dev.util.PinyinSearchUtil.searchable(key).contains(q);
            if (hit) model.addRow(r);
        }
    }

    private void openRow(int modelRow) {
        if (modelRow < 0 || modelRow >= model.getRowCount()) return;
        Object pathValue = model.getValueAt(modelRow, 4);
        if (pathValue == null) return;
        String root = textRoot.getText().trim();
        String rel = String.valueOf(pathValue);
        File file = new File(root, rel);
        if (!file.isFile()) {
            setStatus("文件不存在：" + file.getAbsolutePath());
            return;
        }
        com.air.nc5dev.util.idea.ProjectUtil.openFile(project, file.getAbsolutePath(), 1, 1);
    }

    private void copySelected() {
        StringBuilder sb = new StringBuilder();
        for (int vr : table.getSelectedRows()) {
            Object v = model.getValueAt(table.convertRowIndexToModel(vr), 1);
            if (v != null) sb.append(v).append('\n');
        }
        if (sb.length() == 0) {
            setStatus("请先选中表格行");
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(sb.toString()), null);
        setStatus("已复制 " + table.getSelectedRows().length + " 个类名");
    }

    private void exportReport() {
        if (result == null) {
            setStatus("请先执行扫描");
            return;
        }
        JFileChooser chooser = new JFileChooser(project == null ? null : project.getBasePath());
        chooser.setSelectedFile(new File("重复Java类检查报告.md"));
        if (chooser.showSaveDialog(getContentPane()) != JFileChooser.APPROVE_OPTION) return;
        try {
            Files.write(chooser.getSelectedFile().toPath(),
                    DuplicateClassScanner.toMarkdown(result, textRoot.getText()).getBytes(StandardCharsets.UTF_8));
            setStatus("已导出：" + chooser.getSelectedFile().getAbsolutePath());
        } catch (Throwable e) {
            setStatus("导出失败：" + e.getMessage());
        }
    }

    private void setStatus(String text) {
        Runnable r = () -> status.setText(text);
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    public boolean isClosed() {
        return closed;
    }

    @Override
    public void dispose() {
        closed = true;
        if (me == this) me = null;
        super.dispose();
    }
}
