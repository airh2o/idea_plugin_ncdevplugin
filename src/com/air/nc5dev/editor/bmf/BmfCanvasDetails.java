package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.meta.BmfReferenceLookup;
import com.air.nc5dev.util.meta.BmfAttributePath;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.ui.table.JBTable;
import org.dom4j.Element;

import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.Component;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.label;

final class BmfCanvasDetails {
    private final BmfCanvasDocument document;
    private final JButtonPanel mappings;
    private final JBTable mapTable = new AutoFitJBTable();
    private final JBTable references = new AutoFitJBTable();
    private final JBTable objects = new AutoFitJBTable();
    private final JBTextArea source = new JBTextArea();
    private final Runnable changed;
    private final List<Mapping> rows = new ArrayList<>();
    private Element entity;

    BmfCanvasDetails(BmfCanvasDocument document, Runnable changed) {
        this.document = document;
        this.changed = changed;
        mappings = new JButtonPanel(mapTable, this::autoMap);
        references.setAutoCreateRowSorter(true);
        objects.setAutoCreateRowSorter(true);
        source.setEditable(false);
    }

    JComponent mappings() {
        return mappings;
    }

    JComponent references() {
        return new JBScrollPane(references);
    }

    JComponent objects() {
        return new JBScrollPane(objects);
    }

    JComponent source() {
        return new JBScrollPane(source);
    }

    boolean commit() {
        return !mapTable.isEditing() || mapTable.getCellEditor().stopCellEditing();
    }

    boolean isEditing() {
        return mapTable.isEditing();
    }

