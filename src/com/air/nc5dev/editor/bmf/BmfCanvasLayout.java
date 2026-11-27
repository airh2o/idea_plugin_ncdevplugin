package com.air.nc5dev.editor.bmf;

import org.dom4j.Element;

import java.awt.Point;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.integer;

/**
 * 画板自动排列使用各对象的实际尺寸。 Lay out model objects with room for their full stored size.
 */
final class BmfCanvasLayout {
    private static final int MARGIN = 30;
    private static final int HORIZONTAL_GAP = 76;
    private static final int VERTICAL_GAP = 46;

    private BmfCanvasLayout() {
    }

    static boolean arrange(BmfCanvasDocument document) {
        Map<Element, Point> positions = positions(document);
        boolean changed = false;
        for (Map.Entry<Element, Point> entry : positions.entrySet()) {
            Point point = entry.getValue();
            Element node = entry.getKey();
            if (point.x != integer(node, "x", -1) || point.y != integer(node, "y", -1)) {
                BmfCanvasDocument.move(node, point);
                changed = true;
            }
        }
        return changed;
    }

    static Map<Element, Point> positions(BmfCanvasDocument document) {
        List<Element> nodes = document.nodes();
        List<Element> entities = new ArrayList<>();
        List<Element> references = new ArrayList<>();
        List<Element> other = new ArrayList<>();
        for (Element node : nodes) {
            if (BmfCanvasDocument.isEntity(node)) entities.add(node);
            else if (BmfCanvasDocument.isReference(node) || BmfCanvasDocument.isInterface(node)) references.add(node);
            else other.add(node);
        }
        Map<String, Integer> depth = entityDepths(document, entities);
        Map<Integer, List<Element>> columns = new java.util.TreeMap<>();
        String main = attr(document.root, "mainEntity");
        entities.sort(Comparator.comparing(node -> !main.equals(attr(node, "id"))));
        for (Element entity : entities) {
            columns.computeIfAbsent(depth.getOrDefault(attr(entity, "id"), 0), ignored -> new ArrayList<>()).add(entity);
        }
        // 引用尽量靠近使用它的实体列，再把实体按主子层级从左向右排列。
        // Keep reference nodes near their owning entity columns and lay out aggregates left to right.
        Map<String, Integer> referencedBy = new LinkedHashMap<>();
        for (Element link : document.relations()) {
            Integer source = depth.get(attr(link, "source"));
            if (source != null) referencedBy.merge(attr(link, "target"), source, Math::min);
        }
        references.sort(Comparator.comparingInt(node -> referencedBy.getOrDefault(attr(node, "id"),
                Integer.MAX_VALUE)));
        Map<Element, Point> result = new LinkedHashMap<>();
        int entityTop = references.isEmpty() ? MARGIN : placeRows(references, result, MARGIN);
        int x = MARGIN;
        int belowEntities = entityTop;
        for (List<Element> column : columns.values()) {
            int y = entityTop;
            int widest = 0;
            for (Element node : column) {
                result.put(node, new Point(x, y));
                widest = Math.max(widest, width(node));
                y += height(node) + VERTICAL_GAP;
            }
            x += widest + HORIZONTAL_GAP;
            belowEntities = Math.max(belowEntities, y);
        }
        placeRows(other, result, belowEntities);
        return result;
    }

    private static int placeRows(List<Element> nodes, Map<Element, Point> result, int top) {
        int x = MARGIN;
        int y = top;
        int tallest = 0;
        int count = 0;
        for (Element node : nodes) {
            if (count == 5) {
                count = 0;
                x = MARGIN;
                y += tallest + VERTICAL_GAP;
                tallest = 0;
            }
            result.put(node, new Point(x, y));
            x += width(node) + HORIZONTAL_GAP;
            tallest = Math.max(tallest, height(node));
            count++;
        }
        return y + tallest + VERTICAL_GAP;
    }

    private static Map<String, Integer> entityDepths(BmfCanvasDocument document, List<Element> entities) {
        Map<String, List<String>> children = new LinkedHashMap<>();
        Map<String, Integer> incoming = new LinkedHashMap<>();
        Map<String, Integer> depth = new LinkedHashMap<>();
        for (Element entity : entities) incoming.put(attr(entity, "id"), 0);
        for (Element link : document.relations()) {
            String parent = attr(link, "source");
            String child = attr(link, "target");
            if (!"AggregationRelation".equalsIgnoreCase(link.getName()) || parent.equals(child)
                    || !incoming.containsKey(parent) || !incoming.containsKey(child)) continue;
            children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(child);
            incoming.computeIfPresent(child, (id, count) -> count + 1);
        }
        ArrayDeque<String> roots = new ArrayDeque<>();
        incoming.forEach((id, count) -> {
            if (count == 0) roots.add(id);
        });
        while (!roots.isEmpty()) {
            String id = roots.remove();
            int rank = depth.computeIfAbsent(id, ignored -> 0);
            for (String child : children.getOrDefault(id, List.of())) {
                depth.merge(child, rank + 1, Math::max);
                if (incoming.computeIfPresent(child, (key, count) -> count - 1) == 0) roots.add(child);
            }
        }
        return depth;
    }

    private static int width(Element node) {
        return Math.max(100, integer(node, "width", 156));
    }

    private static int height(Element node) {
        return Math.max(82, integer(node, "height", 82));
    }
}
