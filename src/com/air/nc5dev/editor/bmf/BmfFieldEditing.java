package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.meta.BmfAttributePath;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.intellij.openapi.project.Project;
import org.dom4j.Element;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;

final class BmfFieldEditing {
    // 对齐 YonBuilder 2021.11 CellModifier 的列顺序，批量编辑共用同一 BMF 字段定义。
    // Match the YonBuilder 2021.11 CellModifier column order and share the same BMF keys with bulk editing.
    static final String[] KEYS = {"name", "displayName", "dataTypeStyle", "dataType", "fieldName", "fieldType",
            "refModelName", "description", "isHide", "isNullable", "isReadOnly", "accessStrategy", "visibility",
            "defaultValue", "maxValue", "minValue", "length", "precise", "fixedLength", "calculation", "isActive",
            "isAuthorization", "resid", "help", "notSerialize", "dynamic", "dynamicTable", "accesspower",
            "accesspowergroup", "forLocale"};
    static final String[] LABELS = {"名称", "显示名称", "类型样式", "类型", "字段名称", "字段类型", "参照名称", "描述",
            "隐藏", "空", "只读", "访问策略", "可视类型", "缺省值", "最大值", "最小值", "长度", "精度", "定长", "计算属性",
            "启用", "授权", "多语资源 ID", "扩展标签", "不可序列化", "动态属性", "扩展表", "使用权", "使用权组", "支持本地语言"};
    private static final Set<String> FLAGS = Set.of("isHide", "isNullable", "isReadOnly", "fixedLength", "calculation",
            "isActive", "isAuthorization", "notSerialize", "dynamic", "accesspower", "forLocale");
    private static final List<String> STYLE_CHOICES = List.of("SINGLE", "ARRAY", "LIST", "REF");
    private static final List<String> DB_TYPES = List.of("char", "varchar", "image", "decimal", "text");
    private static final List<String> VISIBILITIES = List.of("public", "protected", "default", "private");
    private static final String AGG_BODY_ACCESSOR = "nc.md.model.access.BodyOfAggVOAccessor";

    enum Order {UP, DOWN, TOP, BOTTOM, CODE}

    private BmfFieldEditing() {
    }

    static boolean isFlag(String key) {
        return FLAGS.contains(key);
    }

    static String enumDefaultLabel(String key, String name) {
        if (key.isEmpty()) return "未设置";
        return name == null || name.isBlank() || name.equals(key) ? key : name + " (" + key + ")";
    }

    static List<String> accessStrategies(Project project) {
        List<String> result = new ArrayList<>();
        result.add("");
        String home = ProjectNCConfigUtil.getNCHomePath(project);
        if (home == null || home.isBlank()) return result;
        // 官方从配置的 NC HOME 加载访问策略类，不同 HOME 可以提供不同选项。
        // Load accessor strategies from configured NC HOME as the vendor editor does.
        try {
            Path file = Path.of(home, "ierp", "metadata", "AttrAccessors.txt");
            if (Files.isRegularFile(file)) Files.readAllLines(file).stream().map(String::trim)
                    .filter(name -> !name.isEmpty()).distinct().forEach(result::add);
        } catch (IOException | java.nio.file.InvalidPathException ignored) {
            // HOME 未配置或配置文件不可读时保留当前值及清空选项。 Preserve the existing value and the clear option offline.
        }
        return result;
    }

    static List<String> choices(String key, List<String> strategies) {
        switch (key) {
            case "dataTypeStyle":
                return STYLE_CHOICES;
            case "fieldType":
                return DB_TYPES;
            case "visibility":
                return VISIBILITIES;
            case "accessStrategy":
                return strategies;
            default:
                return List.of();
        }
    }

    static List<PropertyDataTypeEnum> baseTypes() {
        var types = new ArrayList<PropertyDataTypeEnum>();
        Arrays.stream(PropertyDataTypeEnum.values()).filter(type -> type.getDataType().startsWith("BS"))
                .forEach(types::add);
        // 基础类型配置中自定义项排在自由项之前。 The vendor lists custom items before free items.
        var custom = PropertyDataTypeEnum.BS000010000100001056;
        types.remove(custom);
        types.add(types.indexOf(PropertyDataTypeEnum.BS000010000100001059), custom);
        return types;
    }

