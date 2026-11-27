package com.air.nc5dev.ui.testopenapi;

import com.air.nc5dev.ui.DialogForm;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.credentialStore.Credentials;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPasswordField;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.DefaultListModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public final class NccOpenApiDialog extends DialogWrapper {
    private final Project project;
    private final PropertiesComponent preferences;
    private final JComboBox<Profile> profiles = new JComboBox<>();
    private final JBTextField base = new JBTextField(34);
    private final JBTextField path = new JBTextField(36);
    private final JComboBox<String> method = new JComboBox<>(new String[]{"GET", "POST", "PUT", "PATCH", "DELETE",
            "HEAD", "OPTIONS"});
    private final JComboBox<String> contentType = new JComboBox<>(new String[]{"application/json; charset=UTF-8",
            "application/xml; charset=UTF-8", "application/x-www-form-urlencoded; charset=UTF-8", "text/plain; " +
            "charset=UTF-8", ""});
    private final JBTextArea requestBody = new JBTextArea(8, 40);
    private final JBTextArea requestHeaders = new JBTextArea(8, 40);
    private final JBTextArea requestQuery = new JBTextArea(8, 40);
    private final JComboBox<NccOpenApiClient.Auth> authentication = new JComboBox<>(NccOpenApiClient.Auth.values());
    private final JBPasswordField bearer = new JBPasswordField();
    private final JBTextField tokenPath = new JBTextField("/nccloud/opm/accesstoken");
    private final JBTextField clientId = new JBTextField();
    private final JBPasswordField clientSecret = new JBPasswordField();
    private final JBTextArea publicKey = new JBTextArea(4, 36);
    private final JBTextField nccUser = new JBTextField();
    private final JBPasswordField nccPassword = new JBPasswordField();
    private final JBTextField businessCenter = new JBTextField();
    private final JBTextField tenant = new JBTextField();
    private final JComboBox<String> security = new JComboBox<>(new String[]{"L0", "L1", "L2", "L3", "L4"});
    private final JCheckBox tokenInBody = new JCheckBox("令牌参数放在表单请求体");
    private final JSpinner connectTimeout = new JSpinner(new SpinnerNumberModel(10, 1, 900, 1));
    private final JSpinner requestTimeout = new JSpinner(new SpinnerNumberModel(50, 1, 900, 1));
    private final JButton send = new JButton("发送请求");
    private final JButton token = new JButton("仅获取令牌");
    private final JButton stop = new JButton("停止");
    private final JBLabel status = new JBLabel("就绪");
    private final DefaultListModel<TraceView> traces = new DefaultListModel<>();
    private final JList<TraceView> steps = new JList<>(traces);
    private final JBTextArea requestInfo = output();
    private final JBTextArea plainRequest = output();
    private final JBTextArea wireRequest = output();
    private final JBTextArea responseInfo = output();
    private final JBTextArea rawResponse = output();
    private final JBTextArea plainResponse = output();
    private final JBTextArea formattedResponse = output();
    private boolean loadingProfiles;
    private volatile ProgressIndicator running;
    private volatile boolean canceled;
    private boolean busy;

    public NccOpenApiDialog(Project project) {
        super(project);
        this.project = project;
        preferences = PropertiesComponent.getInstance(project);
        setTitle("NCC OpenAPI 测试");
        setCancelButtonText("关闭窗口");
        setModal(false);
        method.setSelectedItem("POST");
        contentType.setEditable(true);
        base.getEmptyText().setText("https://服务地址");
        path.getEmptyText().setText("/nccloud/接口路径");
        stop.setEnabled(false);
        init();
        loadProfiles();
    }

    @NotNull
    @Override
    protected Action[] createActions() {
        return new Action[]{getCancelAction()};
    }

    @Override
    protected JComponent createCenterPanel() {
        JButton save = button("保存配置", () -> saveProfile(false));
        JButton saveAs = button("另存配置…", () -> saveProfile(true));
        JButton delete = button("删除配置…", this::deleteProfile);
        profiles.addActionListener(event -> {
            if (!loadingProfiles && profiles.getSelectedItem() instanceof Profile) {
                applyProfile((Profile) profiles.getSelectedItem());
            }
        });
        send.addActionListener(event -> start(false));
        token.addActionListener(event -> start(true));
        stop.addActionListener(event -> cancelRequest());
        JPanel profileBar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0));
        profileBar.add(new JBLabel("连接配置"));
        profileBar.add(profiles);
        profileBar.add(save);
        profileBar.add(saveAs);
        profileBar.add(delete);
        JPanel requestBar = new JPanel(new BorderLayout(JBUI.scale(5), 0));
        requestBar.add(method, BorderLayout.WEST);
        requestBar.add(path, BorderLayout.CENTER);
        JPanel run = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(5), 0));
        run.add(send);
        run.add(token);
        run.add(stop);
        requestBar.add(run, BorderLayout.EAST);
        DialogForm top = new DialogForm();
        top.addRow(profileBar);
        top.addField("服务地址", base);
        top.addField("请求地址", requestBar);

        JBTabbedPane inputs = new JBTabbedPane();
        DialogForm body = new DialogForm();
        body.addField("Content-Type", contentType);
        JPanel bodyTab = new JPanel(new BorderLayout());
        bodyTab.add(body, BorderLayout.NORTH);
        bodyTab.add(new JBScrollPane(requestBody), BorderLayout.CENTER);
        inputs.addTab("请求体", bodyTab);
        inputs.addTab("请求头", textEditor("每行 Header: value，# 开头为注释", requestHeaders));
        inputs.addTab("查询参数", textEditor("每行 key=value，发送时会进行 URL 编码", requestQuery));
        inputs.addTab("认证", authenticationPanel());
        DialogForm deadlines = new DialogForm();
        deadlines.addField("连接超时（秒）", connectTimeout);
        deadlines.addField("请求超时（秒）", requestTimeout);
        inputs.addTab("超时", deadlines.atTop());

        JBTabbedPane outputs = new JBTabbedPane();
        outputs.addTab("请求详情", new JBScrollPane(requestInfo));
        outputs.addTab("请求明文", new JBScrollPane(plainRequest));
        outputs.addTab("请求密文 / 实际报文", new JBScrollPane(wireRequest));
        outputs.addTab("响应详情", new JBScrollPane(responseInfo));
        outputs.addTab("响应原文", new JBScrollPane(rawResponse));
        outputs.addTab("响应明文", new JBScrollPane(plainResponse));
        outputs.addTab("格式化", new JBScrollPane(formattedResponse));
        steps.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        steps.setVisibleRowCount(3);
        steps.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) render(steps.getSelectedValue());
        });
        JPanel tracePanel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        tracePanel.add(new JBScrollPane(steps), BorderLayout.NORTH);
        tracePanel.add(outputs, BorderLayout.CENTER);
        JBSplitter split = new JBSplitter(false, 0.44f);
        split.setFirstComponent(inputs);
        split.setSecondComponent(tracePanel);
        JPanel page = new JPanel(new BorderLayout(0, JBUI.scale(7)));
        page.setPreferredSize(JBUI.size(1240, 720));
        page.add(top, BorderLayout.NORTH);
        page.add(split, BorderLayout.CENTER);
        page.add(status, BorderLayout.SOUTH);
        return page;
    }

    private JComponent authenticationPanel() {
        DialogForm form = new DialogForm();
        form.addField("认证模式", authentication);
        form.addField("Bearer Token", bearer);
        form.addField("NCC 令牌接口", tokenPath);
        form.addField("Client ID", clientId);
        form.addField("Client Secret", clientSecret);
        form.addField("NCC 公钥", new JBScrollPane(publicKey));
        form.addField("NCC 用户", nccUser);
        form.addField("NCC 用户密码", nccPassword);
        form.addField("账套 / Biz Center", businessCenter);
        form.addField("租户 ID", tenant);
        form.addField("报文安全级别", security);
        form.addRow(tokenInBody);
        return DialogForm.scroll(form.atTop());
    }

    private void start(boolean tokenOnly) {
        if (busy) return;
        NccOpenApiClient.Request snapshot = request();
        if (snapshot.base.isBlank() && snapshot.path.isBlank()) {
            status.setText("请输入服务地址或完整请求地址");
            return;
        }
        busy = true;
        canceled = false;
        traces.clear();
        render(null);
        send.setEnabled(false);
        token.setEnabled(false);
        stop.setEnabled(true);
        status.setText("请求处理中…");
        new Task.Backgroundable(project, "NCC OpenAPI 请求", true) {
            private long total;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                long start = System.nanoTime();
                running = indicator;
                if (canceled) indicator.cancel();
                try {
                    NccOpenApiClient.execute(snapshot, tokenOnly, indicator, trace -> {
                        // 在后台格式化响应，避免大报文阻塞编辑界面，报文详情只在本窗口保存。
                        // Format responses off the UI thread and keep request traces in this window only.
                        TraceView view = new TraceView(trace, trace.truncated || trace.body.length() > 2_000_000
                                ? trace.body : NccOpenApiClient.formatted(trace.body));
                        ApplicationManager.getApplication().invokeLater(() -> appendTrace(view), ModalityState.any());
                    });
                } catch (com.intellij.openapi.progress.ProcessCanceledException stopped) {
                    throw stopped;
                } catch (Exception error) {
                    Throwable useful =
                            error.getCause() != null && error instanceof java.util.concurrent.ExecutionException
                            ? error.getCause() : error;
                    throw new IllegalStateException(useful.getMessage(), useful);
                } finally {
                    total = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                }
            }

            @Override
            public void onSuccess() {
                setResult("请求结束 · 总耗时 " + total + " ms");
            }

            @Override
            public void onCancel() {
                setResult("已停止 · 总耗时 " + total + " ms");
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                setResult("请求失败 · 总耗时 " + total + " ms · " + error.getMessage());
            }

            @Override
            public void onFinished() {
                running = null;
                busy = false;
                if (isDisposed()) return;
                send.setEnabled(true);
                token.setEnabled(true);
                stop.setEnabled(false);
            }
        }.queue();
    }

    private void appendTrace(TraceView view) {
        if (isDisposed()) return;
        traces.addElement(view);
        steps.setSelectedIndex(traces.size() - 1);
    }

    private void render(TraceView view) {
        NccOpenApiClient.Trace trace = view == null ? null : view.trace;
        put(requestInfo, trace == null ? "" : trace.request);
        put(plainRequest, trace == null ? "" : trace.requestPlain);
        put(wireRequest, trace == null ? "" : trace.requestWire);
        put(responseInfo, trace == null ? "" : trace.response);
        put(rawResponse, trace == null ? "" : trace.responseWire);
        put(plainResponse, trace == null ? "" : trace.body);
        put(formattedResponse, view == null ? "" : view.formatted);
    }

    private void cancelRequest() {
        canceled = true;
        ProgressIndicator task = running;
        if (task != null) task.cancel();
    }

    @Override
    protected void dispose() {
        cancelRequest();
        super.dispose();
    }

    @Override
    protected String getDimensionServiceKey() {
        return getClass().getName();
    }

    private NccOpenApiClient.Request request() {
        NccOpenApiClient.Request result = new NccOpenApiClient.Request();
        result.base = base.getText().trim();
        result.path = path.getText().trim();
        result.method = (String) method.getSelectedItem();
        result.type = String.valueOf(contentType.getEditor().getItem()).trim();
        result.body = requestBody.getText();
        result.headers = requestHeaders.getText();
        result.query = requestQuery.getText();
        result.auth = (NccOpenApiClient.Auth) authentication.getSelectedItem();
        result.bearer = secret(bearer);
        result.tokenPath = tokenPath.getText().trim();
        result.clientId = clientId.getText().trim();
        result.clientSecret = secret(clientSecret);
        result.publicKey = publicKey.getText().trim();
        result.user = nccUser.getText().trim();
        result.password = secret(nccPassword);
        result.businessCenter = businessCenter.getText().trim();
        result.tenant = tenant.getText().trim();
        result.level = (String) security.getSelectedItem();
        result.formToken = tokenInBody.isSelected();
        result.connectSeconds = (int) connectTimeout.getValue();
        result.requestSeconds = (int) requestTimeout.getValue();
        return result;
    }

    private static String secret(JBPasswordField field) {
        char[] chars = field.getPassword();
        try {
            return new String(chars);
        } finally {
            Arrays.fill(chars, '\0');
        }
    }

    private void loadProfiles() {
        loadingProfiles = true;
        try {
            String stored = preferences.getValue("ncdev.ncc.openapi.profiles");
            if (stored == null) return;
            for (Profile profile : JSON.parseArray(stored, Profile.class)) profiles.addItem(profile);
            String selected = preferences.getValue("ncdev.ncc.openapi.active");
            for (int index = 0; index < profiles.getItemCount(); index++) {
                if (profiles.getItemAt(index).id.equals(selected)) profiles.setSelectedIndex(index);
            }
            if (profiles.getSelectedItem() instanceof Profile) applyProfile((Profile) profiles.getSelectedItem());
        } catch (RuntimeException error) {
            status.setText("连接配置读取失败");
        } finally {
            loadingProfiles = false;
        }
    }

    private void saveProfile(boolean saveAs) {
        Profile existing = (Profile) profiles.getSelectedItem();
        String name = existing == null || saveAs ? Messages.showInputDialog(project, "输入连接配置名称",
                "保存 OpenAPI 配置", null) : existing.name;
        if (name == null || name.isBlank()) return;
        NccOpenApiClient.Request snapshot = request();
        Profile profile = new Profile();
        profile.id = existing == null || saveAs ? UUID.randomUUID().toString() : existing.id;
        profile.name = name.trim();
        profile.base = stripQuery(snapshot.base);
        profile.path = stripQuery(snapshot.path);
        profile.auth = snapshot.auth.name();
        profile.method = snapshot.method;
        profile.contentType = snapshot.type;
        profile.connectSeconds = snapshot.connectSeconds;
        profile.requestSeconds = snapshot.requestSeconds;
        profile.level = snapshot.level;
        profile.formToken = snapshot.formToken;
        profile.tokenPath = stripQuery(snapshot.tokenPath);

        // 普通连接选项与凭据分开存储，带凭据的地址、请求头和调试报文均进入 Password Safe。
        // Keep ordinary settings separate; URLs with credentials, custom headers, and payloads go to Password Safe.
        JSONObject secrets = new JSONObject();
        secrets.put("base", snapshot.base);
        secrets.put("path", snapshot.path);
        secrets.put("tokenPath", snapshot.tokenPath);
        secrets.put("bearer", snapshot.bearer);
        secrets.put("clientId", snapshot.clientId);
        secrets.put("clientSecret", snapshot.clientSecret);
        secrets.put("publicKey", snapshot.publicKey);
        secrets.put("user", snapshot.user);
        secrets.put("password", snapshot.password);
        secrets.put("businessCenter", snapshot.businessCenter);
        secrets.put("tenant", snapshot.tenant);
        secrets.put("headers", snapshot.headers);
        secrets.put("query", snapshot.query);
        secrets.put("body", snapshot.body);
        try {
            PasswordSafe safe = PasswordSafe.getInstance();
            safe.set(key(profile), new Credentials(profile.id, secrets.toJSONString()));
            loadingProfiles = true;
            try {
                if (existing != null && !saveAs) {
                    int index = profiles.getSelectedIndex();
                    profiles.removeItemAt(index);
                    profiles.insertItemAt(profile, index);
                } else {
                    profiles.addItem(profile);
                }
                profiles.setSelectedItem(profile);
            } finally {
                loadingProfiles = false;
            }
            persistProfiles();
            status.setText(safe.isMemoryOnly() ? "配置已保存 · 凭据按 IDEA 设置仅保留在当前会话" : "已保存配置 · " + profile.name);
        } catch (RuntimeException error) {
            status.setText("OpenAPI 配置保存失败");
        }
    }

    private void applyProfile(Profile profile) {
        Credentials stored = PasswordSafe.getInstance().get(key(profile));
        String config = stored == null ? null : stored.getPasswordAsString();
        JSONObject saved = config == null ? new JSONObject() : JSON.parseObject(config);
        base.setText(saved.getOrDefault("base", profile.base).toString());
        path.setText(saved.getOrDefault("path", profile.path).toString());
        tokenPath.setText(saved.getOrDefault("tokenPath", profile.tokenPath).toString());
        method.setSelectedItem(profile.method);
        contentType.setSelectedItem(profile.contentType);
        authentication.setSelectedItem(NccOpenApiClient.Auth.valueOf(profile.auth));
        security.setSelectedItem(profile.level);
        connectTimeout.setValue(profile.connectSeconds);
        requestTimeout.setValue(profile.requestSeconds);
        tokenInBody.setSelected(profile.formToken);
        bearer.setText(saved.getString("bearer"));
        clientId.setText(saved.getString("clientId"));
        clientSecret.setText(saved.getString("clientSecret"));
        publicKey.setText(saved.getString("publicKey"));
        nccUser.setText(saved.getString("user"));
        nccPassword.setText(saved.getString("password"));
        businessCenter.setText(saved.getString("businessCenter"));
        tenant.setText(saved.getString("tenant"));
        requestHeaders.setText(saved.getString("headers"));
        requestQuery.setText(saved.getString("query"));
        requestBody.setText(saved.getString("body"));
        preferences.setValue("ncdev.ncc.openapi.active", profile.id);
        status.setText("当前配置 · " + profile.name);
    }

    private void deleteProfile() {
        Profile profile = (Profile) profiles.getSelectedItem();
        if (profile == null || Messages.showYesNoDialog(project, "删除配置「" + profile.name + "」？", "删除 OpenAPI 配置",
                Messages.getQuestionIcon()) != Messages.YES) return;
        PasswordSafe.getInstance().set(key(profile), null);
        profiles.removeItem(profile);
        persistProfiles();
        status.setText("已删除配置 · " + profile.name);
    }

    private CredentialAttributes key(Profile profile) {
        return new CredentialAttributes("NCDev/NCCOpenAPI/" + project.getLocationHash() + "/" + profile.id, profile.id);
    }

    private void persistProfiles() {
        List<Profile> all = new ArrayList<>();
        for (int index = 0; index < profiles.getItemCount(); index++) all.add(profiles.getItemAt(index));
        preferences.setValue("ncdev.ncc.openapi.profiles", JSON.toJSONString(all));
        Profile active = (Profile) profiles.getSelectedItem();
        preferences.setValue("ncdev.ncc.openapi.active", active == null ? "" : active.id);
    }

    private void setResult(String text) {
        if (!isDisposed()) status.setText(text);
    }

    private static String stripQuery(String url) {
        if (url.contains("@")) return "";
        int query = url.indexOf('?');
        return query < 0 ? url : url.substring(0, query);
    }

    private static JBTextArea output() {
        JBTextArea area = new JBTextArea();
        area.setEditable(false);
        return area;
    }

    private static void put(JBTextArea area, String text) {
        area.setText(text);
        area.setCaretPosition(0);
    }

    private static JComponent textEditor(String tip, JBTextArea area) {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        panel.add(new JBLabel(tip), BorderLayout.NORTH);
        panel.add(new JBScrollPane(area), BorderLayout.CENTER);
        return panel;
    }

    private static JButton button(String text, Runnable command) {
        JButton button = new JButton(text);
        button.addActionListener(event -> command.run());
        return button;
    }

    public static final class Profile {
        public String id, name, base = "", path = "", auth = "NONE", method = "POST", contentType = "", level = "L0";
        public String tokenPath = "/nccloud/opm/accesstoken";
        public int connectSeconds = 10, requestSeconds = 50;
        public boolean formToken;

        @Override
        public String toString() {
            return name;
        }
    }

    private static final class TraceView {
        final NccOpenApiClient.Trace trace;
        final String formatted;

        TraceView(NccOpenApiClient.Trace trace, String formatted) {
            this.trace = trace;
            this.formatted = formatted;
        }

        @Override
        public String toString() {
            return trace.toString();
        }
    }
}
