package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import org.dom4j.Element;

import javax.swing.JButton;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

final class BmfFieldBatchEditDialog extends DialogWrapper {
    // 部分主题缺少下拉弹层 UI，初始化控件前补齐 IDEA 未提供的组件委托。
    // Fill missing popup UI delegates before constructing the IDEA combo boxes.
    static {
        BmfCanvasPanel.ensureSwingUiKeys();
    }

    private final BmfCanvasDocument document;
    private final List<Element> all;
    private final Set<Element> selected;
    private final ComboBox<String> columns = new ComboBox<>(BmfFieldEditing.LABELS);
    private final ComboBox<String> flags = new ComboBox<>(new String[]{"是", "否"});
    private final ComboBox<String> options = new ComboBox<>();
    private final ComboBox<PropertyDataTypeEnum> scalars =
            new ComboBox<>(BmfFieldEditing.baseTypes().toArray(new PropertyDataTypeEnum[0]));
    private final ComboBox<Object> references = new ComboBox<>();
    private final JBTextField text = new JBTextField(28);
    private final JBTextArea longText = new JBTextArea(4, 28);
    private final JPanel editorHost = new JPanel(new BorderLayout());
    private final JPanel typeSelector = new JPanel(new BorderLayout());
    private final JBLabel selectedType = new JBLabel();
    private final Consumer<Consumer<List<BmfRefInfoCatalog.Entry>>> refCatalog;
    private final List<String> accessStrategies;
    private final Map<String, String> enumDefaults;
    private boolean requestedRefs;
    private BmfTypePicker.Type referenceType;
    private Runnable onOk = () -> { };

    BmfFieldBatchEditDialog(Project project, VirtualFile file, BmfCanvasDocument document, List<Element> all,
                            Set<Element> selected, Consumer<Consumer<List<BmfRefInfoCatalog.Entry>>> refCatalog,
                            Function<Element, Map<String, String>> enumOptions) {
        super(project);
        setModal(false);
        this.document = document;
        this.all = all;
        this.selected = selected;
        this.refCatalog = refCatalog;
        accessStrategies = BmfFieldEditing.accessStrategies(project);
        // 混合选择多个枚举字段时，只提供每个字段都接受的缺省值。
        // For mixed enum selections only offer values shared by every selected field.
        enumDefaults = new java.util.LinkedHashMap<>();
        boolean first = true;
        for (Element field : all) {
            if (!selected.contains(field)) continue;
            Map<String, String> values = enumOptions.apply(field);
            if (first) enumDefaults.putAll(values);
            else enumDefaults.keySet().retainAll(values.keySet());
            first = false;
        }
        if (!enumDefaults.isEmpty()) enumDefaults.putIfAbsent("", "");
        options.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                String label = (String) value;
                if (label != null && "defaultValue".equals(key()))
                    label = BmfFieldEditing.enumDefaultLabel(label, enumDefaults.get(label));
                else if ("".equals(label)) label = "未设置";
                return super.getListCellRendererComponent(list, label, index, selected, focused);
            }
        });
        references.setEditable(true);
        references.addItem("");
        // 与字段表使用同一显示名称，选择值仍是枚举对象以保留类型 ID。
        // Show the same type labels as the field table while keeping the enum value and its type ID.
        scalars.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                Object label = value instanceof PropertyDataTypeEnum ?
                        ((PropertyDataTypeEnum) value).getTypeDisplayName() : value;
                return super.getListCellRendererComponent(list, label, index, selected, focused);
            }
        });
        scalars.setSelectedIndex(-1);
        JButton choose = new JButton("选择引用类型…");
        choose.addActionListener(event -> {
            BmfTypePicker picker = new BmfTypePicker(project, file, document);
            picker.setOnOk(() -> {
                referenceType = picker.selection();
                if (referenceType != null) {
                    scalars.setSelectedIndex(-1);
                    selectedType.setText(referenceType.name);
                }
            });
            picker.show();
        });
        scalars.addActionListener(event -> {
            if (scalars.getSelectedItem() == null) return;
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

    @Override
    protected JComponent createCenterPanel() {
        DialogForm form = new DialogForm();
        form.addField("编辑列", columns);
        form.addField("新值", editorHost);
        form.addRow(new JBLabel("文本列可用 {原值} 和 {序号}，序号从 1 开始"));
        form.setPreferredSize(JBUI.size(820, 560));
        return form;
    }

    private void showColumnEditor() {
        editorHost.removeAll();
        JComponent control;
        String key = key();
        List<String> choices = columnChoices(key);
        if (BmfFieldEditing.isFlag(key)) {
            flags.setSelectedIndex(-1);
            control = flags;
        } else if (!choices.isEmpty()) {
            options.setModel(new javax.swing.DefaultComboBoxModel<>(choices.toArray(new String[0])));
            options.setSelectedIndex(-1);
            control = options;
        } else switch (key) {
            case "dataType":
                control = typeSelector;
                break;
            case "description":
                control = DialogForm.scroll(longText);
                break;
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
            default:
                control = text;
        }
        editorHost.add(control, BorderLayout.CENTER);
        editorHost.revalidate();
        editorHost.repaint();
    }

    private String key() {
        return BmfFieldEditing.KEYS[columns.getSelectedIndex()];
    }

    private List<String> columnChoices(String key) {
        return "defaultValue".equals(key) ? List.copyOf(enumDefaults.keySet()) : BmfFieldEditing.choices(key,
                accessStrategies);
    }

    private String textValue() {
        if (BmfFieldEditing.isFlag(key())) return Boolean.toString(flags.getSelectedIndex() == 0);
        if (!columnChoices(key()).isEmpty()) return (String) options.getSelectedItem();
        switch (key()) {
            case "description":
                return longText.getText();
            case "refModelName":
                return BmfRefInfoCatalog.value(references);
            default:
                return text.getText();
        }
    }

    @Override
    protected ValidationInfo doValidate() {
        if ("dataType".equals(key())) return referenceType != null || scalars.getSelectedItem() != null
                ? null : new ValidationInfo("请选择基础类型或引用类型", typeSelector);
        if (BmfFieldEditing.isFlag(key()) && flags.getSelectedIndex() < 0
                || !columnChoices(key()).isEmpty() && options.getSelectedIndex() < 0) {
            return new ValidationInfo("请选择新值", editorHost);
        }
        try {
            BmfFieldEditing.textEdits(all, selected, key(), textValue());
            return null;
        } catch (IllegalArgumentException error) {
            return new ValidationInfo(error.getMessage(), editorHost);
        }
    }

    @Override
    protected void doOKAction() {
        super.doOKAction();
        if (getExitCode() == OK_EXIT_CODE) onOk.run();
    }

    void setOnOk(Runnable onOk) {
        this.onOk = onOk != null ? onOk : () -> { };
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
