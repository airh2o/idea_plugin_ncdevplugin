package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.meta.BmfAttributePath;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import org.dom4j.Element;

import java.util.HashSet;
import java.util.Set;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isEntity;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isNote;

final class BmfCanvasRelations {
    enum Tool {
        DEPEND("依赖", "dependConnection", "depend connection"),
        EXTEND("继承", "ExtendConnection", "Extend Connection"),
        AGGREGATE("组合", "AggregationRelation", "Aggregation Relation"),
        ASSOCIATION("关联", "relation", "relation"),
        IMPLEMENT("实现", "busiitfconnection", "busiItf connection"),
        NOTE("注释连接", "noteConnection", "note connection");

        final String label;
        final String tag;
        final String name;

        Tool(String label, String tag, String name) {
            this.label = label;
            this.tag = tag;
            this.name = name;
        }
    }

    private BmfCanvasRelations() {}

    static boolean hasCardinality(Element link) {
        return Tool.AGGREGATE.tag.equalsIgnoreCase(link.getName()) || Tool.ASSOCIATION.tag.equalsIgnoreCase(link.getName());
    }

    static boolean updateTargetConstraint(BmfCanvasDocument document, Element link, Element source, String value) {
        if (!document.editNodeProperty(link, "targetConstraint", value)) return false;
        Element field = BmfAttributePath.fieldById(source, attr(link, "srcAttributeid"));
        if (field != null && !attr(field, "id").equals(attr(source, "keyAttributeId"))) {
            field.addAttribute("dataTypeStyle", value.contains("n") ? "ARRAY" : "REF");
        }
        return true;
    }

    static boolean canBindField(BmfCanvasDocument document, Element link, Element source, Element field) {
        String id = attr(field, "id");
        return !id.isBlank() && !id.equals(attr(source, "keyAttributeId"))
                && document.relations().stream().noneMatch(other -> other != link && id.equals(attr(other, "srcAttributeid")));
    }

    static boolean bindField(BmfCanvasDocument document, Element link, Element source, Element target, Element field) {
        if (!canBindField(document, link, source, field)) return false;
        String type = BmfCanvasDocument.isReference(target) ? attr(target, "refId") : attr(target, "id");
        if (type.isBlank() || !document.editNodeProperty(link, "srcAttributeid", attr(field, "id"))) return false;
        // 官方关系的源字段会同步类型、基数和主键列。 Synchronize the backing field with the relationship's type and cardinality.
        document.applyReference(field, type, !BmfCanvasDocument.isReference(target));
        field.addAttribute("typeName", attr(target, "name"));
        field.addAttribute("typeDisplayName", BmfCanvasDocument.label(target));
        field.addAttribute("dataTypeStyle", attr(link, "targetConstraint").contains("n") ? "ARRAY" : "REF");
        field.addAttribute("length", "");
        Element key = BmfAttributePath.fieldById(source, attr(source, "keyAttributeId"));
        if (key != null) field.addAttribute("fieldName", attr(key, "fieldName"));
        if (Tool.AGGREGATE.tag.equalsIgnoreCase(link.getName())) {
            field.addAttribute("accessStrategy", "nc.md.model.access.BodyOfAggVOAccessor");
            field.addAttribute("dbtype", "");
            field.addAttribute("dynamic", "true");
        }
        return true;
    }

