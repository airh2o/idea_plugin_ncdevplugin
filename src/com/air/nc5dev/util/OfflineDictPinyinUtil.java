package com.air.nc5dev.util;

import com.air.nc5dev.vo.DataDictionaryAggVO;
import com.air.nc5dev.vo.meta.ClassDTO;
import com.air.nc5dev.vo.meta.PropertyDTO;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 离线数据字典导出前，为中文文本注入拼音检索串（全拼 + 首字母）。
 * 浏览器端的离线页面无法运行 Java 的 pinyin4j，因此在导出 JSON 时预生成 py 字段，
 * 前端搜索时把 py 一并纳入匹配即可支持"现金/xianjin/xj"这类查询。
 *
 * <p>整体容错：任何拼音转换失败都只跳过对应片段，绝不影响字典导出。</p>
 */
public final class OfflineDictPinyinUtil {
    private OfflineDictPinyinUtil() {
    }

    /** 对整份字典数据注入拼音检索串。 */
    public static void enrich(DataDictionaryAggVO agg) {
        if (agg == null) return;
        try {
            Map<String, ClassDTO> classMap = agg.getClassMap();
            if (classMap != null) {
                for (ClassDTO type : classMap.values()) {
                    if (type == null) continue;
                    enrichClass(type);
                    List<PropertyDTO> properties = type.getPerperties();
                    if (properties != null) {
                        for (PropertyDTO property : properties) {
                            if (property != null) enrichProperty(property);
                        }
                    }
                }
            }
            List<DataDictionaryAggVO.Module> modules = agg.getModules();
            if (modules != null) {
                for (DataDictionaryAggVO.Module module : modules) enrichModule(module);
            }
        } catch (Throwable ignored) {
            // 拼音注入失败不影响字典导出
        }
    }

    private static void enrichClass(ClassDTO type) {
        Set<String> parts = new LinkedHashSet<>();
        add(parts, type.getDisplayName());
        add(parts, type.getName());
        add(parts, type.getDefaultTableName());
        add(parts, type.getFullClassName());
        add(parts, type.getRefModelName());
        type.setPy(join(parts));
    }

    private static void enrichModule(DataDictionaryAggVO.Module module) {
        if (module == null) return;
        Set<String> parts = new LinkedHashSet<>();
        add(parts, module.getDisplayname());
        add(parts, module.getName());
        add(parts, module.getDefaultTableName());
        add(parts, module.getFullClassName());
        module.setPy(join(parts));
        List<DataDictionaryAggVO.Module> children = module.getChilds();
        if (children != null) {
            for (DataDictionaryAggVO.Module child : children) enrichModule(child);
        }
    }

    private static void enrichProperty(PropertyDTO property) {
        Set<String> parts = new LinkedHashSet<>();
        add(parts, property.getDisplayName());
        add(parts, property.getName());
        add(parts, property.getFieldName());
        add(parts, property.getRefModelDesc());
        add(parts, property.getRefModelName());
        add(parts, property.getTypeName());
        add(parts, property.getTypeDisplayName());
        addEnumNames(parts, property.getDescription());
        property.setPy(join(parts));
    }

    /** 枚举字段的 description 是 [{name,value}...] JSON，取每个枚举名生成拼音，避免把 JSON 标点也转换。 */
    private static void addEnumNames(Set<String> parts, String description) {
        if (description == null || description.isEmpty()) return;
        String trimmed = description.trim();
        if (trimmed.startsWith("[")) {
            try {
                JSONArray values = JSON.parseArray(trimmed);
                if (values != null) {
                    for (Object item : values) {
                        if (item instanceof JSONObject) {
                            Object name = ((JSONObject) item).get("name");
                            if (name != null) add(parts, String.valueOf(name));
                        }
                    }
                }
                return;
            } catch (Throwable ignored) {
                // 非合法枚举 JSON 时退回按普通文本处理
            }
        }
        add(parts, description);
    }

    private static void add(Set<String> parts, String text) {
        if (text == null || text.isEmpty()) return;
        try {
            String forms = PinyinSearchUtil.pinyinForms(text);
            if (forms != null && !forms.isEmpty()) parts.add(forms);
        } catch (Throwable ignored) {
            // 单个文本转换失败跳过
        }
    }

    private static String join(Set<String> parts) {
        if (parts.isEmpty()) return "";
        return String.join(" ", parts);
    }
}
