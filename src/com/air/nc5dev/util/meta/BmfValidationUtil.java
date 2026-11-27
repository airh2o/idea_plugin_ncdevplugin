package com.air.nc5dev.util.meta;

import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.dom4j.Document;
import org.dom4j.Element;
import org.dom4j.io.SAXReader;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class BmfValidationUtil {
    private BmfValidationUtil() {
    }

    // 校验实体、枚举和关系的持久标识及引用完整性。允许原文件已有的外部类型由 NC 运行时解析。
    // Validate persistent identities and local references while allowing existing external types to resolve at runtime.
    public static List<String> validate(Document document, Set<String> loadedExternalTypes) {
        List<String> errors = new ArrayList<>();
        Element root = document.getRootElement();
        if (root == null || !"component".equals(root.getName())) return List.of("BMF 缺少 component 根节点");
        require(!attr(root, "id").isBlank(), "组件 ID 为空", errors);
        try {
            if (Long.parseLong(attr(root, "version")) < 0) throw new NumberFormatException();
        } catch (NumberFormatException error) {
            errors.add("无法识别的组件版本：" + attr(root, "version"));
        }
        Element cells = root.element("celllist");
        if (cells == null) {
            errors.add("缺少 celllist");
            return errors;
        }
        Map<String, Element> nodes = new HashMap<>();
        Set<String> memberIds = new HashSet<>();
        Set<String> names = new HashSet<>();
        Set<String> supportedTypes = new HashSet<>(loadedExternalTypes);
        cells.elements().forEach(node -> {
            supportedTypes.add(attr(node, "id"));
            if ("Reference".equalsIgnoreCase(node.getName())) supportedTypes.add(attr(node, "refId"));
        });
        Element dependencies = root.element("refdepends");
        if (dependencies != null)
            dependencies.elements("dependfile").forEach(dep -> supportedTypes.add(attr(dep, "entityid")));
        for (Element node : cells.elements()) {
            String id = attr(node, "id");
            String name = attr(node, "name").trim();
            String context = node.getName() + " " + label(node);
            require(!id.isBlank() && nodes.putIfAbsent(id, node) == null, context + " 的节点 ID 为空或重复", errors);
            if (isEntity(node) || isEnum(node) || isInterface(node)) {
                require(!name.isBlank() && names.add(node.getName().toLowerCase(Locale.ROOT) + ":" + name.toLowerCase(Locale.ROOT)),
                        context + " 的名称为空或重复", errors);
            }
            if (isEntity(node)) validateEntity(node, context, memberIds, supportedTypes, errors);
            if (isEnum(node)) validateEnum(node, context, memberIds, errors);
        }
        String main = attr(root, "mainEntity");
        if (!main.isBlank()) require(nodes.containsKey(main) && isEntity(nodes.get(main)), "主实体指向了不存在的实体", errors);
        validateRelations(root.element("connectlist"), nodes, errors);
        return errors;
    }

    // 所有写入口均校验最终序列化文本。兼容白名单只取自写入前读到的原文件。
    // All writers validate the final serialized text, with legacy exceptions derived only from the original XML.
    public static void requireValidXml(String xml, Set<String> loadedExternalTypes) {
        try {
            List<String> errors = validate(readXml(xml), loadedExternalTypes);
            if (!errors.isEmpty()) {
                String message = String.join("\n", errors.subList(0, Math.min(errors.size(), 12)));
                if (errors.size() > 12) message += "\n另有 " + (errors.size() - 12) + " 个问题";
                throw new IllegalArgumentException(message);
            }
        } catch (IllegalArgumentException invalid) {
            throw invalid;
        } catch (Exception error) {
            throw new IllegalArgumentException("BMF XML 无法解析：" + error.getMessage(), error);
        }
    }

    public static Document readXml(String xml) throws Exception {
        SAXReader parser = new SAXReader();
        parser.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        String text = xml.startsWith("\uFEFF") ? xml.substring(1) : xml;
        return parser.read(new StringReader(text));
    }

    public static Set<String> existingFieldTypes(Document original) {
        Set<String> types = new HashSet<>();
        Element list = original.getRootElement().element("celllist");
        if (list != null) for (Element node : list.elements("entity")) {
            items(node, "attributelist", "attribute").forEach(field -> types.add(attr(field, "dataType")));
        }
        types.remove("");
        return types;
    }

    // 持久化的引用声明只提供 ID，必须从草稿或实际元数据来源确认目标存在。
    // Serialized declarations only provide IDs. Resolve them against the draft or actual metadata sources.
    public static List<String> validateReferences(Project project, VirtualFile file, Document document,
                                                  ProgressIndicator indicator) throws Exception {
        Element root = document.getRootElement();
        Element cells = root == null ? null : root.element("celllist");
        if (cells == null) return List.of();
        Map<String, Element> local = new HashMap<>();
        Map<String, String> aliases = new HashMap<>();
        for (Element node : cells.elements()) {
            if ("Reference".equalsIgnoreCase(node.getName())) aliases.put(attr(node, "id"), attr(node, "refId"));
            else if (isEntity(node) || isEnum(node) || isInterface(node)) local.put(attr(node, "id"), node);
        }
        List<ReferenceUse> external = new ArrayList<>();
        List<String> issues = new ArrayList<>();
        for (Element node : cells.elements()) {
            String context = node.getName() + " " + label(node);
            if ("Reference".equalsIgnoreCase(node.getName())) {
                externalReference(attr(node, "refId"), context, false, local, external, issues);
            }
            List<Element> fields = isInterface(node) ? items(node, "busiItfAttrs", "busiItAttr")
                    : items(node, "attributelist", "attribute");
            for (Element field : fields) {
                String type = attr(field, "dataType");
                if (!type.isBlank() && PropertyDataTypeEnum.ofType(type) == null) {
                    externalReference(aliases.getOrDefault(type, type), context + " 的字段 " + attr(field, "name") + " " +
                                    "引用类型",
                            false, local, external, issues);
                }
            }
            Set<String> interfaces = new LinkedHashSet<>();
            items(node, "busiitfs", "itfid").forEach(id -> interfaces.add(id.getTextTrim()));
            items(node, "busimaps", "busimap").forEach(map -> interfaces.add(attr(map, "busiitfid")));
            for (String id : interfaces) {
                externalReference(aliases.getOrDefault(id, id), context + " 实现或映射的业务接口", true, local, external, issues);
            }
        }
        for (Element link : items(root, "connectlist", "busiitfconnection")) {
            String target = attr(link, "target");
            Element source = local.get(attr(link, "source"));
            String context = source == null ? "实现关系 " + attr(link, "id") : "实体 " + label(source) + " 的实现关系";
            externalReference(aliases.getOrDefault(target, target), context, true, local, external, issues);
        }
        if (!external.isEmpty()) {
            Set<String> ids = new LinkedHashSet<>();
            Set<String> interfaces = new HashSet<>();
            external.forEach(use -> {
                ids.add(use.id);
                if (use.interfaceRequired) interfaces.add(use.id);
            });
            var sources = BmfReferenceLookup.loadForValidation(project, file, ids, interfaces, indicator);
            for (ReferenceUse use : external) {
                var matches = sources.matches(use.id);
                if (matches.isEmpty()) {
                    issues.add(use.context + "（" + use.id + "）在工程和 NC HOME 未找到"
                            + (sources.databaseChecked() ? "，默认数据库也未找到" : "，默认数据库未能核实"));
                } else if (use.interfaceRequired && matches.stream().noneMatch(match -> "业务接口".equals(match.kind))) {
                    issues.add(use.context + "（" + use.id + "）找到的对象不是业务接口"
                            + (sources.databaseChecked() ? "" : "，默认数据库未能核实"));
                }
            }
        }
        return issues;
    }

    private static void externalReference(String id, String context, boolean interfaceRequired,
                                          Map<String, Element> local, List<ReferenceUse> external,
                                          List<String> issues) {
        if (id.isBlank()) issues.add(context + "缺少引用 ID");
        else if (!local.containsKey(id)) external.add(new ReferenceUse(id, context, interfaceRequired));
        else if (interfaceRequired && !isInterface(local.get(id))) issues.add(context + "（" + id + "）指向的本地对象不是业务接口");
    }

    private static final class ReferenceUse {
        final String id, context;
        final boolean interfaceRequired;

        ReferenceUse(String id, String context, boolean interfaceRequired) {
            this.id = id;
            this.context = context;
            this.interfaceRequired = interfaceRequired;
        }
    }

    private static void validateEntity(Element node, String context, Set<String> memberIds,
                                       Set<String> types, List<String> errors) {
        Set<String> owned = new HashSet<>();
        Set<String> names = new LinkedHashSet<>();
        String entityId = attr(node, "id");
        for (Element field : items(node, "attributelist", "attribute")) {
            String id = attr(field, "id");
            String name = attr(field, "name").trim();
            String type = attr(field, "dataType");
            require(!id.isBlank() && memberIds.add(id), context + " 的字段 " + name + " ID 为空或重复", errors);
            owned.add(id);
            require(!name.isBlank() && names.add(name.toLowerCase(Locale.ROOT)), context + " 的字段名为空或重复：" + name,
                    errors);
            require(attr(field, "classID").isBlank() || entityId.equals(attr(field, "classID")),
                    context + " 的字段归属错误：" + name, errors);
            require(!type.isBlank() && (types.contains(type) || PropertyDataTypeEnum.ofType(type) != null),
                    context + " 的字段类型无效或未登记：" + name, errors);
        }
        String key = attr(node, "keyAttributeId");
        require(key.isBlank() || owned.contains(key), context + " 的主键字段不存在", errors);
        Element mappings = node.element("busimaps");
        if (mappings != null) {
            Set<String> keys = new HashSet<>();
            for (Element mapping : mappings.elements("busimap")) {
                String iface = attr(mapping, "busiitfid");
                String property = attr(mapping, "busiitfattrid");
                String field = attr(mapping, "attrid");
                require(!iface.isBlank() && !property.isBlank() && keys.add(iface + ":" + property + ":" + attr(mapping, "attrpath")),
                        context + " 含缺少接口、属性或重复的业务接口映射", errors);
                require(field.isBlank() || owned.contains(field), context + " 的业务接口映射指向不存在的字段：" + field, errors);
                String path = attr(mapping, "attrpath");
                String childId = attr(mapping, "attrpathid");
                if (!path.isBlank() || !childId.isBlank()) {
                    Element parent = BmfAttributePath.fieldById(node, field);
                    Element target = BmfAttributePath.childEntity(node, parent);
                    require(parent != null && !path.isBlank() && !childId.isBlank(),
                            context + " 的业务接口扩展路径缺少父属性或子字段：" + path, errors);
                    if (target != null) {
                        Element child = BmfAttributePath.fieldById(target, childId);
                        require(child != null && path.equals(BmfAttributePath.format(parent, child)),
                                context + " 的业务接口扩展路径与子字段不一致：" + path, errors);
                    }
                }
            }
        }
    }

    private static void validateEnum(Element node, String context, Set<String> memberIds,
                                     List<String> errors) {
        Set<String> values = new HashSet<>();
        for (Element item : items(node, "enumitemlist", "enumitem")) {
            String value = attr(item, "enumValue");
            String id = attr(item, "id");
            if (id.isBlank()) id = attr(item, "itemId");
            require(!id.isBlank() && memberIds.add(id), context + " 的枚举项 ID 为空或重复：" + value, errors);
            require(!value.isBlank() && values.add(value), context + " 的枚举值为空或重复：" + value, errors);
            require(attr(item, "enumID").isBlank() || attr(node, "id").equals(attr(item, "enumID")),
                    context + " 的枚举项归属错误：" + value, errors);
            if (PropertyDataTypeEnum.BS000010000100001004.getDataType().equals(attr(node, "dataType"))) {
                try {
                    Integer.parseInt(value);
                } catch (NumberFormatException error) {
                    errors.add(context + " 的整数枚举值无效：" + value);
                }
            }
        }
    }

    private static void validateRelations(Element connections, Map<String, Element> nodes, List<String> errors) {
        if (connections == null) return;
        Set<String> ids = new HashSet<>();
        for (Element link : connections.elements()) {
            String id = attr(link, "id");
            String source = attr(link, "source");
            String target = attr(link, "target");
            String tag = link.getName().toLowerCase(Locale.ROOT);
            require(!id.isBlank() && ids.add(id), "关系 ID 为空或重复：" + id, errors);
            // NC 的组织和模块模型允许关联指向自身；继承、组合等仍须连接不同节点。
            // NC organization and module models may have self-associations; other relation types require distinct
            // nodes.
            require(!source.isBlank() && !target.isBlank() && (!source.equals(target) || "relation".equals(tag))
                    && nodes.containsKey(source) && nodes.containsKey(target), "关系指向不存在的节点或节点本身：" + id, errors);
            if (("aggregationrelation".equals(tag) || "relation".equals(tag)) && nodes.containsKey(source)) {
                String field = attr(link, "srcAttributeid");
                require(!field.isBlank() && items(nodes.get(source), "attributelist", "attribute").stream()
                                .anyMatch(item -> field.equals(attr(item, "id"))),
                        "关系缺少有效的源属性：" + id, errors);
            }
        }
    }

    private static List<Element> items(Element node, String container, String tag) {
        Element list = node.element(container);
        return list == null ? List.of() : list.elements(tag);
    }

    private static String attr(Element element, String name) {
        String value = element.attributeValue(name);
        return value == null ? "" : value;
    }

    private static String label(Element element) {
        String value = attr(element, "displayName");
        return value.isBlank() ? attr(element, "name") : value;
    }

    private static boolean isEntity(Element node) {
        return "entity".equalsIgnoreCase(node.getName());
    }

    private static boolean isEnum(Element node) {
        return "enumerate".equalsIgnoreCase(node.getName());
    }

    private static boolean isInterface(Element node) {
        return Set.of("busiiterface", "busininterface", "busiitf", "businessinterface").contains(node.getName().toLowerCase(Locale.ROOT));
    }

    private static void require(boolean condition, String message, List<String> errors) {
        if (!condition) errors.add(message);
    }
}
