package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.meta.BmfAttributePath;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import org.dom4j.Element;

import java.util.ArrayList;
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
    static final String[] KEYS = {"name", "displayName", "dataTypeStyle", "dataType", "fieldName",
            "fieldType", "length", "isNullable", "defaultValue", "refModelName", "description"};
    static final String[] LABELS = {"属性编码", "显示名", "类型样式", "类型", "数据库字段", "字段类型",
            "长度", "可空", "缺省值", "参照名称", "描述"};
    static final String[] STYLES = {"SINGLE", "ARRAY", "LIST", "REF", "VECTOR", "SET"};
    enum Order { UP, DOWN, TOP, BOTTOM, CODE }

    private BmfFieldEditing() {}

    // 移动保持所选行的相对顺序；按编码排序只替换选中的位置。
    // Moves preserve the selected rows' relative order; code sorting replaces only selected positions.
    static boolean reorder(List<Element> original, Set<Element> selected, Order order) {
        if (selected.isEmpty()) return false;
        List<Element> rows = new ArrayList<>(original);
        switch (order) {
            case UP:
                for (int i = 1; i < rows.size(); i++) {
                    if (selected.contains(rows.get(i)) && !selected.contains(rows.get(i - 1))) Collections.swap(rows, i, i - 1);
                }
                break;
            case DOWN:
                for (int i = rows.size() - 2; i >= 0; i--) {
                    if (selected.contains(rows.get(i)) && !selected.contains(rows.get(i + 1))) Collections.swap(rows, i, i + 1);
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
    static List<Element> paste(BmfCanvasDocument document, Element entity, List<Element> clipboard, Set<Element> selection) {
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
            } catch (NumberFormatException ignored) {}
        }
        String result;
        do { result = base + suffix++; } while (!used.add(result.toLowerCase(Locale.ROOT)));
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
            String old = attr(row, key);
            plan.put(row, pattern.replace("{原值}", old).replace("{序号}", Integer.toString(index++)).trim());
        }
        if ("name".equals(key) || "fieldName".equals(key)) {
            Set<String> used = new HashSet<>();
            for (Element row : all) {
                if (!selected.contains(row)) used.add(attr(row, key).toLowerCase(Locale.ROOT));
            }
            for (String value : plan.values()) {
                if ("fieldName".equals(key) && value.isEmpty()) continue;
                if (!value.matches("[A-Za-z_][A-Za-z0-9_]*")) throw new IllegalArgumentException("编码无效：" + value);
                if (!used.add(value.toLowerCase(Locale.ROOT))) {
                    throw new IllegalArgumentException("编码重复：" + value + "。可以使用 {原值} 或 {序号} 生成不同的编码");
                }
            }
        }
        if ("length".equals(key)) {
            for (String length : plan.values()) {
                if (length.isBlank()) continue;
                try {
                    if (Integer.parseInt(length) >= 0) continue;
                } catch (NumberFormatException ignored) {}
                throw new IllegalArgumentException("长度必须是非负整数，或留空");
            }
        }
        return plan;
    }

    static boolean applyText(Map<Element, String> edits, String key) {
        boolean changed = false;
        for (Map.Entry<Element, String> entry : edits.entrySet()) {
            Element row = entry.getKey();
            String value = entry.getValue();
            if (value.equals(attr(row, key))) continue;
            row.addAttribute(key, value);
            if ("name".equals(key)) BmfAttributePath.refreshAfterRename(row);
            changed = true;
        }
        return changed;
    }

    static boolean changeType(BmfCanvasDocument document, Element row, Object value) {
        if (value instanceof PropertyDataTypeEnum) {
            PropertyDataTypeEnum scalar = (PropertyDataTypeEnum) value;
            if (scalar.getDataType().equals(attr(row, "dataType")) && "SINGLE".equals(attr(row, "dataTypeStyle"))) return false;
            BmfCanvasDocument.setType(row, scalar);
            row.addAttribute("dataTypeStyle", "SINGLE");
            return true;
        }
        if (!(value instanceof BmfTypePicker.Type)) return false;
        BmfTypePicker.Type type = (BmfTypePicker.Type) value;
        document.applyReference(row, type.id, type.local);
        if ("枚举".equals(type.kind)) row.addAttribute("dataTypeStyle", "SINGLE");
        row.addAttribute("typeDisplayName", type.name);
        return true;
    }
}
