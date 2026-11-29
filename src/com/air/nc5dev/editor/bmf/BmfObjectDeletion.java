package com.air.nc5dev.editor.bmf;

import org.dom4j.Element;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isEntity;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isReference;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.label;

/**
 * 检查删除会留下的引用，确认后才改草稿。 Check remaining references before removing anything from the draft.
 */
final class BmfObjectDeletion {
    final List<Element> links = new ArrayList<>();
    final Set<Element> relationshipFields = new LinkedHashSet<>();
    /**
     * 删除接口引用节点时连带清理的关联：其它实体"实现的业务接口"(busiitfs/itfid) 与
     * 对应的业务接口映射 (busimaps/busimap)。这些节点对接口引用不再是阻断项，确认后一并移除。
     */
    final Set<Element> cleanupAssociations = new LinkedHashSet<>();
    final List<String> blockers = new ArrayList<>();
    private final BmfCanvasDocument document;
    private final Element node;

    BmfObjectDeletion(BmfCanvasDocument document, Element node) {
        this.document = document;
        this.node = node;
        String id = attr(node, "id");
        String semanticId = isReference(node) ? attr(node, "refId") : id;
        boolean main = attr(document.root, "mainEntity").equals(id);
        if (main && document.nodes().stream().anyMatch(other -> other != node && isEntity(other))) {
            blockers.add("请先右键另一实体，将它设为主实体。");
        }
        for (Element link : document.relations()) {
            if (id.equals(attr(link, "source")) || id.equals(attr(link, "target"))) links.add(link);
        }
        for (Element link : links) {
            String sourceId = attr(link, "source");
            String attributeId = attr(link, "srcAttributeid");
            if (id.equals(sourceId) || attributeId.isBlank()) continue;
            for (Element other : document.nodes()) {
                if (sourceId.equals(attr(other, "id"))) {
                    for (Element field : document.items(other))
                        if (attributeId.equals(attr(field, "id"))) {
                            if (semanticId.equals(attr(field, "dataType")) && !attributeId.equals(attr(other,
                                    "keyAttributeId"))) {
                                relationshipFields.add(field);
                            }
                        }
                }
            }
        }

        Set<String> removedFieldIds = new LinkedHashSet<>();
        document.items(node).forEach(field -> removedFieldIds.add(attr(field, "id")));
        relationshipFields.forEach(field -> removedFieldIds.add(attr(field, "id")));
        removedFieldIds.remove("");
        for (Element other : document.nodes()) {
            if (other == node) continue;
            if (!semanticId.isBlank() && !isReference(node) && semanticId.equals(attr(other, "refId"))) {
                blockers.add("引用节点 " + label(other));
            }
            if (isEntity(other) || BmfCanvasDocument.isInterface(other)) {
                for (Element field : document.items(other)) {
                    if (!relationshipFields.contains(field) && !semanticId.isBlank() && semanticId.equals(attr(field,
                            "dataType"))) {
                        blockers.add(label(other) + " → 字段 " + label(field));
                    }
                }
                // 删除接口引用节点时，其它实体"实现的业务接口"和接口映射属于可连带清理的关联，
                // 不再阻断删除；确认后这些节点会一并从草稿移除。
                // When deleting an interface reference, implemented-interface entries and their
                // mappings are removable associations, not blockers; they are detached on apply.
                boolean cleanupInterfaceLinks = isReference(node);
                Element interfaces = other.element("busiitfs");
                if (cleanupInterfaceLinks && !semanticId.isBlank() && interfaces != null) {
                    for (Element entry : interfaces.elements("itfid")) {
                        if (semanticId.equals(entry.getTextTrim())) cleanupAssociations.add(entry);
                    }
                } else if (!semanticId.isBlank() && interfaces != null
                        && interfaces.elements("itfid").stream().anyMatch(entry -> semanticId.equals(entry.getTextTrim()))) {
                    blockers.add(label(other) + " → 实现的业务接口");
                }
                Element mappings = other.element("busimaps");
                if (mappings != null) for (Element mapping : mappings.elements("busimap")) {
                    boolean iface = !semanticId.isBlank() && semanticId.equals(attr(mapping, "busiitfid"));
                    boolean byField = removedFieldIds.contains(attr(mapping, "attrid"))
                            || removedFieldIds.contains(attr(mapping, "attrpathid"));
                    if (cleanupInterfaceLinks && iface && !byField) {
                        cleanupAssociations.add(mapping);
                    } else if (iface || byField) {
                        blockers.add(label(other) + " → 业务接口映射 " + attr(mapping, "attrpath"));
                    }
                }
            }
        }
        for (Element link : document.relations()) {
            if (!links.contains(link) && removedFieldIds.contains(attr(link, "srcAttributeid"))) {
                blockers.add("其他连线使用了待删除的关联字段：" + attr(link, "name"));
            }
        }
    }

    void apply() {
        if (!blockers.isEmpty()) throw new IllegalStateException("仍有对象依赖此节点");
        links.forEach(Element::detach);
        relationshipFields.forEach(Element::detach);
        cleanupAssociations.forEach(Element::detach);
        if (attr(node, "id").equals(attr(document.root, "mainEntity"))) {
            document.root.addAttribute("mainEntity", "");
        }
        document.detachNode(node);
    }
}
