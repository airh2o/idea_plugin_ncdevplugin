package com.air.nc5dev.ui;

import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBPasswordField;
import com.intellij.ui.components.JBTextField;

import javax.swing.JButton;
import java.awt.Component;
import java.sql.Connection;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

public final class TemporaryDatabaseDialog extends DialogWrapper {
    private final JBTextField url = new JBTextField(36);
    private final JBTextField user = new JBTextField(20);
    private final JBPasswordField password = new JBPasswordField();
    private final JBTextField driver = new JBTextField(36);

    private TemporaryDatabaseDialog(Project project) {
        super(project);
        setTitle("临时数据库连接");
        setOKButtonText("使用此连接");
        init();
    }

    @Override
    protected JComponent createCenterPanel() {
        DialogForm form = new DialogForm();
        form.addField("JDBC URL", url);
        form.addField("用户名", user);
        form.addField("密码", password);
        form.addField("JDBC 驱动类（可选）", driver);
        return form;
    }

    @Override
    protected ValidationInfo doValidate() {
        if (!url.getText().trim().startsWith("jdbc:")) {
            return new ValidationInfo("请输入以 jdbc: 开头的 JDBC URL", url);
        }
        return null;
    }

    public static JButton button(Project project, Consumer<NCDataSourceVO> useConnection) {
        JButton button = new JButton("临时连接…");
        button.setToolTipText("临时连接只在当前界面使用，且不会写入项目配置");
        button.addActionListener(e -> {
            TemporaryDatabaseDialog dialog = new TemporaryDatabaseDialog(project);
            if (dialog.showAndGet()) {
                useConnection.accept(dialog.connection());
            }
        });
        return button;
    }

    public static JButton testButton(Project project, Supplier<NCDataSourceVO> selection) {
        JButton button = new JButton("测试连接");
        button.addActionListener(e -> testConnection(project, button, selection.get()));
        return button;
    }

    // 在后台验证 JDBC 连接，避免驱动加载或网络延迟阻塞弹框。
    // Validate JDBC connections in the background so driver loading or network latency does not freeze the dialog.
    public static void testConnection(Project project, Component parent, NCDataSourceVO source) {
        if (source == null) {
            Messages.showErrorDialog(project, "请选择数据源或录入临时连接", "测试数据库连接");
            return;
        }
        ConnectionUtil.initDataSourceClass(source, project, parent);
        ProgressManager.getInstance().run(new Task.Backgroundable(project, "正在测试数据库连接", false) {
            private boolean connected;

            @Override
            public void run(ProgressIndicator indicator) {
                try (Connection connection = ConnectionUtil.getConn(source)) {
                    connected = true;
                } catch (Exception e) {
                    connected = false;
                }
            }

            @Override
            public void onSuccess() {
                if (connected) {
                    Messages.showInfoMessage(project, "连接成功", "测试数据库连接");
                } else {
                    Messages.showErrorDialog(project, "连接失败，请检查 JDBC URL、驱动及用户名密码", "测试数据库连接");
                }
            }
        });
    }

    // 在调用方下拉框中替换临时项，让选择即时生效并保留 NC HOME 项。
    // Replace the temporary dropdown entry so the override takes effect immediately while NC HOME entries remain
    // available.
    public static JButton selectorButton(Project project, JComboBox<?> combo) {
        return button(project, connection -> {
            @SuppressWarnings("unchecked")
            JComboBox<Object> choices = (JComboBox<Object>) combo;
            for (int i = choices.getItemCount() - 1; i >= 0; i--) {
                if (choices.getItemAt(i) instanceof TemporaryConnection) {
                    choices.removeItemAt(i);
                }
            }
            TemporaryConnection item = new TemporaryConnection(connection);
            choices.addItem(item);
            choices.setSelectedItem(item);
        });
    }

    public static NCDataSourceVO selected(JComboBox<?> combo, IntFunction<NCDataSourceVO> configured) {
        NCDataSourceVO temporary = temporarySelection(combo);
        return temporary != null ? temporary : combo.getSelectedIndex() >= 0
                ? configured.apply(combo.getSelectedIndex()) : null;
    }

    public static NCDataSourceVO temporarySelection(JComboBox<?> combo) {
        Object selection = combo.getSelectedItem();
        return selection instanceof TemporaryConnection ? ((TemporaryConnection) selection).connection : null;
    }

    // 将密码交给调用功能后清理临时字符数组，避免在输入控件内多保留一份。
    // Clear the temporary character buffer after handing off the password so the input control does not retain
    // another copy.
    private NCDataSourceVO connection() {
        NCDataSourceVO ds = new NCDataSourceVO();
        ds.setDataSourceName("临时连接");
        ds.setDatabaseUrl(url.getText().trim());
        ds.setUser(user.getText().trim());
        char[] secret = password.getPassword();
        try {
            ds.setPassword(new String(secret));
        } finally {
            Arrays.fill(secret, '\0');
            password.setText("");
        }
        ds.setDriverClassName(driver.getText().trim());
        return ds;
    }

    private static final class TemporaryConnection {
        final NCDataSourceVO connection;

        TemporaryConnection(NCDataSourceVO connection) {
            this.connection = connection;
        }

        @Override
        public String toString() {
            return "临时连接";
        }
    }
}
