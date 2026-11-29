package com.air.nc5dev.editor.bmf;

import org.dom4j.Element;

import java.util.List;
import java.util.stream.Collectors;

/** 字典和画板共用的结构化字段剪贴板。 Structured field clipboard shared by the dictionary and the canvas. */
public final class BmfFieldClipboard {
    private static List<Element> fields = List.of();

    private BmfFieldClipboard() {}

    public static void copy(List<Element> source) {
        fields = source.stream().map(Element::createCopy).collect(Collectors.toList());
    }

    static List<Element> fields() { return fields; }
}
