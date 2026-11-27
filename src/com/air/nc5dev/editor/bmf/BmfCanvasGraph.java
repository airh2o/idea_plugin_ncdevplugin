package com.air.nc5dev.editor.bmf;

import com.intellij.ui.JBColor;
import org.dom4j.Element;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Line2D;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.integer;

final class BmfCanvasGraph extends JComponent {
    private static final int MARGIN = 26;
    private static final Color ENTITY = new JBColor(new Color(43, 100, 155), new Color(112, 172, 230));
    private static final Color ENUM = new JBColor(new Color(113, 78, 155), new Color(193, 145, 228));
    private static final Color REFERENCE = new JBColor(new Color(15, 107, 101), new Color(101, 191, 171));
    private final BmfCanvasDocument model;
    private final Consumer<Element> select;
    private final Runnable changed;
    private final Function<Element, String> tooltip;
    private Element active;
    private Element dragging;
    private Point press;
    private Point dragAt;
    private double scale = 1;
    private IntConsumer zoomListener;
    private Consumer<Element> connect;
    private Element connectionStart;
    private Function<Element, JPopupMenu> contextMenu;
    // 空白处拖拽平移画布视口：记录按下时的鼠标位置和视口滚动位置。
    // Panning on blank space: remember press point and viewport position at press time.
    private Point panStart;
    private Point panViewportStart;
    private static final Cursor PAN_CURSOR = Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR);
    // 搜索命中的节点集合，绘制时用醒目边框高亮。
    // Search hits, drawn with a highlight border.
    private Set<Element> searchMatches = java.util.Collections.emptySet();
    // 拖动节点时的对齐参考线（模型坐标），松开鼠标后清空。
    // Alignment guide lines in model coordinates, cleared when the drag ends.
    private java.util.List<java.awt.geom.Line2D> snapGuides = java.util.Collections.emptyList();
    private static final int SNAP_SCREEN_DISTANCE = 6;

    BmfCanvasGraph(BmfCanvasDocument model, Consumer<Element> select, Runnable changed,
                   Function<Element, String> tooltip) {
        this.model = model;
        this.select = select;
        this.changed = changed;
        this.tooltip = tooltip;
        setOpaque(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                if (showContextMenu(event)) return;
                if (event.getButton() != MouseEvent.BUTTON1) return;
                Point point = toModel(event.getPoint());
                Element hit = hit(point);
                if (connect != null) {
                    if (hit != null) connect.accept(hit);
                    return;
                }
                select.accept(hit == null ? hitRelation(point) : hit);
                if (hit == null) {
                    // 空白处按下：启动视口平移（拖拽移动整个画布，而非移动节点）。
                    // Blank press starts viewport panning (drag moves the whole canvas, not a node).
                    JScrollPane pane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class,
                            BmfCanvasGraph.this);
                    if (pane != null && pane.getViewport() != null) {
                        // 用屏幕绝对坐标记录起点：视口滚动后组件坐标会改变，用组件坐标算位移会被抵消导致抖动。
                        // Use screen coordinates: component coords shift as the viewport scrolls, causing jitter.
                        panStart = event.getLocationOnScreen();
                        panViewportStart = pane.getViewport().getViewPosition();
                        // 离屏缓冲滚动：自定义绘制画布用 BLIT 会在拖拽时出现闪烁/撕裂。
                        // Backing-store scrolling avoids blit flicker on this custom-painted canvas.
                        pane.getViewport().setScrollMode(JViewport.BACKINGSTORE_SCROLL_MODE);
                        setCursor(PAN_CURSOR);
                    }
                    return;
                }
                Rectangle bounds = positions().get(hit);
                Point mouse = toModel(event.getPoint());
                press = new Point(mouse.x - bounds.x, mouse.y - bounds.y);
                dragging = hit;
            }

            @Override
            public void mouseDragged(MouseEvent event) {
                if (panStart != null) {
                    // 鼠标右移/下移时视口反向滚动，内容跟着鼠标走。
                    // Viewport scrolls opposite the pointer so the canvas follows the mouse.
                    JScrollPane pane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class,
                            BmfCanvasGraph.this);
                    if (pane != null && pane.getViewport() != null) {
                        Point screen = event.getLocationOnScreen();
                        int dx = screen.x - panStart.x;
                        int dy = screen.y - panStart.y;
                        int x = Math.max(0, panViewportStart.x - dx);
                        int y = Math.max(0, panViewportStart.y - dy);
                        pane.getViewport().setViewPosition(new Point(x, y));
                    }
                    return;
                }
                if (dragging == null) return;
                Point mouse = toModel(event.getPoint());
                Point raw = new Point(Math.max(0, mouse.x - press.x), Math.max(0, mouse.y - press.y));
                dragAt = snapWithGuides(dragging, raw);
                repaint();
            }

            @Override
            public void mouseMoved(MouseEvent event) {
                // 连接工具优先保持十字光标；平移过程中不改光标；空白处显示可移动光标。
                // Keep crosshair for connection tool; don't change cursor mid-pan; show move cursor on blank space.
                if (connect != null || panStart != null) return;
                setCursor(hit(toModel(event.getPoint())) == null ? PAN_CURSOR
                        : Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (showContextMenu(event)) return;
                if (panStart != null) {
                    panStart = null;
                    panViewportStart = null;
                    setCursor(connect == null ? Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR)
                            : Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
                    return;
                }
                if (dragging != null && dragAt != null) {
                    BmfCanvasDocument.move(dragging, dragAt);
                    changed.run();
                }
                dragging = null;
                dragAt = null;
                snapGuides = java.util.Collections.emptyList();
                revalidate();
                repaint();
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        // Ctrl + 滚轮以 1% 为步进缩放，未按住 Ctrl 时保留滚动条的默认滚动行为。
        // Ctrl + wheel zooms in 1% steps; without Ctrl the scroll pane keeps its default scrolling.
        addMouseWheelListener(event -> {
            if (!event.isControlDown()) return;
            int current = (int) Math.round(scale * 100);
            setZoom(Math.max(10, Math.min(500, current - event.getWheelRotation())));
        });
    }

    void setZoomListener(IntConsumer listener) {
        zoomListener = listener;
    }

    void setContextMenu(Function<Element, JPopupMenu> contextMenu) {
        this.contextMenu = contextMenu;
    }

    private boolean showContextMenu(MouseEvent event) {
        if (!event.isPopupTrigger() || contextMenu == null) return false;
        // 使用右键所在节点，避免误操作此前选中的对象。 Target the clicked node rather than the prior selection.
        Point point = toModel(event.getPoint());
        Element node = hit(point);
        JPopupMenu menu = contextMenu.apply(node == null ? hitRelation(point) : node);
        if (menu != null) menu.show(this, event.getX(), event.getY());
        return true;
    }

    void setConnectionTool(Consumer<Element> handler, Element start) {
        connect = handler;
        connectionStart = start;
        setCursor(Cursor.getPredefinedCursor(handler == null ? Cursor.DEFAULT_CURSOR : Cursor.CROSSHAIR_CURSOR));
        repaint();
    }

    void select(Element node, boolean reveal) {
        active = node;
        if (node != null && reveal) {
            Rectangle box = positions().get(node);
            if (box != null) {
                scrollRectToVisible(new Rectangle(pixel(box.x - 10, true), pixel(box.y - 10, true),
                        pixel(box.width + 20, false), pixel(box.height + 20, false)));
            }
        }
        repaint();
    }

    void setSearchMatches(Set<Element> matches) {
        searchMatches = matches == null ? java.util.Collections.emptySet() : matches;
        repaint();
    }

    // 返回节点中心在视口中的位置，供搜索栏显示命中序号。
    // Return node bounds for search result tracking.
    Rectangle boundsOf(Element node) {
        return positions().get(node);
    }

    void setZoom(int percentage) {
        scale = percentage / 100.0;
        revalidate();
        repaint();
        if (zoomListener != null) zoomListener.accept(percentage);
    }

    int zoomPercentage() {
        return (int) Math.round(scale * 100);
    }

    Point nextNodePosition() {
        int right = 0;
        for (Rectangle position : positions().values()) right = Math.max(right, position.x + position.width);
        return new Point(right == 0 ? 12 : right + 36, 40);
    }

    @Override
    public Dimension getPreferredSize() {
        int width = 680;
        int height = 280;
        for (Rectangle position : positions().values()) {
            width = Math.max(width, position.x + position.width);
            height = Math.max(height, position.y + position.height);
        }
        return new Dimension(pixel(width + MARGIN, true), pixel(height + MARGIN, true));
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        Point point = toModel(event.getPoint());
        Element node = hit(point);
        if (node != null) return tooltip.apply(node);
        Element relation = hitRelation(point);
        if (relation != null) {
            for (BmfCanvasRelations.Tool tool : BmfCanvasRelations.Tool.values()) {
                if (tool.tag.equalsIgnoreCase(relation.getName())) return tool.label + " · "
                        + attr(relation, "sourceConstraint") + " → " + attr(relation, "targetConstraint");
            }
        }
        return null;
    }

    private Element hitRelation(Point point) {
        Map<Element, Rectangle> boxes = positions();
        Map<String, Rectangle> byId = new LinkedHashMap<>();
        boxes.forEach((element, box) -> byId.put(attr(element, "id"), box));
        double nearest = 6 / scale;
        Element result = null;
        for (Element link : model.relations()) {
            Rectangle a = byId.get(attr(link, "source"));
            Rectangle b = byId.get(attr(link, "target"));
            if (a == null || b == null) continue;
            double distance = a == b ? Math.abs(Math.hypot((point.x - (a.getMaxX() + 10)) / 16.0,
                    (point.y - a.getCenterY()) / 15.0) - 1) * 15
                    : relationDistance(link, edge(a, b), edge(b, a), point);
            if (distance < nearest) {
                nearest = distance;
                result = link;
            }
        }
        return result;
    }

    @Override
    protected void paintComponent(Graphics context) {
        Graphics2D canvas = (Graphics2D) context.create();
        try {
            canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            canvas.setColor(JBColor.background());
            canvas.fillRect(0, 0, getWidth(), getHeight());
            canvas.translate(MARGIN, MARGIN);
            canvas.scale(scale, scale);
            canvas.setColor(new JBColor(new Color(219, 226, 234), new Color(64, 70, 78)));
            Rectangle visible = canvas.getClipBounds();
            if (visible != null) {
                for (int x = Math.max(0, visible.x / 20 * 20); x <= visible.x + visible.width; x += 20) {
                    for (int y = Math.max(0, visible.y / 20 * 20); y <= visible.y + visible.height; y += 20) {
                        canvas.fillOval(x, y, 2, 2);
                    }
                }
            }
            Map<Element, Rectangle> boxes = positions();
            Map<String, Element> nodes = new LinkedHashMap<>();
            boxes.keySet().forEach(node -> nodes.put(attr(node, "id"), node));
            // 先画 BMF 关系，再画节点，连线端点落在节点边缘。
            // Draw persisted BMF relations first so their endpoints meet, but never cover, node cards.
            for (Element relation : model.relations()) {
                Element from = nodes.get(attr(relation, "source"));
                Element to = nodes.get(attr(relation, "target"));
                if (from != null && to != null) {
                    if (from == to) drawSelfAssociation(canvas, boxes.get(from), from == active || relation == active);
                    else
                        drawRelation(canvas, relation, boxes.get(from), boxes.get(to),
                                from == active || to == active || relation == active);
                }
            }
            boxes.forEach((node, box) -> drawNode(canvas, node, box));
            // 对齐参考线画在节点之上，虚线在任意缩放下保持约 4px 屏幕宽度。
            // Draw alignment guides above nodes; dashes stay about 4 screen px at any zoom.
            if (!snapGuides.isEmpty()) {
                canvas.setColor(new JBColor(new Color(255, 60, 150), new Color(255, 125, 180)));
                float width = (float) (1.2 / scale);
                canvas.setStroke(new BasicStroke(width, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1,
                        new float[]{4f / (float) scale, 3f / (float) scale}, 0));
                for (java.awt.geom.Line2D guide : snapGuides) canvas.draw(guide);
            }
        } finally {
            canvas.dispose();
        }
    }

    private void drawSelfAssociation(Graphics2D canvas, Rectangle box, boolean highlighted) {
        // 同一节点的两端用回环表示，已有的自关联在图上仍可辨认。
        // Draw a loop for both ends of the same node so existing self-associations stay visible.
        double x = box.getMaxX() - 6;
        double y = box.getCenterY() - 15;
        canvas.setColor(highlighted ? ENTITY : REFERENCE);
        canvas.setStroke(new BasicStroke(highlighted ? 2.2f : 1.3f));
        canvas.draw(new Arc2D.Double(x, y, 32, 30, -105, 210, Arc2D.OPEN));
    }

    private void drawRelation(Graphics2D canvas, Element relation, Rectangle source, Rectangle target,
                              boolean highlighted) {
        Point start = edge(source, target);
        Point end = edge(target, source);
        String tag = relation.getName().toLowerCase(java.util.Locale.ROOT);
        boolean interfaceLink = tag.contains("itf") || tag.equals("dependconnection") || tag.equals("noteconnection");
        canvas.setColor(highlighted ? ENTITY : new JBColor(new Color(143, 155, 178), new Color(123, 140, 159)));
        canvas.setStroke(interfaceLink
                ? new BasicStroke(highlighted ? 2.2f : 1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1,
                new float[]{5, 4}, 0)
                : new BasicStroke(highlighted ? 2.2f : 1.3f));
        List<Point> points = route(relation, start, end);
        for (int i = 1; i < points.size(); i++) {
            Point previous = points.get(i - 1);
            Point next = points.get(i);
            canvas.drawLine(previous.x, previous.y, next.x, next.y);
        }
        Point last = points.get(points.size() - 2);
        double angle = Math.atan2(end.y - last.y, end.x - last.x);
        for (double delta : new double[]{-0.47, 0.47}) {
            canvas.drawLine(end.x, end.y, (int) (end.x - 10 * Math.cos(angle + delta)),
                    (int) (end.y - 10 * Math.sin(angle + delta)));
        }
        canvas.setFont(getFont().deriveFont(Font.PLAIN, 11f));
        String sourceMultiplicity = attr(relation, "sourceConstraint");
        if (!sourceMultiplicity.isBlank()) {
            canvas.drawString(sourceMultiplicity, (2 * start.x + end.x) / 3, (2 * start.y + end.y) / 3 + 12);
        }
        String multiplicity = attr(relation, "targetConstraint");
        if (!multiplicity.isBlank()) {
            canvas.drawString(multiplicity, (start.x + 2 * end.x) / 3, (start.y + 2 * end.y) / 3 - 4);
        }
    }

    private double relationDistance(Element link, Point start, Point end, Point hit) {
        List<Point> points = route(link, start, end);
        double distance = Double.POSITIVE_INFINITY;
        for (int i = 1; i < points.size(); i++) {
            Point previous = points.get(i - 1);
            Point next = points.get(i);
            distance = Math.min(distance, Line2D.ptSegDist(previous.x, previous.y, next.x, next.y, hit.x, hit.y));
        }
        return distance;
    }

    private List<Point> route(Element link, Point start, Point end) {
        String router = attr(model.root, "conRouterType");
        if ("曼哈顿直角".equals(router)) {
            int middle = (start.x + end.x) / 2;
            return List.of(start, new Point(middle, start.y), new Point(middle, end.y), end);
        }
        Element bendPoints = "手动".equals(router) ? link.element("points") : null;
        if (bendPoints == null || bendPoints.elements().isEmpty()) return List.of(start, end);
        List<Point> points = new ArrayList<>();
        points.add(start);
        for (Element point : bendPoints.elements()) {
            int x = integer(point, "x", -1);
            int y = integer(point, "y", -1);
            if (x >= 0 && y >= 0) points.add(new Point(x, y));
        }
        points.add(end);
        return points;
    }

    private void drawNode(Graphics2D canvas, Element node, Rectangle box) {
        Color accent = BmfCanvasDocument.isEntity(node) ? ENTITY : BmfCanvasDocument.isEnum(node) ? ENUM : REFERENCE;
        canvas.setColor(new JBColor(new Color(253, 254, 255), new Color(47, 50, 56)));
        canvas.fillRoundRect(box.x, box.y, box.width, box.height, 12, 12);
        canvas.setColor(accent);
        canvas.setStroke(new BasicStroke(node == active || node == connectionStart ? 2.8f : 1.1f));
        canvas.drawRoundRect(box.x, box.y, box.width, box.height, 12, 12);
        if (!searchMatches.isEmpty() && searchMatches.contains(node)) {
            // 搜索命中：外扩 4px 的醒目高亮框，与选中态可同时显示。
            // Search hit: a bright outer frame that can coexist with the selection state.
            Color highlight = new JBColor(new Color(255, 145, 0), new Color(255, 190, 90));
            canvas.setColor(highlight);
            canvas.setStroke(new BasicStroke(3f));
            canvas.drawRoundRect(box.x - 4, box.y - 4, box.width + 8, box.height + 8, 14, 14);
        }
        canvas.setFont(getFont().deriveFont(Font.BOLD, 11f));
        String kind = BmfCanvasDocument.isEntity(node) ? "实体" : BmfCanvasDocument.isEnum(node) ? "枚举"
                : BmfCanvasDocument.isReference(node) ? "外部引用"
                : BmfCanvasDocument.isNote(node) ? "注释" : BmfCanvasDocument.isInterface(node) ? "业务接口" : node.getName();
        drawText(canvas, kind, box.x + 10, box.y + 16, box.width - 20);
        canvas.setFont(getFont().deriveFont(Font.BOLD, 13f));
        canvas.setColor(JBColor.foreground());
        drawText(canvas, BmfCanvasDocument.label(node), box.x + 10, box.y + 36, box.width - 20);
        if (box.height >= 62) {
            canvas.setFont(getFont().deriveFont(Font.PLAIN, 11f));
            String detail = BmfCanvasDocument.isEntity(node) ? attr(node, "tableName")
                    : BmfCanvasDocument.isEnum(node) ? model.items(node).size() + " 个枚举值" : attr(node, "name");
            drawText(canvas, detail, box.x + 10, box.y + 55, box.width - 20);
        }
    }

    private static void drawText(Graphics2D canvas, String text, int x, int y, int width) {
        FontMetrics metrics = canvas.getFontMetrics();
        if (metrics.stringWidth(text) > width) {
            int end = text.length();
            while (end > 0 && metrics.stringWidth(text.substring(0, end) + "…") > width) end--;
            text = text.substring(0, end) + "…";
        }
        canvas.drawString(text, x, y);
    }

    private static Point edge(Rectangle from, Rectangle towards) {
        double x = from.getCenterX();
        double y = from.getCenterY();
        double dx = towards.getCenterX() - x;
        double dy = towards.getCenterY() - y;
        double bound = Math.max(Math.abs(dx) / (from.width / 2.0), Math.abs(dy) / (from.height / 2.0));
        return new Point((int) (x + (bound == 0 ? 0 : dx / bound)), (int) (y + (bound == 0 ? 0 : dy / bound)));
    }

    private Map<Element, Rectangle> positions() {
        Map<Element, Rectangle> result = new LinkedHashMap<>();
        int index = 0;
        for (Element node : model.nodes()) {
            Point point = node == dragging && dragAt != null ? dragAt : new Point(
                    integer(node, "x", 20 + index % 4 * 178), integer(node, "y", 20 + index / 4 * 106));
            int width = Math.max(80, integer(node, "width", 156));
            int height = Math.max(50, Math.min(82, integer(node, "height", 78)));
            result.put(node, new Rectangle(point.x, point.y, width, height));
            index++;
        }
        return result;
    }

    // 拖动时把节点的左/中/右边、上/中/下边与其他节点对齐，命中则吸附并记录参考线。
    // Snap the dragged node's left/center/right and top/middle/bottom edges to other nodes.
    private Point snapWithGuides(Element dragged, Point raw) {
        snapGuides = new ArrayList<>();
        int width = nodeWidth(dragged);
        int height = nodeHeight(dragged);
        int threshold = Math.max(1, (int) Math.round(SNAP_SCREEN_DISTANCE / scale));
        List<Rectangle> others = new ArrayList<>();
        int index = 0;
        for (Element node : model.nodes()) {
            if (node != dragged) {
                Point p = new Point(integer(node, "x", 20 + index % 4 * 178),
                        integer(node, "y", 20 + index / 4 * 106));
                others.add(new Rectangle(p.x, p.y, nodeWidth(node), nodeHeight(node)));
            }
            index++;
        }
        int bestX = threshold + 1;
        int bestY = threshold + 1;
        int deltaX = 0;
        int deltaY = 0;
        for (Rectangle other : others) {
            int[] targetsX = {other.x, other.x + other.width / 2, other.x + other.width};
            int[] targetsY = {other.y, other.y + other.height / 2, other.y + other.height};
            for (int edge : new int[]{raw.x, raw.x + width / 2, raw.x + width}) {
                for (int target : targetsX) {
                    int distance = Math.abs(target - edge);
                    if (distance < bestX) {
                        bestX = distance;
                        deltaX = target - edge;
                    }
                }
            }
            for (int edge : new int[]{raw.y, raw.y + height / 2, raw.y + height}) {
                for (int target : targetsY) {
                    int distance = Math.abs(target - edge);
                    if (distance < bestY) {
                        bestY = distance;
                        deltaY = target - edge;
                    }
                }
            }
        }
        int x = Math.max(0, raw.x + (bestX <= threshold ? deltaX : 0));
        int y = Math.max(0, raw.y + (bestY <= threshold ? deltaY : 0));
        int[] snappedX = {x, x + width / 2, x + width};
        int[] snappedY = {y, y + height / 2, y + height};
        Rectangle moving = new Rectangle(x, y, width, height);
        Set<String> drawn = new java.util.LinkedHashSet<>();
        for (Rectangle other : others) {
            for (int target : new int[]{other.x, other.x + other.width / 2, other.x + other.width}) {
                if (matches(snappedX, target) && drawn.add("x:" + target)) {
                    snapGuides.add(new java.awt.geom.Line2D.Double(target, Math.min(moving.y, other.y) - 12,
                            target, Math.max(moving.getMaxY(), other.getMaxY()) + 12));
                }
            }
            for (int target : new int[]{other.y, other.y + other.height / 2, other.y + other.height}) {
                if (matches(snappedY, target) && drawn.add("y:" + target)) {
                    snapGuides.add(new java.awt.geom.Line2D.Double(Math.min(moving.x, other.x) - 12, target,
                            Math.max(moving.getMaxX(), other.getMaxX()) + 12, target));
                }
            }
        }
        return new Point(x, y);
    }

    private static boolean matches(int[] edges, int target) {
        for (int edge : edges) if (edge == target) return true;
        return false;
    }

    private static int nodeWidth(Element node) {
        return Math.max(80, integer(node, "width", 156));
    }

    private static int nodeHeight(Element node) {
        return Math.max(50, Math.min(82, integer(node, "height", 78)));
    }

    private Element hit(Point point) {
        List<Map.Entry<Element, Rectangle>> boxes = new ArrayList<>(positions().entrySet());
        for (int index = boxes.size() - 1; index >= 0; index--) {
            if (boxes.get(index).getValue().contains(point)) return boxes.get(index).getKey();
        }
        return null;
    }

    private Point toModel(Point point) {
        return new Point((int) ((point.x - MARGIN) / scale), (int) ((point.y - MARGIN) / scale));
    }

    private int pixel(int value, boolean offset) {
        return (int) (value * scale) + (offset ? MARGIN : 0);
    }

    @Override
    public Font getFont() {
        Font font = super.getFont();
        return font != null ? font : UIManager.getFont("Label.font");
    }
}
