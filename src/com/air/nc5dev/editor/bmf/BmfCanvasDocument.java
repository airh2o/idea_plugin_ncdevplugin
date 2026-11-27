package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import org.dom4j.Attribute;
import org.dom4j.Document;
import org.dom4j.DocumentException;
import org.dom4j.DocumentHelper;
import org.dom4j.Element;

import java.awt.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.*;

/**
 * 保留原始 BMF 文档结构，仅修改画板操作涉及的节点和属性。
 * Preserve the original BMF document structure and change only elements touched by canvas commands.
 */
final class BmfCanvasDocument {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    final Document xml;
    final Element root;
    private final Map<Element, Set<String>> changedProperties = new LinkedHashMap<>();
    private long importedDatabaseVersion;

    private BmfCanvasDocument(Document xml) {
        this.xml = xml;
        root = xml.getRootElement();
        if (!"component".equals(root.getName())) throw new IllegalArgumentException("BMF 缺少 component 根节点");
    }

    static BmfCanvasDocument read(String source) throws Exception {
        return new BmfCanvasDocument(BmfValidationUtil.readXml(source));
    }

    List<Element> nodes() {
        Element cells = root.element("celllist");
        if (cells == null) return List.of();
        List<Element> nodes = new ArrayList<>();
        for (Element node : cells.elements()) {
            if (!attr(node, "id").isEmpty()) nodes.add(node);
        }
        return nodes;
    }

    List<Element> relations() {
        Element links = root.element("connectlist");
        return links == null ? List.of() : links.elements();
    }

    void detachNode(Element node) {
        changedProperties.remove(node);
        node.detach();
    }

    void setMainEntity(Element selected) {
        // 文件同时保留组件主实体 ID 和实体标记。 Keep the component pointer and entity flags in sync.
        root.addAttribute("mainEntity", selected == null ? "" : attr(selected, "id"));
        nodes().stream().filter(BmfCanvasDocument::isEntity)
                .forEach(node -> node.addAttribute("isPrimary", Boolean.toString(node == selected)));
    }

    // 属性即时更新画板模型；只校验本次改过的字段，避免旧模型的其他属性阻塞保存。
    // Update the canvas in place and validate only touched properties so legacy data does not block unrelated saves.
    boolean editNodeProperty(Element node, String key, String value) {
        if (Objects.equals(attr(node, key), value)) return false;
        node.addAttribute(key, value);
        changedProperties.computeIfAbsent(node, ignored -> new LinkedHashSet<>()).add(key);
        return true;
    }

    List<String> validateNodeProperties() {
        List<String> errors = new ArrayList<>();
        for (Map.Entry<Element, Set<String>> entry : changedProperties.entrySet()) {
            Element node = entry.getKey();
            Set<String> keys = entry.getValue();
            String name = attr(node, "name");
            if (keys.contains("name")) {
                if (name.isBlank()) errors.add("对象名称不能为空：" + attr(node, "id"));
                else if (nodes().stream().anyMatch(other -> other != node && other.getName().equals(node.getName())
                        && attr(other, "name").equalsIgnoreCase(name))) errors.add("当前组件已存在同名对象：" + name);
            }
            if (keys.contains("displayName") && attr(node, "displayName").isBlank()) errors.add("请输入对象显示名：" + name);
            if (keys.contains("tableName") && attr(node, "tableName").isBlank()) errors.add("请输入实体表名：" + name);
        }
        return errors;
    }

    void markSaved() {
        changedProperties.clear();
        importedDatabaseVersion = 0;
    }

    // 撤销/重做用 XML 快照。root 元素对象保持不变，只替换其属性和子节点，
    // 这样持有 root 引用的界面组件无需重建；但节点子元素是新建的，调用方需重新 select/rebuildOutline。
    // Snapshot/restore for undo/redo: keep the root element identity and replace only its content.
    String snapshot() {
        return xml.asXML();
    }

