package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 本地保存列出所有校验问题，强制保存只授权本次文件写入。
 * List every validation issue and limit a forced save to this local file write.
 */
public final class BmfSaveValidationDialog extends DialogWrapper {
    public enum Decision { VALID, CANCEL, FORCE }

    private final List<String> errors;

    private BmfSaveValidationDialog(Project project, List<String> errors) {
        super(project);
        this.errors = errors;
        setTitle("BMF 保存校验");
        setOKButtonText("强制保存");
        setCancelButtonText("取消保存");
        getOKAction().putValue(DEFAULT_ACTION, Boolean.FALSE);
        getCancelAction().putValue(DEFAULT_ACTION, Boolean.TRUE);
        init();
    }

    public static Decision confirm(Project project, String xml, Set<String> externalTypes, List<String> extraErrors) {
        List<String> errors = issues(xml, externalTypes, extraErrors);
        if (errors.isEmpty()) return Decision.VALID;
        return new BmfSaveValidationDialog(project, errors).showAndGet() ? Decision.FORCE : Decision.CANCEL;
    }

    static List<String> issues(String xml, Set<String> externalTypes, List<String> extraErrors) {
        LinkedHashSet<String> results = new LinkedHashSet<>(extraErrors);
        try {
            results.addAll(BmfValidationUtil.validate(BmfValidationUtil.readXml(xml), externalTypes));
        } catch (Exception error) {
            results.add("BMF XML 无法解析：" + error.getMessage());
        }
        return new ArrayList<>(results);
    }

    @Override
    protected JComponent createCenterPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.add(new JBLabel("发现 " + errors.size() + " 项校验问题。强制保存会写入当前 BMF 文件。"), BorderLayout.NORTH);
        JBTextArea details = new JBTextArea(12, 74);
        details.setEditable(false);
        details.setLineWrap(true);
        details.setWrapStyleWord(true);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < errors.size(); i++) text.append(i + 1).append(". ").append(errors.get(i)).append('\n');
        details.setText(text.toString());
        details.setCaretPosition(0);
        panel.add(new JBScrollPane(details), BorderLayout.CENTER);
        return panel;
    }

    @Nullable
    @Override
    public JComponent getPreferredFocusedComponent() { return getButton(getCancelAction()); }
}
