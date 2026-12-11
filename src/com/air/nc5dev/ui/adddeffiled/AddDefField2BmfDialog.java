package com.air.nc5dev.ui.adddeffiled;

import com.air.nc5dev.editor.bmf.validation.BmfSaveValidationDialog;
import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.ImportTableFieldsDialog;
import com.air.nc5dev.util.meta.BmfReferenceLookup;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.air.nc5dev.util.meta.consts.DataTypeStyleConverter;

import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import java.util.Arrays;
import java.util.Locale;

import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.editor.Document;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.JBSplitter;
import com.intellij.util.ui.JBUI;

import javax.swing.JButton;
import javax.swing.BoxLayout;
import java.util.HashSet;
import java.util.Set;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.RowFilter;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.TableModelEvent;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.regex.Pattern;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.io.FileUtil;
import com.air.nc5dev.ui.exportbmf.ExportbmfDialog;
import com.air.nc5dev.util.BmfUtil;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.ReflectUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.V;
import com.air.nc5dev.util.XmlUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.util.meta.xml.MetaAggVOConvertToXmlUtil;
import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.air.nc5dev.util.meta.xml.MetaBFMReadFromBmfFileUtil;
import com.air.nc5dev.vo.meta.ClassDTO;
import com.air.nc5dev.vo.meta.ComponentDTO;
import com.air.nc5dev.vo.meta.PropertyDTO;
import com.google.common.collect.Maps;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import lombok.Getter;
import lombok.Setter;
import nc.vo.pub.VOStatus;
import org.dom4j.Element;
import org.dom4j.io.SAXReader;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.table.DefaultTableModel;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Vector;
import java.util.stream.Collectors;

/***
 *     弹框UI        <br>
 *           <br>
 *           <br>
 *           <br>
 * @author air Email: 209308343@qq.com
 * @date 2019/12/25 0025 15:29
 * @Param
 * @return
 */
@Getter
@Setter
public class AddDefField2BmfDialog extends DialogWrapper {
    public static String[] tableNames = new String[]{
            "序号", "组件名", "组件显示名", "模块", "名称空间"
            , "表名", "类名", "主实体"
            , "ID", "文件版本号", "文件名", "组件类型", "文件路径"
    };
    public static String[] tableAttrs = new String[]{
            "order1", "name", "displayName", "ownModule", "namespace"
            , "defaultTableName", "fullClassName", "isPrimary"
            , "id", "fileVersion", "fileName", "metaType", "filePath"
    };


    public static String[] tablePropNames = new String[]{
            "序号", "名称", "显示名称", "类型样式"
            , "类型", "字段名称", "字段类型", "参照名称", "长度", "缺省值", "描述"
    };
    public static String[] tablePropAttrs = new String[]{
            "attrsequence", "name", "displayName", "dataTypeStyleName"
            , "typeDisplayName", "fieldName", "fieldType", "refModelName", "attrLength", "defaultValue", "description"
    };

    VirtualFile bmf;
    JBTabbedPane contentPane;
    JBPanel panel_main;

    DefaultComboBoxModel<ClassComboxDTO> comboBoxModelClass;
    ComboBox comboBoxClass;

    JBLabel labelInfo;

    DefaultTableModel tableModelPropertis;
    ProperteListTable tablePropertis;
    JScrollPane panel_tablePropertis;

    DefaultTableModel tableModelClass;
    ClassEntityListTable tableClass;
    JScrollPane panel_tableClass;

    int height = 800;
    int width = 1200;
    Project project;

    /**
     * 列表
     */
    volatile List<PropertyDTO> result;
    /**
     * key=calssid 实体id, value =属性列表
     */
    Map<String, List<PropertyDTO>> propertyMap = new HashMap<>();

    private String loadedXml;
    private final Map<String, String> externalTypes = new HashMap<>();
    private final Map<String, List<JButton>> referenceNodes = new HashMap<>();
    private BmfReferenceLookup.Result referenceSources;
    private Set<String> referenceIds = new HashSet<>();
    private int referenceLookupGeneration;
    private final Map<String, String> changedEntityKeys = new HashMap<>();
    private Runnable modificationListener = () -> {
    };
    private boolean loadingRows;
    private final JLabel entityDetails = new JLabel();

    String oKButtonTextStr = "保存到文件";

    public AddDefField2BmfDialog(Project project, VirtualFile bmf) {
        this(project, bmf, false);
    }

    public AddDefField2BmfDialog(Project project, VirtualFile bmf, boolean editorMode) {
        super(project);
        this.project = project;
        this.bmf = bmf;
        createCenterPanel();
        if (!editorMode) {
            init();
            setOKButtonText(oKButtonTextStr);
            setCancelButtonText("关闭窗口");
            setTitle("编辑 BMF 元数据");
        }
    }