    void restore(String snapshot) throws DocumentException {
        Document fresh = DocumentHelper.parseText(snapshot);
        Element freshRoot = fresh.getRootElement();
        // 清掉 root 现有属性和子元素（复制一份避免遍历时修改）。
        // Clear existing root attributes and children (copy the list to avoid concurrent modification).
        for (Attribute attribute : new ArrayList<>(root.attributes())) root.remove(attribute);
        root.clearContent();
        // org.dom4j.Attribute 没有 createCopy()，用名称/值逐个重建属性。
        // Attribute has no createCopy() in dom4j; recreate each attribute from name/value.
        for (Attribute attribute : new ArrayList<>(freshRoot.attributes())) {
            root.addAttribute(attribute.getName(), attribute.getValue());
        }
        for (Element child : new ArrayList<>(freshRoot.elements())) root.add(child.createCopy());
        changedProperties.clear();
        importedDatabaseVersion = 0;
    }

    // 克隆实体：复制节点及其全部字段，重新生成 id、主键 id、编码与表名，放到指定位置。
    // Clone an entity with all fields, regenerating ids, primary key, codes and table name.
    Element cloneEntity(Element source, Point at) {
        if (!isEntity(source)) throw new IllegalArgumentException("只能克隆实体");
        Element copy = source.createCopy();
        String baseName = attr(source, "name");
        String name = uniqueNodeName(baseName + "_copy");
        defaults(copy);
        copy.addAttribute("name", name);
        String suffix = "_copy";
        String display = attr(source, "displayName");
        copy.addAttribute("displayName", display.isBlank() ? name : display + "（副本）");
        String table = attr(source, "tableName");
        if (!table.isBlank()) copy.addAttribute("tableName", uniqueTableName(table + suffix));
        String fullClass = attr(source, "fullClassName");
        if (!fullClass.isBlank()) copy.addAttribute("fullClassName", fullClass + suffix);
        copy.addAttribute("isPrimary", "false");
        // 重新生成每个字段 id，并把 classID / keyAttributeId 指向克隆后的新 id。
        // Regenerate field ids and repoint classID / keyAttributeId to the new ids.
        Map<String, String> idMap = new LinkedHashMap<>();
        for (Element field : items(copy)) {
            String oldId = attr(field, "id");
            String newId = java.util.UUID.randomUUID().toString();
            idMap.put(oldId, newId);
            defaults(field);
            field.addAttribute("id", newId);
            field.addAttribute("classID", attr(copy, "id"));
        }
        String oldKey = attr(copy, "keyAttributeId");
        if (!oldKey.isBlank() && idMap.containsKey(oldKey))
            copy.addAttribute("keyAttributeId", idMap.get(oldKey));
        // 清掉克隆节点上残留的关系连线（连线在 connectlist，不随节点复制）。
        // Drop any relation leftovers; links live in connectlist and are not cloned with the node.
        move(copy, at);
        section(root, "celllist").add(copy);
        return copy;
    }

    /**
     * 跨文件复制节点：深拷贝节点并重新生成节点、全部子项（字段/枚举值）的 UUID，
     * 同时把 componentID/classID/enumID/keyAttributeId 等内部引用改指向新 id。
     * 副本不写入当前文档，由调用方决定何时 addNodeCopy 放入画布。
     */
    Element copyNodeForClipboard(Element source) {
        Element copy = source.createCopy();
        String nodeId = java.util.UUID.randomUUID().toString();
        copy.addAttribute("id", nodeId);
        copy.addAttribute("componentID", attr(root, "id"));
        Map<String, String> childIds = new LinkedHashMap<>();
        Element list = copy.element(isEnum(copy) ? "enumitemlist" : "attributelist");
        if (list != null) {
            for (Element child : list.elements()) {
                String oldId = attr(child, "id");
                String itemId = attr(child, "itemId");
                String newId = java.util.UUID.randomUUID().toString();
                if (!oldId.isBlank()) childIds.put(oldId, newId);
                if (!itemId.isBlank()) childIds.put(itemId, newId);
                child.addAttribute("id", newId);
                if (!itemId.isBlank()) child.addAttribute("itemId", newId);
                child.addAttribute(isEnum(copy) ? "enumID" : "classID", nodeId);
            }
        }
        String oldKey = attr(copy, "keyAttributeId");
        if (!oldKey.isBlank() && childIds.containsKey(oldKey)) {
            copy.addAttribute("keyAttributeId", childIds.get(oldKey));
        }
        return copy;
    }

    /** 粘贴副本的编码/类名称后缀：当前年月日 + 3 位随机数，如 20261127050。 */
    private static String copySuffix() {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        int random = new java.util.Random().nextInt(1000);
        return date + String.format(java.util.Locale.ROOT, "%03d", random);
    }

