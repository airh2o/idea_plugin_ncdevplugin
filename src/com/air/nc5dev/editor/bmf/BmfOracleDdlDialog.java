package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import java.util.ArrayList;
import java.util.List;

final class BmfOracleDdlDialog extends DialogWrapper {
    private final Project project;
    private final BmfOracleDdl ddl;
    private final List<NCDataSourceVO> sources;
    private final JButton selector = new JButton();
    private final JBLabel target = new JBLabel();
    private NCDataSourceVO source;

    private BmfOracleDdlDialog(Project project, BmfOracleDdl ddl) {
        super(project);
        this.project = project;
        this.ddl = ddl;
        sources = NCPropXmlUtil.readDataSources(project);
        int index = NCPropXmlUtil.getDefaultDataSourceIndex(project, sources);
        select(index < 0 ? null : sources.get(index));
        setTitle("确认执行 Oracle 建表语句");
        setOKButtonText("确认执行");
        setCancelButtonText("取消");
        getOKAction().putValue(DEFAULT_ACTION, Boolean.FALSE);
        getCancelAction().putValue(DEFAULT_ACTION, Boolean.TRUE);
        init();
    }

    static void open(Project project, BmfOracleDdl ddl, Action action) {
        BmfOracleDdlDialog confirmation;
        try {
            confirmation = new BmfOracleDdlDialog(project, ddl);
        } catch (RuntimeException error) {
            notice(project, error.getMessage(), "读取数据源失败");
            return;
        }
        if (!confirmation.showAndGet()) return;
        NCDataSourceVO source = confirmation.source;
        action.setEnabled(false);
        new Task.Backgroundable(project, "执行 Oracle 建表语句", true) {
            private final List<String> created = new ArrayList<>();

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try (var connection = ConnectionUtil.getConn(source)) {
                    ddl.execute(connection, indicator, created);
                } catch (ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            @Override
            public void onSuccess() {
                notice(project, "已创建 " + created.size() + " 张表\n" + String.join("、", created), "建表完成");
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                LogUtil.error("执行 Oracle 建表语句失败", error);
                notice(project, error.getMessage() + createdMessage(), "建表失败");
            }

            @Override
            public void onCancel() {
                notice(project, "已停止后续建表语句" + createdMessage(), "建表取消");
            }

            @Override
            public void onFinished() {
                action.setEnabled(true);
            }

            private String createdMessage() {
                return "\n已确认创建的表（会保留）：" + (created.isEmpty() ? "无" : String.join("、", created));
            }
        }.queue();
    }

    @Override
    protected JComponent createCenterPanel() {
        // 选择明确的数据源后才确认执行。 Confirm against an explicit configured or temporary Oracle source.
        selector.addActionListener(event -> {
            JPopupMenu menu = new JPopupMenu();
            for (NCDataSourceVO option : sources) {
                JMenuItem item = new JMenuItem(caption(option));
                item.addActionListener(chosen -> select(option));
                menu.add(item);
            }
            if (sources.isEmpty()) {
                JMenuItem empty = new JMenuItem("没有已配置的数据源");
                empty.setEnabled(false);
                menu.add(empty);
            }
            menu.show(selector, 0, selector.getHeight());
        });
        DialogForm form = new DialogForm();
        form.addField("数据源", selector, TemporaryDatabaseDialog.button(project, this::select));
        form.addField("连接目标", target);
        JBTextArea tables = new JBTextArea(ddl.tableNames(), 3, 45);
        tables.setLineWrap(true);
        tables.setEditable(false);
        form.addStackedField("待建表", DialogForm.scroll(tables));
        form.addRow(new JBLabel("Oracle DDL 会隐式提交。中途失败时，已创建的表会保留。"));
        return form;
    }

    @Override
    protected ValidationInfo doValidate() {
        if (source == null || source.getDatabaseUrl() == null
                || !source.getDatabaseUrl().strip().regionMatches(true, 0, "jdbc:oracle:", 0, 12)) {
            return new ValidationInfo("请选择或录入 Oracle 数据源", selector);
        }
        return null;
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return getButton(getCancelAction());
    }

    private void select(NCDataSourceVO selection) {
        source = selection;
        selector.setText(caption(selection));
        String url = selection == null ? "" : selection.getDatabaseUrl();
        int host = url == null ? -1 : url.lastIndexOf('@');
        if (host < 0) target.setText("—");
        else target.setText(url.substring(host + 1).split("\\?", 2)[0]);
    }

    private static String caption(NCDataSourceVO source) {
        return source == null ? "选择数据源…" : source.getDataSourceName() + " / " + source.getUser();
    }

    /** 非模态提示框：替代模态 Messages.showErrorDialog/showInfoMessage，不阻断流程。 */
    private static void notice(Project project, String message, String title) {
        DialogWrapper dialog = new DialogWrapper(project) {
            {
                setModal(false);
                setTitle(title);
                setOKButtonText("确定");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                JPanel panel = new JPanel(new java.awt.BorderLayout(0, JBUI.scale(6)));
                JBTextArea area = new JBTextArea(message == null ? "" : message);
                area.setEditable(false);
                area.setLineWrap(true);
                area.setWrapStyleWord(true);
                panel.add(new JScrollPane(area), java.awt.BorderLayout.CENTER);
                return panel;
            }

            @Override
            protected Action[] createActions() {
                return new Action[]{getOKAction()};
            }
        };
        dialog.show();
    }
}