    private void createCenterPanel0() throws Exception {
        JBTabbedPane jtab = new JBTabbedPane();
        contentPane = jtab;
        {

            panel_main = new JBPanel();
            DialogForm.install(panel_main);
            jtab.addTab(bmf.getName(), DialogForm.scroll(panel_main));

            comboBoxModelClass = new DefaultComboBoxModel<ClassComboxDTO>(readClassList());
            JBLabel label = new JBLabel("选择实体:");
            DialogForm.addControl(panel_main, label, 0, 0, 1);
            comboBoxClass = new ComboBox(comboBoxModelClass);
            DialogForm.addInput(panel_main, comboBoxClass, 1, 0, 0);

            labelInfo = new JBLabel();
            DialogForm.addControl(panel_main, labelInfo, 0, 1, 0);

            tableModelClass = new DefaultTableModel(null, tableNames);
            tableClass = new ClassEntityListTable(tableModelClass, this);
            panel_tableClass = new JBScrollPane(tableClass);
            panel_tableClass.setAutoscrolls(true);


            tableModelPropertis = new DefaultTableModel(null, tablePropNames);
            tableModelPropertis.addTableModelListener(this::updateField);
            tablePropertis = new ProperteListTable(tableModelPropertis, this);
            panel_tablePropertis = new JBScrollPane(tablePropertis);
            panel_tablePropertis.setAutoscrolls(true);
            tablePropertis.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
            tablePropertis.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(
                    new JComboBox<>(new String[]{"SINGLE", "ARRAY", "LIST", "VECTOR", "SET", "REF"})));
            String[] fieldTypes = Arrays.stream(PropertyDataTypeEnum.values())
                    .filter(type -> type.getDataType().startsWith("BS"))
                    .map(PropertyDataTypeEnum::getTypeDisplayName)
                    .toArray(String[]::new);
            tablePropertis.getColumnModel().getColumn(4).setCellEditor(new DefaultCellEditor(new JComboBox<>(fieldTypes)));
            tablePropertis.getSelectionModel().addListSelectionListener(event -> {
                if (!event.getValueIsAdjusting()) {
                    showSelectionDetails();
                }
            });

            JBTextField filter = new JBTextField(18);
            filter.getEmptyText().setText("筛选名称、字段或参照");
            TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(tableModelPropertis);
            tablePropertis.setRowSorter(sorter);
            filter.getDocument().addDocumentListener(new DocumentListener() {
                private void apply() {
                    String text = filter.getText().trim();
                    sorter.setRowFilter(text.isEmpty() ? null : RowFilter.regexFilter("(?i)" + Pattern.quote(text), 1
                            , 2, 5, 7));
                }

                @Override
                public void insertUpdate(DocumentEvent event) {
                    apply();
                }

                @Override
                public void removeUpdate(DocumentEvent event) {
                    apply();
                }

                @Override
                public void changedUpdate(DocumentEvent event) {
                    apply();
                }
            });

            JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(6), 0));
            toolbar.add(filter);
            toolbar.add(command("新增自定义项", () -> addDef(PropertyDataTypeEnum.BS000010000100001056)));
            toolbar.add(command("新增自由项", () -> addDef(PropertyDataTypeEnum.BS000010000100001059)));
            toolbar.add(command("批量新增字段", this::addBatchFields));
            JPanel fileActions = new JPanel(new FlowLayout(FlowLayout.LEADING, JBUI.scale(6), 0));
            fileActions.add(command("选择引用类型…", this::chooseReferenceType));
            fileActions.add(command("刷新引用来源", () -> refreshReferenceSources(true)));
            fileActions.add(command("从数据库表导入字段…", this::importTableFields));
            fileActions.add(command("设为主键", this::setPrimaryKey));
            fileActions.add(command("保存", () -> save2Files()));
            JPanel actions = new JPanel();
            actions.setLayout(new BoxLayout(actions, BoxLayout.Y_AXIS));
            actions.add(toolbar);
            actions.add(fileActions);
            DialogForm.addInput(panel_main, actions, 0, 2, 0);

            JPanel details = new JPanel(new BorderLayout());
            details.setBorder(JBUI.Borders.empty(8));
            entityDetails.setVerticalAlignment(JLabel.TOP);
            details.add(entityDetails, BorderLayout.CENTER);
            JBSplitter fieldView = new JBSplitter(false, 0.76f);
            fieldView.setFirstComponent(panel_tablePropertis);
            fieldView.setSecondComponent(new JBScrollPane(details));
            JBSplitter editor = new JBSplitter(true, 0.26f);
            JBTabbedPane overview = new JBTabbedPane();
            overview.addTab("实体关系", DialogForm.scroll(createRelationships()));
            overview.addTab("实体列表", panel_tableClass);
            editor.setFirstComponent(overview);
            editor.setSecondComponent(fieldView);
            DialogForm.addContent(panel_main, editor, 3);

            initListeners();
            refreshReferenceSources(false);
        }

        //设置点默认值
        initDefualtValues();
    }

    private JPanel createRelationships() throws org.dom4j.DocumentException {
        JPanel graph = new JPanel();
        DialogForm.install(graph);
        Element root = org.dom4j.DocumentHelper.parseText(StringUtil.removeStart(loadedXml, "\uFEFF")).getRootElement();
        Element cells = root.element("celllist");
        Element relations = root.element("connectlist");
        Map<String, String> labels = new HashMap<>();
        Map<String, String> references = new HashMap<>();
        if (cells != null) {
            for (Element cell : cells.elements()) {
                labels.put(cell.attributeValue("id"), Objects.toString(
                        cell.attributeValue("displayName"), cell.attributeValue("name")));
                if ("Reference".equalsIgnoreCase(cell.getName()) && cell.attributeValue("refId") != null) {
                    references.put(cell.attributeValue("id"), cell.attributeValue("refId"));
                }
            }
        }
        int row = 0;
        if (relations != null) {
            for (Element relation : relations.elements()) {
                String source = relation.attributeValue("source");
                String target = relation.attributeValue("target");
                if (!labels.containsKey(source) || !labels.containsKey(target)) {
                    continue;
                }
                boolean aggregation = "AggregationRelation".equalsIgnoreCase(relation.getName());
                DialogForm.addControl(graph, entityNode(source, labels.get(source), references.get(source)), 0, row, 1);
                DialogForm.addControl(graph, new JLabel(aggregation ? "聚合  →" : "接口  →"), 1, row, 1);
                DialogForm.addControl(graph, entityNode(target, labels.get(target), references.get(target)), 2, row++
                        , 0);
            }
        }
        if (row == 0) {
            for (ClassComboxDTO entity : entits) {
                DialogForm.addControl(graph, entityNode(entity.getId(), entity.getDisplayName(), null), 0, row++, 0);
            }
        }
        return graph;
    }

    private JButton entityNode(String id, String label, String referenceId) {
        JButton node = command(Objects.toString(label, id), () -> {
            for (int i = 0; i < comboBoxModelClass.getSize(); i++) {
                if (Objects.equals(id, comboBoxModelClass.getElementAt(i).getId())) {
                    comboBoxClass.setSelectedIndex(i);
                    return;
                }
            }
        });
        if (referenceId != null) {
            referenceNodes.computeIfAbsent(referenceId, key -> new ArrayList<>()).add(node);
            node.setToolTipText(referenceTooltip(referenceId));
        }
        return node;
    }

    // 按引用 ID 后台收集所有来源，切换类型后丢弃旧结果。
    // Resolve sources for reference IDs in the background and discard results after the selected types change.
    private void refreshReferenceSources(boolean force) {
        Set<String> ids = new HashSet<>(referenceNodes.keySet());
        propertyMap.values().stream().flatMap(List::stream)
                .map(AddDefField2BmfDialog::referenceId)
                .filter(Objects::nonNull).forEach(ids::add);
        if (!force && ids.equals(referenceIds)) return;
        referenceIds = ids;
        referenceSources = ids.isEmpty() ? new BmfReferenceLookup.Result() : null;
        int generation = ++referenceLookupGeneration;
        updateReferenceTooltips();
        if (ids.isEmpty()) return;

        new Task.Backgroundable(project, "查找元数据引用来源", true) {
            private BmfReferenceLookup.Result loaded;

            @Override
            public void run(ProgressIndicator indicator) {
                try {
                    loaded = BmfReferenceLookup.load(project, bmf, ids, indicator);
                } catch (com.intellij.openapi.progress.ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception e) {
                    loaded = new BmfReferenceLookup.Result();
                    loaded.notes.add("引用来源查询失败，可刷新重试");
                    com.intellij.openapi.diagnostic.Logger.getInstance(AddDefField2BmfDialog.class).warn(e);
                }
            }

            @Override
            public void onSuccess() {
                if (!isDisposed() && generation == referenceLookupGeneration) {
                    referenceSources = loaded;
                    updateReferenceTooltips();
                }
            }

            @Override
            public void onCancel() {
                if (!isDisposed() && generation == referenceLookupGeneration) {
                    referenceSources = new BmfReferenceLookup.Result();
                    referenceSources.notes.add("查询已取消，可刷新重试");
                    updateReferenceTooltips();
                }
            }
        }.queue();
    }

    private void updateReferenceTooltips() {
        referenceNodes.forEach((id, nodes) -> {
            String tooltip = referenceTooltip(id);
            nodes.forEach(node -> node.setToolTipText(tooltip));
        });
        tablePropertis.repaint();
        showSelectionDetails();
    }

    static String referenceId(PropertyDTO field) {
        if (field == null || StringUtil.isBlank(field.getDataType())) return null;
        String id = field.getDataType();
        return PropertyDataTypeEnum.ofType(id) == null ? id : null;
    }

    String preferredReferenceName(String id, String fallback) {
        if (id == null || referenceSources == null) return fallback;
        List<BmfReferenceLookup.Match> matches = referenceSources.matches(id);
        return matches.isEmpty() ? fallback : matches.get(0).name;
    }

    String referenceTooltip(String id) {
        if (referenceSources == null) return "正在查找引用来源，请稍候";
        List<BmfReferenceLookup.Match> matches = referenceSources.matches(id);
        StringBuilder result = new StringBuilder("<html><b>引用 ID</b> ").append(escape(id));
        if (matches.isEmpty()) result.append("<br>工程、数据库和 NC HOME 中未找到匹配定义");
        for (int i = 0; i < matches.size(); i++) {
            BmfReferenceLookup.Match match = matches.get(i);
            result.append("<br><b>版本 ")
                    .append(StringUtil.isBlank(match.version) ? "未标注" : escape(match.version))
                    .append(" · ").append(escape(match.source)).append("</b>");
            if (i == 0) result.append("（采用）");
            result.append(" · ").append(escape(match.kind)).append(" · ").append(escape(match.name))
                    .append("<br>&nbsp;&nbsp;").append(escape(match.location));
        }
        for (String note : referenceSources.notes) result.append("<br>").append(escape(note));
        return result.append("</html>").toString();
    }

    public void fieldsModified() {
        tablePropertis.repaint();
        modificationListener.run();
    }

    private static JButton command(String title, Runnable action) {
        JButton button = new JButton(title);
        button.addActionListener(event -> action.run());
        return button;
    }

    private void addBatchFields() {
        if (comboBoxClass.getSelectedItem() != null) {
            new BatchAddFieldDialog(project, tablePropertis, this, selectedFieldIndex()).show();
        }
    }

    private void setPrimaryKey() {
        ClassComboxDTO entity = (ClassComboxDTO) comboBoxClass.getSelectedItem();
        PropertyDTO selected = getSelect();
        if (selected == null || selected.getState() == VOStatus.DELETED || entity == null) {
            Messages.showInfoMessage(project, "请先选中一个有效字段", "设置实体主键");
            return;
        }
        for (PropertyDTO field : result) {
            if (field.getState() == VOStatus.DELETED) {
                continue;
            }
            boolean key = field == selected;
            if (Boolean.TRUE.equals(field.getIsKey()) != key) {
                field.setIsKey(key);
                if (field.getState() == VOStatus.UNCHANGED) {
                    field.setState(VOStatus.UPDATED);
                }
            }
        }
        changedEntityKeys.put(entity.getId(), selected.getId());
        entity.setKeyAttribute(selected.getId());
        fieldsModified();
        showSelectionDetails();
    }

    private void importTableFields() {
        ClassComboxDTO entity = (ClassComboxDTO) comboBoxClass.getSelectedItem();
        if (entity == null) {
            return;
        }
        ImportTableFieldsDialog.importFields(project, entity.getDefaultTableName(), imported -> {
            if (isDisposed() || imported.isEmpty()) {
                return;
            }
            comboBoxClass.setSelectedItem(entity);
            Set<String> fieldNames = new HashSet<>();
            for (PropertyDTO field : result) {
                if (field.getState() != VOStatus.DELETED && field.getFieldName() != null) {
                    fieldNames.add(field.getFieldName().toLowerCase(Locale.ROOT));
                }
            }
            List<PropertyDTO> newFields = imported.stream()
                    .filter(field -> fieldNames.add(field.getFieldName().toLowerCase(Locale.ROOT)))
                    .collect(Collectors.toList());
            long keyCount = newFields.stream().filter(field -> Boolean.TRUE.equals(field.getIsKey())).count();
            boolean hasExistingKey = StringUtil.isNotBlank(entity.getKeyAttribute())
                    || result.stream().anyMatch(field -> Boolean.TRUE.equals(field.getIsKey())
                    && field.getState() != VOStatus.DELETED);
            if (hasExistingKey || keyCount != 1) {
                newFields.forEach(field -> field.setIsKey(false));
            }
            insertFields(newFields, result.size(), true);
            int skipped = imported.size() - newFields.size();
            String message = "已添加 " + newFields.size() + " 个字段，跳过 " + skipped + " 个同名字段。";
            if (keyCount > 1 && !hasExistingKey) {
                message += " 源表使用复合主键，请在元数据中确认实体主属性。";
            }
            Messages.showInfoMessage(project, message, "从数据库表导入字段");
        });
    }

    private void chooseReferenceType() {
        if (tablePropertis.isEditing() && !tablePropertis.getCellEditor().stopCellEditing()) {
            return;
        }
        PropertyDTO field = getSelect();
        if (field == null || field.getState() == VOStatus.DELETED) {
            Messages.showInfoMessage(project, "请先选中要设置引用类型的字段", "选择引用类型");
            return;
        }
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, false, false, false, false, false)
                .withFileFilter(file -> "bmf".equalsIgnoreCase(file.getExtension()))
                .withTitle("选择引用实体所在的 BMF");
        VirtualFile file = FileChooser.chooseFile(descriptor, project, bmf);
        if (file == null) {
            return;
        }
        try {
            List<ClassComboxDTO> entities = MetaBFMReadFromBmfFileUtil.readEntityList(
                            FileUtil.readUtf8String(file.toNioPath().toFile())).getClassDTOS().stream()
                    .filter(entity -> ClassDTO.CLASSTYPE_ENTITY.equals(entity.getClassType()))
                    .map(ClassComboxDTO::ofClassDTO).collect(Collectors.toList());
            if (entities.isEmpty()) {
                Messages.showInfoMessage(project, "所选 BMF 中没有可引用的实体", "选择引用类型");
                return;
            }
            JComboBox<ClassComboxDTO> choices = new JComboBox<>(entities.toArray(new ClassComboxDTO[0]));
            DialogWrapper picker = new DialogWrapper(project) {
                {
                    setTitle("选择引用实体");
                    init();
                }

                @Override
                protected JComponent createCenterPanel() {
                    JPanel panel = new JPanel(new BorderLayout());
                    panel.setBorder(JBUI.Borders.empty(8));
                    panel.add(choices);
                    return panel;
                }
            };
            if (!picker.showAndGet()) {
                return;
            }
            ClassComboxDTO entity = (ClassComboxDTO) choices.getSelectedItem();
            field.setDataType(entity.getId());
            if (!file.equals(bmf)) {
                externalTypes.put(field.getId(), entity.getId());
            } else {
                externalTypes.remove(field.getId());
            }
            field.setDataTypeStyle(305);
            field.setDataTypeStyleName("REF");
            field.setTypeDisplayName(entity.getDisplayName());
            field.setTypeName(entity.getName());
            if (field.getState() == VOStatus.UNCHANGED) {
                field.setState(VOStatus.UPDATED);
            }
            setPerpotiesTableRows(result);
            refreshReferenceSources(false);
        } catch (RuntimeException error) {
            LogUtil.error("读取引用实体失败", error);
            Messages.showErrorDialog(project, "无法读取所选 BMF 的实体", "选择引用类型");
        }
    }

    private void updateField(TableModelEvent event) {
        if (loadingRows || event.getType() != TableModelEvent.UPDATE || event.getColumn() < 0 || result == null) {
            return;
        }
        int row = event.getFirstRow();
        if (row < 0 || row >= result.size()) {
            return;
        }
        PropertyDTO field = result.get(row);
        String value = Objects.toString(tableModelPropertis.getValueAt(row, event.getColumn()), "");
        switch (event.getColumn()) {
            case 1:
                field.setName(value);
                break;
            case 2:
                field.setDisplayName(value);
                break;
            case 3:
                field.setDataTypeStyle((Integer) new DataTypeStyleConverter().getConvertResult(value));
                field.setDataTypeStyleName(value);
                break;
            case 4:
                PropertyDataTypeEnum type = Arrays.stream(PropertyDataTypeEnum.values())
                        .filter(candidate -> candidate.getDataType().startsWith("BS"))
                        .filter(candidate -> candidate.getTypeDisplayName().equals(value))
                        .findFirst().orElse(null);
                if (type == null) {
                    return;
                }
                externalTypes.remove(field.getId());
                field.setDataType(type.getDataType())
                        .setDbtype(type.getDbtype())
                        .setTypeName(type.getTypeName())
                        .setTypeDisplayName(type.getTypeDisplayName())
                        .setFieldType(type.getFieldType());
                loadingRows = true;
                try {
                    tableModelPropertis.setValueAt(field.getFieldType(), row, 6);
                } finally {
                    loadingRows = false;
                }
                break;
            case 5:
                field.setFieldName(value);
                break;
            case 6:
                field.setFieldType(value);
                break;
            case 7:
                field.setRefModelName(value);
                break;
            case 8:
                try {
                    Integer length = value.trim().isEmpty() ? null : Integer.valueOf(value.trim());
                    if (length != null && length < 0) {
                        throw new NumberFormatException();
                    }
                    field.setAttrLength(length);
                } catch (NumberFormatException invalid) {
                    loadingRows = true;
                    try {
                        tableModelPropertis.setValueAt(field.getAttrLength(), row, 8);
                    } finally {
                        loadingRows = false;
                    }
                    Messages.showErrorDialog(project, "字段长度应为空或非负整数", "编辑元数据");
                    return;
                }
                break;
            case 9:
                field.setDefaultValue(value);
                break;
            case 10:
                field.setDescription(value);
                break;
            default:
                return;
        }
        if (field.getState() == VOStatus.UNCHANGED) {
            field.setState(VOStatus.UPDATED);
        }
        fieldsModified();
        showSelectionDetails();
        if (event.getColumn() == 4) refreshReferenceSources(false);
    }

    public JComponent editorComponent() {
        return createCenterPanel();
    }

    public void disposeEditor() {
        dispose();
    }

    public boolean hasPendingChanges() {
        return !changedEntityKeys.isEmpty() || (tablePropertis != null && tablePropertis.isEditing()) || propertyMap.values().stream()
                .flatMap(List::stream).anyMatch(field -> field.getState() != VOStatus.UNCHANGED);
    }

    // 先结束表格编辑并检查 XML 并发修改，再按字段状态保存到原始 BMF。
    // Commit table edits and check for concurrent XML changes before writing field changes to the original BMF.
    public boolean save2Files() {
        if (tablePropertis == null) {
            Messages.showInfoMessage(project, "当前没有可保存的字段编辑器", "保存元数据");
            return false;
        }
        if (tablePropertis.isEditing() && !tablePropertis.getCellEditor().stopCellEditing()) {
            Messages.showInfoMessage(project, "请先修正表格中正在编辑的单元格", "保存元数据");
            return false;
        }
        if (!hasPendingChanges()) {
            Messages.showInfoMessage(project, "没有需要保存的修改", "保存元数据");
            return false;
        }
        if (!validateFieldNames()) {
            return false;
        }
        if (!bmf.isValid() || !bmf.isWritable()) {
            Messages.showErrorDialog(project, "元数据文件已失效或不可写", "保存元数据");
            return false;
        }
        Document sourceDocument = FileDocumentManager.getInstance().getCachedDocument(bmf);
        if (!Objects.equals(loadedXml, FileUtil.readUtf8String(bmf.toNioPath().toFile()))
                || (sourceDocument != null && FileDocumentManager.getInstance().isDocumentUnsaved(sourceDocument))) {
            Messages.showErrorDialog(project, "源文件已修改，请处理 XML 编辑器中的修改后重新打开元数据编辑器", "保存元数据");
            return false;
        }
//        String bmfXml = FileUtil.readUtf8String(bmf.toNioPath().toFile());
//        if (bmfXml.startsWith("\uFEFF")) {
//            bmfXml = StringUtil.removeStart(bmfXml, "\uFEFF");
//        }
        org.dom4j.Document doc;
        org.dom4j.Element root;
        Set<String> legacyTypes;
        try {
            doc = BmfValidationUtil.readXml(loadedXml);
            root = doc.getRootElement();
            legacyTypes = BmfValidationUtil.existingFieldTypes(doc);

            long version = Long.parseLong(root.attributeValue("version"));
            if (version < 0 || version == Long.MAX_VALUE) throw new IllegalArgumentException("组件版本无效：" + version);
            root.addAttribute("version", String.valueOf(version + 1));
        } catch (Throwable e) {
            //出错了
            e.printStackTrace();
            LogUtil.error("解析 XML 文件失败", e);
            Messages.showErrorDialog(project, Objects.toString(e.getMessage(), e.toString()), "保存元数据失败");
            return false;
        }

        org.dom4j.Element celllist = null;
        List<Element> ets = null;
        if (root.elements("celllist").size() < 1) {
            celllist = root.addElement("celllist");
        } else {
            celllist = root.element("celllist");
        }
        ets = celllist.elements("entity");

        HashMap<String, org.dom4j.Element> entityId2EleMap = Maps.newHashMap();
        for (Element et : ets) {
            entityId2EleMap.put(et.attributeValue("id"), et);
        }

        Map<String, String> attributeNameMaping = MetaAggVOConvertToXmlUtil.NAMEMAPING_ENTITY_ATTRIBUTE;

        org.dom4j.Element e = null;
        for (String entityId : propertyMap.keySet()) {
            e = entityId2EleMap.get(entityId);
            if (e == null) {
                continue;
            }

            List<PropertyDTO> vs = propertyMap.get(entityId);
            if (changedEntityKeys.containsKey(entityId)) {
                e.addAttribute("keyAttributeId", changedEntityKeys.get(entityId));
            } else if (StringUtil.isBlank(e.attributeValue("keyAttributeId"))) {
                List<PropertyDTO> keys = vs.stream()
                        .filter(field -> field.getState() != VOStatus.DELETED && Boolean.TRUE.equals(field.getIsKey()))
                        .collect(Collectors.toList());
                if (keys.size() == 1 && keys.get(0).getState() == VOStatus.NEW) {
                    e.addAttribute("keyAttributeId", keys.get(0).getId());
                }
            }
            int i = 1;
            for (PropertyDTO v : vs) {
                if (v.getState() != VOStatus.DELETED) {
                    v.setAttrsequence(i++);
                }
            }

            Map<String, Element> attrId2EleMap = new HashMap<>();
            Element attributelist = e.element("attributelist");
            if (attributelist != null) {
                attrId2EleMap = attributelist.elements("attribute")
                        .stream().filter(element -> element.attributeValue("id") != null)
                        .collect(Collectors.toMap(v -> v.attributeValue("id"), v -> v, (first, second) -> first));
            } else {
                attributelist = e.addElement("attributelist");
            }

            Map<Integer, List<PropertyDTO>> state2ProsMap =
                    vs.stream().collect(Collectors.groupingBy(v -> v.getState()));
            List<PropertyDTO> ps = state2ProsMap.get(VOStatus.DELETED);
            if (CollUtil.isNotEmpty(ps)) {
                for (PropertyDTO p : ps) {
                    Element el = attrId2EleMap.get(p.getId());
                    if (el != null) {
                        attributelist.remove(el);
                    }
                }
            }

            ps = state2ProsMap.get(VOStatus.NEW);
            if (CollUtil.isNotEmpty(ps)) {
                for (PropertyDTO p : ps) {
                    Element el = attributelist.addElement("attribute");
                    XmlUtil.addAttr(doc, el, p, attributeNameMaping);
                    el.addAttribute("dataTypeStyle", p.getDataTypeStyleName());
                    el.addAttribute("visibility", p.getVisibilityName());
                    // 官方发布服务会拆箱 isKey；DTO 未给出值时补 false，主键的 true 保留。
                    if (StringUtil.isBlank(el.attributeValue("isKey"))) el.addAttribute("isKey", "false");
                    BmfUtil.fillAttributeDefaults(el);
                }
            }

            ps = state2ProsMap.get(VOStatus.UPDATED);
            if (CollUtil.isNotEmpty(ps)) {
                for (PropertyDTO p : ps) {
                    Element el = attrId2EleMap.get(p.getId());
                    if (el == null) {
                        el = attributelist.addElement("attribute");
                    }
                    XmlUtil.addAttr(doc, el, p, attributeNameMaping);
                    el.addAttribute("dataTypeStyle", p.getDataTypeStyleName());
                    el.addAttribute("visibility", p.getVisibilityName());
                    if (StringUtil.isBlank(el.attributeValue("isKey"))) el.addAttribute("isKey", "false");
                    BmfUtil.fillAttributeDefaults(el);
                }
            }

            ps = state2ProsMap.get(VOStatus.UNCHANGED);
            if (CollUtil.isNotEmpty(ps)) {
                for (PropertyDTO p : ps) {
                    Element el = attrId2EleMap.get(p.getId());
                    if (el != null) {
                        el.addAttribute("sequence", String.valueOf(p.getAttrsequence()));
                    }
                }
            }
        }

        addReferencedTypes(root);
        String xml = doc.asXML();
        // 快速编辑同样确认本地保存，确认期间若文件变更则中止写入。
        // Confirm local quick-edit saves too, and reject any file changes made while the prompt was open.
        if (BmfSaveValidationDialog.confirm(project, bmf, xml, legacyTypes, List.of()) == BmfSaveValidationDialog.Decision.CANCEL)
            return false;
        IOException[] failure = new IOException[1];
        WriteCommandAction.runWriteCommandAction(project, () -> {
            try {
                Document current = FileDocumentManager.getInstance().getCachedDocument(bmf);
                if (!bmf.isValid() || !bmf.isWritable() || !Objects.equals(loadedXml,
                        FileUtil.readUtf8String(bmf.toNioPath().toFile()))
                        || (current != null && FileDocumentManager.getInstance().isDocumentUnsaved(current))) {
                    throw new IOException("源文件已修改或不可写，请重新打开元数据编辑器");
                }
                bmf.setBinaryContent(xml.getBytes(StandardCharsets.UTF_8));
            } catch (IOException error) {
                failure[0] = error;
            }
        });
        if (failure[0] != null) {
            LogUtil.error("保存元数据失败", failure[0]);
            Messages.showErrorDialog(project, failure[0].getMessage(), "保存元数据失败");
            return false;
        }
        LogUtil.infoAndHide("元数据已保存");
        ClassComboxDTO selectedEntity = (ClassComboxDTO) comboBoxClass.getSelectedItem();
        changedEntityKeys.clear();
        externalTypes.clear();
        comboBoxModelClass = new DefaultComboBoxModel<>(readClassList());
        comboBoxClass.setModel(comboBoxModelClass);
        if (selectedEntity != null) {
            for (int index = 0; index < comboBoxModelClass.getSize(); index++) {
                if (Objects.equals(selectedEntity.getId(), comboBoxModelClass.getElementAt(index).getId())) {
                    comboBoxClass.setSelectedIndex(index);
                    break;
                }
            }
        }
        loadPerpotes((ClassComboxDTO) comboBoxClass.getSelectedItem());
        return true;
    }

    private void addReferencedTypes(Element root) {
        Element dependencies = root.element("refdepends");
        Set<String> known = new HashSet<>();
        if (dependencies != null) {
            for (Element dependency : dependencies.elements("dependfile")) {
                known.add(dependency.attributeValue("entityid"));
            }
        }
        List<String> targets = propertyMap.values().stream().flatMap(List::stream)
                .filter(field -> field.getState() != VOStatus.DELETED)
                .map(field -> externalTypes.get(field.getId()))
                .filter(Objects::nonNull)
                .filter(known::add)
                .collect(Collectors.toList());
        if (!targets.isEmpty()) {
            if (dependencies == null) {
                dependencies = root.addElement("refdepends");
            }
            for (String target : targets) {
                dependencies.addElement("dependfile").addAttribute("entityid", target);
            }
        }
    }

    private boolean validateFieldNames() {
        for (ClassComboxDTO entity : entits) {
            Map<String, PropertyDTO> names = new HashMap<>();
            for (PropertyDTO field : propertyMap.get(entity.getId())) {
                if (field.getState() == VOStatus.DELETED) {
                    if (StringUtil.isNotBlank(entity.getKeyAttribute())
                            && Objects.equals(entity.getKeyAttribute(), field.getId())) {
                        Messages.showErrorDialog(project, entity.getDisplayName() + " 的主键已标记删除，请先指定新的主键",
                                "保存元数据");
                        return false;
                    }
                    continue;
                }
                String name = Objects.toString(field.getName(), "").trim().toLowerCase(Locale.ROOT);
                PropertyDTO previous = names.putIfAbsent(name, field);
                if ((name.isEmpty() && field.getState() != VOStatus.UNCHANGED)
                        || (previous != null && (previous.getState() != VOStatus.UNCHANGED
                        || field.getState() != VOStatus.UNCHANGED))) {
                    Messages.showErrorDialog(project, entity.getDisplayName() + " 存在空白或重复的字段名称 "
                            + Objects.toString(field.getName(), ""), "保存元数据");
                    return false;
                }
            }
        }
        return true;
    }

    public void initFiles(int type) {
        new ExportbmfDialog(getProject()).initFiles(type);
    }

    @Override
    protected JComponent createCenterPanel() {
        if (contentPane == null) {
            try {
                createCenterPanel0();
            } catch (Exception e) {
                e.printStackTrace();
                LogUtil.error(e.getMessage(), e);
            }
        }

        return this.contentPane;
    }

    public void initDefualtValues() {
        try {
            labelInfo.setText("注意:点击属性表格右键出现功能,背景行粉色 标记删除行,背景行绿色 更新行,背景行 白色 新增行!(都必须点击 "
                    + getOKButtonTextStr() + " 按钮后才会真的保存写入文件)");

            removeAll(tableModelClass);
            if (CollUtil.isNotEmpty(entits)) {
                for (ClassComboxDTO e : entits) {
                    Vector row = new Vector();
                    for (int i = 0; i < tableAttrs.length; i++) {
                        row.add(ReflectUtil.getFieldValue(e, tableAttrs[i]));
                    }
                    tableModelClass.addRow(row);
                }
                tableClass.fitTableColumns();
            }

            loadPerpotes((ClassComboxDTO) comboBoxClass.getSelectedItem());
        } catch (Throwable e) {
            e.printStackTrace();
            LogUtil.error(e.getMessage(), e);
        }
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return this.getClass().getName();
    }

    private void onCancel() {
        dispose();
    }

    public void removeAll(DefaultTableModel tm) {
        while (tm.getRowCount() > 0) {
            tm.removeRow(0);
        }
    }

    public List<PropertyDTO> getSelects() {
        int[] rows = tablePropertis.getSelectedRows();
        if (rows == null || rows.length < 1) {
            return null;
        }

        ArrayList<PropertyDTO> ps = new ArrayList();
        for (int row : rows) {
            ps.add(getRow(row));
        }
        return ps;
    }

    public PropertyDTO getSelect() {
        return getRow(tablePropertis.getSelectedRow());
    }

    public void loadPerpotes(ClassComboxDTO c) {
        if (tablePropertis.isEditing()) {
            tablePropertis.getCellEditor().stopCellEditing();
        }
        setPerpotiesTableRows(c == null ? new ArrayList<>() : propertyMap.get(c.getId()));
        showSelectionDetails();
    }

    private void showSelectionDetails() {
        ClassComboxDTO entity = (ClassComboxDTO) comboBoxClass.getSelectedItem();
        PropertyDTO field = getSelect();
        if (field != null) {
            String type = preferredReferenceName(referenceId(field), field.getTypeDisplayName());
            entityDetails.setText("<html><b>字段属性</b><br><br>名称 " + escape(field.getName())
                    + "<br>显示名称 " + escape(field.getDisplayName()) + "<br>字段名称 " + escape(field.getFieldName())
                    + "<br>类型 " + escape(type) + "<br>主键 " + (Boolean.TRUE.equals(field.getIsKey()) ? "是" : "否")
                    + "<br>参照 " + escape(field.getRefModelName())
                    + "<br>长度 " + Objects.toString(field.getAttrLength(), "") + "<br>描述 "
                    + escape(field.getDescription()) + "</html>");
        } else {
            entityDetails.setText(entity == null ? "没有可编辑的实体" : "<html><b>实体属性</b><br><br>名称 "
                    + escape(entity.getDisplayName()) + "<br>表名 " + escape(entity.getDefaultTableName())
                    + "<br>类名 " + escape(entity.getFullClassName()) + "<br>ID " + escape(entity.getId()) + "</html>");
        }
    }

    private static String escape(String value) {
        return Objects.toString(value, "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public int selectedFieldIndex() {
        int view = tablePropertis.getSelectedRow();
        return view < 0 ? -1 : tablePropertis.convertRowIndexToModel(view);
    }

    Vector<ClassComboxDTO> entits;
    ComponentDTO componentDTO;

    private Vector<ClassComboxDTO> readClassList() {
        String xml = FileUtil.readUtf8String(bmf.toNioPath().toFile());
        loadedXml = xml;
        componentDTO = MetaBFMReadFromBmfFileUtil.readEntityList(xml);
        List<? extends ClassDTO> es = componentDTO.getClassDTOS();

        entits = new Vector(es.stream()
                .filter(e -> Integer.valueOf(ClassDTO.CLASSTYPE_ENTITY).equals(e.getClassType()))
                .map(ClassComboxDTO::ofClassDTO)
                .collect(Collectors.toList()));
        for (ClassComboxDTO entit : entits) {
            entit.setOwnModule(componentDTO.getOwnModule());
        }

        propertyMap.clear();
        for (ClassComboxDTO v : entits) {
            propertyMap.put(v.getId(), V.get(v.getPerperties(), new ArrayList<>()));
        }

        return entits;
    }

    public PropertyDTO getRow(int row) {
        if (row < 0 || row >= tablePropertis.getRowCount() || result == null) {
            return null;
        }
        return result.get(tablePropertis.convertRowIndexToModel(row));
    }

    public static volatile List<PropertyDTO> copyedPropertis;

    public List<PropertyDTO> getCopyedPropertis() {
        return copyedPropertis;
    }

    public void setCopyedPropertis(List<PropertyDTO> ps) {
        copyedPropertis = ps;
    }

    public void setPerpotiesTableRows(List<PropertyDTO> vs) {
        loadingRows = true;
        removeAll(tableModelPropertis);
        result = vs;
        if (CollUtil.isNotEmpty(vs)) {
            for (PropertyDTO e : vs) {
                Vector row = new Vector();
                for (int i = 0; i < tablePropAttrs.length; i++) {
                    row.add(ReflectUtil.getFieldValue(e, tablePropAttrs[i]));
                }
                tableModelPropertis.addRow(row);
            }
            tablePropertis.fitTableColumns();
        }
        loadingRows = false;
        modificationListener.run();
    }

    private void initListeners() {
        tablePropertis.addMouseListener(new ProperteListTableMouseListenerImpl(this));
        tableClass.addMouseListener(new ClassListTableMouseListenerImpl(this));
        tableClass.getSelectionModel().addListSelectionListener(event -> {
            int row = tableClass.getSelectedRow();
            if (!event.getValueIsAdjusting() && row >= 0 && row < comboBoxModelClass.getSize()) {
                comboBoxClass.setSelectedIndex(tableClass.convertRowIndexToModel(row));
            }
        });
        comboBoxClass.addItemListener(new ItemListener() {
            @Override
            public void itemStateChanged(ItemEvent e) {
                if (e.getStateChange() == ItemEvent.SELECTED) {
                    loadPerpotes((ClassComboxDTO) e.getItem());
                }
            }
        });
    }

    @Override
    protected void doOKAction() {
        int updateClassPath = Messages.showYesNoDialog("确定保存修改到文件?"
                , "询问", Messages.getQuestionIcon());
        if (updateClassPath != Messages.OK) {
            return;
        }
        // 保存成功才关窗；失败时保留窗口并给出反馈，便于用户修正后重试。
        if (save2Files()) {
            Messages.showInfoMessage(project, "元数据已保存到 " + bmf.getName(), "保存元数据");
            super.doOKAction();
        }
    }

    @Override
    public void doCancelAction() {
        int updateClassPath = Messages.showYesNoDialog("你确定不保存文件,直接关闭?"
                , "询问", Messages.getQuestionIcon());
        if (updateClassPath != Messages.OK) {
            return;
        }

        super.doCancelAction();
    }

    public void addDef(PropertyDataTypeEnum type) {
        if (comboBoxClass.getSelectedItem() == null) {
            return;
        }
        AddDefFieldDialog d = new AddDefFieldDialog(getProject(), this, type);
        if (d.showAndGet()) {
            String prefix = d.getTextFieldFieldCodePrefix().getText().trim();
            String prefixName = d.getTextFieldFieldNamePrefix().getText().trim();
            int start = d.getTextFieldNum().getNumber();
            int count = d.getTextFieldCount().getNumber();

            PropertyDTO template = d.getPropertyDTO();
            PropertyDTO p = type.is(PropertyDataTypeEnum.ofType(template.getDataType()))
                    ? template : new PropertyDTO().setAttrLength(20).setNullable(true);
            ArrayList<PropertyDTO> ps = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                try {
                    p = p.clone();
                    p.setId(StringUtil.uuid());
                    p.setDataTypeStyle(300);
                    p.setFieldName(prefix + (start + i));
                    p.setName(prefix + (start + i));
                    p.setDisplayName(prefixName + (start + i));
                    p.setTypeName(type.getTypeName());
                    p.setFieldType(type.getFieldType());
                    p.setDataType(type.getDataType());
                    p.setDbtype(type.getDbtype());
                    p.setTypeDisplayName(type.getTypeDisplayName());
                    p.fixDisplays();
                    ps.add(p);
                } catch (CloneNotSupportedException e) {
                }
            }

            past2LineAfter(ps, selectedFieldIndex() + 1);
        }
    }

    public void past2LineAfter(List<PropertyDTO> fields, int index) {
        insertFields(fields, index, false);
    }

    // 新增字段使用新的 ID 和当前实体 ID，避免粘贴时覆盖其他实体的字段或主键。
    // Assign new IDs owned by the selected entity so pasted fields cannot replace another entity's fields or key.
    private void insertFields(List<PropertyDTO> fields, int index, boolean preserveKey) {
        ClassComboxDTO entity = (ClassComboxDTO) comboBoxClass.getSelectedItem();
        if (entity == null || CollUtil.isEmpty(fields)) {
            return;
        }
        List<PropertyDTO> copies = new ArrayList<>(fields.size());
        try {
            for (PropertyDTO field : fields) {
                PropertyDTO copy = field.clone();
                copy.setId(StringUtil.uuid());
                copy.setClassID(entity.getId());
                if (!preserveKey) {
                    copy.setIsKey(false);
                }
                copy.setState(VOStatus.NEW);
                copies.add(copy);
            }
        } catch (CloneNotSupportedException error) {
            LogUtil.error("复制元数据字段失败", error);
            return;
        }

        getResult().addAll(Math.max(0, Math.min(index, getResult().size())), copies);
        for (int row = 0; row < getResult().size(); row++) {
            getResult().get(row).setAttrsequence(row + 1);
        }
        setPerpotiesTableRows(getResult());
        refreshReferenceSources(false);
    }

    public void past2top() {
        past2top(getCopyedPropertis());
    }

    public void past2top(List<PropertyDTO> fields) {
        past2LineAfter(fields, 0);
    }

    public void past2tail() {
        past2tail(getCopyedPropertis());
    }

    public void past2tail(List<PropertyDTO> fields) {
        past2LineAfter(fields, getResult().size());
    }
}