    /** 把剪贴板副本挂入当前文档：名称/类名称加时间戳后缀、去重名称/表名并重生成 id，确保不与目标文件冲突。 */
    Element addNodeCopy(Element copy, Point at) {
        String suffix = copySuffix();
        String base = attr(copy, "name");
        String name = uniqueNodeName(base + "_" + suffix);
        copy.addAttribute("name", name);
        String fullClass = attr(copy, "fullClassName");
        if (!fullClass.isBlank()) copy.addAttribute("fullClassName", fullClass + "_" + suffix);
        String display = attr(copy, "displayName");
        copy.addAttribute("displayName", display.isBlank() ? name : display + "（副本）");
        if (isEntity(copy)) {
            String table = attr(copy, "tableName");
            if (!table.isBlank()) copy.addAttribute("tableName", uniqueTableName(table + "_" + suffix));
            copy.addAttribute("isPrimary", "false");
        }
        copy.addAttribute("id", java.util.UUID.randomUUID().toString());
        String nodeId = attr(copy, "id");
        copy.addAttribute("componentID", attr(root, "id"));
        Map<String, String> childIds = new LinkedHashMap<>();
        Element list = copy.element(isEnum(copy) ? "enumitemlist" : "attributelist");
        if (list != null) {
            for (Element child : list.elements()) {
                String oldId = attr(child, "id");
                String itemId = attr(child, "itemId");
                String newId = java.util.UUID.randomUUID().toString();
                if (!oldId.isBlank()) childIds.put(oldId, newId);
                if (!itemId.isBlank()) childIds.put(itemId, newId);
                child.addAttribute("id", newId);
                if (!itemId.isBlank()) child.addAttribute("itemId", newId);
                child.addAttribute(isEnum(copy) ? "enumID" : "classID", nodeId);
            }
        }
        String oldKey = attr(copy, "keyAttributeId");
        if (!oldKey.isBlank() && childIds.containsKey(oldKey)) {
            copy.addAttribute("keyAttributeId", childIds.get(oldKey));
        }
        move(copy, at);
        section(root, "celllist").add(copy);
        return copy;
    }

    private String uniqueNodeName(String wanted) {
        Set<String> used = new LinkedHashSet<>();
        for (Element node : nodes()) used.add(attr(node, "name").toLowerCase(java.util.Locale.ROOT));
        if (!used.contains(wanted.toLowerCase(java.util.Locale.ROOT))) return wanted;
        for (int i = 2; ; i++) {
            String candidate = wanted + i;
            if (!used.contains(candidate.toLowerCase(java.util.Locale.ROOT))) return candidate;
        }
    }

    private String uniqueTableName(String wanted) {
        Set<String> used = new LinkedHashSet<>();
        for (Element node : nodes()) used.add(attr(node, "tableName").toLowerCase(java.util.Locale.ROOT));
        if (!used.contains(wanted.toLowerCase(java.util.Locale.ROOT))) return wanted;
        for (int i = 2; ; i++) {
            String candidate = wanted + i;
            if (!used.contains(candidate.toLowerCase(java.util.Locale.ROOT))) return candidate;
        }
    }

    long nextVersion() {
        // 保存的是新版草稿，采用文件和已合并数据库版本中的较大值后再递增。
        // Each save advances the newer of the file and the database version already merged into the draft.
        return Math.addExact(Math.max(importedDatabaseVersion, BmfDatabaseMetadata.versionNumber(attr(root,
                "version"), "文件")), 1);
    }

