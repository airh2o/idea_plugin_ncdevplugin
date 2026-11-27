package com.air.nc5dev.ui.logtail;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * 实时日志 Tail 监控弹窗（非模态，可边看日志边操作 IDE）。
 */
public class LogTailDialog extends DialogWrapper {
    public static volatile LogTailDialog me;

    private final LogTailPanel panel;
    private volatile boolean closed;

    public LogTailDialog(Project project) {
        super(project, false);
        setTitle("实时日志跟踪 (Tail)");
        panel = new LogTailPanel(project);
        init();
        me = this;
    }

    @Nullable
    @Override
    protected JComponent createCenterPanel() {
        return panel;
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return panel;
    }

    @Override
    protected String getDimensionServiceKey() {
        return getClass().getName();
    }

    public boolean isClosed() {
        return closed;
    }

    @Override
    public void dispose() {
        closed = true;
        if (me == this) me = null;
        panel.dispose();
        super.dispose();
    }
}