    static String readValue(Element row, String key) {
        String value = attr(row, key);
        if (row.attribute(key) == null) {
            if ("isHide".equals(key)) return attr(row, "hidden");
            if ("isNullable".equals(key)) return attr(row, "nullable");
            if ("fieldType".equals(key)) return attr(row, "dbtype");
            if ("isActive".equals(key)) return "true";
            if ("visibility".equals(key)) return "public";
        }
        return value;
    }

    // 移动保持所选行的相对顺序；按编码排序只替换选中的位置。
    // Moves preserve the selected rows' relative order; code sorting replaces only selected positions.
    static boolean reorder(List<Element> original, Set<Element> selected, Order order) {
        if (selected.isEmpty()) return false;
        List<Element> rows = new ArrayList<>(original);
        switch (order) {
            case UP:
                for (int i = 1; i < rows.size(); i++) {
                    if (selected.contains(rows.get(i)) && !selected.contains(rows.get(i - 1)))
                        Collections.swap(rows, i, i - 1);
                }
                break;
            case DOWN:
                for (int i = rows.size() - 2; i >= 0; i--) {
                    if (selected.contains(rows.get(i)) && !selected.contains(rows.get(i + 1)))
                        Collections.swap(rows, i, i + 1);
                }
                break;
            case TOP:
            case BOTTOM:
                rows.sort(Comparator.comparingInt(row -> selected.contains(row) == (order == Order.TOP) ? 0 : 1));
                break;
            case CODE:
                var sorted = rows.stream().filter(selected::contains)
                        .sorted(Comparator.comparing(row -> attr(row, "name"), String.CASE_INSENSITIVE_ORDER)).iterator();
                for (int i = 0; i < rows.size(); i++) if (selected.contains(rows.get(i))) rows.set(i, sorted.next());
                break;
        }
        if (rows.equals(original)) return false;
        writeOrder(rows);
        return true;
    }

    // 粘贴的是独立属性副本。编码及显示名同时去重，主键标记和 UUID 按新行处理。
    // Paste independent attributes with unique names and IDs, leaving the entity's primary key unchanged.
    static List<Element> paste(BmfCanvasDocument document, Element entity, List<Element> clipboard,
                               Set<Element> selection) {
        if (clipboard.isEmpty()) return List.of();
        List<Element> order = document.items(entity);
        int insertAt = order.size();
        for (int i = order.size() - 1; i >= 0; i--) {
            if (selection.contains(order.get(i))) {
                insertAt = i + 1;
                break;
            }
        }
        Set<String> codes = values(order, "name");
        Set<String> names = values(order, "displayName");
        Set<String> columns = values(order, "fieldName");
        List<Element> pasted = new ArrayList<>();
        for (Element source : clipboard) {
            Element copy = source.createCopy();
            String code = candidate(codes, attr(source, "name"), "field");
            String name = candidate(names, attr(source, "displayName"), code);
            String originalColumn = attr(source, "fieldName");
            String column = originalColumn.isBlank() ? "" : originalColumn.equalsIgnoreCase(attr(source, "name"))
                    && columns.add(code.toLowerCase(Locale.ROOT)) ? code : candidate(columns, originalColumn, "field");
            copy.addAttribute("id", UUID.randomUUID().toString());
            copy.addAttribute("classID", attr(entity, "id"));
            copy.addAttribute("name", code);
            copy.addAttribute("displayName", name);
            if (!column.isBlank()) copy.addAttribute("fieldName", column);
            copy.addAttribute("isKey", "false");
            BmfCanvasDocument.section(entity, "attributelist").add(copy);
            pasted.add(copy);
        }
        order.addAll(insertAt, pasted);
        writeOrder(order);
        return pasted;
    }

    private static String candidate(Set<String> used, String original, String fallback) {
        String value = original.isBlank() ? fallback : original;
        String base = value.replaceFirst("[0-9]+$", "");
        if (base.isBlank()) base = value;
        long suffix = 1;
        if (base.length() < value.length()) {
            try {
                long previous = Long.parseLong(value.substring(base.length()));
                if (previous < Long.MAX_VALUE - 10000) suffix = previous + 1;
            } catch (NumberFormatException ignored) {
            }
        }
        String result;
        do {
            result = base + suffix++;
        } while (!used.add(result.toLowerCase(Locale.ROOT)));
        return result;
    }

