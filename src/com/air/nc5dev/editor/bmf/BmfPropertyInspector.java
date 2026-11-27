package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.util.meta.BmfAttributePath;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import org.dom4j.Element;
import org.jetbrains.annotations.NotNull;

import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JMenuItem;
import javax.swing.event.DocumentEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isEntity;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.label;

/**
 * IDEA 表单绑定 YonBuilder MDP 2021.11 图元属性。 Bind the YonBuilder MDP 2021.11 model properties to IDEA controls.
 */
final class BmfPropertyInspector {
    private static final List<String> BOOLEANS = List.of("true", "false");
    private static final List<String> MULTIPLICITIES = List.of("0", "1", "n", "1..n", "0..n", "0..1");
    private static final List<String> CODE_STYLES = List.of("NC传统样式", "标准样式", "自定义样式");
    private static final List<String> ROUTERS = List.of("曼哈顿直角", "手动", "最短路径");
    private static final List<String> VISIBILITY = List.of("public", "protected", "default", "private");
    private static final List<String> CATEGORIES = List.of("viewEntity", "baseDataEntity");
    private static final List<String> ACCESSORS = List.of("POJO", "NCVO", "AggVO");
    private final BmfCanvasDocument document;
    private final boolean writable;
    private final Consumer<Boolean> changed;

    BmfPropertyInspector(BmfCanvasDocument document, boolean writable, Consumer<Boolean> changed) {
        this.document = document;
        this.writable = writable;
        this.changed = changed;
    }

    void show(DialogForm form, Element object) {
        if (BmfCanvasDocument.isReference(object)) {
            edit(form, object, "模块", "moduleName");
            edit(form, object, "MD 文件路径", "mdFilePath");
            read(form, "引用图元 ID", attr(object, "refId"));
            return;
        }
        common(form, object);
        if (object == document.root) {
            component(form, object);
        } else if (document.relations().contains(object)) {
            connection(form, object);
        } else {
            edit(form, object, "名称", "name");
            edit(form, object, "显示名", "displayName");
            values(form, object, "可见性", "visibility", VISIBILITY);
            edit(form, object, "多语资源", "resid");
            if (isEntity(object) || "valueobject".equalsIgnoreCase(object.getName())) entity(form, object);
            else edit(form, object, "类名", "fullClassName");
            if (BmfCanvasDocument.isEnum(object)) enumeration(form, object);
            if (BmfCanvasDocument.isInterface(object)) edit(form, object, "业务接口实现类", "bizItfImpClassName");
        }
    }

    private void common(DialogForm form, Element value) {
        read(form, "ID", attr(value, "id"));
        edit(form, value, "创建人", "creator");
        read(form, "创建时间", attr(value, "createTime"));
        edit(form, value, "修改人", "modifier");
        read(form, "修改时间", attr(value, "modifyTime"));
        edit(form, value, "扩展标签", "help");
        edit(form, value, "描述", "description");
    }

    private void component(DialogForm form, Element root) {
        read(form, "版本号", attr(root, "version"));
        edit(form, root, "名称", "name");
        edit(form, root, "显示名", "displayName");
        edit(form, root, "命名空间", "namespace");
        edit(form, root, "所属模块", "ownModule");
        edit(form, root, "多语资源 ID", "resid");
        edit(form, root, "多语资源模块", "resModuleName");
        values(form, root, "是否预加载", "preLoad", BOOLEANS);
        values(form, root, "连线路由", "conRouterType", ROUTERS);
        read(form, "行业", attr(root, "industryName"));
        read(form, "增量开发", attr(root, "industryIncrease"));
        if (!Boolean.parseBoolean(attr(root, "isbizmodel"))) {
            values(form, root, "代码风格", "gencodestyle", CODE_STYLES);
            List<Element> entities = new ArrayList<>();
            entities.add(null);
            document.nodes().stream().filter(BmfCanvasDocument::isEntity).forEach(entities::add);
            Element current = node(attr(root, "mainEntity"));
            choose(form, "主实体", current, entities, item -> item == null ? "未指定" : label(item), item -> {
                document.setMainEntity(item);
                changed.accept(true);
            });
        }
    }

