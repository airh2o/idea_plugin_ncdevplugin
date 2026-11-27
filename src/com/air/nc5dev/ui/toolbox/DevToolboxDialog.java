package com.air.nc5dev.ui.toolbox;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.util.DevToolboxUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.*;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;

/**
 * NC 开发者工具箱：时间戳、UUID、MD5/SHA、Base64、拼音、JSON/XML、Unicode、URL、日期计算。
 * NCC 请求加解密已有专门弹窗，此处不重复。
 */
public class DevToolboxDialog extends DialogWrapper {
    public static volatile DevToolboxDialog me;

    public DevToolboxDialog(Project project) {
        super(project, false);
        setTitle("NC 开发者工具箱");
        init();
        me = this;
    }

    @Nullable
    @Override
    protected JComponent createCenterPanel() {
        JBTabbedPane tabs = new JBTabbedPane();
        tabs.addTab("时间戳", timestampTab());
        tabs.addTab("UUID", uuidTab());
        tabs.addTab("MD5 / SHA", digestTab());
        tabs.addTab("Base64", base64Tab());
        tabs.addTab("拼音", pinyinTab());
        tabs.addTab("JSON", jsonTab());
        tabs.addTab("XML", xmlTab());
        tabs.addTab("Unicode", unicodeTab());
        tabs.addTab("URL 编解码", urlTab());
        tabs.addTab("日期计算", dateTab());
        return tabs;
    }