    // 用持久标识和业务编码识别同一对象，只补新增节点和成员，保留本地定义、顺序及编辑草稿。
    // Match by persisted ID and business code and append only additions, preserving local definitions, order, and
    // draft edits.
    Additions mergeDatabaseAdditions(BmfCanvasDocument remote, long version) {
        if (!attr(root, "id").equals(attr(remote.root, "id"))) {
            throw new IllegalArgumentException("数据库和文件的组件 ID 不一致");
        }
        Additions additions = new Additions();
        Map<String, Element> localById = new LinkedHashMap<>();
        Map<String, Element> localByName = new LinkedHashMap<>();
        Map<String, String> translatedIds = new LinkedHashMap<>();
        nodes().forEach(node -> {
            localById.put(attr(node, "id"), node);
            if (!attr(node, "name").isBlank()) localByName.put(namedNodeKey(node), node);
        });
        List<Element> imports = remote.nodes().stream().filter(node -> isEntity(node) || isEnum(node))
                .collect(java.util.stream.Collectors.toList());
        for (Element node : imports) {
            Element local = localById.get(attr(node, "id"));
            if (local == null && !attr(node, "name").isBlank()) local = localByName.get(namedNodeKey(node));
            if (local != null) translatedIds.put(attr(node, "id"), attr(local, "id"));
        }
        Set<String> usedTypes = new LinkedHashSet<>();
        int firstImportRow = nodes().stream().mapToInt(node -> integer(node, "y", 0) + integer(node, "height", 82))
                .max().orElse(0) + 48;
        int importedNodes = 0;
        for (Element node : imports) {
            String remoteId = attr(node, "id");
            Element local = localById.get(translatedIds.get(remoteId));
            if (local == null) {
                Element copy = node.createCopy();
                for (Element field : items(copy)) {
                    if (isEntity(copy)) rewriteType(field, translatedIds, usedTypes);
                }
                Element interfaces = copy.element("busiitfs");
                if (interfaces != null)
                    interfaces.elements("itfid").forEach(entry -> usedTypes.add(entry.getTextTrim()));
                move(copy, new Point(28 + importedNodes % 4 * 228, firstImportRow + importedNodes / 4 * 128));
                importedNodes++;
                section(root, "celllist").add(copy);
                localById.put(remoteId, copy);
                if (isEntity(copy)) {
                    additions.entities++;
                    additions.fields += items(copy).size();
                } else {
                    additions.enums++;
                    additions.enumValues += items(copy).size();
                }
            } else if (isEntity(node) && isEntity(local)) {
                additions.fields += appendMembers(local, node, false, translatedIds, usedTypes);
            } else if (isEnum(node) && isEnum(local)) {
                additions.enumValues += appendMembers(local, node, true, translatedIds, usedTypes);
            }
        }
        Element dependencies = remote.root.element("refdepends");
        if (dependencies != null && !usedTypes.isEmpty()) {
            Element target = section(root, "refdepends");
            Set<String> existing = new LinkedHashSet<>();
            target.elements("dependfile").forEach(entry -> existing.add(attr(entry, "entityid")));
            for (Element entry : dependencies.elements("dependfile")) {
                String id = attr(entry, "entityid");
                if (usedTypes.contains(id) && !localById.containsKey(id) && existing.add(id))
                    target.add(entry.createCopy());
            }
        }
        if (additions.hasChanges()) importedDatabaseVersion = Math.max(importedDatabaseVersion, version);
        return additions;
    }

    private int appendMembers(Element local, Element remote, boolean enumItem, Map<String, String> translatedIds,
                              Set<String> usedTypes) {
        Set<String> ids = new LinkedHashSet<>();
        Set<String> codes = new LinkedHashSet<>();
        Set<String> columns = new LinkedHashSet<>();
        String codeKey = enumItem ? "enumValue" : "name";
        for (Element member : items(local)) {
            ids.add(memberId(member, enumItem));
            codes.add(memberCode(member, codeKey, enumItem));
            if (hasPhysicalColumn(member)) columns.add(memberCode(member, "fieldName", false));
        }
        int sequence = nextSequence(local);
        int count = 0;
        for (Element member : items(remote)) {
            String id = memberId(member, enumItem);
            String code = memberCode(member, codeKey, enumItem);
            String column = memberCode(member, "fieldName", false);
            if ((!id.isBlank() && ids.contains(id)) || codes.contains(code)
                    || (!enumItem && hasPhysicalColumn(member) && columns.contains(column))) continue;
            Element copy = member.createCopy();
            copy.addAttribute("sequence", Integer.toString(sequence++));
            copy.addAttribute(enumItem ? "enumID" : "classID", attr(local, "id"));
            if (!enumItem) rewriteType(copy, translatedIds, usedTypes);
            section(local, enumItem ? "enumitemlist" : "attributelist").add(copy);
            ids.add(id);
            codes.add(code);
            if (hasPhysicalColumn(member)) columns.add(column);
            count++;
        }
        return count;
    }

