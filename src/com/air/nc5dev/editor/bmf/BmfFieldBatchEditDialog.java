package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import org.dom4j.Element;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

final class BmfFieldBatchEditDialog extends DialogWrapper {
    private final BmfCanvasDocument document;
    private final List<Element> all;
    private final Set<Element> selected;
    private final JComboBox<String> columns = new JComboBox<>(BmfFieldEditing.LABELS);
    private final JComboBox<String> styles = new JComboBox<>(BmfFieldEditing.STYLES);
    private final JComboBox<String> nullable = new JComboBox<>(new String[]{"可空", "必填"});
    private final JComboBox<PropertyDataTypeEnum> scalars = new JComboBox<>(PropertyDataTypeEnum.values());
    private final JComboBox<Object> references = new JComboBox<>();
    private final JBTextField text = new JBTextField(28);
    private final JBTextArea longText = new JBTextArea(4, 28);
    private final JPanel editorHost = new JPanel(new BorderLayout());
    private final JPanel typeSelector = new JPanel(new BorderLayout());
    private final JBLabel selectedType = new JBLabel();
    private final Consumer<Consumer<List<BmfRefInfoCatalog.Entry>>> refCatalog;
    private boolean requestedRefs;
    private BmfTypePicker.Type referenceType;

    BmfFieldBatchEditDialog(Project project, VirtualFile file, BmfCanvasDocument document, List<Element> all,
                            Set<Element> selected, Consumer<Consumer<List<BmfRefInfoCatalog.Entry>>> refCatalog) {
        super(project);
        this.document = document;
        this.all = all;
        this.selected = selected;
        this.refCatalog = refCatalog;
        references.setEditable(true);
        references.addItem("");
        JButton choose = new JButton("选择引用类型…");
        choose.addActionListener(event -> {
            BmfTypePicker picker = new BmfTypePicker(project, file, document);
            if (picker.showAndGet()) {
                referenceType = picker.selection();
                if (referenceType != null) selectedType.setText(referenceType.name);
            }
        });
        scalars.addActionListener(event -> {
            referenceType = null;
            selectedType.setText("");
        });
        typeSelector.add(scalars, BorderLayout.CENTER);
        typeSelector.add(choose, BorderLayout.EAST);
        typeSelector.add(selectedType, BorderLayout.SOUTH);
        columns.addActionListener(event -> showColumnEditor());
        setTitle("批量编辑 " + selected.size() + " 个属性");
        setOKButtonText("应用到草稿");
        init();
        showColumnEditor();
    }

    @Override protected JComponent createCenterPanel() {
        DialogForm form = new DialogForm();
        form.addField("编辑列", columns);
        form.addField("新值", editorHost);
        form.addRow(new JBLabel("文本列可用 {原值} 和 {序号}，序号从 1 开始"));
        return form;
    }

    private void showColumnEditor() {
        editorHost.removeAll();
        JComponent control;
        switch (key()) {
            case "dataTypeStyle": control = styles; break;
            case "dataType": control = typeSelector; break;
            case "isNullable": control = nullable; break;
            case "description": control = DialogForm.scroll(longText); break;
            case "refModelName":
                if (!requestedRefs) {
                    requestedRefs = true;
                    refCatalog.accept(items -> {
                        if (isDisposed()) return;
                        Object current = references.getEditor().getItem();
                        items.forEach(references::addItem);
                        references.getEditor().setItem(current);
                    });
                }
                control = references;
                break;
            default: control = text;
        }
        editorHost.add(control, BorderLayout.CENTER);
        editorHost.revalidate();
        editorHost.repaint();
    }

    private String key() { return BmfFieldEditing.KEYS[columns.getSelectedIndex()]; }

    private String textValue() {
        switch (key()) {
            case "dataTypeStyle": return (String) styles.getSelectedItem();
            case "isNullable": return Boolean.toString(nullable.getSelectedIndex() == 0);
            case "description": return longText.getText();
            case "refModelName": return BmfRefInfoCatalog.value(references);
            default: return text.getText();
        }
    }

    @Override protected ValidationInfo doValidate() {
        if ("dataType".equals(key())) return null;
        try {
            BmfFieldEditing.textEdits(all, selected, key(), textValue());
            return null;
        } catch (IllegalArgumentException error) {
            return new ValidationInfo(error.getMessage(), editorHost);
        }
    }

    // 类型列复用单元格的标量与引用处理，避免只替换类型名而遗留旧类型 ID。
    // Reuse the cell type changes so bulk edits update the underlying type identity as well as its label.
    boolean apply() {
        String key = key();
        if ("dataType".equals(key)) {
            Object value = referenceType == null ? scalars.getSelectedItem() : referenceType;
            boolean changed = false;
            for (Element field : selected) changed |= BmfFieldEditing.changeType(document, field, value);
            return changed;
        }
        Map<Element, String> plan = BmfFieldEditing.textEdits(all, selected, key, textValue());
        return BmfFieldEditing.applyText(plan, key);
    }
}