    private static Set<String> values(List<Element> rows, String key) {
        return rows.stream().map(row -> attr(row, key).toLowerCase(Locale.ROOT)).collect(Collectors.toCollection(HashSet::new));
    }

    private static void writeOrder(List<Element> rows) {
        for (int i = 0; i < rows.size(); i++) rows.get(i).addAttribute("sequence", Integer.toString(i));
    }

    // 先计算和校验整批内容，再由调用者应用，防止一半字段被改动后才发现重名。
    // Compute and validate the complete batch before applying any changes, preventing partial edits on conflicts.
    static Map<Element, String> textEdits(List<Element> all, Set<Element> selected, String key, String pattern) {
        Map<Element, String> plan = new LinkedHashMap<>();
        int index = 1;
        for (Element row : all) {
            if (!selected.contains(row)) continue;
            String old = readValue(row, key);
            plan.put(row, normalize(key, pattern.replace("{原值}", old).replace("{序号}", Integer.toString(index++))));
        }
        validate(all, key, plan);
        return plan;
    }

    static boolean editCell(List<Element> all, Element row, String key, String value) {
        Map<Element, String> plan = Map.of(row, normalize(key, value));
        validate(all, key, plan);
        return applyText(plan, key);
    }

    private static String normalize(String key, String value) {
        return "fieldName".equals(key) ? value.trim().toLowerCase(Locale.ROOT) : value.trim();
    }