    private static String memberId(Element member, boolean enumItem) {
        String id = attr(member, "id");
        return enumItem && id.isBlank() ? attr(member, "itemId") : id;
    }

    private static boolean hasPhysicalColumn(Element field) {
        return !attr(field, "fieldName").isBlank()
                && attr(field, "dynamicTable").isBlank() && !Boolean.parseBoolean(attr(field, "calculation"))
                && !Set.of("ARRAY", "LIST", "SET", "VECTOR").contains(attr(field, "dataTypeStyle").toUpperCase(java.util.Locale.ROOT))
                && !attr(field, "accessStrategy").endsWith("BodyOfAggVOAccessor");
    }

    private static String memberCode(Element element, String key, boolean caseSensitive) {
        String value = attr(element, key).trim();
        return caseSensitive ? value : value.toLowerCase(java.util.Locale.ROOT);
    }

    private static String namedNodeKey(Element element) {
        return element.getName().toLowerCase(java.util.Locale.ROOT) + ":" + memberCode(element, "name", false);
    }

    private static void rewriteType(Element field, Map<String, String> translatedIds, Set<String> usedTypes) {
        String id = attr(field, "dataType");
        if (!id.isBlank()) {
            String resolved = translatedIds.getOrDefault(id, id);
            field.addAttribute("dataType", resolved);
            usedTypes.add(resolved);
        }
    }

    static final class Additions {
        int entities;
        int enums;
        int fields;
        int enumValues;

        boolean hasChanges() {
            return entities + enums + fields + enumValues > 0;
        }
    }

    List<Element> items(Element node) {
        Element list = node.element(isEnum(node) ? "enumitemlist" : "attributelist");
        if (list == null) return List.of();
        List<Element> items = new ArrayList<>(list.elements(isEnum(node) ? "enumitem" : "attribute"));
        items.sort(Comparator.comparingInt(item -> integer(item, "sequence", Integer.MAX_VALUE)));
        return items;
    }

    Element addNode(boolean enumeration, String name, String label, String table, String className, Point at,
                    boolean createKey) {
        for (Element prior : nodes()) {
            if (prior.getName().equals(enumeration ? "Enumerate" : "entity") && attr(prior, "name").equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("当前组件已存在同名对象：" + name);
            }
        }
        Element node = section(root, "celllist").addElement(enumeration ? "Enumerate" : "entity");
        defaults(node);
        node.addAttribute("componentID", attr(root, "id"));
        node.addAttribute("name", name);
        node.addAttribute("displayName", label);
        node.addAttribute("fullClassName", className);
        node.addAttribute("visibility", "public");
        node.addAttribute("width", "156");
        node.addAttribute("height", "80");
        move(node, at);
        if (enumeration) {
            setType(node, PropertyDataTypeEnum.BS000010000100001004);
            node.addElement("enumitemlist");
        } else {
            boolean first = nodes().stream().noneMatch(other -> other != node && isEntity(other));
            node.addAttribute("tableName", table);
            node.addAttribute("isPrimary", Boolean.toString(first));
            if (first && attr(root, "mainEntity").isBlank()) root.addAttribute("mainEntity", attr(node, "id"));
            node.addAttribute("isCreateSQL", "true");
            node.addAttribute("isAuthen", "false");
            node.addAttribute("isExtendBean", "false");
            node.addAttribute("accessorClassName", "nc.md.model.access.javamap.NCBeanStyle");
            node.addElement("attributelist");
            if (createKey) {
                Element key = addField(node, "pk_" + table, "主键", PropertyDataTypeEnum.BS000010000100001051);
                key.addAttribute("length", "20");
                key.addAttribute("isNullable", "false");
                node.addAttribute("keyAttributeId", attr(key, "id"));
            }
        }
        return node;
    }