    // 保留官方关系标签和图元／实际目标双重 ID。关联字段与连线一同创建，避免存出脱节的 UML 连线。
    // Keep the standard relation tags and graphical/semantic IDs, and create the backing field with the link.
    static Element connect(BmfCanvasDocument model, Tool tool, Element source, Element target,
                           String targetKind, String multiplicity, String fieldName) {
        String from = attr(source, "id");
        String to = attr(target, "id");
        String realTarget = BmfCanvasDocument.isReference(target) ? attr(target, "refId") : to;
        if ((source == target && tool != Tool.ASSOCIATION) || from.isBlank() || to.isBlank() || realTarget.isBlank()) {
            throw new IllegalArgumentException("请选择合法的起点和目标节点");
        }
        if (model.relations().stream().anyMatch(link -> tool.tag.equalsIgnoreCase(link.getName())
                && attr(link, "source").equals(from) && attr(link, "target").equals(to))) {
            throw new IllegalArgumentException("这两个节点已有此类型的连线");
        }
        String relationshipField = null;
        if (tool == Tool.NOTE) {
            if (!(isNote(source) ^ isNote(target))) throw new IllegalArgumentException("注释连接的一端必须是注释");
        } else {
            if (!isEntity(source)) throw new IllegalArgumentException("请从实体节点开始连线");
            if (isNote(target)) throw new IllegalArgumentException("注释请使用注释连接");
        }
        if (tool == Tool.IMPLEMENT && !"业务接口".equals(targetKind)) {
            throw new IllegalArgumentException("实现关系的目标必须是业务接口");
        }
        if (tool == Tool.EXTEND || tool == Tool.AGGREGATE) {
            if (!"实体".equals(targetKind) || (tool == Tool.AGGREGATE && !isEntity(target))) {
                throw new IllegalArgumentException("关系目标必须是" + (tool == Tool.AGGREGATE ? "当前 BMF 的" : "") + "实体");
            }
            if (reaches(model, tool, to, from, new HashSet<>())) {
                throw new IllegalArgumentException("该连线会形成循环关系");
            }
            if (tool == Tool.EXTEND && model.relations().stream().anyMatch(link -> tool.tag.equalsIgnoreCase(link.getName())
                    && attr(link, "source").equals(from))) throw new IllegalArgumentException("实体已有继承目标");
        }
        if (tool == Tool.AGGREGATE || tool == Tool.ASSOCIATION) {
            if (!"实体".equals(targetKind)) throw new IllegalArgumentException("关联和组合的目标必须是实体");
            if (fieldName == null || !fieldName.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                throw new IllegalArgumentException("请输入有效的关系属性名");
            }
            Element parentKey = model.items(source).stream()
                    .filter(field -> attr(field, "id").equals(attr(source, "keyAttributeId"))).findFirst().orElse(null);
            if (tool == Tool.AGGREGATE && parentKey == null) throw new IllegalArgumentException("请先设置父实体的主键");
            Element field = model.addField(source, fieldName, BmfCanvasDocument.label(target),
                    PropertyDataTypeEnum.BS000010000100001051);
            model.applyReference(field, realTarget, isEntity(target));
            field.addAttribute("typeName", attr(target, "name"));
            field.addAttribute("typeDisplayName", BmfCanvasDocument.label(target));
            if (tool == Tool.AGGREGATE) {
                field.addAttribute("fieldName", attr(parentKey, "fieldName"));
                field.addAttribute("dataTypeStyle", multiplicity.endsWith("n") ? "ARRAY" : "SINGLE");
                field.addAttribute("accessStrategy", "nc.md.model.access.BodyOfAggVOAccessor");
                field.addAttribute("dbtype", "");
                field.addAttribute("dynamic", "true");
            }
            relationshipField = attr(field, "id");
        }
        Element link = BmfCanvasDocument.section(model.root, "connectlist").addElement(tool.tag);
        BmfCanvasDocument.defaults(link);
        link.addAttribute("name", tool.name);
        link.addAttribute("componentID", attr(model.root, "id"));
        link.addAttribute("source", from);
        link.addAttribute("target", to);
        link.addAttribute("realsource", from);
        link.addAttribute("realtarget", realTarget);
        if (relationshipField != null) {
            link.addAttribute("srcAttributeid", relationshipField);
            link.addAttribute("sourceConstraint", "1");
            link.addAttribute("targetConstraint", multiplicity);
        }
        if (tool == Tool.IMPLEMENT) {
            link.addAttribute("bizItfImpClassName", "");
            Element interfaces = BmfCanvasDocument.section(source, "busiitfs");
            if (interfaces.elements("itfid").stream().noneMatch(entry -> realTarget.equals(entry.getTextTrim()))) {
                interfaces.addElement("itfid").setText(realTarget);
            }
        }
        link.addElement("points");
        return link;
    }

    private static boolean reaches(BmfCanvasDocument model, Tool tool, String at, String target, Set<String> seen) {
        if (at.equals(target)) return true;
        if (!seen.add(at)) return false;
        return model.relations().stream().anyMatch(link -> tool.tag.equalsIgnoreCase(link.getName())
                && at.equals(attr(link, "source")) && reaches(model, tool, attr(link, "target"), target, seen));
    }
}