    private static void validate(List<Element> all, String key, Map<Element, String> plan) {
        if ("name".equals(key) || "fieldName".equals(key)) {
            Set<String> used = new HashSet<>();
            for (Element row : all) {
                if (!plan.containsKey(row)) used.add(attr(row, key).toLowerCase(Locale.ROOT));
            }
            for (String value : plan.values()) {
                if ("fieldName".equals(key) && value.isEmpty()) continue;
                if (!value.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IllegalArgumentException("编码无效：" + value);
                if (!used.add(value.toLowerCase(Locale.ROOT))) {
                    throw new IllegalArgumentException("编码重复：" + value + "。可以使用 {原值} 或 {序号} 生成不同的编码");
                }
            }
        }
        if ("length".equals(key) || "precise".equals(key)) {
            for (String length : plan.values()) {
                if (length.isBlank()) continue;
                try {
                    if (Integer.parseInt(length) >= 0) continue;
                } catch (NumberFormatException ignored) {
                }
                throw new IllegalArgumentException(("length".equals(key) ? "长度" : "精度") + "必须是非负整数，或留空");
            }
        }
    }

    static boolean applyText(Map<Element, String> edits, String key) {
        boolean changed = false;
        for (Map.Entry<Element, String> entry : edits.entrySet()) {
            Element row = entry.getKey();
            String value = entry.getValue();
            boolean syncDbType = "fieldType".equals(key) && !value.equals(attr(row, "dbtype"));
            if (value.equals(readValue(row, key)) && !syncDbType) {
                if ("dataTypeStyle".equals(key)) changed |= applyChildArrayDefaults(row);
                continue;
            }
            row.addAttribute(key, value);
            if (syncDbType) row.addAttribute("dbtype", value);
            if ("name".equals(key)) BmfAttributePath.refreshAfterRename(row);
            if ("dataTypeStyle".equals(key)) applyChildArrayDefaults(row);
            changed = true;
        }
        return changed;
    }

    private static boolean applyChildArrayDefaults(Element field) {
        if (!"ARRAY".equals(attr(field, "dataTypeStyle")) || field.getDocument() == null || field.getParent() == null)
            return false;
        Element owner = field.getParent().getParent();
        if (owner == null || !BmfCanvasDocument.isEntity(owner)) return false;
        Element child = BmfAttributePath.childEntity(owner, field);
        return child != null && child != owner && applyAggregateDefaults(field);
    }

    static boolean applyAggregateDefaults(Element field) {
        // 主表的子实体字段是 AggVO 虚拟属性。仅在访问策略为空时填官方样本使用的默认值。
        // A child collection is an AggVO virtual field. Default its accessor only when none was configured.
        boolean changed = false;
        if (attr(field, "accessStrategy").isBlank()) {
            field.addAttribute("accessStrategy", AGG_BODY_ACCESSOR);
            changed = true;
        }
        if (!"true".equals(attr(field, "dynamic")) || !attr(field, "dbtype").isEmpty()) {
            field.addAttribute("dynamic", "true");
            field.addAttribute("dbtype", "");
            changed = true;
        }
        return changed;
    }

    static boolean changeType(BmfCanvasDocument document, Element row, Object value) {
        if (value instanceof PropertyDataTypeEnum) {
            PropertyDataTypeEnum scalar = (PropertyDataTypeEnum) value;
            if (scalar.getDataType().equals(attr(row, "dataType")) && "SINGLE".equals(attr(row, "dataTypeStyle")))
                return false;
            BmfCanvasDocument.setType(row, scalar);
            row.addAttribute("dataTypeStyle", "SINGLE");
            applyBaseStorage(row, scalar);
            return true;
        }
        if (!(value instanceof BmfTypePicker.Type)) return false;
        BmfTypePicker.Type type = (BmfTypePicker.Type) value;
        boolean childArray = "ARRAY".equals(attr(row, "dataTypeStyle")) && type.local && "实体".equals(type.kind);
        document.applyReference(row, type.id, type.local);
        if (childArray) {
            // 先选 ARRAY 再选本组件子实体时继续保留集合样式。 Preserve ARRAY when the local child type is picked afterwards.
            row.addAttribute("dataTypeStyle", "ARRAY");
            applyChildArrayDefaults(row);
        } else if ("枚举".equals(type.kind)) {
            row.addAttribute("dataTypeStyle", "SINGLE");
            PropertyDataTypeEnum storage = PropertyDataTypeEnum.ofType(type.enumReturnType);
            if (storage != null) applyBaseStorage(row, storage);
        } else {
            // REF 字段存放被引用对象的主键，单行和批量选择都同步写入数据库字段定义。
            // REF fields store the referenced object's key. Set the database type and length for single and bulk picks.
            row.addAttribute("dbtype", "varchar");
            row.addAttribute("fieldType", "varchar");
            row.addAttribute("length", "20");
        }
        row.addAttribute("typeDisplayName", type.name);
        return true;
    }

    private static void applyBaseStorage(Element row, PropertyDataTypeEnum type) {
        // 类型选择采用官方 BMF 基础类型的列长和精度；枚举采用其返回类型。
        // Use the official BMF base type's storage defaults, including an enum's return type.
        String length;
        String precision = "";
        switch (type) {
            case BS000010000100001001:
                length = "50";
                break;
            case BS000010000100001051:
                length = "20";
                break;
            case BS000010000100001032:
                length = "1";
                break;
            case BS000010000100001033:
            case BS000010000100001034:
            case BS000010000100001037:
            case BS000010000100001038:
                length = "19";
                break;
            case BS000010000100001036:
                length = "8";
                break;
            case BS000010000100001039:
                length = "10";
                break;
            case BS000010000100001031:
            case BS000010000100001040:
            case BS000010000100001052:
                length = "28";
                precision = "8";
                break;
            case BS000010000100001056:
            case BS000010000100001059:
                length = "101";
                break;
            case BS000010000100001030:
            case BS000010000100001058:
            case BS000010000100001070:
                length = "200";
                break;
            default:
                length = "";
        }
        row.addAttribute("dbtype", type.getDbtype());
        row.addAttribute("fieldType", type.getFieldType());
        // setType 已按新规则补过默认值；这里只补它未覆盖的基础类型，不覆盖已有输入。
        // setType has already filled its defaults; fill only the remaining base types and keep existing values.
        if (attr(row, "length").isBlank() && !length.isEmpty()) row.addAttribute("length", length);
        if (attr(row, "precise").isBlank() && !precision.isEmpty()) row.addAttribute("precise", precision);
        if (type == PropertyDataTypeEnum.BS000010000100001058) row.addAttribute("forLocale", "true");
    }
}