    private void entity(DialogForm form, Element entity) {
        edit(form, entity, "表名", "tableName");
        values(form, entity, "是否继承", "isExtendBean", BOOLEANS);
        values(form, entity, "是否生成建表脚本", "isCreateSQL", BOOLEANS);
        values(form, entity, "是否授权", "isAuthen", BOOLEANS);
        edit(form, entity, "动态修改信息类", "modInfoClassName");
        edit(form, entity, "业务接口实现类", "bizItfImpClassName");
        edit(form, entity, "自定义功能类", "userDefClassName");
        if (isEntity(entity)) {
            List<Element> keys = new ArrayList<>();
            keys.add(null);
            keys.addAll(document.items(entity));
            Element current = BmfAttributePath.fieldById(entity, attr(entity, "keyAttributeId"));
            choose(form, "主属性", current, keys, BmfPropertyInspector::fieldLabel, item -> {
                setPrimaryField(document, entity, item);
                changed.accept(true);
            });
        }
        categories(form, entity);
        form.addRow(new JBLabel("访问器"));
        String current = accessorLabel(attr(entity, "accessorClassName"));
        choose(form, "访问器类", current, ACCESSORS, Function.identity(), value -> {
            setAccessor(entity, value);
            changed.accept(true);
        });
        form.addRow(new JBLabel("访问器参数"));
        Element accessor = entity.element("accessor");
        Element parameters = accessor == null ? null : accessor.element("properties");
        boolean hasWrapper = false;
        if (parameters != null) for (Element parameter : parameters.elements("property")) {
            String title = attr(parameter, "displayName");
            String key = attr(parameter, "name");
            hasWrapper |= "wrapclsname".equals(key);
            edit(form, parameter, title.isBlank() ? key : title, "value");
        }
        if ("AggVO".equals(current) && !hasWrapper) {
            // 旧 BMF 可能未序列化包装类参数，第一次编辑时再补写标准节点。
            // Legacy BMFs may omit the wrapper parameter. Create its standard node on the first edit.
            text(form, "包装类名", defaultWrapper(attr(entity, "fullClassName")), value -> {
                Element targetAccessor = entity.element("accessor");
                if (targetAccessor == null)
                    targetAccessor = createAccessor(entity, "AggVO", attr(entity, "accessorClassName"));
                Element properties = targetAccessor.element("properties");
                if (properties == null) properties = targetAccessor.addElement("properties");
                Element wrapper = properties.elements("property").stream()
                        .filter(parameter -> "wrapclsname".equals(attr(parameter, "name"))).findFirst().orElse(null);
                if (wrapper == null) {
                    addWrapper(entity, properties).addAttribute("value", value);
                    changed.accept(false);
                } else if (document.editNodeProperty(wrapper, "value", value)) changed.accept(false);
            });
        }
        edit(form, entity, "类名称", "fullClassName");
    }

    private void enumeration(DialogForm form, Element enumeration) {
        var integer = PropertyDataTypeEnum.BS000010000100001004;
        var string = PropertyDataTypeEnum.BS000010000100001001;
        String current = attr(enumeration, "typeDisplayName");
        if (current.isBlank()) current = attr(enumeration, "dataType");
        if (current.equals(integer.getDataType())) current = "Integer";
        if (current.equals(string.getDataType())) current = "String";
        choose(form, "枚举值类型", current, List.of("Integer", "String"), Function.identity(), value -> {
            BmfCanvasDocument.setType(enumeration, "Integer".equals(value) ? integer : string);
            changed.accept(true);
        });
        edit(form, enumeration, "自定义枚举值实现类", "modInfoClassName");
    }

    private void connection(DialogForm form, Element link) {
        Element source = node(attr(link, "source"));
        Element target = node(attr(link, "target"));
        read(form, "源端", source == null ? attr(link, "source") : label(source));
        read(form, "目标端", target == null ? attr(link, "target") : label(target));
        if ("busiitfconnection".equalsIgnoreCase(link.getName())) {
            edit(form, link, "业务接口实现类", "bizItfImpClassName");
        }
        if (source == null || target == null || !BmfCanvasRelations.hasCardinality(link)) return;
        values(form, link, "源端基数", "sourceConstraint", MULTIPLICITIES);
        choose(form, "目标端基数", attr(link, "targetConstraint"), MULTIPLICITIES, Function.identity(), value -> {
            if (BmfCanvasRelations.updateTargetConstraint(document, link, source, value)) changed.accept(true);
        });
        Element current = BmfAttributePath.fieldById(source, attr(link, "srcAttributeid"));
        List<Element> fields = document.items(source).stream().filter(field -> field == current
                || BmfCanvasRelations.canBindField(document, link, source, field)).collect(java.util.stream.Collectors.toList());
        choose(form, "源属性", current, fields, BmfPropertyInspector::fieldLabel, value -> {
            if (BmfCanvasRelations.bindField(document, link, source, target, value)) changed.accept(true);
        });
    }

    private void categories(DialogForm form, Element node) {
        Set<String> selected = new LinkedHashSet<>();
        for (String code : attr(node, "stereoType").split(",")) if (!code.isBlank()) selected.add(code.trim());
        String caption =
                selected.stream().map(BmfPropertyInspector::categoryLabel).collect(java.util.stream.Collectors.joining("、"));
        if (!writable) {
            read(form, "类别", caption);
            return;
        }
        JButton button = new JButton(caption.isEmpty() ? "未设置 ▾" : caption + " ▾");
        button.addActionListener(event -> {
            JPopupMenu menu = new JPopupMenu();
            for (String code : CATEGORIES) {
                JCheckBoxMenuItem item = new JCheckBoxMenuItem(categoryLabel(code), selected.contains(code));
                item.addActionListener(click -> {
                    if (item.isSelected()) selected.add(code);
                    else selected.remove(code);
                    if (document.editNodeProperty(node, "stereoType", String.join(",", selected))) {
                        // 官方类别使用第一个可用访问器。 The vendor selects the first accessor configured for the category.
                        if (!selected.isEmpty() && CATEGORIES.containsAll(selected)) setAccessor(node, "AggVO");
                        changed.accept(true);
                    }
                });
                menu.add(item);
            }
            menu.show(button, 0, button.getHeight());
        });
        form.addStackedField("类别", button);
    }

