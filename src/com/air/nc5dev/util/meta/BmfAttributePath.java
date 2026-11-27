package com.air.nc5dev.util.meta;

import org.dom4j.Element;

import java.util.List;
import java.util.Objects;

public final class BmfAttributePath {
    private BmfAttributePath() {
    }

    // 扩展映射由父属性的类型解析子实体，不使用子表名称猜测关系。
    // Resolve the child entity by the parent property's type ID, independent of its table name.
    public static Element childEntity(Element entity, Element parentField) {
        if (parentField == null) return null;
        String id = parentField.attributeValue("dataType");
        Element root = entity.getDocument().getRootElement();
        Element cells = root.element("celllist");
        if (id == null || cells == null) return null;
        return cells.elements("entity").stream().filter(node -> id.equals(node.attributeValue("id"))).findFirst().orElse(null);
    }

    public static List<Element> fields(Element entity) {
        Element list = entity == null ? null : entity.element("attributelist");
        return list == null ? List.of() : list.elements("attribute");
    }

    public static Element fieldById(Element entity, String id) {
        return id == null || id.isBlank() ? null
                :
                fields(entity).stream().filter(field -> id.equals(field.attributeValue("id"))).findFirst().orElse(null);
    }

    public static String format(Element parentField, Element childField) {
        return parentField.attributeValue("name") + "." + childField.attributeValue("name");
    }

    // 字段改名时按持久 ID 重建路径编码。两端的 ID 和既有业务接口映射保持一致。
    // Rebuild mapped path names after renaming a field using the stable IDs on both ends.
    public static void refreshAfterRename(Element changedField) {
        Element cells = changedField.getDocument().getRootElement().element("celllist");
        if (cells == null) return;
        String id = changedField.attributeValue("id");
        if (id == null || id.isBlank()) return;
        for (Element entity : cells.elements("entity")) {
            Element mappings = entity.element("busimaps");
            if (mappings == null) continue;
            for (Element mapping : mappings.elements("busimap")) {
                if (!id.equals(mapping.attributeValue("attrid")) && !id.equals(mapping.attributeValue("attrpathid")))
                    continue;
                Element parent = fieldById(entity, mapping.attributeValue("attrid"));
                Element child = fieldById(childEntity(entity, parent), mapping.attributeValue("attrpathid"));
                if (child != null) mapping.addAttribute("attrpath", format(parent, child));
            }
        }
    }

    public static Element childFieldByPath(Element entity, Element parent, String path) {
        if (parent == null || path == null || path.isBlank()) return null;
        return fields(childEntity(entity, parent)).stream().filter(field -> Objects.equals(path, format(parent, field)))
                .findFirst().orElse(null);
    }
}
