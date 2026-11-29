package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.BmfUtil;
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
    /** 本次粘贴中 001~999 后缀全部冲突的标识，供 UI 读取后提示用户手工修改。 */
    private final java.util.List<String> pasteConflicts = new java.util.ArrayList<>();

    /** 取走并清空本次粘贴的冲突清单（读一次即清空）。 */
    public java.util.List<String> consumePasteConflicts() {
        java.util.List<String> copy = new java.util.ArrayList<>(pasteConflicts);
        pasteConflicts.clear();
        return copy;
    }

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
        // 当前文档已有主实体时，克隆体降级为非主实体并剥掉主实体专属的 AggVO accessor；
        // 否则保留（例如空 BMF 里还没有主实体的场景）。
        boolean demotePrimary = hasPrimaryEntity();
        if (demotePrimary) stripPrimaryAccessor(copy);
        String baseName = attr(source, "name");
        String name = uniqueNodeName(baseName + "_copy");
        defaults(copy);
        copy.addAttribute("name", name);
        String suffix = "_copy";
        String display = attr(source, "displayName");
        copy.addAttribute("displayName", display.isBlank() ? name : display + "（副本）");
        String table = attr(source, "tableName");
        if (!table.isBlank()) copy.addAttribute("tableName", uniqueTableName(table + suffix));
        // 真实 BMF 里类名属性可能写成全小写（aggfullclassname），按大小写不敏感查找并写回原属性名。
        // Class-name attributes may be all-lowercase in real BMF files; keep the original spelling.
        String fullClass = attrIgnoreCase(source, "fullClassName");
        if (!fullClass.isBlank())
            copy.addAttribute(attributeName(copy, "fullClassName"), fullClass + suffix);
        String aggClass = attrIgnoreCase(source, "aggFullClassName");
        if (!aggClass.isBlank())
            copy.addAttribute(attributeName(copy, "aggFullClassName"), aggClass + suffix);
        if (demotePrimary) copy.addAttribute("isPrimary", "false");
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
     * 主实体专属的聚合访问器：accessor 同时满足
     * classFullname="nc.md.model.access.javamap.AggVOStyle" 且 name="AggVO" 时，
     * 该 accessor 只会出现在主实体（isPrimary=true）上。
     * 当实体被降级为非主实体时（目标 BMF 已有主实体）必须整节点移除，否则会带出第二个 AggVO
     * 包装类名（property[name=wrapclsname]，其 classid 还指向源实体导致 UUID 重复）。其它 accessor 一律保留。
     */
    private static final String PRIMARY_AGG_ACCESSOR_CLASS =
            "nc.md.model.access.javamap.AggVOStyle";
    private static final String PRIMARY_AGG_ACCESSOR_NAME = "AggVO";

    /**
     * 当前文档是否已有主实体。isPrimary 标记可能被界面操作改写而不可靠，
     * 而主实体专属的 AggVO accessor 只会出现在主实体上，因此两者满足其一即认定已有主实体。
     */
    private boolean hasPrimaryEntity() {
        for (Element node : nodes()) {
            if (!isEntity(node)) continue;
            if (Boolean.parseBoolean(attr(node, "isPrimary").trim())) return true;
            for (Element accessor : node.elements()) {
                if (isPrimaryAggAccessor(accessor)) return true;
            }
        }
        return false;
    }

    /** accessor 是否为主实体专属的 AggVO 访问器（两个属性同时匹配）。 */
    private static boolean isPrimaryAggAccessor(Element accessor) {
        if (!"accessor".equalsIgnoreCase(accessor.getName())) return false;
        String classFull = attrIgnoreCase(accessor, "classFullname");
        String accName = attrIgnoreCase(accessor, "name");
        return PRIMARY_AGG_ACCESSOR_CLASS.equalsIgnoreCase(classFull.trim())
                && PRIMARY_AGG_ACCESSOR_NAME.equalsIgnoreCase(accName.trim());
    }

    private static void stripPrimaryAccessor(Element node) {
        for (Element accessor : new ArrayList<>(node.elements())) {
            if (isPrimaryAggAccessor(accessor)) node.remove(accessor);
        }
    }

    /** 取节点主实体 accessor 下 property[name=wrapclsname] 的包装类名 value；没有则空串。 */
    static String wrapClassName(Element node) {
        for (Element accessor : node.elements()) {
            if (!isPrimaryAggAccessor(accessor)) continue;
            for (Element props : accessor.elements()) {
                if (!"properties".equalsIgnoreCase(props.getName())) continue;
                for (Element property : props.elements()) {
                    if ("wrapclsname".equalsIgnoreCase(attrIgnoreCase(property, "name"))) {
                        String value = attrIgnoreCase(property, "value");
                        if (!value.isBlank()) return value;
                    }
                }
            }
        }
        return "";
    }

    /** 写回节点主实体 accessor 下 property[name=wrapclsname] 的包装类名 value（保留属性名大小写）。 */
    private static void setWrapClassName(Element node, String value) {
        for (Element accessor : node.elements()) {
            if (!isPrimaryAggAccessor(accessor)) continue;
            for (Element props : accessor.elements()) {
                if (!"properties".equalsIgnoreCase(props.getName())) continue;
                for (Element property : props.elements()) {
                    if ("wrapclsname".equalsIgnoreCase(attrIgnoreCase(property, "name"))) {
                        property.addAttribute(attributeName(property, "value"), value);
                        return;
                    }
                }
            }
        }
    }

    /**
     * 跨文件复制节点：深拷贝节点并重新生成节点、全部子项（字段/枚举值）的 UUID，
     * 同时把 componentID/classID/enumID/keyAttributeId 等内部引用改指向新 id。
     * 副本不写入当前文档，由调用方决定何时 addNodeCopy 放入画布。
     */
    Element copyNodeForClipboard(Element source) {
        Element copy = source.createCopy();
        // 此处不剥 accessor：目标 BMF 是否已有主实体要等到 addNodeCopy 落地时才知道。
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

    /**
     * 类名/接口名属性判断：fullClassName、accessorClassName、bizItfImpClassName、classFullname、
     * aggFullClassName、voClassName 等凡是类名/接口名的属性都会加后缀。
     */
    private static boolean isClassNameKey(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.endsWith("classname") || lower.endsWith("fullname");
    }

    /** NC 框架自带访问器/样式类不是业务类名，加后缀会让运行时找不到类，保留原值。 */
    private static boolean isFrameworkClass(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.startsWith("nc.md.") || lower.startsWith("java.") || lower.startsWith("javax.");
    }

    /**
     * 生成 base_yyyyMMddXXX：从 001 顺序递增到 999，取第一个不与当前文档及外部来源冲突的值。
     * internal / external 均使用小写形式比较；取到后回填 internal，避免同一次粘贴里同 base 的多个字段撞车。
     * 001~999 全部冲突时不报错，记录到 pasteConflicts 并照常返回 999 的值，由 UI 提示用户手工修改。
     */
    private String freeValue(String base, Set<String> internal, Set<String> external, String label) {
        String date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String last = base + "_" + date + "999";
        for (int i = 1; i <= 999; i++) {
            String candidate = base + "_" + date + String.format(Locale.ROOT, "%03d", i);
            last = candidate;
            String lower = candidate.toLowerCase(Locale.ROOT);
            if (!internal.contains(lower) && !external.contains(lower)) {
                internal.add(lower);
                return candidate;
            }
        }
        pasteConflicts.add(label + "=" + last);
        return last;
    }

    /** 收集当前文档全部已用标识（节点/子项 id 及引用属性），保证副本 UUID 完全唯一。 */
    private Set<String> usedIds() {
        Set<String> used = new LinkedHashSet<>();
        for (Element node : nodes()) collectIds(node, used);
        Element links = root.element("connectlist");
        if (links != null) for (Element link : links.elements()) collectIds(link, used);
        return used;
    }

    private static void collectIds(Element element, Set<String> used) {
        String id = attr(element, "id");
        if (!id.isBlank()) used.add(id);
        for (String key : new String[]{"componentID", "classID", "enumID", "itemId", "keyAttributeId", "refId",
                "entityid"}) {
            String value = attr(element, key);
            if (!value.isBlank()) used.add(value);
        }
        for (Element child : element.elements()) collectIds(child, used);
    }

    private static String freshId(Set<String> used) {
        String id;
        do {
            id = UUID.randomUUID().toString();
        } while (used.contains(id));
        used.add(id);
        return id;
    }

    /** 把剪贴板副本挂入当前文档：编码/类名/表名加后缀去重，全部 UUID 重新生成且不与文档已用标识冲突。 */
    Element addNodeCopy(Element copy, Point at) {
        return addNodeCopy(copy, at, Set.of(), Set.of(), Set.of());
    }

    /** 同上，并额外避开工程 / NC HOME / 数据库中已存在的编码、表名和类名。 */
    Element addNodeCopy(Element copy, Point at, Set<String> externalNames, Set<String> externalTables,
                        Set<String> externalClasses) {
        pasteConflicts.clear();
        // 粘贴进来的实体是否降级为非主实体，取决于目标元数据里是否已有主实体：
        // 已有时设 isPrimary=false 并剥掉主实体专属的 AggVO accessor；否则保留原主实体标记与 accessor。
        boolean demotePrimary = isEntity(copy) && hasPrimaryEntity();
        if (demotePrimary) stripPrimaryAccessor(copy);
        Set<String> internalNames = new LinkedHashSet<>();
        Set<String> internalTables = new LinkedHashSet<>();
        Set<String> internalClasses = new LinkedHashSet<>();
        for (Element node : nodes()) {
            internalNames.add(attr(node, "name").toLowerCase(Locale.ROOT));
            internalTables.add(attr(node, "tableName").toLowerCase(Locale.ROOT));
            // 包装类名也是类名，纳入内部查重集合。
            String wrap = wrapClassName(node);
            if (!wrap.isBlank()) internalClasses.add(wrap.toLowerCase(Locale.ROOT));
            for (Attribute attribute : node.attributes()) {
                if (!isClassNameKey(attribute.getName())) continue;
                String value = attribute.getValue();
                if (value != null && !value.isBlank() && !isFrameworkClass(value)) {
                    internalClasses.add(value.toLowerCase(Locale.ROOT));
                }
            }
        }
        // name：有值才加后缀（用户实测未生效，这里显式覆盖），且当前文档与外部元数据都不重复。
        String base = attr(copy, "name");
        if (!base.isBlank()) copy.addAttribute("name", freeValue(base, internalNames, externalNames, "name"));
        // 成为主实体时保留 accessor，但包装类名是业务类名，必须和 fullClassName 一样全局唯一：加后缀去重。
        if (isEntity(copy) && !demotePrimary) {
            String wrap = wrapClassName(copy);
            if (!wrap.isBlank() && !isFrameworkClass(wrap)) {
                setWrapClassName(copy, freeValue(wrap, internalClasses, externalClasses, "wrapClassName@accessor"));
            }
        }
        // entity / Enumerate 的 fullClassName、aggFullClassName 是业务标识，必须全局唯一，不套框架类跳过。
        boolean namedNode = isEntity(copy) || isEnum(copy);
        if (namedNode) {
            for (String key : new String[]{"fullClassName", "aggFullClassName"}) {
                String value = attrIgnoreCase(copy, key);
                if (!value.isBlank()) {
                    // 写回 XML 里的实际属性名（可能是全小写），保持原有大小写不变。
                    copy.addAttribute(attributeName(copy, key),
                            freeValue(value, internalClasses, externalClasses, key));
                }
            }
        }
        // 其余类名/接口名属性加后缀；跳过上面已强制处理的属性，避免重复加后缀。
        // 跳过判断也按大小写不敏感，否则全小写 aggfullclassname 会被 namedNode 分支和本循环各加一次后缀。
        for (Attribute attribute : new ArrayList<>(copy.attributes())) {
            String key = attribute.getName();
            String lower = key.toLowerCase(Locale.ROOT);
            if (!isClassNameKey(key) || "name".equals(key)
                    || (namedNode && ("fullclassname".equals(lower) || "aggfullclassname".equals(lower)))) continue;
            String value = attribute.getValue();
            if (value == null || value.isBlank() || isFrameworkClass(value)) continue;
            copy.addAttribute(key, freeValue(value, internalClasses, externalClasses, key));
        }
        String display = attr(copy, "displayName");
        copy.addAttribute("displayName", display.isBlank() ? attr(copy, "name") : display + "（副本）");
        if (isEntity(copy)) {
            String table = attr(copy, "tableName");
            if (!table.isBlank()) copy.addAttribute("tableName", freeValue(table, internalTables, externalTables,
                    "tableName"));
            // 仅当目标已有主实体时才把粘贴进来的实体降级；目标没有主实体时保留其原 isPrimary，
            // 让它成为该 BMF 的主实体（配套的 AggVO accessor 也保留）。
            if (demotePrimary) copy.addAttribute("isPrimary", "false");
        }
        Set<String> used = usedIds();
        String nodeId = freshId(used);
        copy.addAttribute("id", nodeId);
        copy.addAttribute("componentID", attr(root, "id"));
        Map<String, String> childIds = new LinkedHashMap<>();
        Element list = copy.element(isEnum(copy) ? "enumitemlist" : "attributelist");
        if (list != null) {
            for (Element child : list.elements()) {
                String oldId = attr(child, "id");
                String itemId = attr(child, "itemId");
                String newId = freshId(used);
                if (!oldId.isBlank()) childIds.put(oldId, newId);
                if (!itemId.isBlank()) childIds.put(itemId, newId);
                child.addAttribute("id", newId);
                if (!itemId.isBlank()) child.addAttribute("itemId", newId);
                String refKey = isEnum(copy) ? "enumID" : "classID";
                String oldRef = attr(child, refKey);
                if (!oldRef.isBlank() && childIds.containsKey(oldRef)) {
                    child.addAttribute(refKey, childIds.get(oldRef));
                } else {
                    child.addAttribute(refKey, nodeId);
                }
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

    static boolean hasPhysicalColumn(Element field) {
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
                // 官方 checkColumnsFirst 要求每个表恰有一个 pkey=true 的主键列。
                key.addAttribute("isKey", "true");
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
        // 官方发布服务会拆箱 ColumnVO.pkey；字段缺 isKey 时发布会 NPE。
        field.addAttribute("isKey", "false");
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

    /**
     * 确保字段引用的外部类型在 refdepends 里登记。跨 BMF 粘贴字段时 dataType 被原样复制，
     * 目标文件里既没有对应对象、也不在类型白名单中，保存校验会误判为"字段类型无效或未登记"。
     * 内置标量类型、本组件已有的对象 ID / 引用 ID 无需登记。
     */
    void ensureTypeDependency(String typeId) {
        if (typeId == null || typeId.isBlank() || PropertyDataTypeEnum.ofType(typeId) != null) return;
        for (Element node : nodes()) {
            if (typeId.equals(attr(node, "id")) || typeId.equals(attr(node, "refId"))) return;
        }
        addDependency(typeId);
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
     * 主动"改类型"时由 BmfFieldEditing.applyBaseStorage 强制覆盖为新类型的标准值。
     * Fill length / precise defaults only when absent; an explicit type change overwrites them.
     */
    private static void fillTypeDefaults(Element element, PropertyDataTypeEnum type) {
        String[] storage = typeStorage(type);
        if ("REF".equalsIgnoreCase(attr(element, "dataTypeStyle"))) storage = new String[]{"20", ""};
        if (attr(element, "length").isBlank() && !storage[0].isEmpty())
            element.addAttribute("length", storage[0]);
        if (attr(element, "precise").isBlank() && !storage[1].isEmpty())
            element.addAttribute("precise", storage[1]);
    }

    /**
     * 各基础类型的标准存储默认值 {length, precise}，统一供新增字段与改类型使用。
     * 整数/数值长度 28，数值小数位 8；日期长度 19 小数位 0；文本类按官方列长。
     * Standard storage defaults {length, precise} shared by field creation and type change.
     */
    static String[] typeStorage(PropertyDataTypeEnum type) {
        switch (type) {
            case BS000010000100001031: // UFDouble
            case BS000010000100001040: // BigDecimal
            case BS000010000100001052: // UFMoney
            case NUMBER:               // 数值
                return new String[]{"28", "8"};
            case BS000010000100001004: // Integer
            case INTTYPE:
            case SHORTTYPE:
            case LONGTYPE:
            case SINGLEOPTION_INT:
            case MULTIPLEOPTION_INT:
                return new String[]{"28", "0"};
            case BS000010000100001033: // UFDate
            case BS000010000100001034: // UFDateTime
            case BS000010000100001037:
            case BS000010000100001038:
            case BS000010000100001039: // UFLiteralDate
            case BS000010000100001036: // UFTime
            case DATE:
            case DATE_MDD:
            case DATETIME:
            case TIMESTAMP:
            case DATETIME_TIMESTAMP:
                return new String[]{"19", "0"};
            case BS000010000100001032: // UFBoolean
            case SWITCHTYPE:
                return new String[]{"1", "0"};
            case BS000010000100001051: // UFID
                return new String[]{"20", ""};
            case BS000010000100001001: // String
            case TEXT:
            case TEXT_MDD:
                return new String[]{"50", ""};
            case BS000010000100001056: // 自定义项
            case BS000010000100001059: // 自由项
                return new String[]{"101", ""};
            case BS000010000100001030: // 备注
            case BS000010000100001058: // 多语文本
            case BS000010000100001070: // 转换率
                return new String[]{"200", ""};
            case BIGTEXT: // 大文本
                return new String[]{"4000", ""};
            default:
                return new String[]{"", ""};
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
        // 兜住克隆等经 defaults 新建/重置的字段：只有 attribute 节点才需要 isKey，
        // 且仅当缺值时补 false，避免覆盖已有的 true（主键）。
        if ("attribute".equalsIgnoreCase(element.getName())) {
            if (attr(element, "isKey").isEmpty()) element.addAttribute("isKey", "false");
            BmfUtil.fillAttributeDefaults(element);
        }
    }

    static Element section(Element parent, String name) {
        Element existing = parent.element(name);
        return existing == null ? parent.addElement(name) : existing;
    }

    static String attr(Element element, String name) {
        String value = element.attributeValue(name);
        return value == null ? "" : value;
    }

    /** 大小写不敏感取属性值：dom4j 的 attributeValue 区分大小写，真实 BMF 类名属性可能是全小写。 */
    static String attrIgnoreCase(Element element, String name) {
        for (Attribute attribute : element.attributes()) {
            if (attribute.getName().equalsIgnoreCase(name)) {
                String value = attribute.getValue();
                return value == null ? "" : value;
            }
        }
        return "";
    }

    /** 返回属性在 XML 中的实际名称（保留原有大小写）；不存在时回退到传入的逻辑名。 */
    private static String attributeName(Element element, String name) {
        for (Attribute attribute : element.attributes()) {
            if (attribute.getName().equalsIgnoreCase(name)) return attribute.getName();
        }
        return name;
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