    Element addField(Element entity, String name, String label, PropertyDataTypeEnum type) {
        if (items(entity).stream().anyMatch(row -> attr(row, "name").equalsIgnoreCase(name))) {
            throw new IllegalArgumentException("实体已存在同名字段：" + name);
        }
        int sequence = nextSequence(entity);
        Element field = section(entity, "attributelist").addElement("attribute");
        defaults(field);
        field.addAttribute("classID", attr(entity, "id"));
        field.addAttribute("name", name);
        field.addAttribute("displayName", label);
        field.addAttribute("fieldName", name);
        field.addAttribute("dataTypeStyle", "SINGLE");
        setType(field, type);
        field.addAttribute("sequence", Integer.toString(sequence));
        field.addAttribute("isActive", "true");
        field.addAttribute("isNullable", "true");
        field.addAttribute("visibility", "public");
        return field;
    }

    Element addEnumItem(Element enumeration, String value, String label, String description) {
        checkEnumItem(enumeration, null, value);
        int sequence = nextSequence(enumeration);
        Element item = section(enumeration, "enumitemlist").addElement("enumitem");
        defaults(item);
        item.addAttribute("enumID", attr(enumeration, "id"));
        item.addAttribute("enumValue", value);
        item.addAttribute("enumDisplay", label);
        item.addAttribute("description", description);
        item.addAttribute("hidden", "false");
        item.addAttribute("sequence", Integer.toString(sequence));
        return item;
    }

    Element addNote(String text, Point at) {
        Element note = section(root, "celllist").addElement("notecell");
        defaults(note);
        note.addAttribute("componentID", attr(root, "id"));
        note.addAttribute("name", "note");
        note.addAttribute("displayName", text);
        note.addAttribute("width", "156");
        note.addAttribute("height", "70");
        note.addElement("remark").setText(text);
        move(note, at);
        return note;
    }

    Element addReference(BmfTypePicker.Type type, Point at) {
        for (Element node : nodes()) {
            if (type.id.equals(attr(node, "id")) || (isReference(node) && type.id.equals(attr(node, "refId"))))
                return node;
        }
        Element ref = section(root, "celllist").addElement("Reference");
        defaults(ref);
        ref.addAttribute("componentID", attr(root, "id"));
        ref.addAttribute("name", "reference");
        ref.addAttribute("displayName", "引用：" + type.name);
        ref.addAttribute("refId", type.id);
        ref.addAttribute("fullClassName", type.className);
        ref.addAttribute("width", "156");
        ref.addAttribute("height", "70");
        move(ref, at);
        addDependency(type.id);
        return ref;
    }

    void checkEnumItem(Element enumeration, Element current, String value) {
        if (value.isBlank()) throw new IllegalArgumentException("枚举值不能为空");
        if (PropertyDataTypeEnum.BS000010000100001004.getDataType().equals(attr(enumeration, "dataType"))) {
            try {
                Integer.parseInt(value);
            } catch (NumberFormatException error) {
                throw new IllegalArgumentException("整数枚举需要填写有效的整数值");
            }
        }
        if (items(enumeration).stream().anyMatch(item -> item != current && attr(item, "enumValue").equals(value))) {
            throw new IllegalArgumentException("枚举值已存在：" + value);
        }
    }

    void applyReference(Element field, String typeId, boolean local) {
        field.addAttribute("dataType", typeId);
        field.addAttribute("dataTypeStyle", "REF");
        if (!local) {
            // 外部对象按 BMF 的 dependfile 机制登记，由真实对象 ID 解析引用。
            // Record external dependencies using BMF dependfile entries keyed by the referenced object ID.
            addDependency(typeId);
        }
    }

    private void addDependency(String typeId) {
        Element depends = section(root, "refdepends");
        if (depends.elements("dependfile").stream().noneMatch(dep -> attr(dep, "entityid").equals(typeId))) {
            depends.addElement("dependfile").addAttribute("entityid", typeId);
        }
    }