    void showEntity(Element selection, BmfReferenceLookup.Result lookup) {
        if (!commit()) return;
        entity = selection;
        rows.clear();
        Map<String, List<Element>> byInterface = new LinkedHashMap<>();
        Element implementations = selection.element("busiitfs");
        if (implementations != null) implementations.elements("itfid")
                .forEach(item -> byInterface.putIfAbsent(item.getTextTrim(), new ArrayList<>()));
        Element existing = selection.element("busimaps");
        if (existing != null) existing.elements("busimap").forEach(mapping ->
                byInterface.computeIfAbsent(attr(mapping, "busiitfid"), id -> new ArrayList<>()).add(mapping));
        byInterface.forEach((id, saved) -> addInterface(id, saved, lookup));
        List<FieldChoice> choices = new ArrayList<>();
        choices.add(new FieldChoice("", "未映射"));
        document.items(entity).forEach(field -> choices.add(new FieldChoice(attr(field, "id"), caption(field))));
        // 映射控件存字段 ID，界面显示名称。自动映射只填未映射且编码唯一的字段。
        // Store field IDs behind readable labels and auto-map only unmapped properties with one exact code match.
        DefaultTableModel model = new DefaultTableModel(new String[]{"接口名称", "接口属性名称", "映射属性", "映射扩展属性"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                Mapping mapping = rows.get(row);
                return !mapping.propertyId.isBlank() && (column == 2 || (column == 3 && !childFields(mapping).isEmpty()));
            }

            @Override
            public void setValueAt(Object value, int row, int column) {
                if (!(value instanceof FieldChoice)) return;
                FieldChoice choice = (FieldChoice) value;
                Mapping mapping = rows.get(row);
                if (column == 2) {
                    if (setMapping(mapping, choice.id)) {
                        super.setValueAt("", row, 3);
                        changed.run();
                    }
                    super.setValueAt(value, row, column);
                } else if (column == 3 && setMappedChild(mapping, choice.id)) {
                    super.setValueAt(attr(mapping.xml, "attrpath"), row, column);
                    changed.run();
                }
            }
        };
        for (Mapping mapping : rows) {
            FieldChoice choice =
                    choices.stream().filter(candidate -> candidate.id.equals(mapping.fieldId())).findFirst()
                            .orElse(new FieldChoice(mapping.fieldId(), mapping.fieldId()));
            model.addRow(new Object[]{mapping.interfaceName, mapping.label, choice,
                    mapping.xml == null ? "" : attr(mapping.xml, "attrpath")});
        }
        mapTable.setModel(model);
        // 复用字段表的菜单式下拉，避免主题缺少 Swing 滚动条委托时退成只读文本。
        // Reuse the field table's dropdown menu so missing Swing scrollbar delegates cannot disable editing.
        mapTable.getColumnModel().getColumn(2).setCellEditor(new MappingChoiceEditor(choices));
        mapTable.getColumnModel().getColumn(3).setCellEditor(new ExtendedMappingEditor());
        var choiceRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean selected,
                                                           boolean focused, int row, int column) {
                Object label = table.isCellEditable(row, column) ? Objects.toString(value, "") + "  ▾" : value;
                return super.getTableCellRendererComponent(table, label, selected, focused, row, column);
            }
        };
        mapTable.getColumnModel().getColumn(2).setCellRenderer(choiceRenderer);
        mapTable.getColumnModel().getColumn(3).setCellRenderer(choiceRenderer);
        mapTable.getColumnModel().getColumn(3).setHeaderValue("映射扩展属性");
        mapTable.getTableHeader().setToolTipText("先在「映射属性」选择指向子实体的属性，再双击「映射扩展属性」选子字段");
        mapTable.getEmptyText().setText("此实体暂无业务接口属性映射");
        references.setModel(referenceRows(selection, lookup));
        references.getEmptyText().setText("此实体暂无参照或引用字段");
    }

    void showComponent() {
        var model = table("类型", "ID", "名称", "显示名", "创建人", "创建时间", "修改人", "修改时间");
        document.nodes().forEach(node -> model.addRow(new Object[]{node.getName(), attr(node, "id"), attr(node, "name"),
                label(node), attr(node, "creator"), attr(node, "createTime"), attr(node, "modifier"), attr(node,
                "modifyTime")}));
        objects.setModel(model);
    }

    void updateSource() {
        // 这里展示当前草稿的 XML，便于核对落盘前的序列化内容。
        // Preview the draft XML so users can inspect what will be serialized before saving.
        source.setText(document.xml.asXML());
        source.setCaretPosition(0);
    }

    private void addInterface(String id, List<Element> saved, BmfReferenceLookup.Result lookup) {
        List<BmfReferenceLookup.Match> matches = lookup == null ? List.of() : lookup.matches(id);
        Element local = document.nodes().stream().filter(node -> id.equals(attr(node, "id"))).findFirst().orElse(null);
        Element reference =
                document.nodes().stream().filter(node -> id.equals(attr(node, "refId"))).findFirst().orElse(null);
        String name = local != null ? label(local) : !matches.isEmpty() ? matches.get(0).name : reference == null ?
                id : label(reference);
        Map<String, BmfReferenceLookup.InterfaceProperty> properties = new LinkedHashMap<>();
        for (BmfReferenceLookup.Match match : matches) match.properties().forEach(properties::putIfAbsent);
        Element localFields = local == null ? null : local.element("busiItfAttrs");
        if (localFields != null) localFields.elements().forEach(field ->
                properties.put(attr(field, "id"), new BmfReferenceLookup.InterfaceProperty(attr(field, "name"),
                        caption(field))));
        for (Element map : saved) {
            String propertyId = attr(map, "busiitfattrid");
            BmfReferenceLookup.InterfaceProperty property = properties.remove(propertyId);
            rows.add(new Mapping(id, name, propertyId, property, map));
        }
        properties.forEach((propertyId, property) -> rows.add(new Mapping(id, name, propertyId, property, null)));
        if (saved.isEmpty() && properties.isEmpty()) rows.add(new Mapping(id, name, "", null, null));
    }

    private boolean setMapping(Mapping row, String fieldId) {
        if (row.fieldId().equals(fieldId)) return false;
        if (row.xml == null) {
            row.xml = BmfCanvasDocument.section(entity, "busimaps").addElement("busimap");
            row.xml.addAttribute("cellid", attr(entity, "id"));
            row.xml.addAttribute("busiitfid", row.interfaceId);
            row.xml.addAttribute("busiitfattrid", row.propertyId);
            row.xml.addAttribute("attrpath", "");
            row.xml.addAttribute("attrpathid", "");
        }
        row.xml.addAttribute("attrid", fieldId);
        row.xml.addAttribute("attrpath", "");
        row.xml.addAttribute("attrpathid", "");
        return true;
    }

    private List<Element> childFields(Mapping row) {
        Element parent = BmfAttributePath.fieldById(entity, row.fieldId());
        Element child = BmfAttributePath.childEntity(entity, parent);
        return child == null ? List.of() : document.items(child);
    }

    private boolean setMappedChild(Mapping row, String id) {
        if (row.xml == null || id.equals(attr(row.xml, "attrpathid"))) return false;
        // 官方 BMF 保存父属性 ID、父.子编码和子字段 ID，清空扩展只移除路径。
        // Store the parent ID, parent.child names and the child field ID. Clearing an extension keeps the parent
        // mapping.
        Element parent = BmfAttributePath.fieldById(entity, row.fieldId());
        Element child = BmfAttributePath.fieldById(BmfAttributePath.childEntity(entity, parent), id);
        if (!id.isBlank() && child == null) return false;
        row.xml.addAttribute("attrpath", child == null ? "" : BmfAttributePath.format(parent, child));
        row.xml.addAttribute("attrpathid", id);
        return true;
    }

    private static class MappingChoiceEditor extends BmfCanvasPanel.ChoiceEditor<FieldChoice> {
        MappingChoiceEditor(List<FieldChoice> choices) {
            super(choices, FieldChoice::toString);
        }

        @Override
        void showOptions(List<FieldChoice> options, Function<FieldChoice, String> label,
                         Consumer<FieldChoice> apply) {
            // 大实体的数百个字段需要可滚动列表。 Large entities need a scrollable field picker.
            JBPopupFactory.getInstance().createPopupChooserBuilder(options).setVisibleRowCount(12)
                    .setItemChosenCallback(apply::accept).createPopup().showUnderneathOf(choice);
        }
    }

    private final class ExtendedMappingEditor extends MappingChoiceEditor {
        private Mapping mapping;

        ExtendedMappingEditor() {
            super(List.of());
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean selected, int row,
                                                     int column) {
            mapping = rows.get(table.convertRowIndexToModel(row));
            return super.getTableCellEditorComponent(table, value, selected, row, column);
        }

        @Override
        List<FieldChoice> options() {
            List<FieldChoice> candidates = new ArrayList<>();
            candidates.add(new FieldChoice("", "不映射子字段"));
            childFields(mapping).forEach(field -> candidates.add(
                    new FieldChoice(attr(field, "id"), caption(field) + " (" + attr(field, "name") + ")")));
            return candidates;
        }
    }

    private void autoMap() {
        if (entity == null || !commit()) return;
        Map<String, List<Element>> fieldsByCode = new LinkedHashMap<>();
        document.items(entity).forEach(field -> fieldsByCode.computeIfAbsent(
                attr(field, "name").toLowerCase(java.util.Locale.ROOT), key -> new ArrayList<>()).add(field));
        boolean updated = false;
        for (Mapping row : rows) {
            if (row.code == null || row.code.isBlank() || !row.fieldId().isBlank()) continue;
            List<Element> candidates = fieldsByCode.get(row.code.toLowerCase(java.util.Locale.ROOT));
            if (candidates != null && candidates.size() == 1) updated |= setMapping(row, attr(candidates.get(0), "id"));
        }
        if (updated) changed.run();
    }

    private DefaultTableModel referenceRows(Element node, BmfReferenceLookup.Result lookup) {
        var model = table("字段 / 参照", "类型或参照名", "来源 / 默认");
        Element canzhao = node.element("canzhaolist");
        if (canzhao != null) canzhao.elements("canzhao").forEach(ref ->
                model.addRow(new Object[]{attr(ref, "name"), "实体参照", "true".equals(attr(ref, "isdefault")) ? "默认" :
                        ""}));
        for (Element field : document.items(node)) {
            String type = attr(field, "dataType");
            String refName = attr(field, "refModelName");
            if (refName.isBlank() && (type.isBlank() || PropertyDataTypeEnum.ofType(type) != null)) continue;
            List<BmfReferenceLookup.Match> matches = lookup == null ? List.of() : lookup.matches(type);
            String name = refName.isBlank() ? attr(field, "typeDisplayName") : refName;
            model.addRow(new Object[]{caption(field), name.isBlank() ? type : name, matches.isEmpty() ? "" :
                    matches.get(0).source});
        }
        return model;
    }

    private static String caption(Element field) {
        return label(field).isBlank() ? attr(field, "id") : label(field);
    }

    private static DefaultTableModel table(String... columns) {
        return new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
    }

    private static final class Mapping {
        final String interfaceId, interfaceName, propertyId, label, code;
        Element xml;

        Mapping(String interfaceId, String interfaceName, String propertyId,
                BmfReferenceLookup.InterfaceProperty property, Element xml) {
            this.interfaceId = interfaceId;
            this.interfaceName = interfaceName;
            this.propertyId = propertyId;
            this.label = property == null ? propertyId : property.label;
            this.code = property == null ? null : property.code;
            this.xml = xml;
        }

        String fieldId() {
            return xml == null ? "" : attr(xml, "attrid");
        }
    }

    private static final class FieldChoice {
        final String id, text;

        FieldChoice(String id, String text) {
            this.id = id;
            this.text = text;
        }

        @Override
        public String toString() {
            return text;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof FieldChoice && id.equals(((FieldChoice) other).id);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id);
        }
    }

    private static final class JButtonPanel extends javax.swing.JPanel {
        JButtonPanel(JBTable table, Runnable action) {
            super(new java.awt.BorderLayout());
            javax.swing.JButton autoMap = new javax.swing.JButton("自动映射未匹配的属性");
            autoMap.addActionListener(event -> action.run());
            add(autoMap, java.awt.BorderLayout.NORTH);
            add(new JBScrollPane(table), java.awt.BorderLayout.CENTER);
        }
    }
}
