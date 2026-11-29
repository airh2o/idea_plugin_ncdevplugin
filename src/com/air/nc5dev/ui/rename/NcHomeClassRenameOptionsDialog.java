package com.air.nc5dev.ui.rename;

import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 「根据源码重命名 HOME 中 class 文件」的范围选项界面。 <br>
 * 重命名与回滚两个入口共用；勾选后点确定才执行，取消则不执行任何操作。 <br>
 *
 * @author 唐粟 Email:209308343@qq.com
 */
public class NcHomeClassRenameOptionsDialog extends DialogWrapper {
    private final boolean restore;
    private final List<Path> dirs = new ArrayList<>();
    private final DefaultTableModel dirModel;
    private final JBTable dirTable;
    private final JBCheckBox checkClient = new JBCheckBox("client", true);
    private final JBCheckBox checkPublic = new JBCheckBox("public", true);
    private final JBCheckBox checkPrivate = new JBCheckBox("private", true);

    public NcHomeClassRenameOptionsDialog(Project project, boolean restore) {
        super(project);
        this.restore = restore;
        setTitle(restore ? "回滚 HOME 文件重命名 - 选择范围" : "重命名 HOME 文件 - 选择范围");
        setOKButtonText("确定");
        setCancelButtonText("取消");

        dirs.addAll(collectDirs(project));
        dirModel = new DefaultTableModel(new Object[]{"", "目录"}, 0) {
            @Override
            public Class<?> getColumnClass(int column) {
                return column == 0 ? Boolean.class : Object.class;
            }

            @Override
            public boolean isCellEditable(int row, int column) {
                return column == 0;
            }
        };
        for (Path dir : dirs) {
            dirModel.addRow(new Object[]{Boolean.TRUE, dir.toString()});
        }
        dirTable = new JBTable(dirModel);
        dirTable.setShowGrid(false);
        dirTable.setPreferredScrollableViewportSize(JBUI.size(520, 240));
        if (dirTable.getColumnModel().getColumnCount() > 0) {
            dirTable.getColumnModel().getColumn(0).setPreferredWidth(JBUI.scale(48));
        }
        installDirTablePopupMenu();
        init();
    }

    /**
     * 表格右键菜单：全选 / 反选 / 全不选，作用于勾选列（第 0 列）的所有行。
     */
    private void installDirTablePopupMenu() {
        dirTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeShowPopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShowPopup(e);
            }

            private void maybeShowPopup(MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                JPopupMenu menu = new JPopupMenu();
                menu.add(menuItem("全选", () -> setAllChecked(true)));
                menu.add(menuItem("反选", NcHomeClassRenameOptionsDialog.this::invertChecked));
                menu.add(menuItem("全不选", () -> setAllChecked(false)));
                menu.show(e.getComponent(), e.getX(), e.getY());
            }
        });
    }

    private static JMenuItem menuItem(String title, Runnable command) {
        JMenuItem item = new JMenuItem(title);
        item.addActionListener(e -> command.run());
        return item;
    }

    private void setAllChecked(boolean checked) {
        stopTableEditing();
        for (int row = 0; row < dirModel.getRowCount(); row++) {
            dirModel.setValueAt(checked, row, 0);
        }
    }

    private void invertChecked() {
        stopTableEditing();
        for (int row = 0; row < dirModel.getRowCount(); row++) {
            dirModel.setValueAt(!Boolean.TRUE.equals(dirModel.getValueAt(row, 0)), row, 0);
        }
    }

    private void stopTableEditing() {
        if (dirTable.isEditing() && dirTable.getCellEditor() != null) {
            dirTable.getCellEditor().stopCellEditing();
        }
    }

    @NotNull
    @Override
    protected JComponent createCenterPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.add(new JLabel(restore ? "勾选要回滚的范围（默认全部）：" : "勾选要重命名的范围（默认全部）："),
                BorderLayout.NORTH);

        JPanel tableWrap = new JPanel(new BorderLayout());
        tableWrap.add(new JBScrollPane(dirTable), BorderLayout.CENTER);
        panel.add(tableWrap, BorderLayout.CENTER);

        JPanel flags = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(12), 0));
        flags.add(new JLabel("部署层级："));
        flags.add(checkClient);
        flags.add(checkPublic);
        flags.add(checkPrivate);
        panel.add(flags, BorderLayout.SOUTH);
        return panel;
    }

    /**
     * 用户勾选的 HOME 子目录（绝对路径）；取消勾选的目录不会被处理。
     */
    public List<Path> selectedDirs() {
        stopTableEditing();
        List<Path> selected = new ArrayList<>();
        for (int row = 0; row < dirModel.getRowCount(); row++) {
            if (Boolean.TRUE.equals(dirModel.getValueAt(row, 0))) {
                selected.add(dirs.get(row));
            }
        }
        return selected;
    }

    public boolean includeClient() {
        return checkClient.isSelected();
    }

    public boolean includePublic() {
        return checkPublic.isSelected();
    }

    public boolean includePrivate() {
        return checkPrivate.isSelected();
    }

    /**
     * 收集 home/modules、home/hotwebs、home/external 下的直接子目录。
     */
    private static List<Path> collectDirs(Project project) {
        List<Path> result = new ArrayList<>();
        File home = ProjectNCConfigUtil.getNCHome(project);
        if (home == null || !home.isDirectory()) {
            return result;
        }
        Path homePath = null;
        try {
            homePath = home.getCanonicalFile().toPath();
        } catch (IOException ignored) {
            homePath = home.toPath().toAbsolutePath().normalize();
        }
        for (String base : List.of("modules", "hotwebs", "external")) {
            Path basePath = homePath.resolve(base);
            if (!Files.isDirectory(basePath)) {
                continue;
            }
            try (Stream<Path> stream = Files.list(basePath)) {
                List<Path> children = new ArrayList<>();
                stream.filter(Files::isDirectory).forEach(children::add);
                children.sort(Comparator.comparing(Path::toString));
                result.addAll(children);
            } catch (IOException ignored) {
                // 某个基础目录不可读时跳过，不影响其它目录展示。
            }
        }
        return result;
    }
}