    Set<String> referenceIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (Element node : nodes()) {
            if (isReference(node)) ids.add(attr(node, "refId"));
            if (isEntity(node)) {
                for (Element field : items(node)) {
                    String type = attr(field, "dataType");
                    if (PropertyDataTypeEnum.ofType(type) == null) ids.add(type);
                }
            }
        }
        ids.remove("");
        return ids;
    }

    static void move(Element node, Point point) {
        node.addAttribute("x", Integer.toString(Math.max(0, point.x)));
        node.addAttribute("y", Integer.toString(Math.max(0, point.y)));
    }

    static void setType(Element element, PropertyDataTypeEnum type) {
        element.addAttribute("dataType", type.getDataType());
        element.addAttribute("typeDisplayName", type.getTypeDisplayName());
        element.addAttribute("typeName", type.getTypeName());
        element.addAttribute("dbtype", type.getDbtype());
        if ("attribute".equals(element.getName())) element.addAttribute("fieldType", type.getFieldType());
        fillTypeDefaults(element, type);
    }

    /**
     * 只在 length / precise 尚未设置时按类型补默认值，避免覆盖数据库导入或用户手工填写的值。
     * Fill length / precise defaults only when absent, so imported or user-entered values survive.
     */
    private static void fillTypeDefaults(Element element, PropertyDataTypeEnum type) {
        if (attr(element, "length").isBlank()) {
            String length = defaultLength(element, type);
            if (!length.isEmpty()) element.addAttribute("length", length);
        }
        if (isNumeric(type) && attr(element, "precise").isBlank()) {
            element.addAttribute("precise", "8");
        }
    }

    private static String defaultLength(Element element, PropertyDataTypeEnum type) {
        // 引用字段存放被引用对象的主键，与 UFID 一样按 20 位处理。
        if ("REF".equalsIgnoreCase(attr(element, "dataTypeStyle"))) return "20";
        switch (type) {
            case BS000010000100001051: // UFID
            case BS000010000100001001:                // 文本
            case BS000010000100001033:
            case BS000010000100001037:
            case BS000010000100001038:
            case BS000010000100001039:
            case BS000010000100001034:
            case BS000010000100001036:
            case TEXT:                // 文本
            case TEXT_MDD:            // 多语文本
                return "20";
            case BS000010000100001070:
            case BS000010000100001058:
            case BS000010000100001056: // 自定义项
            case BS000010000100001059: // 自由项
                return "500";
            case BIGTEXT: // 大文本
                return "4000";
            case BS000010000100001031: // UFDouble
            case BS000010000100001040: // BigDecimal
            case BS000010000100001052: // UFMoney
            case NUMBER:               // 数值
                return "28";
            case BS000010000100001004: // Integer
            case INTTYPE:
            case SHORTTYPE:
            case LONGTYPE:
            case SINGLEOPTION_INT:
            case MULTIPLEOPTION_INT:
                return "28";
            default:
                return "";
        }
    }

    private static boolean isNumeric(PropertyDataTypeEnum type) {
        switch (type) {
            case BS000010000100001031:
            case BS000010000100001040:
            case BS000010000100001052:
            case NUMBER:
                return true;
            default:
                return false;
        }
    }

    private int nextSequence(Element node) {
        return items(node).stream().mapToInt(item -> integer(item, "sequence", 0)).max().orElse(-1) + 1;
    }

    static void defaults(Element element) {
        String now = TIME.format(LocalDateTime.now());
        element.addAttribute("id", UUID.randomUUID().toString());
        element.addAttribute("createTime", now);
        element.addAttribute("modifyTime", now);
        element.addAttribute("createIndustry", "0");
        element.addAttribute("modifyIndustry", "0");
        element.addAttribute("industryChanged", "false");
        element.addAttribute("isSource", "false");
        element.addAttribute("versionType", "0");
    }

    static Element section(Element parent, String name) {
        Element existing = parent.element(name);
        return existing == null ? parent.addElement(name) : existing;
    }

    static String attr(Element element, String name) {
        String value = element.attributeValue(name);
        return value == null ? "" : value;
    }

    static int integer(Element element, String attribute, int fallback) {
        try {
            return Integer.parseInt(attr(element, attribute));
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }

    static String label(Element element) {
        String name = attr(element, "displayName");
        return name.isBlank() ? attr(element, "name") : name;
    }

    static boolean isEntity(Element element) {
        return "entity".equalsIgnoreCase(element.getName());
    }

    static boolean isEnum(Element element) {
        return "Enumerate".equalsIgnoreCase(element.getName());
    }

    static boolean isReference(Element element) {
        return "Reference".equalsIgnoreCase(element.getName());
    }

    static boolean isNote(Element element) {
        return "notecell".equalsIgnoreCase(element.getName());
    }

    static boolean isInterface(Element element) {
        String tag = element.getName().toLowerCase(java.util.Locale.ROOT);
        return Set.of("busiiterface", "busininterface", "busiitf", "businessinterface").contains(tag);
    }
}