    private JComponent timestampTab() {
        JBTextField input = new JBTextField();
        input.setColumns(30);
        JComboBox<String> unit = new JComboBox<>(new String[]{"自动", "秒", "毫秒", "微秒", "纳秒"});
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        DialogForm.addControl(form, new JBLabel("时间戳/日期:"), 0, row, 1);
        DialogForm.addInput(form, input, 1, row, 0);
        row++;
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttons.add(new JBLabel("单位:"));
        buttons.add(unit);
        buttons.add(button("时间戳 → 日期", () -> {
            try {
                String v = input.getText().trim();
                if (!DevToolboxUtil.isTimestamp(v)) {
                    output.setText("不是纯数字时间戳");
                    return;
                }
                String selected = (String) unit.getSelectedItem();
                String result = DevToolboxUtil.timestampToDate(v, selected == null ? "自动" : selected);
                output.setText(result + "\n当地时区: " + java.time.ZoneId.systemDefault()
                        + "\n毫秒: " + v);
            } catch (Throwable e) {
                output.setText("转换失败: " + e.getMessage());
            }
        }));
        buttons.add(button("日期 → 毫秒时间戳", () -> {
            try {
                output.setText(String.valueOf(DevToolboxUtil.dateToTimestamp(input.getText())));
            } catch (Throwable e) {
                output.setText("转换失败: " + e.getMessage());
            }
        }));
        buttons.add(button("当前时间各格式", () -> output.setText(DevToolboxUtil.nowTimestamps())));
        DialogForm.addControl(form, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(form, buttons, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JComponent uuidTab() {
        JBTextField count = new JBTextField("10");
        count.setColumns(6);
        JBCheckBox dashes = new JBCheckBox("带连字符", true);
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        JPanel opts = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        opts.add(new JBLabel("生成数量:"));
        opts.add(count);
        opts.add(dashes);
        opts.add(button("生成", () -> {
            try {
                int n = Math.max(1, Math.min(1000, Integer.parseInt(count.getText().trim())));
                output.setText(DevToolboxUtil.uuid(n, dashes.isSelected()));
            } catch (Throwable e) {
                output.setText("数量无效: " + e.getMessage());
            }
        }));
        DialogForm.addControl(form, new JBLabel("选项:"), 0, row, 1);
        DialogForm.addInput(form, opts, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JComponent digestTab() {
        JBTextField input = new JBTextField();
        input.setColumns(30);
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        DialogForm.addControl(form, new JBLabel("文本:"), 0, row, 1);
        DialogForm.addInput(form, input, 1, row, 0);
        row++;
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        for (String alg : new String[]{"MD5", "SHA-1", "SHA-256"}) {
            buttons.add(button(alg, () -> {
                try {
                    output.setText(alg + ":\n" + DevToolboxUtil.digest(input.getText(), alg));
                } catch (Throwable e) {
                    output.setText(e.getMessage());
                }
            }));
        }
        DialogForm.addControl(form, new JBLabel("算法:"), 0, row, 1);
        DialogForm.addInput(form, buttons, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JComponent base64Tab() {
        JBTextField input = new JBTextField();
        input.setColumns(30);
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        DialogForm.addControl(form, new JBLabel("文本:"), 0, row, 1);
        DialogForm.addInput(form, input, 1, row, 0);
        row++;
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttons.add(button("编码", () -> {
            try {
                output.setText(DevToolboxUtil.base64Encode(input.getText()));
            } catch (Throwable e) {
                output.setText(e.getMessage());
            }
        }));
        buttons.add(button("解码", () -> {
            try {
                output.setText(DevToolboxUtil.base64Decode(input.getText()));
            } catch (Throwable e) {
                output.setText("解码失败: " + e.getMessage());
            }
        }));
        DialogForm.addControl(form, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(form, buttons, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JComponent pinyinTab() {
        JBTextField input = new JBTextField();
        input.setColumns(30);
        JBTextField separator = new JBTextField(" ");
        separator.setColumns(4);
        JBCheckBox initials = new JBCheckBox("只取首字母");
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        DialogForm.addControl(form, new JBLabel("中文:"), 0, row, 1);
        DialogForm.addInput(form, input, 1, row, 0);
        row++;
        JPanel opts = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        opts.add(initials);
        opts.add(new JBLabel("分隔符:"));
        opts.add(separator);
        opts.add(button("转换", () -> {
            try {
                String sep = separator.getText().isEmpty() ? " " : separator.getText();
                output.setText(DevToolboxUtil.toPinyin(input.getText(), initials.isSelected(), sep));
            } catch (Throwable e) {
                output.setText(e.getMessage());
            }
        }));
        DialogForm.addControl(form, new JBLabel("选项:"), 0, row, 1);
        DialogForm.addInput(form, opts, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JComponent jsonTab() {
        JBTextArea input = new JBTextArea(5, 40);
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        DialogForm.addControl(form, new JBLabel("JSON 文本:"), 0, row, 1);
        row++;
        DialogForm.addContent(form, new JBScrollPane(input), row);
        row++;
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttons.add(button("格式化", () -> {
            try {
                output.setText(DevToolboxUtil.formatJson(input.getText(), 2));
            } catch (Throwable e) {
                output.setText("JSON 解析失败: " + e.getMessage());
            }
        }));
        buttons.add(button("压缩", () -> {
            try {
                output.setText(DevToolboxUtil.compressJson(input.getText()));
            } catch (Throwable e) {
                output.setText("JSON 解析失败: " + e.getMessage());
            }
        }));
        DialogForm.addControl(form, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(form, buttons, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JComponent xmlTab() {
        JBTextArea input = new JBTextArea(5, 40);
        input.setLineWrap(true);
        input.setWrapStyleWord(true);
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        DialogForm.addControl(form, new JBLabel("XML 文本:"), 0, row, 1);
        row++;
        DialogForm.addContent(form, new JBScrollPane(input), row);
        row++;
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttons.add(button("格式化", () -> {
            try {
                output.setText(DevToolboxUtil.formatXml(input.getText()));
            } catch (Throwable e) {
                output.setText(e.getMessage());
            }
        }));
        buttons.add(button("压缩", () -> {
            try {
                output.setText(DevToolboxUtil.compressXml(input.getText()));
            } catch (Throwable e) {
                output.setText(e.getMessage());
            }
        }));
        DialogForm.addControl(form, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(form, buttons, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JComponent unicodeTab() {
        JBTextField input = new JBTextField();
        input.setColumns(30);
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        DialogForm.addControl(form, new JBLabel("文本:"), 0, row, 1);
        DialogForm.addInput(form, input, 1, row, 0);
        row++;
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttons.add(button("中文→\\uXXXX", () -> {
            try {
                output.setText(DevToolboxUtil.toUnicodeEscape(input.getText()));
            } catch (Throwable e) {
                output.setText(e.getMessage());
            }
        }));
        buttons.add(button("\\uXXXX→中文", () -> {
            try {
                output.setText(DevToolboxUtil.fromUnicodeEscape(input.getText()));
            } catch (Throwable e) {
                output.setText(e.getMessage());
            }
        }));
        DialogForm.addControl(form, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(form, buttons, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JComponent urlTab() {
        JBTextField input = new JBTextField();
        input.setColumns(30);
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        DialogForm.addControl(form, new JBLabel("文本:"), 0, row, 1);
        DialogForm.addInput(form, input, 1, row, 0);
        row++;
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttons.add(button("编码", () -> {
            try {
                output.setText(DevToolboxUtil.urlEncode(input.getText()));
            } catch (Throwable e) {
                output.setText(e.getMessage());
            }
        }));
        buttons.add(button("解码", () -> {
            try {
                output.setText(DevToolboxUtil.urlDecode(input.getText()));
            } catch (Throwable e) {
                output.setText("解码失败: " + e.getMessage());
            }
        }));
        DialogForm.addControl(form, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(form, buttons, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JComponent dateTab() {
        JBTextField input = new JBTextField();
        input.setColumns(30);
        JBTextField amount = new JBTextField("1");
        amount.setColumns(6);
        JComboBox<String> unit = new JComboBox<>(new String[]{"天", "小时", "分钟", "秒", "周", "月", "年"});
        JBTextArea output = outputArea();

        JBPanel form = new JBPanel();
        DialogForm.install(form);
        int row = 0;
        DialogForm.addControl(form, new JBLabel("日期时间(yyyy-MM-dd HH:mm:ss，相差用';'分隔):"), 0, row, 1);
        DialogForm.addInput(form, input, 1, row, 0);
        row++;
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttons.add(new JBLabel("数量:"));
        buttons.add(amount);
        buttons.add(unit);
        buttons.add(button("计算", () -> {
            try {
                long n = Long.parseLong(amount.getText().trim());
                String u = (String) unit.getSelectedItem();
                output.setText(DevToolboxUtil.dateAdd(input.getText(), n, u == null ? "天" : u));
            } catch (Throwable e) {
                output.setText("计算失败: " + e.getMessage());
            }
        }));
        buttons.add(button("相差天数", () -> {
            try {
                output.setText(DevToolboxUtil.dateDiffDays(input.getText()));
            } catch (Throwable e) {
                output.setText("计算失败: " + e.getMessage());
            }
        }));
        DialogForm.addControl(form, new JBLabel("操作:"), 0, row, 1);
        DialogForm.addInput(form, buttons, 1, row, 0);
        row++;
        DialogForm.addControl(form, new JBLabel("结果:"), 0, row, 1);
        row++;
        return withOutput(form, output, row);
    }

    private JBTextArea outputArea() {
        JBTextArea area = new JBTextArea(6, 40);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return area;
    }

    private JComponent withOutput(JBPanel form, JBTextArea output, int row) {
        JPanel outPanel = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        outPanel.add(new JBScrollPane(output), BorderLayout.CENTER);
        JButton copy = button("复制结果", () -> {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(output.getText()), null);
        });
        outPanel.add(copy, BorderLayout.EAST);
        DialogForm.addContent(form, outPanel, row);
        return new JBScrollPane(form);
    }

    private static JButton button(String label, Runnable action) {
        JButton b = new JButton(label);
        b.addActionListener(e -> action.run());
        return b;
    }

    @Override
    public void dispose() {
        if (me == this) me = null;
        super.dispose();
    }
}