    private static String categoryLabel(String code) {
        if ("viewEntity".equals(code)) return "显示类";
        if ("baseDataEntity".equals(code)) return "基础档案";
        return code;
    }

    private static String accessorLabel(String name) {
        if (name.endsWith(".POJOStyle")) return "POJO";
        if (name.endsWith(".NCBeanStyle")) return "NCVO";
        if (name.endsWith(".AggVOStyle")) return "AggVO";
        return name;
    }

    private static void setAccessor(Element node, String choice) {
        String code = "nc.md.model.access.javamap." + ("NCVO".equals(choice) ? "NCBeanStyle" : choice + "Style");
        if (code.equals(attr(node, "accessorClassName"))) return;
        node.addAttribute("accessorClassName", code);
        Element existing = node.element("accessor");
        if (existing != null) existing.detach();
        Element accessor = createAccessor(node, choice, code);
        Element properties = accessor.addElement("properties");
        if ("AggVO".equals(choice)) {
            addWrapper(node, properties).addAttribute("value", defaultWrapper(attr(node, "fullClassName")));
        }
    }

    private static Element createAccessor(Element node, String choice, String code) {
        Element accessor = node.addElement("accessor");
        accessor.addAttribute("name", "POJO".equals(choice) ? "pojo" : choice);
        accessor.addAttribute("displayName", choice);
        accessor.addAttribute("classFullname", code);
        return accessor;
    }

    private static Element addWrapper(Element node, Element properties) {
        return properties.addElement("property").addAttribute("classid", attr(node, "id"))
                .addAttribute("name", "wrapclsname").addAttribute("displayName", "包装类名")
                .addAttribute("sequence", "0");
    }

    static void setPrimaryField(BmfCanvasDocument document, Element node, Element field) {
        node.addAttribute("keyAttributeId", field == null ? "" : attr(field, "id"));
        for (Element other : document.items(node)) {
            if (other == field || Boolean.parseBoolean(attr(other, "isKey"))) {
                other.addAttribute("isKey", Boolean.toString(other == field));
            }
        }
        if (field != null) field.addAttribute("isNullable", "false");
    }

    private static String defaultWrapper(String className) {
        if (className.isBlank()) return "";
        int dot = className.lastIndexOf('.') + 1;
        return className.substring(0, dot) + "Agg" + className.substring(dot);
    }

    private Element node(String id) {
        return document.nodes().stream().filter(item -> id.equals(attr(item, "id"))).findFirst().orElse(null);
    }

    private static String fieldLabel(Element field) {
        return field == null ? "未指定" : label(field) + " (" + attr(field, "name") + ")";
    }

    private void values(DialogForm form, Element item, String caption, String key, List<String> options) {
        choose(form, caption, attr(item, key), options, Function.identity(), value -> {
            if (document.editNodeProperty(item, key, value)) changed.accept(true);
        });
    }

    private <T> void choose(DialogForm form, String caption, T value, List<T> options, Function<T, String> label,
                            Consumer<T> update) {
        String text = label.apply(value);
        if (!writable || options.isEmpty()) {
            read(form, caption, text);
            return;
        }
        JButton button = new JButton(text.isBlank() ? "未设置 ▾" : text + " ▾");
        button.setToolTipText(text);
        button.addActionListener(event -> {
            JPopupMenu menu = new JPopupMenu();
            for (T option : options) {
                JMenuItem item = new JMenuItem(label.apply(option));
                item.addActionListener(click -> {
                    if (!java.util.Objects.equals(value, option)) update.accept(option);
                });
                menu.add(item);
            }
            menu.show(button, 0, button.getHeight());
        });
        form.addStackedField(caption, button);
    }

    private void edit(DialogForm form, Element item, String caption, String key) {
        text(form, caption, attr(item, key), value -> {
            if (document.editNodeProperty(item, key, value)) changed.accept(false);
        });
    }

    private void text(DialogForm form, String caption, String value, Consumer<String> update) {
        JBTextField input = field(value, writable);
        if (writable) input.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent event) {
                update.accept(input.getText().trim());
            }
        });
        form.addStackedField(caption, input);
    }

    private static void read(DialogForm form, String caption, String value) {
        form.addStackedField(caption, field(value, false));
    }

    private static JBTextField field(String value, boolean editable) {
        JBTextField input = new JBTextField(value, 12);
        input.setEditable(editable);
        input.setCaretPosition(0);
        return input;
    }

}
