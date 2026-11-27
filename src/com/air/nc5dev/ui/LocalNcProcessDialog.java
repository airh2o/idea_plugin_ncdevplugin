package com.air.nc5dev.ui;

import com.air.nc5dev.util.NcLocalProcesses;
import com.air.nc5dev.util.idea.LogUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/**
 * 查看系统识别的 NC 进程，确认后可结束选中进程。 Inspect and explicitly terminate a selected NC process.
 */
public final class LocalNcProcessDialog extends DialogWrapper {
    private final Project project;
    private final ProcessModel model = new ProcessModel();
    private final JBTable processes = new AutoFitJBTable(model);
    private final JBTextArea command = new JBTextArea();
    private final JBLabel status = new JBLabel();
    private final JButton refresh = new JButton("刷新");
    private final JButton terminate = new JButton("结束进程…");
    private boolean busy;
    private Future<?> operation;

    public LocalNcProcessDialog(Project project) {
        super(project);
        this.project = project;
        setTitle("本机 NC 进程");
        setCancelButtonText("关闭");
        init();
        reload();
    }

    @NotNull
    @Override
    protected Action[] createActions() {
        return new Action[]{getCancelAction()};
    }

    @Override
    protected JComponent createCenterPanel() {
        processes.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        processes.setAutoCreateRowSorter(true);
        processes.getEmptyText().setText("没有发现本机 NC 进程");
        processes.getSelectionModel().addListSelectionListener(event -> showSelection());
        command.setEditable(false);
        command.setLineWrap(true);
        command.setWrapStyleWord(false);
        command.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, command.getFont().getSize()));
        JPanel detail = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        detail.add(new JBLabel("完整运行命令"), BorderLayout.NORTH);
        detail.add(new JBScrollPane(command), BorderLayout.CENTER);
        JBSplitter split = new JBSplitter(true, 0.62f);
        split.setFirstComponent(new JBScrollPane(processes));
        split.setSecondComponent(detail);

        refresh.addActionListener(event -> reload());
        terminate.addActionListener(event -> terminateSelected());
        terminate.setEnabled(false);
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(6), 0));
        tools.add(refresh);
        tools.add(terminate);
        tools.add(status);
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.add(tools, BorderLayout.NORTH);
        panel.add(split, BorderLayout.CENTER);
        panel.setPreferredSize(JBUI.size(1020, 540));
        return panel;
    }

    private NcLocalProcesses.Entry selected() {
        int row = processes.getSelectedRow();
        return row < 0 ? null : model.rows.get(processes.convertRowIndexToModel(row));
    }

    private void showSelection() {
        NcLocalProcesses.Entry entry = selected();
        String text = entry == null ? "" : entry.command;
        if (!text.equals(command.getText())) {
            command.setText(text);
            command.setCaretPosition(0);
        }
        terminate.setEnabled(!busy && entry != null && entry.started != null && entry.pid != ProcessHandle.current().pid());
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        refresh.setEnabled(!value);
        status.setText(message);
        processes.getEmptyText().setText(value ? message : "没有发现本机 NC 进程");
        showSelection();
    }

    private void reload() {
        if (busy) return;
        setBusy(true, "正在查询系统进程…");
        runOperation(() -> NcLocalProcesses.list(() -> {
            if (Thread.currentThread().isInterrupted()) throw new ProcessCanceledException();
        }), rows -> {
            processes.clearSelection();
            model.rows = rows;
            model.fireTableDataChanged();
            if (processes.getRowCount() > 0) processes.setRowSelectionInterval(0, 0);
            setBusy(false, "找到 " + rows.size() + " 个进程");
        }, error -> {
            setBusy(false, "查询失败：" + error.getMessage());
            LogUtil.error("查询本机 NC 进程失败", error);
        });
    }

    private void terminateSelected() {
        NcLocalProcesses.Entry entry = selected();
        if (busy || entry == null || entry.started == null) return;
        if (Messages.showDialog(project, "强制结束 " + entry.type + "进程 PID " + entry.pid + "？正在处理的请求会中断。",
                "结束 NC 进程", new String[]{"结束进程", "取消"}, 1, Messages.getWarningIcon()) != 0) return;
        setBusy(true, "正在结束 PID " + entry.pid + "…");
        runOperation(() -> {
            NcLocalProcesses.terminate(entry);
            return null;
        }, ignored -> {
            setBusy(false, "进程已退出");
            reload();
        }, error -> {
            setBusy(false, "进程结束失败");
            Messages.showErrorDialog(project, error.getMessage(), "结束 NC 进程");
        });
    }

    private <T> void runOperation(ProcessOperation<T> work, Consumer<T> success, Consumer<Exception> failure) {
        // 对话框打开前发起的非模态回调会被模态窗口挡住，结果直接回到 Swing 事件队列。
        // A non-modal callback queued before showing this dialog can stall behind it; use the Swing event queue.
        operation = ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                T result = work.run();
                SwingUtilities.invokeLater(() -> {
                    if (!isDisposed()) success.accept(result);
                });
            } catch (ProcessCanceledException canceled) {
                SwingUtilities.invokeLater(() -> {
                    if (!isDisposed()) setBusy(false, "操作已取消");
                });
            } catch (IOException | RuntimeException error) {
                SwingUtilities.invokeLater(() -> {
                    if (!isDisposed()) failure.accept(error);
                });
            }
        });
    }

    @Override
    protected void dispose() {
        if (operation != null) operation.cancel(true);
        super.dispose();
    }

    private interface ProcessOperation<T> {
        T run() throws IOException;
    }

    private static final class ProcessModel extends AbstractTableModel {
        private final String[] columns = {"PID", "类型", "Java 程序路径", "NC HOME", "服务器", "端口"};
        List<NcLocalProcesses.Entry> rows = List.of();

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column == 0 ? Long.class : String.class;
        }

        @Override
        public Object getValueAt(int row, int column) {
            NcLocalProcesses.Entry entry = rows.get(row);
            switch (column) {
                case 0:
                    return entry.pid;
                case 1:
                    return entry.type;
                case 2:
                    return entry.java;
                case 3:
                    return entry.home.isBlank() ? "未报告" : entry.home;
                case 4:
                    return entry.host;
                default:
                    return entry.port;
            }
        }
    }
}
