package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.ImportTableFieldsDialog;
import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.NcSearchQuery;
import com.air.nc5dev.util.PinyinSearchUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.meta.BmfAttributePath;
import com.air.nc5dev.util.meta.BmfReferenceLookup;
import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.vo.meta.PropertyDTO;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.air.nc5dev.ui.compoment.TableColumnWidths;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.dom4j.Element;
import org.jetbrains.annotations.NotNull;

import java.beans.PropertyChangeListener;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.AbstractCellEditor;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.JMenuItem;
import javax.swing.JMenu;
import javax.swing.JTable;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.plaf.basic.BasicListUI;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicSeparatorUI;
import javax.swing.plaf.basic.BasicPopupMenuSeparatorUI;
import javax.swing.plaf.basic.BasicComboBoxUI;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.InputEvent;
import javax.swing.KeyStroke;
import javax.swing.AbstractAction;
import javax.swing.Action;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.Comparator;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isEntity;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isEnum;

/**
 * 编辑器画板直接操作独立文档模型，节点、属性和表格联动。
 * The canvas edits its own document model and keeps the graph, inspector, and table in sync.
 */
final class BmfCanvasPanel extends JPanel {
    private static final String[] FIELD_KEYS = BmfFieldEditing.KEYS;
    private static final String[] FIELD_HEADERS = BmfFieldEditing.LABELS;
    private static final String[] ENUM_KEYS = {"enumValue", "enumDisplay", "description", "hidden"};
    private static final String[] ENUM_HEADERS = {"枚举值", "显示名", "编码 / 描述", "隐藏"};

    /**
     * 非模态表单弹框：用 OK 回调替代 showAndGet() 的同步返回值。
     * 仅在用户确认（exitCode 为 OK）时执行回调，行为与原来的 showAndGet()==true 分支等价。
     * Non-modal form dialog: an OK callback replaces the synchronous showAndGet() result.
     */
    private abstract static class OkDialog extends DialogWrapper {
        private Runnable okAction = () -> { };
        /** 返回 boolean 的确认回调：返回 false（新增失败）时不关闭弹框，保留用户输入。 */
        private java.util.function.BooleanSupplier okConfirm;

        OkDialog(@NotNull Project project) {
            super(project);
            setModal(false);
        }

        final void onOk(Runnable action) {
            if (action != null) {
                okAction = action;
                okConfirm = null;
            }
        }

        /** 批量新增等场景：回调返回 true 才关闭弹框，返回 false 时弹框保持打开。 */
        final void onOkConfirm(java.util.function.BooleanSupplier action) {
            if (action != null) {
                okConfirm = action;
                okAction = null;
            }
        }

        @Override
        protected void doOKAction() {
            if (okConfirm != null) {
                boolean success;
                try {
                    success = okConfirm.getAsBoolean();
                } catch (RuntimeException e) {
                    success = false;
                }
                // 失败时不调用 super.doOKAction()，弹框保持打开，用户可修改后重试。
                // On failure, skip super.doOKAction() so the dialog stays open for retry.
                if (success) super.doOKAction();
                return;
            }
            super.doOKAction();
            if (getExitCode() == OK_EXIT_CODE) okAction.run();
        }
    }

    /** 非模态提示框：显示消息 + 「确定」，不阻断流程。替代模态 Messages.showWarningDialog/showErrorDialog。 */
    private void showNotice(String message, String title) {
        DialogWrapper dialog = new DialogWrapper(project) {
            {
                setModal(false);
                setTitle(title);
                setOKButtonText("确定");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
                JBTextArea area = new JBTextArea(message == null ? "" : message);
                area.setEditable(false);
                area.setLineWrap(true);
                area.setWrapStyleWord(true);
                panel.add(new JBScrollPane(area), BorderLayout.CENTER);
                panel.setPreferredSize(JBUI.size(560, 300));
                return panel;
            }

            @Override
            protected Action[] createActions() {
                return new Action[]{getOKAction()};
            }
        };
        dialog.show();
    }

    /** 非模态输入框：确认后把文本交给 onText，取消则不调用。替代模态 Messages.showInputDialog。 */
    private void showInput(String title, String label, String initial, Consumer<String> onText) {
        JBTextField field = new JBTextField(initial == null ? "" : initial);
        OkDialog dialog = new OkDialog(project) {
            {
                setTitle(title);
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                DialogForm form = new DialogForm();
                form.addField(label, field);
                form.setPreferredSize(JBUI.size(760, 520));
                return form;
            }
        };
        dialog.onOk(() -> onText.accept(field.getText()));
        dialog.show();
    }

    private final Project project;
    private final VirtualFile file;
    private final BmfCanvasDocument document;
    private final Runnable changed;
    private final BooleanSupplier activeEditor;
    private final BooleanSupplier unsaved;
    private final BmfCanvasGraph graph;
    private final DefaultListModel<Element> outlineModel = new DefaultListModel<>();
    private final JList<Element> outline = new JList<>(outlineModel);
    private final RowModel rowModel = new RowModel();
    /** 属性/枚举行拖拽排序状态：按住左键拖动已选行，松开后按落点重排。 */
    private final List<Element> dragItems = new ArrayList<>();
    private int dragPressRow = -1;
    private int dragInsertRow = -1;
    private int dragStartX;
    private int dragStartY;
    private boolean dragging = false;
    private int dragPhase = 0;
    private javax.swing.Timer dragAnimTimer;
    private MouseEvent deferredRowPress;
    private final SearchTextField filter = new SearchTextField(false);
    private final JBLabel detailTitle = new JBLabel("选择一个节点");
    private final JBLabel status = new JBLabel();
    private final JButton readTable = button("根据数据库表拉取字段…", this::importFields);
    private final JButton compareDatabase = button("对比数据库更新…", this::compareDatabase);
    private final JPanel properties = new JPanel(new BorderLayout());
    private final JPanel rowActions = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0));
    private final JTabbedPane detailTabs = new JTabbedPane() {
        @Override
        public void updateUI() {
            // IDEA 启动阶段可能没有 TabbedPaneUI，局部补上布局以显示属性页。
            // Install a local layout when IDEA has not provided TabbedPaneUI during startup.
            if (UIManager.get("TabbedPaneUI") == null) setUI(new BasicTabbedPaneUI());
            else super.updateUI();
        }
    };
    private final BmfCanvasDetails detailViews;
    private final JComponent referencesTab;
    private final JComponent objectsTab;
    private boolean detailMaximized;
    private boolean canvasMaximized;
    private JPanel workspace;
    private JPanel navigation;
    private JPanel tools;
    private JButton maximizeDetails;
    private JButton zoomButton;
    private JPanel navRail;
    private boolean navCollapsed;
    private JComponent canvasArea;
    private JPanel grid;
    private JPanel wideDetails;
    private JBSplitter vertical;
    private JBSplitter layout;
    private NcSearchQuery fieldQuery = new NcSearchQuery("");
    private List<? extends RowSorter.SortKey> previousFieldSort = List.of();
    private final JBTable table = new AutoFitJBTable(rowModel) {
        @Override protected void processMouseEvent(MouseEvent event) {
            if (event.getID() == MouseEvent.MOUSE_PRESSED && SwingUtilities.isLeftMouseButton(event)
                    && hasRowActions() && file.isWritable() && getSelectedRowCount() > 1
                    && !event.isControlDown() && !event.isShiftDown() && !event.isMetaDown()) {
                int row = rowAtPoint(event.getPoint());
                if (row >= 0 && isRowSelected(row)) {
                    // 先保留多选，超过拖拽阈值就整组移动；普通点击再交还 JTable。
                    // Preserve the selection until the drag threshold is reached, or replay a regular click.
                    deferredRowPress = event;
                    armRowDrag(event, row);
                    return;
                }
            }
            if (event.getID() == MouseEvent.MOUSE_RELEASED && deferredRowPress != null) {
                MouseEvent press = deferredRowPress;
                deferredRowPress = null;
                if (dragging) {
                    try { finishRowDrag(); } finally { resetRowDrag(); }
                    return;
                }
                super.processMouseEvent(press);
            }
            super.processMouseEvent(event);
        }

        @Override protected void processMouseMotionEvent(MouseEvent event) {
            if (event.getID() == MouseEvent.MOUSE_DRAGGED && deferredRowPress != null) {
                updateRowDrag(event);
                return;
            }
            super.processMouseMotionEvent(event);
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            super.paintComponent(g);
            // 拖拽排序时绘制插入位置提示线（带呼吸动画）。
            // Draw an animated insertion guide while dragging to reorder rows.
            if (dragging && dragInsertRow >= 0) {
                int y;
                if (dragInsertRow < getRowCount()) {
                    y = Math.max(0, getCellRect(dragInsertRow, 0, false).y - 1);
                } else if (getRowCount() > 0) {
                    java.awt.Rectangle last = getCellRect(getRowCount() - 1, 0, false);
                    y = last.y + last.height;
                } else {
                    y = 0;
                }
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                try {
                    g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                            java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    double alpha = 0.55 + 0.35 * Math.abs(Math.sin(dragPhase * Math.PI / 12));
                    g2.setColor(new java.awt.Color(0x2D, 0x7F, 0xF9, (int) (alpha * 255)));
                    g2.setStroke(new java.awt.BasicStroke(JBUI.scale(3)));
                    g2.drawLine(0, y, getWidth(), y);
                    int s = JBUI.scale(5);
                    g2.fillPolygon(new int[]{0, s, s}, new int[]{y - s, y, y + s}, 3);
                    g2.fillPolygon(new int[]{getWidth(), getWidth() - s, getWidth() - s},
                            new int[]{y - s, y, y + s}, 3);
                } finally {
                    g2.dispose();
                }
            }
        }

        @Override
        public JPopupMenu getComponentPopupMenu() {
            return hasRowActions() ? createRowMenu() : null;
        }

        @Override
        public String getToolTipText(java.awt.event.MouseEvent event) {
            int row = rowAtPoint(event.getPoint());
            int column = columnAtPoint(event.getPoint());
            if (row < 0 || column < 0) return null;
            if (isFieldSelection() && convertColumnIndexToModel(column) == fieldColumn("dataType")) {
                Element item = rowModel.items.get(convertRowIndexToModel(row));
                return referenceTooltip(attr(item, "dataType"));
            }
            if (isFieldSelection() && convertColumnIndexToModel(column) == 0) {
                Element item = rowModel.items.get(convertRowIndexToModel(row));
                return isPrimaryField(item) ? "主键" : "属性";
            }
            Object value = getValueAt(row, column);
            return value == null ? null : value.toString();
        }
    };
    private Element selection;
    /** 与独立 XML视图共享的会话：双向定位跳转通道。 */
    private final BmfEditorSession session;
    /** 抑制回环：响应 XML视图定位而 select 时，不再把选中广播回去。 */
    private final AtomicBoolean applyingRemoteSelection = new AtomicBoolean(false);
    /** XML视图光标定位到某节点 → 画板反向选中。 */
    private final PropertyChangeListener xmlSelectionListener = e -> applyXmlSelection();
    private BmfReferenceLookup.Result referenceMatches;
    private int referenceJumpRequest;
    private int referenceRequest;
    private Set<String> referenceIds = Set.of();
    private boolean syncingOutline;
    private BmfCanvasRelations.Tool relationTool;
    private Element relationSource;
    // 跨 BMF 文件共享的实体/枚举剪贴板（进程内内存，切换编辑器仍可粘贴）。
    // In-memory node clipboard shared across BMF editors in the same process.
    private static List<Element> nodeClipboard = List.of();
    private static String nodeClipboardLabel = "";
    private boolean loadingRefInfo;
    // 撤销/重做：保存文档 XML 快照字符串。markChanged 前先记录当前状态入撤销栈。
    // Undo/redo: document XML snapshots. markChanged pushes the pre-change state first.
    private final java.util.Deque<String> undoStack = new java.util.ArrayDeque<>();
    private final java.util.Deque<String> redoStack = new java.util.ArrayDeque<>();
    private static final int MAX_HISTORY = 100;
    private String lastSnapshot = ""; // 最近一次已入栈的稳定状态，用于 diff 判断是否需要记录新历史
    // 搜索定位节点
    private final SearchTextField nodeSearch = new SearchTextField(false);
    private final java.util.List<Element> searchHits = new ArrayList<>();
    private int searchIndex = -1;
    private JPanel searchBar;
    private JBLabel searchCounter;

    BmfCanvasPanel(Project project, VirtualFile file, BmfCanvasDocument document, Runnable changed,
                   BooleanSupplier activeEditor, BooleanSupplier unsaved) {
        super(new BorderLayout(0, JBUI.scale(8)));
        this.project = project;
        this.file = file;
        this.document = document;
        this.changed = changed;
        this.activeEditor = activeEditor;
        this.unsaved = unsaved;
        this.session = BmfEditorSession.get(file);
        this.session.addSelectionListener(xmlSelectionListener);
        graph = new BmfCanvasGraph(document, node -> select(node, false), this::markChanged, this::nodeTooltip);
        detailViews = new BmfCanvasDetails(document, () -> {
            markChanged();
            Element selected = selection;
            SwingUtilities.invokeLater(() -> {
                if (activeEditor.getAsBoolean() && isFieldSelection() && selection == selected) {
                    detailViewsForSelection();
                }
            });
        });
        referencesTab = detailViews.references();
        objectsTab = detailViews.objects();

        tools = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        tools.add(button("新增实体…", () -> newNode(false)));
        tools.add(button("新增枚举…", () -> newNode(true)));
        tools.add(readTable);
        tools.add(compareDatabase);
        tools.add(button("重新加载元数据信息", this::confirmReloadMetadata));
        // 缩放使用轻量菜单，避免创建依赖 ScrollBarUI 的 Swing 下拉列表。
        // Use a lightweight zoom menu to avoid creating a Swing combo popup that needs ScrollBarUI.
        zoomButton = new JButton("100% ▾");
        zoomButton.setToolTipText("缩放画板，也可按住 Ctrl 用鼠标滚轮以 1% 步进调整");
        zoomButton.addActionListener(event -> choiceMenu(List.of(50, 65, 80, 100, 125, 150, 200),
                percent -> percent + "%", graph::setZoom).show(zoomButton, 0, zoomButton.getHeight()));
        graph.setZoomListener(percent -> zoomButton.setText(percent + "% ▾"));
        tools.add(new JBLabel("缩放"));
        tools.add(zoomButton);
        tools.add(new JBLabel("Ctrl+S 保存"));
        add(tools, BorderLayout.NORTH);

        // IDEA 启动阶段主题尚未提供 ListUI 时，目录仍能显示已有模型。
        // Keep the outline usable if the IDE theme has not installed its ListUI during startup.
        ensureOutlineUi(outline);
        outline.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        outline.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean selected, boolean focused) {
                Element node = (Element) value;
                return super.getListCellRendererComponent(list, kind(node) + "  " + BmfCanvasDocument.label(node),
                        index, selected, focused);
            }
        });
        outline.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && !syncingOutline) select(outline.getSelectedValue(), true);
        });
        outline.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                showNodeMenu(event);
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                showNodeMenu(event);
            }

            private void showNodeMenu(MouseEvent event) {
                if (!event.isPopupTrigger()) return;
                int index = outline.locationToIndex(event.getPoint());
                Rectangle bounds = index < 0 ? null : outline.getCellBounds(index, index);
                if (bounds == null || !bounds.contains(event.getPoint())) return;
                JPopupMenu menu = canvasMenu(outlineModel.get(index));
                if (menu != null) menu.show(outline, event.getX(), event.getY());
            }
        });
        navigation = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        JPanel navHeader = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        navHeader.add(new JBLabel("模型对象"), BorderLayout.CENTER);
        JButton collapseNav = new JButton("收起列表");
        collapseNav.setToolTipText("收起左侧模型列表");
        collapseNav.addActionListener(event -> setNavigationCollapsed(true));
        navHeader.add(collapseNav, BorderLayout.EAST);
        navigation.add(navHeader, BorderLayout.NORTH);
        navigation.add(new JBScrollPane(outline), BorderLayout.CENTER);

        filter.getTextEditor().getEmptyText().setText("筛选字段：支持中文 / 全拼 / 拼音首字母（如 xsd）");
        filter.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent event) {
                applyFilter();
            }
        });
        JPanel gridTools = new JPanel(new BorderLayout(JBUI.scale(8), JBUI.scale(4)));
        gridTools.add(rowActions, BorderLayout.WEST);
        gridTools.add(filter, BorderLayout.CENTER);
        grid = new JPanel(new BorderLayout(0, JBUI.scale(5)));
        JPanel detailHeader = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        detailHeader.add(detailTitle, BorderLayout.CENTER);
        maximizeDetails = new JButton("最大化");
        maximizeDetails.setToolTipText("最大化属性区");
        detailHeader.add(maximizeDetails, BorderLayout.EAST);
        grid.add(detailHeader, BorderLayout.NORTH);
        JPanel fields = new JPanel(new BorderLayout(0, JBUI.scale(5)));
        fields.add(gridTools, BorderLayout.NORTH);
        fields.add(new JBScrollPane(table), BorderLayout.CENTER);
        fieldTab = fields;
        grid.add(detailTabs, BorderLayout.CENTER);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setFillsViewportHeight(true);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && hasRowActions() && file.isWritable()
                        && !event.isControlDown() && !event.isShiftDown() && !event.isMetaDown()) {
                    int row = table.rowAtPoint(event.getPoint());
                    // 在已选中的行上按住左键，准备批量拖拽排序；未选中行交给默认选择逻辑。
                    // Arm batch drag-reorder when pressing on an already selected row.
                    if (row >= 0 && table.isRowSelected(row)) {
                        armRowDrag(event, row);
                    }
                    return;
                }
                if (!SwingUtilities.isRightMouseButton(event) && !event.isPopupTrigger()) return;
                int row = table.rowAtPoint(event.getPoint());
                if (row >= 0 && !table.isRowSelected(row) && commitCell()) {
                    table.setRowSelectionInterval(row, row);
                }
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                try { if (dragging) finishRowDrag(); } finally { resetRowDrag(); }
            }
        });
        table.addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseDragged(MouseEvent event) {
                updateRowDrag(event);
            }
        });
        table.getEmptyText().setText("当前节点暂无字段或枚举值");

        vertical = new JBSplitter(true, 0.54f);
        canvasArea = graphWithTools();
        vertical.setFirstComponent(canvasArea);
        vertical.setSecondComponent(grid);
        JBSplitter details = new JBSplitter(false, 0.80f);
        details.setFirstComponent(vertical);
        wideDetails = withCollapsibleProperties(details);
        layout = new JBSplitter(false, 0.17f);
        layout.setFirstComponent(navigation);
        layout.setSecondComponent(wideDetails);
        workspace = new JPanel(new BorderLayout());
        workspace.add(layout, BorderLayout.CENTER);
        // 列表收起后只留一条窄边，点击即可展开，和右侧属性区的收起方式保持一致。
        navRail = new JPanel(new BorderLayout());
        JButton expandNav = button("›", () -> setNavigationCollapsed(false));
        expandNav.setToolTipText("展开模型列表");
        expandNav.getAccessibleContext().setAccessibleName("展开模型列表");
        navRail.add(expandNav, BorderLayout.NORTH);
        workspace.add(navRail, BorderLayout.WEST);
        navRail.setVisible(false);
        add(workspace, BorderLayout.CENTER);
        maximizeDetails.addActionListener(event -> toggleDetailMaximize());
        add(status, BorderLayout.SOUTH);
        rebuildOutline();
        select(outlineModel.isEmpty() ? null : outlineModel.get(0), false);
        refreshReferences(false);
        lastSnapshot = document.snapshot();
        installShortcuts();
    }

    // Ctrl+Z 撤销 / Ctrl+Y（含 Ctrl+Shift+Z）重做 / Ctrl+F 查找节点，全局作用于画板焦点链。
    // Undo/redo and find shortcuts active across the canvas focus hierarchy.
    private void installShortcuts() {
        int ctrl = InputEvent.CTRL_DOWN_MASK;
        registerAction("bmf.undo", KeyStroke.getKeyStroke(KeyEvent.VK_Z, ctrl), new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { undo(); }
        });
        registerAction("bmf.redo", KeyStroke.getKeyStroke(KeyEvent.VK_Y, ctrl), new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { redo(); }
        });
        registerAction("bmf.redo2", KeyStroke.getKeyStroke(KeyEvent.VK_Z, ctrl | InputEvent.SHIFT_DOWN_MASK),
                new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { redo(); }
        });
        registerAction("bmf.find", KeyStroke.getKeyStroke(KeyEvent.VK_F, ctrl), new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { openSearch(); }
        });
    }

    private void registerAction(String name, KeyStroke stroke, Action action) {
        getActionMap().put(name, action);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(stroke, name);
    }

    // 左侧模型列表收起/展开：把整个 splitter 从容器里摘掉，让右侧区域独占 workspace，
    // 而不是依赖 JBSplitter 对“首组件不可见”的隐式处理（那会残留原比例宽度）。
    private void setNavigationCollapsed(boolean collapsed) {
        if (navCollapsed == collapsed) return;
        navCollapsed = collapsed;
        if (collapsed) {
            layout.setSecondComponent(null);
            workspace.remove(layout);
            workspace.add(wideDetails, BorderLayout.CENTER);
            navRail.setVisible(true);
        } else {
            workspace.remove(wideDetails);
            layout.setSecondComponent(wideDetails);
            workspace.add(layout, BorderLayout.CENTER);
            navRail.setVisible(false);
        }
        workspace.revalidate();
        workspace.repaint();
    }

    // workspace 中央当前承载的主体：收起状态是 wideDetails，否则是左侧 splitter。
    private JComponent mainArea() {
        return navCollapsed ? wideDetails : layout;
    }

    // 属性区最大化：把字段表提到最外层，保留同一个 grid 实例以维持标签、选中行和表格状态。
    private void toggleDetailMaximize() {
        if (!commitCell()) return;
        // 两种最大化互斥，先还原画板再切换属性区。
        if (canvasMaximized) restoreCanvasLayout();
        detailMaximized = !detailMaximized;
        if (detailMaximized) {
            vertical.setSecondComponent(null);
            workspace.remove(mainArea());
            workspace.add(grid, BorderLayout.CENTER);
            navRail.setVisible(false);
        } else {
            workspace.remove(grid);
            vertical.setSecondComponent(grid);
            workspace.add(mainArea(), BorderLayout.CENTER);
            navRail.setVisible(navCollapsed);
        }
        tools.setVisible(!detailMaximized);
        maximizeDetails.setText(detailMaximized ? "还原" : "最大化");
        maximizeDetails.setToolTipText(detailMaximized ? "还原画板布局" : "最大化属性区");
        workspace.revalidate();
        workspace.repaint();
    }

    // 画布最大化：隐藏模型目录和属性区，只留下画板；右键菜单再次点击即可还原。
    private void toggleCanvasMaximize() {
        if (!commitCell()) return;
        if (detailMaximized) toggleDetailMaximize();
        if (canvasMaximized) {
            restoreCanvasLayout();
            return;
        }
        canvasMaximized = true;
        // 用空面板占位而不是 null，避免 JBSplitter 对空首组件的行为差异。
        vertical.setFirstComponent(new JPanel());
        vertical.setSecondComponent(null);
        workspace.remove(mainArea());
        workspace.add(canvasArea, BorderLayout.CENTER);
        navRail.setVisible(false);
        workspace.revalidate();
        workspace.repaint();
    }

    private void restoreCanvasLayout() {
        if (!canvasMaximized) return;
        canvasMaximized = false;
        workspace.remove(canvasArea);
        vertical.setFirstComponent(canvasArea);
        vertical.setSecondComponent(grid);
        workspace.add(mainArea(), BorderLayout.CENTER);
        navRail.setVisible(navCollapsed);
        workspace.revalidate();
        workspace.repaint();
    }

    // 某些 IDEA 沙箱/主题下 UIManager 缺少这些 Swing UI key，裸 JComboBox 弹层、
    // JPopupMenu 分隔线在构造时会抛 “no ComponentUI class for ...”。只在缺失时补，
    // 不覆盖平台已安装的 Darcula UI。
    static void ensureSwingUiKeys() {
        registerUiIfMissing("ListUI", BasicListUI.class);
        registerUiIfMissing("ScrollBarUI", BasicScrollBarUI.class);
        registerUiIfMissing("SeparatorUI", BasicSeparatorUI.class);
        registerUiIfMissing("PopupMenuSeparatorUI", BasicPopupMenuSeparatorUI.class);
        registerUiIfMissing("ComboBoxUI", BasicComboBoxUI.class);
        registerUiIfMissing("TabbedPaneUI", BasicTabbedPaneUI.class);
    }

    private static void registerUiIfMissing(String key, Class<?> uiClass) {
        if (UIManager.get(key) == null) UIManager.put(key, uiClass.getName());
    }

    static void ensureOutlineUi(JList<?> outline) {
        if (outline.getUI() == null) outline.setUI(new BasicListUI());
    }

    private JPanel withCollapsibleProperties(JBSplitter details) {
        JPanel inspector = new JPanel(new BorderLayout());
        JButton collapse = new JButton("收起属性 ›");
        collapse.setToolTipText("收起右侧属性");
        inspector.add(collapse, BorderLayout.NORTH);
        inspector.add(properties, BorderLayout.CENTER);
        details.setSecondComponent(inspector);
        JPanel container = new JPanel(new BorderLayout());
        container.add(details, BorderLayout.CENTER);
        JPanel rail = new JPanel(new BorderLayout());
        JButton expand = button("‹", () -> {
            details.setSecondComponent(inspector);
            rail.setVisible(false);
            container.revalidate();
            container.repaint();
        });
        expand.getAccessibleContext().setAccessibleName("展开属性");
        expand.setToolTipText("展开右侧属性");
        rail.add(expand, BorderLayout.NORTH);
        container.add(rail, BorderLayout.EAST);
        rail.setVisible(false);
        // 属性收起时把空间还给画板与字段表，恢复时保留上次的分隔比例。
        // Release the inspector width when collapsed and keep the split ratio for re-expansion.
        collapse.addActionListener(event -> {
            details.setSecondComponent(null);
            rail.setVisible(true);
            container.revalidate();
            container.repaint();
        });
        return container;
    }

    private JComponent graphWithTools() {
        JPanel palette = new JPanel();
        palette.setLayout(new BoxLayout(palette, BoxLayout.Y_AXIS));
        palette.setBorder(JBUI.Borders.empty(6, 5));
        palette.add(button("选择", () -> setRelationTool(null)));
        palette.add(button("添加注释…", () -> showInput("添加画板注释", "填写注释内容", "", text -> {
            if (text == null || text.isBlank()) return;
            Element note = document.addNote(text.trim(), graph.nextNodePosition());
            markChanged();
            rebuildOutline();
            select(note, true);
        })));
        palette.add(button("添加引用…", this::addGraphReference));
        palette.add(button("生成 Java…", () -> generateArtifacts(true)));
        palette.add(button("Oracle 建表 SQL…", () -> generateArtifacts(false)));
        palette.add(new JBLabel("关联关系"));
        for (BmfCanvasRelations.Tool tool : BmfCanvasRelations.Tool.values()) {
            palette.add(button(tool.label, () -> setRelationTool(tool)));
        }
        JPanel paletteArea = new JPanel(new BorderLayout());
        JButton collapse = new JButton("收起工具 ›");
        collapse.addActionListener(event -> {
            boolean expanded = !palette.isVisible();
            palette.setVisible(expanded);
            collapse.setText(expanded ? "收起工具 ›" : "‹");
            collapse.setToolTipText(expanded ? "收起画板工具" : "展开画板工具");
            collapse.getAccessibleContext().setAccessibleName(collapse.getToolTipText());
            paletteArea.revalidate();
        });
        collapse.setToolTipText("收起画板工具");
        paletteArea.add(collapse, BorderLayout.NORTH);
        paletteArea.add(palette, BorderLayout.CENTER);
        JPanel canvas = new JPanel(new BorderLayout());
        graph.setContextMenu(this::canvasMenu);
        canvas.add(new JBScrollPane(graph), BorderLayout.CENTER);
        canvas.add(paletteArea, BorderLayout.EAST);
        canvas.add(buildSearchBar(), BorderLayout.NORTH);
        return canvas;
    }

    // Ctrl+F 节点搜索栏：支持名称/编码/显示名/表名与拼音，回车循环定位，Esc 关闭。
    // Ctrl+F node search bar: matches name/code/display/table plus pinyin; Enter cycles, Esc closes.
    private JComponent buildSearchBar() {
        searchBar = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        searchBar.setBorder(JBUI.Borders.empty(4, 6));
        searchBar.setVisible(false);
        nodeSearch.getTextEditor().getEmptyText().setText("搜索节点：名称 / 编码 / 显示名 / 表名，支持拼音与首字母");
        nodeSearch.addDocumentListener(new DocumentAdapter() {
            @Override protected void textChanged(DocumentEvent e) {
                if (!searchBar.isVisible()) return;
                runNodeSearch();
            }
        });
        java.awt.event.KeyAdapter keys = new java.awt.event.KeyAdapter() {
            @Override public void keyPressed(java.awt.event.KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) closeSearch();
                else if (e.getKeyCode() == KeyEvent.VK_ENTER) nextSearchHit(e.isShiftDown());
            }
        };
        nodeSearch.getTextEditor().addKeyListener(keys);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        left.add(new JBLabel("查找:"));
        left.add(nodeSearch);
        searchCounter = new JBLabel();
        left.add(searchCounter);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        right.add(button("上一个", () -> nextSearchHit(true)));
        right.add(button("下一个", () -> nextSearchHit(false)));
        right.add(button("关闭", this::closeSearch));
        searchBar.add(left, BorderLayout.CENTER);
        searchBar.add(right, BorderLayout.EAST);
        return searchBar;
    }

    private void openSearch() {
        if (searchBar == null) return;
        searchBar.setVisible(true);
        searchBar.revalidate();
        nodeSearch.getTextEditor().requestFocusInWindow();
        nodeSearch.getTextEditor().selectAll();
        runNodeSearch();
    }

    private void closeSearch() {
        if (searchBar == null) return;
        searchBar.setVisible(false);
        searchBar.revalidate();
        searchHits.clear();
        searchIndex = -1;
        graph.setSearchMatches(java.util.Set.of());
        searchCounter.setText("");
        graph.requestFocusInWindow();
    }

    private void runNodeSearch() {
        String query = nodeSearch.getTextEditor().getText();
        query = query == null ? "" : query.trim();
        searchHits.clear();
        searchIndex = -1;
        if (query.isEmpty()) {
            graph.setSearchMatches(java.util.Set.of());
            searchCounter.setText("");
            return;
        }
        String q = PinyinSearchUtil.searchable(query).toLowerCase(Locale.ROOT);
        for (Element node : document.nodes()) {
            String text = BmfCanvasDocument.label(node) + " " + attr(node, "name") + " "
                    + attr(node, "tableName") + " " + attr(node, "fullClassName");
            if (PinyinSearchUtil.searchable(text).toLowerCase(Locale.ROOT).contains(q)
                    || text.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))) {
                searchHits.add(node);
            }
        }
        graph.setSearchMatches(new LinkedHashSet<>(searchHits));
        searchCounter.setText(searchHits.isEmpty() ? "无匹配" : "1 / " + searchHits.size());
        if (!searchHits.isEmpty()) focusSearchHit(0);
    }

    private void nextSearchHit(boolean backward) {
        if (searchHits.isEmpty()) {
            runNodeSearch();
            return;
        }
        int next = searchIndex + (backward ? -1 : 1);
        if (next < 0) next = searchHits.size() - 1;
        if (next >= searchHits.size()) next = 0;
        focusSearchHit(next);
    }

    private void focusSearchHit(int index) {
        if (index < 0 || index >= searchHits.size()) return;
        searchIndex = index;
        searchCounter.setText((index + 1) + " / " + searchHits.size());
        Element hit = searchHits.get(index);
        selection = hit;
        graph.select(hit, true);
        refreshRows();
        refreshProperties();
    }

    private JPopupMenu canvasMenu(Element node) {
        ensureSwingUiKeys();
        if (!commitCell()) return null;
        select(node, false);
        JPopupMenu menu = new JPopupMenu();
        if (node != null && document.nodes().contains(node)) {
            if (BmfCanvasDocument.isReference(node)) {
                addRowMenuItem(menu, "跳转对象", () -> jumpToReference(node), !attr(node, "refId").isBlank());
            }
            if (BmfCanvasDocument.isEntity(node)) {
                if (!attr(node, "id").equals(attr(document.root, "mainEntity"))) {
                    addRowMenuItem(menu, "设为主实体", () -> {
                        document.setMainEntity(node);
                        markChanged();
                        select(node, false);
                    }, true);
                }
                addRowMenuItem(menu, "克隆实体", () -> cloneEntity(node), file.isWritable());
            }
            if (BmfCanvasDocument.isEntity(node) || BmfCanvasDocument.isEnum(node)) {
                addRowMenuItem(menu, "复制对象", () -> copyNode(node), true);
            }
            addRowMenuItem(menu, "删除" + kind(node) + "…", () -> deleteNode(node), true);
            menu.add(menuSeparator());
        } else {
            if (node == null) {
                addRowMenuItem(menu, "新增实体…", () -> newNode(false), true);
                addRowMenuItem(menu, "新增枚举…", () -> newNode(true), true);
                addRowMenuItem(menu, "粘贴对象", () -> pasteNode(),
                        !nodeClipboard.isEmpty() && file.isWritable());
                menu.add(menuSeparator());
            }
        }
        addRowMenuItem(menu, "重新自动布局", this::autoLayout, file.isWritable());
        addRowMenuItem(menu, canvasMaximized ? "还原画布布局" : "最大化画布", this::toggleCanvasMaximize, true);
        JMenuItem generateJava = new JMenuItem("生成 Java 源代码…");
        generateJava.addActionListener(event -> generateArtifacts(true));
        menu.add(generateJava);
        JMenuItem generateSql = new JMenuItem("生成 Oracle 建表语句…");
        generateSql.addActionListener(event -> generateArtifacts(false));
        menu.add(generateSql);
        menu.add(menuSeparator());
        JMenuItem reload = new JMenuItem("重新加载元数据信息");
        reload.addActionListener(event -> confirmReloadMetadata());
        menu.add(reload);
        for (BmfOfficialOperations.Operation operation : BmfOfficialOperations.Operation.values()) {
            JMenuItem item = new JMenuItem(operation.label + "…");
            item.addActionListener(event -> BmfDatabaseOperationDialog.open(project, file, operation,
                    BmfDatabaseOperationDialog.targetLabel(attr(document.root, "displayName"),
                            attr(document.root, "name"), file.getName()),
                    activeEditor, unsaved, (result, target) -> {
                        status.setText(result);
                        refreshReferences(true, false, false, target);
                    }));
            menu.add(item);
        }
        return menu;
    }

    private void autoLayout() {
        if (!commitCell()) return;
        boolean changed = BmfCanvasLayout.arrange(document);
        // 新坐标需要重新走线，去掉旧手动折点。 Reset manual bend points that refer to the old positions.
        for (Element link : document.relations()) {
            Element points = link.element("points");
            if (points != null && !points.elements().isEmpty()) {
                points.clearContent();
                changed = true;
            }
        }
        if (!changed) {
            status.setText("画板已按当前模型自动排列");
            return;
        }
        markChanged();
        graph.select(selection, true);
    }

    private void cloneEntity(Element node) {
        if (!commitCell() || !document.nodes().contains(node)) return;
        try {
            // 放到原实体右侧，避免与原位置重叠。 Place to the right of the source to avoid overlap.
            java.awt.Point at = new java.awt.Point(
                    BmfCanvasDocument.integer(node, "x", 20) + 40,
                    BmfCanvasDocument.integer(node, "y", 20));
            Element copy = document.cloneEntity(node, at);
            markChanged();
            rebuildOutline();
            refreshReferences(false);
            select(copy, true);
            status.setText("已克隆实体为 " + attr(copy, "name") + " · 可在右侧属性修改编码/显示名/表名");
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
        }
    }

    private void copyNode(Element node) {
        if (!commitCell() || !document.nodes().contains(node)) return;
        Element copy = document.copyNodeForClipboard(node);
        nodeClipboard = List.of(copy);
        nodeClipboardLabel = kind(node) + "「" + BmfCanvasDocument.label(node) + "」";
        int members = document.items(node).size();
        status.setText("已复制 " + nodeClipboardLabel + "（" + members + " 个成员）· 可在其他 BMF 文件空白处右键粘贴");
    }

    private void pasteNode() {
        if (!commitCell()) return;
        if (nodeClipboard.isEmpty()) {
            status.setText("剪贴板为空，请先复制一个对象");
            return;
        }
        java.awt.Point at = graph.nextNodePosition();
        // 数据库查重前缀取剪贴板原值（后缀在 addNodeCopy 才加），保留原始大小写以匹配 LIKE。
        Element clipboard = nodeClipboard.get(0);
        java.util.Set<String> prefixes = new java.util.LinkedHashSet<>();
        for (String key : new String[]{"name", "fullClassName", "aggFullClassName"}) {
            String value = BmfCanvasDocument.attrIgnoreCase(clipboard, key);
            if (!value.isBlank()) prefixes.add(value);
        }
        // 主实体 accessor 里的包装类名也是业务类名，加入前缀一起查重。
        String wrapClass = BmfCanvasDocument.wrapClassName(clipboard);
        if (!wrapClass.isBlank()) prefixes.add(wrapClass);
        // 外部唯一性尽力而为：工程 / NC HOME / 数据库任一来源失败都只提示，不阻断粘贴。
        BmfPasteUniqueness.Keys[] external = {new BmfPasteUniqueness.Keys()};
        try {
            ProgressManager progress = ProgressManager.getInstance();
            progress.runProcessWithProgressSynchronously(() -> {
                ProgressIndicator indicator = progress.getProgressIndicator();
                external[0] = BmfPasteUniqueness.collect(project, file,
                        indicator == null ? new EmptyProgressIndicator() : indicator, prefixes);
            }, "校验粘贴对象唯一性", true, project);
        } catch (ProcessCanceledException canceled) {
            status.setText("粘贴对象 · 已取消外部唯一性校验");
            return;
        }
        try {
            BmfPasteUniqueness.Keys keys = external[0];
            Element pasted = document.addNodeCopy(nodeClipboard.get(0).createCopy(), at,
                    keys.names, keys.tables, keys.classNames);
            java.util.List<String> conflicts = document.consumePasteConflicts();
            markChanged();
            rebuildOutline();
            refreshReferences(false);
            select(pasted, true);
            String message = "已粘贴为 " + attr(pasted, "name") + " · 编码/类名/表名已加后缀去重，全部 UUID 已重新生成 · "
                    + keys.summary();
            // 001~999 全部占用不回滚粘贴，只在状态栏提示用户手工修改这些标识。
            if (!conflicts.isEmpty()) {
                message += " | ⚠ 以下标识 001~999 全部已占用，已暂时用 999 后缀粘贴，请手工修改："
                        + String.join("、", conflicts);
            }
            status.setText(message);
        } catch (IllegalArgumentException error) {
            status.setText("粘贴失败：" + error.getMessage());
        }
    }

    private void deleteNode(Element node) {
        if (!commitCell() || !document.nodes().contains(node)) return;
        BmfObjectDeletion deletion = new BmfObjectDeletion(document, node);
        String title = "删除" + kind(node);
        if (!deletion.blockers.isEmpty()) {
            int displayed = Math.min(12, deletion.blockers.size());
            String detail = String.join("\n", deletion.blockers.subList(0, displayed));
            if (displayed < deletion.blockers.size()) detail += "\n另有 " + (deletion.blockers.size() - displayed) + " 项";
            showNotice("请先处理以下引用：\n" + detail, title);
            return;
        }
        String message = "删除「" + BmfCanvasDocument.label(node) + "」及其 " + deletion.links.size()
                + " 条连线？" + (deletion.relationshipFields.isEmpty() ? "" : "\n同时移除 "
                + deletion.relationshipFields.size() + " 个由这些连线使用的关系字段。")
                + (deletion.cleanupAssociations.isEmpty() ? "" : "\n同时移除 "
                + deletion.cleanupAssociations.size() + " 处接口实现/接口映射关联。")
                + "\n修改将在按 Ctrl+S 后写入 BMF。";
        int choice = Messages.showDialog(project, message, title, new String[]{"删除", "取消"}, 1,
                Messages.getWarningIcon());
        if (choice != 0) return;
        deletion.apply();
        setRelationTool(null);
        rebuildOutline();
        select(null, false);
        graph.revalidate();
        markChanged();
        refreshReferences(false);
    }

    private void generateArtifacts(boolean generateJava) {
        if (!commitCell()) return;
        try {
            List<String> validation = document.validateNodeProperties();
            if (!validation.isEmpty()) throw new IllegalArgumentException(String.join("\n", validation));
            List<String> errors = BmfValidationUtil.validate(document.xml, document.referenceIds());
            if (!errors.isEmpty()) throw new IllegalArgumentException(errors.get(0));
            // 生成器从当前草稿读模型，产物预览和导出都不会提交 BMF。
            // Generate from the current draft without committing the BMF during preview or export.
            if (generateJava) {
                new BmfGeneratedFilesDialog(project, "生成 Java 源代码", BmfCanvasCodeGeneration.javaFiles(document)).show();
            } else {
                String name = attr(document.root, "name").replaceAll("[^A-Za-z0-9_-]", "_");
                String filename = (name.isBlank() ? "metadata" : name) + "_oracle.sql";
                new BmfGeneratedFilesDialog(project, filename, BmfCanvasCodeGeneration.oracleDdlPlan(document)).show();
            }
        } catch (IllegalArgumentException error) {
            showNotice(error.getMessage(), "生成失败");
        }
    }

    private void addGraphReference() {
        if (!commitCell()) return;
        BmfTypePicker picker = new BmfTypePicker(project, file, document);
        picker.setOnOk(() -> {
            BmfTypePicker.Type type = picker.selection();
            if (type == null) return;
            int previous = document.nodes().size();
            Element node = document.addReference(type, graph.nextNodePosition());
            if (document.nodes().size() != previous) {
                markChanged();
                rebuildOutline();
                refreshReferences(false);
            }
            select(node, true);
        });
        picker.show();
    }

    private void setRelationTool(BmfCanvasRelations.Tool tool) {
        relationTool = tool;
        relationSource = null;
        graph.setConnectionTool(tool == null ? null : this::connectCanvasNode, null);
        if (tool != null) status.setText(tool.label + " · 先选起点，再选目标");
        else status.setText("选择节点查看属性，选择空白查看组件");
    }

    private void connectCanvasNode(Element target) {
        if (relationSource == null) {
            relationSource = target;
            graph.setConnectionTool(this::connectCanvasNode, target);
            status.setText(relationTool.label + " · 请选择目标节点");
            return;
        }
        if (!commitCell()) return;
        Element source = relationSource;
        BmfCanvasRelations.Tool tool = relationTool;
        String targetKind = kind(target);
        if (BmfCanvasDocument.isReference(target) && referenceMatches != null) {
            List<BmfReferenceLookup.Match> matches = referenceMatches.matches(attr(target, "refId"));
            if (!matches.isEmpty()) targetKind = matches.get(0).kind;
        }
        boolean hasField = tool == BmfCanvasRelations.Tool.AGGREGATE || tool == BmfCanvasRelations.Tool.ASSOCIATION;
        final String finalTargetKind = targetKind;
        if (hasField) {
            JBTextField code = new JBTextField("rel_" + attr(target, "name").replaceAll("[^A-Za-z0-9_]", "_"), 20);
            JComboBox<String> multiplicity = new JComboBox<>(new String[]{"1", "0..1", "0..n", "1..n"});
            multiplicity.setSelectedItem(tool == BmfCanvasRelations.Tool.AGGREGATE ? "1..n" : "1");
            OkDialog dialog = new OkDialog(project) {
                {
                    setTitle("添加" + tool.label + "关系");
                    setOKButtonText("添加到草稿");
                    init();
                }

                @Override
                protected JComponent createCenterPanel() {
                    DialogForm form = new DialogForm();
                    form.addField("关系属性名", code);
                    form.addField("目标基数", multiplicity);
                    form.setPreferredSize(JBUI.size(760, 520));
                    return form;
                }

                @Override
                protected ValidationInfo doValidate() {
                    return identifier(code.getText().trim()) ? null : new ValidationInfo("请输入有效的字段编码", code);
                }
            };
            dialog.onOk(() -> connectRelation(tool, source, target, finalTargetKind,
                    code.getText().trim(), (String) multiplicity.getSelectedItem()));
            dialog.show();
        } else {
            connectRelation(tool, source, target, finalTargetKind, null, "1");
        }
    }

    private void connectRelation(BmfCanvasRelations.Tool tool, Element source, Element target, String targetKind,
                                 String field, String cardinality) {
        try {
            BmfCanvasRelations.connect(document, tool, source, target, targetKind, cardinality, field);
            setRelationTool(null);
            select(source, false);
            markChanged();
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
        }
    }

    boolean commitCell() {
        return (!table.isEditing() || table.getCellEditor().stopCellEditing()) && detailViews.commit();
    }

    boolean isEditing() {
        return table.isEditing() || detailViews.isEditing();
    }

    private void select(Element node, boolean reveal) {
        if (!commitCell()) return;
        selection = node;
        syncingOutline = true;
        try {
            outline.setSelectedValue(node, true);
        } finally {
            syncingOutline = false;
        }
        graph.select(node, reveal);
        refreshRows();
        refreshProperties();
        // 用户/程序在画板选中节点 → 广播给 XML视图定位。响应 XML 定位的反向 select 不回播，避免回环。
        if (session != null && !applyingRemoteSelection.get()) {
            session.setSelectedKey(BmfEditorSession.keyForId(node == null ? null : attr(node, "id")));
        }
    }

    /** XML视图光标移动到某元素 → 在画板中按持久 id 找到对应节点并选中（不回播，避免回环）。 */
    private void applyXmlSelection() {
        String id = BmfEditorSession.idFromKey(session.selectedKey());
        if (id == null || id.isEmpty()) return;
        Element target = findNodeById(id);
        if (target == null || target == selection) return;
        Runnable r = () -> {
            applyingRemoteSelection.set(true);
            try {
                select(target, true);
            } finally {
                applyingRemoteSelection.set(false);
            }
            status.setText("已定位 XML 光标对应节点 · " + id);
        };
        if (javax.swing.SwingUtilities.isEventDispatchThread()) r.run();
        else javax.swing.SwingUtilities.invokeLater(r);
    }

    /** 在画板模型里按持久 id 查找节点或字段；字段 id 与节点 id 均可能命中。 */
    private Element findNodeById(String id) {
        for (Element node : document.nodes()) {
            if (id.equals(attr(node, "id"))) return node;
            for (Element item : document.items(node)) {
                if (id.equals(attr(item, "id"))) return item;
            }
        }
        return null;
    }

    private static boolean isReferenceField(Element field) {
        String id = attr(field, "dataType");
        return !id.isBlank() && PropertyDataTypeEnum.ofType(id) == null
                && java.util.Arrays.stream(PropertyDataTypeEnum.values())
                .noneMatch(type -> id.equalsIgnoreCase(type.getTypeName()) || id.equalsIgnoreCase(type.getTypeDisplayName()));
    }

    private void jumpToReference(Element source) {
        if (!commitCell() || source == null) return;
        boolean diagramReference = BmfCanvasDocument.isReference(source);
        String id = attr(source, diagramReference ? "refId" : "dataType");
        if (id.isBlank()) return;
        int request = ++referenceJumpRequest;
        BooleanSupplier current = () -> activeEditor.getAsBoolean() && request == referenceJumpRequest;
        Consumer<String> report = message -> {
            if (current.getAsBoolean()) status.setText(message);
        };
        for (Element node : document.nodes()) {
            if (id.equals(attr(node, "id")) && !BmfCanvasDocument.isReference(node)) {
                select(node, true);
                report.accept("已定位当前 BMF 中的对象 · " + attr(node, "displayName"));
                return;
            }
        }
        Element reference = diagramReference ? source : document.nodes().stream()
                .filter(BmfCanvasDocument::isReference).filter(node -> id.equals(attr(node, "refId")))
                .findFirst().orElse(null);
        List<BmfReferenceLookup.Match> matches = referenceMatches == null ? List.of() : referenceMatches.matches(id);
        if (BmfReferenceNavigation.jump(project, id, reference, matches, current, report)) return;
        report.accept("正在查找引用对象的文件和数据库记录…");
        new Task.Backgroundable(project, "定位 BMF 引用对象", true) {
            private BmfReferenceLookup.Result result;
            private boolean navigated;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    // 文件来源一到就定位，避免等待数据库连接超时。
                    // Reveal a file as soon as file sources are ready, without waiting for the database.
                    result = BmfReferenceLookup.load(project, file, Set.of(id), indicator,
                            files -> SwingUtilities.invokeLater(() -> navigate(files)));
                } catch (ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            @Override
            public void onSuccess() {
                navigate(result);
                if (!navigated) report.accept("没有找到该引用对象的文件或数据库记录 · " + id);
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                LogUtil.tryInfo("无法定位 BMF 引用 " + id + "：" + error.getMessage());
                if (!navigated) report.accept("无法定位引用对象 · " + error.getMessage());
            }

            @Override
            public void onCancel() {
                if (!navigated) report.accept("已取消查找引用对象");
            }

            private void navigate(BmfReferenceLookup.Result sources) {
                if (!navigated && current.getAsBoolean()) {
                    navigated = BmfReferenceNavigation.jump(project, id, reference, sources.matches(id), current,
                            report);
                }
            }
        }.queue();
    }

    private void refreshRows() {
        readTable.setEnabled(isFieldSelection());
        rowModel.items = selection == null ? List.of() : document.items(selection);
        rowModel.fireTableStructureChanged();
        table.removeColumn(table.getColumnModel().getColumn(rowModel.rankColumn()));
        TableRowSorter<RowModel> sorter = new TableRowSorter<>(rowModel);
        sorter.setSortsOnUpdates(true);
        table.setRowSorter(sorter);
        previousFieldSort = List.of();
        if (isFieldSelection()) {
            // 使用菜单式单元格，Swing 下拉框出错时用户仍可选择类型、引用和参照名称。
            // Use menu-based editors so broken Swing combo popups cannot remove type and reference choices.
            var indicator = table.getColumnModel().getColumn(0);
            indicator.setMaxWidth(JBUI.scale(30));
            indicator.setPreferredWidth(JBUI.scale(30));
            table.getColumnModel().getColumn(fieldColumn("dataType")).setCellEditor(new TypeEditor());
            table.getColumnModel().getColumn(fieldColumn("refModelName")).setCellEditor(new RefNameEditor());
            table.getColumnModel().getColumn(fieldColumn("defaultValue")).setCellEditor(new DefaultValueEditor());
            var strategies = BmfFieldEditing.accessStrategies(project);
            for (String key : FIELD_KEYS) {
                List<String> choices = BmfFieldEditing.choices(key, strategies);
                if (!choices.isEmpty()) table.getColumnModel().getColumn(fieldColumn(key)).setCellEditor(
                        new ChoiceEditor<>(choices, value -> value.isEmpty() ? "未设置" : value));
            }
        }
        applyFilter();
        // 数据就绪后按表头和样本内容重算列宽，避免固定窄列挡住单元格编辑。
        // Recompute widths from headers and sample values once data is ready so cells stay editable.
        TableColumnWidths.fitNow(table);
        detailTitle.setText(selection == null ? "组件 · " + BmfCanvasDocument.label(document.root)
                : kind(selection) + " · " + BmfCanvasDocument.label(selection));
        rowActions.removeAll();
        if (hasRowActions()) {
            // 上移/下移单独放出来，不再藏进"更多"菜单。
            // Keep move-up/move-down as dedicated toolbar buttons instead of inside "More".
            rowActions.add(button("↑ 上移", () -> moveItems(BmfFieldEditing.Order.UP)));
            rowActions.add(button("↓ 下移", () -> moveItems(BmfFieldEditing.Order.DOWN)));
        }
        if (isFieldSelection()) {
            rowActions.add(button("新增字段…", this::addField));
            rowActions.add(button("批量新增字段…", this::addBatch));
            rowActions.add(button("批量新增自定义项…", this::addCustomBatch));
            rowActions.add(button("复制字段", this::copySelectedFields));
            rowActions.add(button("粘贴字段", this::pasteSelectedFields));
        } else if (selection != null && isEnum(selection)) {
            rowActions.add(button("新增枚举值…", this::addEnumItem));
            rowActions.add(button("批量新增枚举值…", this::addEnumBatch));
        }
        if (hasRowActions()) {
            JButton more = new JButton("更多 ▾");
            more.addActionListener(event -> createRowMenu().show(more, 0, more.getHeight()));
            rowActions.add(more);
        }
        rowActions.revalidate();
        rowActions.repaint();
        updateDetailTabs();
        detailViewsForSelection();
    }

    private boolean hasRowActions() {
        return selection != null && (isFieldSelection() || isEnum(selection));
    }

    private JPopupMenu createRowMenu() {
        ensureSwingUiKeys();
        // 工具栏和右键共用动作，表格多选状态决定可执行的操作。
        // Share actions between the toolbar and the context menu, using the current row selection.
        JPopupMenu menu = new JPopupMenu();
        boolean hasSelection = table.getSelectedRowCount() > 0;
        boolean single = table.getSelectedRowCount() == 1;
        if (isFieldSelection()) {
            Element field = single ? selectedItem() : null;
            if (field != null && isReferenceField(field)) {
                addRowMenuItem(menu, "跳转对象", () -> jumpToReference(field), true);
            }
            JMenu create = new JMenu("新增");
            addRowMenuItem(create, "新增字段…", this::addField, true);
            addRowMenuItem(create, "批量新增字段…", this::addBatch, true);
            addRowMenuItem(create, "批量新增自定义项…", this::addCustomBatch, true);
            addRowMenuItem(create, "新增自定义项",
                    () -> addCustom("vdef", "自定义项", PropertyDataTypeEnum.BS000010000100001056), true);
            addRowMenuItem(create, "新增自由项",
                    () -> addCustom("vfree", "自由项", PropertyDataTypeEnum.BS000010000100001059), true);
            menu.add(create);
            addRowMenuItem(menu, "选择引用类型…", () -> chooseReference(selectedItem()), single);
            addRowMenuItem(menu, "设为主键", this::setKey, single);
            addRowMenuItem(menu, "批量编辑…", this::editSelectedFields, hasSelection);
            menu.add(menuSeparator());
            addRowMenuItem(menu, "复制行", this::copySelectedFields, hasSelection);
            addRowMenuItem(menu, "粘贴行", this::pasteSelectedFields, !BmfFieldClipboard.fields().isEmpty());
        } else {
            addRowMenuItem(menu, "新增枚举值…", this::addEnumItem, true);
            addRowMenuItem(menu, "批量新增枚举值…", this::addEnumBatch, true);
        }
        JMenu order = new JMenu("调整顺序");
        // 上移/下移已单独放到工具栏按钮，不再放进"更多/调整顺序"菜单。
        if (isFieldSelection()) {
            addRowMenuItem(order, "移到顶部", () -> moveItems(BmfFieldEditing.Order.TOP), hasSelection);
            addRowMenuItem(order, "移到底部", () -> moveItems(BmfFieldEditing.Order.BOTTOM), hasSelection);
            addRowMenuItem(order, "按编码排序", () -> moveItems(BmfFieldEditing.Order.CODE), hasSelection);
            menu.add(order);
        }
        menu.add(menuSeparator());
        addRowMenuItem(menu, isFieldSelection() ? "删除字段" : "删除枚举值", this::deleteSelected, single);
        return menu;
    }

    private static void addRowMenuItem(JComponent parent, String label, Runnable action, boolean enabled) {
        JMenuItem item = new JMenuItem(label);
        item.setEnabled(enabled);
        item.addActionListener(event -> action.run());
        parent.add(item);
    }

    // JPopupMenu.addSeparator() 在部分 JBR + 主题组合下会因 UIManager 缺少
    // PopupMenuSeparatorUI 抛 “no ComponentUI class for JPopupMenu$Separator”，
    // 直接指定 Basic 分隔线 UI 绕开查表，且不覆盖 IDEA 的正常 LAF。
    // Build the separator with an explicit Basic UI to avoid the UIManager lookup that
    // fails as "no ComponentUI class for JPopupMenu$Separator" under some JBR/theme setups.
    private static JSeparator menuSeparator() {
        JSeparator separator = new JSeparator(JSeparator.HORIZONTAL) {
            @Override
            public void updateUI() {
                setUI(new BasicPopupMenuSeparatorUI());
            }
        };
        return separator;
    }

    private JComponent fieldTab;

    private void updateDetailTabs() {
        // 节点切换决定下方内容：无选中显示图元，有选中显示属性/枚举，字段再附加映射与参照。
        JComponent old = (JComponent) detailTabs.getSelectedComponent();
        detailTabs.removeAll();
        if (selection == null) {
            detailViews.showComponent();
            detailTabs.addTab("图元", objectsTab);
        } else {
            detailTabs.addTab(isEnum(selection) ? "枚举值" : "属性", fieldTab);
            if (isFieldSelection()) {
                detailTabs.addTab("业务接口属性映射", detailViews.mappings());
                detailTabs.addTab("参照", referencesTab);
            }
        }
        if (old != null && detailTabs.indexOfComponent(old) >= 0) detailTabs.setSelectedComponent(old);
    }

    private void detailViewsForSelection() {
        if (isFieldSelection()) detailViews.showEntity(selection, referenceMatches);
    }

    private void refreshProperties() {
        properties.removeAll();
        Element node = selection == null ? document.root : selection;
        DialogForm form = new DialogForm();
        form.addRow(new JBLabel(selection == null ? "组件属性" : kind(node) + "属性"));
        new BmfPropertyInspector(document, file.isWritable(), this::inspectorChanged).show(form, node);
        if (BmfCanvasDocument.isReference(node)) form.addRow(new JBLabel(nodeTooltip(node)));
        JBScrollPane scroll = DialogForm.scroll(form.atTop());
        scroll.setHorizontalScrollBarPolicy(JBScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        properties.add(scroll, BorderLayout.CENTER);
        properties.revalidate();
        properties.repaint();
    }

    private void inspectorChanged(boolean refreshControls) {
        // 编辑直接进入画板草稿，留在当前控件上直至用户完成输入。
        // Apply inspector edits to the draft without replacing a focused text field.
        markChanged();
        outline.repaint();
        table.repaint();
        Element current = selection == null ? document.root : selection;
        detailTitle.setText((selection == null ? "组件" : kind(current)) + " · " + BmfCanvasDocument.label(current));
        if (refreshControls) {
            refreshRows();
            refreshProperties();
        }
    }

    private void applyFilter() {
        if (!(table.getRowSorter() instanceof TableRowSorter)) return;
        NcSearchQuery query = new NcSearchQuery(filter.getText());
        @SuppressWarnings("unchecked") TableRowSorter<RowModel> sorter =
                (TableRowSorter<RowModel>) table.getRowSorter();
        int rank = rowModel.rankColumn();
        // 相关度列只参与视图排序，BMF 内部字段顺序不受搜索影响。
        // Use a hidden relevance column to sort the view without changing BMF field order.
        if (sorter.getSortKeys().stream().noneMatch(key -> key.getColumn() == rank))
            previousFieldSort = sorter.getSortKeys();
        fieldQuery = query;
        sorter.setSortKeys(query.isEmpty() ? previousFieldSort : List.of(new RowSorter.SortKey(rank,
                SortOrder.DESCENDING)));
        sorter.setRowFilter(query.isEmpty() ? null : new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends RowModel, ? extends Integer> row) {
                return (Integer) row.getValue(rank) >= 0;
            }
        });
    }

    private void newNode(boolean enumeration) {
        if (!commitCell()) return;
        NodeForm form = new NodeForm(project, enumeration);
        form.setOnOk(() -> {
            try {
                Element node = document.addNode(enumeration, form.name(), form.label(), form.table(),
                        form.className(), graph.nextNodePosition(), form.primaryKey.isSelected());
                markChanged();
                rebuildOutline();
                select(node, true);
            } catch (IllegalArgumentException error) {
                status.setText(error.getMessage());
            }
        });
        form.show();
    }

    private void rebuildOutline() {
        syncingOutline = true;
        try {
            outlineModel.clear();
            document.nodes().forEach(outlineModel::addElement);
        } finally {
            syncingOutline = false;
        }
    }

    private void addField() {
        if (!commitCell()) return;
        showInput("新增字段", "输入字段编码", "", raw -> {
            if (raw == null) return;
            String name = raw.trim();
            if (!identifier(name)) {
                status.setText("字段编码需以字母或下划线开头");
                return;
            }
            addField(name, name, PropertyDataTypeEnum.BS000010000100001001);
        });
    }

    /** 找下一个未占用的自定义项序号，供单个新增与批量新增共用。 */
    private int nextCustomIndex(String prefix) {
        List<Element> fields = document.items(selection);
        Set<String> names = fields.stream().map(field -> attr(field, "name").toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        int next = 1;
        while (names.contains((prefix + next).toLowerCase(Locale.ROOT))) next++;
        return next;
    }

    private void addCustom(String prefix, String caption, PropertyDataTypeEnum type) {
        if (!commitCell()) return;
        int next = nextCustomIndex(prefix);
        Element field = addField(prefix + next, caption + next, type);
        if (field != null) field.addAttribute("length", "101");
    }

    /**
     * 批量新增自定义项：表单式非模态弹框，UI 参考「新增字段」弹框，写入仍走 BMF 文档模型。
     * 不复用 AddDefFieldDialog 的业务逻辑，仅沿用其四输入项布局。
     */
    private void addCustomBatch() {
        if (!commitCell()) return;
        if (!isFieldSelection() || selection == null) {
            status.setText("请先选中一个实体，再批量新增自定义项");
            return;
        }
        JBTextField codePrefix = new JBTextField("vdef");
        JBTextField namePrefix = new JBTextField("自定义项");
        JBIntSpinner start = new JBIntSpinner(nextCustomIndex("vdef"), 1, Integer.MAX_VALUE);
        JBIntSpinner count = new JBIntSpinner(1, 1, Integer.MAX_VALUE);
        OkDialog form = new OkDialog(project) {
            {
                setTitle("批量新增自定义项");
                setOKButtonText("新增自定义项");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                JPanel panel = new JPanel();
                DialogForm.install(panel);
                DialogForm.addControl(panel, new JBLabel("字段编码前缀:"), 0, 0, 1);
                DialogForm.addInput(panel, codePrefix, 1, 0, 0);
                DialogForm.addControl(panel, new JBLabel("字段名称前缀:"), 0, 1, 1);
                DialogForm.addInput(panel, namePrefix, 1, 1, 0);
                DialogForm.addControl(panel, new JBLabel("开始数字:"), 0, 2, 1);
                DialogForm.addInput(panel, start, 1, 2, 0);
                DialogForm.addControl(panel, new JBLabel("增加字段数量:"), 0, 3, 1);
                DialogForm.addInput(panel, count, 1, 3, 0);
                panel.setPreferredSize(JBUI.size(760, 520));
                return panel;
            }
        };
        form.onOkConfirm(() -> applyCustomBatchForm(codePrefix.getText(), namePrefix.getText(),
                start.getNumber(), count.getNumber()));
        form.show();
    }

    /**
     * 按表单参数生成自定义项并写入文档模型；编码重复时跳过该条，不影响同批其它记录。
     * 返回是否成功新增至少一项：全部失败时返回 false，让弹框保持打开。
     */
    private boolean applyCustomBatchForm(String codePrefix, String namePrefix, int start, int count) {
        String code = (codePrefix == null || codePrefix.trim().isEmpty()) ? "vdef" : codePrefix.trim();
        String caption = (namePrefix == null || namePrefix.trim().isEmpty()) ? "自定义项" : namePrefix.trim();
        Set<String> names = existingFieldNames(selection);
        int added = 0;
        for (int i = 0; i < count; i++) {
            int index = start + i;
            String name = code + index;
            String displayName = caption + index;
            if (!names.add(name.toLowerCase(Locale.ROOT))) {
                status.setText("自定义项编码重复，已跳过：" + name);
                continue;
            }
            try {
                Element field = document.addField(selection, name, displayName,
                        PropertyDataTypeEnum.BS000010000100001056);
                if (field != null) field.addAttribute("length", "101");
                added++;
            } catch (IllegalArgumentException error) {
                status.setText("新增自定义项失败，已跳过：" + name + "（" + error.getMessage() + "）");
            }
        }
        markChanged();
        refreshRows();
        status.setText("已新增 " + added + " 个自定义项");
        return added > 0;
    }

    private static final String BATCH_FIELD_HELP =
            "# 批量新增字段 格式：字段编码,字段名称,字段类型,字段长度,小数位长度,描述;\n"
                    + "# 分隔符支持 ,，、/ 空格 Tab；结束符支持 ;； 或换行；\n"
                    + "# 可只录入 字段编码 字段名称，依次往后读取；默认文本类型、长度100\n"
                    + "# 以 # 或 // 开头的行是说明，会被忽略。\n";

    private void addBatch() {
        if (!commitCell()) return;
        if (!isFieldSelection() || selection == null) {
            status.setText("请先选中一个实体，再批量新增字段");
            return;
        }
        JBTextArea input = new JBTextArea(14, 64);
        input.setText(BATCH_FIELD_HELP);
        input.setCaretPosition(input.getDocument().getLength());
        OkDialog form = new OkDialog(project) {
            {
                setTitle("批量新增字段");
                setOKButtonText("新增字段");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(5)));
                panel.add(new JBLabel("字段编码,字段名称,字段类型,字段长度,小数位长度,描述;  —— 类型可写 文本/String/整数/数值/日期 等，留空按文本"),
                        BorderLayout.NORTH);
                panel.add(new JBScrollPane(input), BorderLayout.CENTER);
                panel.setPreferredSize(JBUI.size(760, 520));
                return panel;
            }
        };
        form.onOkConfirm(() -> applyBatchFields(input.getText()));
        form.show();
    }

    /** 返回是否成功写入；失败时返回 false 让弹框保持打开，输入不丢失。 */
    private boolean applyBatchFields(String text) {
        // 全部校验后再写入节点，防止一行格式错误导致半批字段写入。
        // Validate the whole batch before updating the model so a bad line cannot leave a partial import.
        List<String[]> definitions = new ArrayList<>();
        Set<String> names = existingFieldNames(selection);
        int record = 0;
        for (String line : text.split("\\r?\\n")) {
            for (String recordText : line.split("[;；]")) {
                record++;
                String item = recordText.trim();
                if (item.isEmpty() || item.startsWith("#") || item.startsWith("//")) continue;
                String[] tokens = item.split("[,，、/\\s]+");
                String name = tokens[0];
                if (!identifier(name) || !names.add(name.toLowerCase(Locale.ROOT))) {
                    status.setText("第 " + record + " 条字段编码无效或重复：" + name);
                    return false;
                }
                // 依次往后读取，允许跳过中间项：非数字且能识别为类型才当类型，数字先当长度/小数位。
                // Read tokens in order; skipped slots are tolerated by inspecting token shapes.
                int cursor = 1;
                String label = cursor < tokens.length && !tokens[cursor].matches("[0-9]+")
                        ? tokens[cursor++] : name;
                PropertyDataTypeEnum type = PropertyDataTypeEnum.BS000010000100001001;
                if (cursor < tokens.length && !tokens[cursor].matches("[0-9]+")) {
                    try {
                        type = batchFieldType(tokens[cursor++]);
                    } catch (IllegalArgumentException error) {
                        status.setText("第 " + record + " 条" + error.getMessage());
                        return false;
                    }
                }
                String length = "100";
                if (cursor < tokens.length && tokens[cursor].matches("[1-9][0-9]{0,8}")) {
                    length = tokens[cursor++];
                }
                String precise = "";
                if (cursor < tokens.length && tokens[cursor].matches("[0-9]{1,4}")) {
                    precise = tokens[cursor++];
                }
                StringBuilder description = new StringBuilder();
                for (; cursor < tokens.length; cursor++) {
                    if (description.length() > 0) description.append(' ');
                    description.append(tokens[cursor]);
                }
                definitions.add(new String[]{name, label, type.getDataType(), length, precise,
                        description.toString()});
            }
        }
        if (definitions.isEmpty()) {
            status.setText("没有解析到字段，请按提示格式填写");
            return false;
        }
        for (String[] definition : definitions) {
            Element field = document.addField(selection, definition[0], definition[1],
                    PropertyDataTypeEnum.ofType(definition[2]));
            field.addAttribute("length", definition[3]);
            if (!definition[4].isEmpty()) field.addAttribute("precise", definition[4]);
            if (!definition[5].isEmpty()) field.addAttribute("description", definition[5]);
        }
        markChanged();
        refreshRows();
        status.setText("已新增 " + definitions.size() + " 个字段");
        return true;
    }

    private static PropertyDataTypeEnum batchFieldType(String value) {
        if (value.isEmpty()) return PropertyDataTypeEnum.BS000010000100001001;
        PropertyDataTypeEnum type = PropertyDataTypeEnum.agest(value, null);
        if (type == null) type = scalarType(value);
        return type;
    }

    private void importFields() {
        if (!isFieldSelection() || !commitCell()) return;
        Element entity = selection;
        ImportTableFieldsDialog.importFields(project, attr(entity, "tableName"), fields -> {
            if (!activeEditor.getAsBoolean()) return;
            Set<String> names = existingFieldNames(entity);
            int count = 0;
            int keys = (int) fields.stream().filter(field -> Boolean.TRUE.equals(field.getIsKey())).count();
            for (PropertyDTO column : fields) {
                if (!names.add(column.getName().toLowerCase(Locale.ROOT))) continue;
                Element field = document.addField(entity, column.getName(), column.getDisplayName(),
                        PropertyDataTypeEnum.ofTypeDefualt(column.getDataType()));
                field.addAttribute("fieldName", column.getFieldName());
                field.addAttribute("fieldType", column.getFieldType());
                field.addAttribute("length", column.getAttrLength() == null ? null : column.getAttrLength().toString());
                field.addAttribute("precise", column.getPrecise() == null ? null : column.getPrecise().toString());
                field.addAttribute("isNullable", Boolean.toString(Boolean.TRUE.equals(column.getNullable())));
                field.addAttribute("defaultValue", column.getDefaultValue());
                field.addAttribute("description", column.getDescription());
                // BMF 实体只保存一个主属性；复合主键保留约束，交给用户选定主属性。
                // BMF stores one primary attribute. Preserve constraints and leave composite selection to the user.
                if (keys == 1 && attr(entity, "keyAttributeId").isBlank() && Boolean.TRUE.equals(column.getIsKey())) {
                    entity.addAttribute("keyAttributeId", attr(field, "id"));
                }
                count++;
            }
            if (count > 0) {
                markChanged();
                if (selection == entity) refreshRows();
            }
            status.setText("已加入草稿 " + count + " 个字段 · 跳过同名 " + (fields.size() - count)
                    + " 个" + (keys > 1 ? " · 请确认复合主键的主属性" : ""));
        }, error -> {
            if (activeEditor.getAsBoolean()) status.setText("暂未拉取数据库字段 · 当前草稿可继续编辑");
        });
    }

    private void compareDatabase() {
        if (!commitCell()) return;
        String id = attr(document.root, "id");
        long fileVersion;
        try {
            fileVersion = BmfDatabaseMetadata.versionNumber(attr(document.root, "version"), "文件");
            if (id.isBlank()) throw new IllegalArgumentException("BMF 未配置组件 ID");
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
            return;
        }
        JComboBox<NCDataSourceVO> connections = new JComboBox<>();
        List<NCDataSourceVO> configured = NCPropXmlUtil.readDataSources(project);
        configured.forEach(connections::addItem);
        connections.setSelectedIndex(NCPropXmlUtil.getDefaultDataSourceIndex(project, configured));
        OkDialog dialog = new OkDialog(project) {
            {
                setTitle("对比 BMF 数据库版本");
                setOKButtonText("查询并加入新增项");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                DialogForm form = new DialogForm();
                form.addField("数据库", connections, TemporaryDatabaseDialog.selectorButton(project, connections));
                form.addRow(new JBLabel("文件版本 " + fileVersion + " · 更新先进入草稿"));
                form.setPreferredSize(JBUI.size(760, 520));
                return form;
            }

            @Override
            protected ValidationInfo doValidate() {
                return connections.getSelectedIndex() < 0 ? new ValidationInfo("请选择数据库连接", connections) : null;
            }
        };
        dialog.onOk(() -> runDatabaseCompare(
                TemporaryDatabaseDialog.selected(connections, connections::getItemAt), id, fileVersion));
        dialog.show();
    }

    private void runDatabaseCompare(NCDataSourceVO source, String id, long fileVersion) {
        compareDatabase.setEnabled(false);
        status.setText("正在读取数据库组件版本和新增项…");
        // 比对期间允许继续编辑。应用结果时按当前草稿去重，避免覆盖比对期间的修改。
        // Keep editing during the query and merge against the current draft to preserve edits made while it was
        // running.
        new Task.Backgroundable(project, "对比 BMF 与数据库", true) {
            private BmfDatabaseMetadata.Snapshot snapshot;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    indicator.checkCanceled();
                    snapshot = BmfDatabaseMetadata.newerSnapshot(project, source, id, fileVersion);
                    indicator.checkCanceled();
                } catch (ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            @Override
            public void onSuccess() {
                if (!activeEditor.getAsBoolean() || !commitCell()) return;
                long currentVersion = BmfDatabaseMetadata.versionNumber(attr(document.root, "version"), "文件");
                if (snapshot.document == null || snapshot.version <= currentVersion) {
                    status.setText("数据库版本 " + snapshot.version + " · 文件版本 " + currentVersion + " · 无更新");
                    return;
                }
                BmfCanvasDocument.Additions added = document.mergeDatabaseAdditions(snapshot.document,
                        snapshot.version);
                if (added.hasChanges()) {
                    markChanged();
                    rebuildOutline();
                    select(selection == null && !outlineModel.isEmpty() ? outlineModel.get(0) : selection, false);
                    refreshReferences(false);
                }
                status.setText("数据库版本 " + snapshot.version + " · 实体 +" + added.entities + " · 枚举 +" + added.enums
                        + " · 字段 +" + added.fields + " · 枚举值 +" + added.enumValues
                        + (added.hasChanges() ? " · Ctrl+S 保存" : " · 无新增项"));
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                LogUtil.error("对比数据库 BMF 失败", error);
                if (activeEditor.getAsBoolean()) status.setText("暂未完成数据库对比 · 当前草稿可继续编辑");
            }

            @Override
            public void onCancel() {
                if (activeEditor.getAsBoolean()) status.setText("已取消数据库对比");
            }

            @Override
            public void onFinished() {
                if (activeEditor.getAsBoolean()) compareDatabase.setEnabled(true);
            }
        }.queue();
    }

    private Set<String> existingFieldNames(Element entity) {
        return document.items(entity).stream().map(field -> attr(field, "name").toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private static PropertyDataTypeEnum scalarType(String value) {
        if (value.isEmpty()) return PropertyDataTypeEnum.BS000010000100001001;
        for (PropertyDataTypeEnum type : PropertyDataTypeEnum.values()) {
            if (value.equalsIgnoreCase(type.getTypeName()) || value.equalsIgnoreCase(type.getTypeDisplayName())
                    || value.equalsIgnoreCase(type.getDataType())) return type;
        }
        throw new IllegalArgumentException("无法识别的字段类型：" + value);
    }

    private Element addField(String name, String label, PropertyDataTypeEnum type) {
        try {
            Element field = document.addField(selection, name, label, type);
            markChanged();
            refreshRows();
            selectItem(field);
            return field;
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
            return null;
        }
    }

    private void addEnumItem() {
        if (!commitCell()) return;
        int value = 0;
        Set<String> existing = document.items(selection).stream().map(item -> attr(item, "enumValue"))
                .collect(java.util.stream.Collectors.toSet());
        while (existing.contains(Integer.toString(value))) value++;
        Element item = document.addEnumItem(selection, Integer.toString(value), "新枚举值 " + value, "");
        if (item == null) return;
        markChanged();
        refreshRows();
        selectItem(item);
        int row = table.convertRowIndexToView(rowModel.items.indexOf(item));
        if (row >= 0) table.editCellAt(row, 1);
    }

    private static final String ENUM_BATCH_HELP =
            "# 批量新增枚举值 格式：枚举值,显示名,描述;\n"
                    + "# 分隔符支持 ,，、/ 空格 Tab；结束符支持 ;； 或换行；\n"
                    + "# 可只录入枚举值，显示名默认同枚举值；以 # 或 // 开头的行会忽略。\n";

    private void addEnumBatch() {
        if (!commitCell()) return;
        if (!isEnum(selection)) {
            status.setText("请先选中一个枚举，再批量新增枚举值");
            return;
        }
        JBTextArea input = new JBTextArea(14, 56);
        input.setText(ENUM_BATCH_HELP);
        input.setCaretPosition(input.getDocument().getLength());
        OkDialog form = new OkDialog(project) {
            {
                setTitle("批量新增枚举值");
                setOKButtonText("新增枚举值");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(5)));
                panel.add(new JBLabel("枚举值,显示名,描述;  —— 只写枚举值时，显示名默认同枚举值"), BorderLayout.NORTH);
                panel.add(new JBScrollPane(input), BorderLayout.CENTER);
                panel.setPreferredSize(JBUI.size(760, 520));
                return panel;
            }
        };
        form.onOkConfirm(() -> applyEnumBatch(input.getText()));
        form.show();
    }

    /** 返回是否成功写入；失败时返回 false 让弹框保持打开，输入不丢失。 */
    private boolean applyEnumBatch(String text) {
        List<String[]> definitions = new ArrayList<>();
        Set<String> existing = document.items(selection).stream().map(item -> attr(item, "enumValue"))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        int record = 0;
        for (String line : text.split("\\r?\\n")) {
            for (String recordText : line.split("[;；]")) {
                record++;
                String item = recordText.trim();
                if (item.isEmpty() || item.startsWith("#") || item.startsWith("//")) continue;
                String[] tokens = item.split("[,，、/\\s]+");
                String value = tokens[0];
                if (!existing.add(value)) {
                    status.setText("第 " + record + " 条枚举值重复：" + value);
                    return false;
                }
                String label = tokens.length > 1 && !tokens[1].isBlank() ? tokens[1] : value;
                StringBuilder description = new StringBuilder();
                for (int i = 2; i < tokens.length; i++) {
                    if (description.length() > 0) description.append(' ');
                    description.append(tokens[i]);
                }
                definitions.add(new String[]{value, label, description.toString()});
            }
        }
        if (definitions.isEmpty()) {
            status.setText("没有解析到枚举值，请按提示格式填写");
            return false;
        }
        for (String[] definition : definitions) {
            document.addEnumItem(selection, definition[0], definition[1], definition[2]);
        }
        markChanged();
        refreshRows();
        status.setText("已新增 " + definitions.size() + " 个枚举值");
        return true;
    }

    /** 拖拽插入线呼吸动画：定时推进相位并重绘表格。 */
    private void startDragAnimation() {
        stopDragAnimation();
        dragAnimTimer = new javax.swing.Timer(70, event -> {
            dragPhase = (dragPhase + 1) % 24;
            table.repaint();
        });
        dragAnimTimer.start();
    }

    private void stopDragAnimation() {
        if (dragAnimTimer != null) {
            dragAnimTimer.stop();
            dragAnimTimer = null;
        }
    }

    private void armRowDrag(MouseEvent event, int row) {
        dragItems.clear();
        dragItems.addAll(selectedItems());
        dragPressRow = row;
        dragStartX = event.getX();
        dragStartY = event.getY();
    }

    private void updateRowDrag(MouseEvent event) {
        if (dragPressRow < 0 || dragItems.isEmpty() || !SwingUtilities.isLeftMouseButton(event)) return;
        if (!dragging) {
            if (Math.abs(event.getY() - dragStartY) < JBUI.scale(5)
                    && Math.abs(event.getX() - dragStartX) < JBUI.scale(5)) return;
            if (!commitCell()) return;
            dragging = true;
            startDragAnimation();
        }
        int row = table.rowAtPoint(event.getPoint());
        if (row < 0) row = event.getY() < 0 ? 0 : table.getRowCount();
        else if (event.getY() > table.getCellRect(row, 0, false).getCenterY()) row++;
        dragInsertRow = Math.max(0, Math.min(row, table.getRowCount()));
        table.repaint();
    }

    /** 松开左键：把拖拽的行移动到落点位置（视图行换算为模型下标）。 */
    private void finishRowDrag() {
        if (dragInsertRow < 0 || dragItems.isEmpty()) return;
        List<Element> current = document.items(selection);
        // 视图插入行 -> 模型插入下标；插入到末尾时用列表长度。
        int modelIndex;
        if (dragInsertRow >= table.getRowCount()) {
            modelIndex = current.size();
        } else {
            int modelRow = table.convertRowIndexToModel(dragInsertRow);
            modelIndex = Math.max(0, Math.min(modelRow, current.size()));
        }
        if (BmfFieldEditing.moveTo(current, new LinkedHashSet<>(dragItems), modelIndex)) {
            markChanged();
            refreshRows();
            selectItems(dragItems);
            status.setText("已拖拽调整 " + dragItems.size() + " 行的顺序");
        }
    }

    private void resetRowDrag() {
        dragging = false;
        dragItems.clear();
        dragPressRow = -1;
        dragInsertRow = -1;
        stopDragAnimation();
        table.repaint();
    }

    private void moveItems(BmfFieldEditing.Order order) {
        if (!commitCell()) return;
        Set<Element> selected = selectedItems();
        if (!BmfFieldEditing.reorder(document.items(selection), selected, order)) return;
        markChanged();
        refreshRows();
        selectItems(selected);
    }

    private void editSelectedFields() {
        if (!isFieldSelection() || !commitCell()) return;
        Set<Element> selected = selectedItems();
        if (selected.isEmpty()) {
            status.setText("请先选中要编辑的字段");
            return;
        }
        ensureSwingUiKeys();
        BmfFieldBatchEditDialog dialog = new BmfFieldBatchEditDialog(project, file, document, document.items(selection),
                selected, this::loadRefInfo, this::enumDefaults);
        dialog.setOnOk(() -> {
            if (!dialog.apply()) return;
            markChanged();
            refreshRows();
            selectItems(selected);
            refreshReferences(false);
        });
        dialog.show();
    }

    private void copySelectedFields() {
        if (!isFieldSelection() || !commitCell()) return;
        Set<Element> selected = selectedItems();
        if (selected.isEmpty()) {
            status.setText("请先选中要复制的字段");
            return;
        }
        BmfFieldClipboard.copy(document.items(selection).stream().filter(selected::contains)
                .collect(java.util.stream.Collectors.toList()));
        status.setText("已复制 " + BmfFieldClipboard.fields().size() + " 个字段到内存 · 可在任意实体的字段列表粘贴（UUID 自动重生成）");
    }

    private void pasteSelectedFields() {
        if (!isFieldSelection() || !file.isWritable() || !commitCell()) return;
        List<Element> copiedFields = BmfFieldClipboard.fields();
        if (copiedFields.isEmpty()) {
            status.setText("剪贴板为空，请先在任意实体字段列表勾选字段并复制");
            return;
        }
        Element target = selection;
        Set<Element> selected = selectedItems();
        int mode = Messages.showDialog(project, "将粘贴 " + copiedFields.size() + " 个字段。请选择字段编码处理方式。",
                "粘贴字段", new String[]{"保持原字段编码", "自动追加序号", "取消"}, 0, Messages.getQuestionIcon());
        if (mode < 0 || mode >= 2 || target != selection || !file.isWritable()) return;
        List<Element> rows;
        try {
            rows = BmfFieldEditing.paste(document, target, copiedFields, selected, mode == 0);
        } catch (IllegalArgumentException error) {
            showNotice(error.getMessage() + "。可重新粘贴并选择自动追加序号。", "粘贴字段");
            return;
        }
        markChanged();
        refreshRows();
        selectItems(rows);
        status.setText("已粘贴 " + rows.size() + " 个字段 · 已生成新 UUID");
    }

    private void deleteSelected() {
        if (!commitCell()) return;
        Element row = selectedItem();
        if (row == null) return;
        if (isFieldSelection() && attr(selection, "keyAttributeId").equals(attr(row, "id"))) {
            status.setText("请另选主键后再删除当前主键字段");
            return;
        }
        if (Messages.showYesNoDialog(project, "删除选中的条目？", "删除条目", Messages.getQuestionIcon()) != Messages.YES) return;
        row.detach();
        markChanged();
        refreshRows();
    }

    private void setKey() {
        if (!commitCell()) return;
        Element field = selectedItem();
        if (field == null) return;
        BmfPropertyInspector.setPrimaryField(document, selection, field);
        markChanged();
        refreshRows();
        selectItem(field);
    }

    private Element selectedItem() {
        int index = table.getSelectedRow();
        return index < 0 ? null : rowModel.items.get(table.convertRowIndexToModel(index));
    }

    private Set<Element> selectedItems() {
        Set<Element> selected = new LinkedHashSet<>();
        for (int row : table.getSelectedRows()) selected.add(rowModel.items.get(table.convertRowIndexToModel(row)));
        return selected;
    }

    private void selectItems(java.util.Collection<Element> selected) {
        table.clearSelection();
        int first = -1;
        for (Element item : selected) {
            int index = rowModel.items.indexOf(item);
            if (index < 0) continue;
            int row = table.convertRowIndexToView(index);
            if (row < 0) continue;
            table.addRowSelectionInterval(row, row);
            if (first < 0 || row < first) first = row;
        }
        if (first >= 0) table.scrollRectToVisible(table.getCellRect(first, 0, true));
    }

    private void selectItem(Element item) {
        int modelRow = rowModel.items.indexOf(item);
        if (modelRow < 0) return;
        int row = table.convertRowIndexToView(modelRow);
        if (row >= 0) {
            table.setRowSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 0, true));
        }
    }

    private void chooseReference(Element field) {
        if (field == null || !commitCell()) {
            status.setText("先选择一个字段来设置引用类型");
            return;
        }
        BmfTypePicker picker = new BmfTypePicker(project, file, document);
        picker.setOnOk(() -> {
            BmfTypePicker.Type type = picker.selection();
            if (type == null || !BmfFieldEditing.changeType(document, field, type)) return;
            markChanged();
            refreshRows();
            selectItem(field);
            refreshReferences(false);
        });
        picker.show();
    }

    private void confirmReloadMetadata() {
        // 只有用户主动要求全量扫描时弹出确认。 Ask before a user-initiated full metadata scan.
        int choice = Messages.showDialog(project,
                "将重新全量扫描工程、NC HOME 的 modules 目录和默认数据库中的元数据，可能需要一些时间。继续吗？",
                "重新加载元数据信息", new String[]{"重新加载", "取消"}, 1, Messages.getQuestionIcon());
        if (choice == 0) reloadMetadata(true);
    }

    private void reloadMetadata(boolean global) {
        // 发布后的刷新只核对元数据；用户主动全量重载时才重读 BD_REFINFO。
        // After publication only refresh metadata. Re-read BD_REFINFO on explicit global reload.
        status.setText("正在重新加载元数据信息…");
        refreshReferences(true, global);
        if (global) BmfRefInfoCatalog.load(project, true, items -> {});
    }

    private void refreshReferences(boolean force) {
        refreshReferences(force, false);
    }

    private void refreshReferences(boolean force, boolean global) {
        refreshReferences(force, global, true, "");
    }

    private void refreshReferences(boolean force, boolean global, boolean reportStatus, String target) {
        Set<String> ids = document.referenceIds();
        if (!force && ids.equals(referenceIds)) return;
        referenceIds = ids;
        int revision = ++referenceRequest;
        if (!force) referenceMatches = null;
        if (ids.isEmpty() && !global) {
            if (force && reportStatus) status.setText("此模型暂无外部引用 · 已重新读取参照目录配置");
            return;
        }
        String taskTitle = global ? "全量扫描 BMF 元数据" : "读取 BMF 引用来源";
        if (!target.isBlank()) taskTitle += ": " + target;
        new Task.Backgroundable(project, taskTitle, true) {
            private BmfReferenceLookup.Result result;

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    Consumer<BmfReferenceLookup.Result> interim = files ->
                            SwingUtilities.invokeLater(() -> publishReferences(revision, files, false));
                    result = global ? BmfReferenceLookup.reload(project, file, ids, indicator, interim)
                            : BmfReferenceLookup.load(project, file, ids, indicator, interim);
                } catch (com.intellij.openapi.progress.ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            @Override
            public void onSuccess() {
                publishReferences(revision, result, force && reportStatus);
            }

            @Override
            public void onCancel() {
                if (force && reportStatus && activeEditor.getAsBoolean() && revision == referenceRequest) status.setText("已取消元数据扫描");
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                if (reportStatus && activeEditor.getAsBoolean() && revision == referenceRequest) {
                    status.setText("部分引用来源读取失败 · " + error.getMessage());
                }
            }
        }.queue();
    }

    private void publishReferences(int revision, BmfReferenceLookup.Result result, boolean explicitReload) {
        if (!activeEditor.getAsBoolean() || revision != referenceRequest) return;
        referenceMatches = result;
        table.repaint();
        if (selection != null && BmfCanvasDocument.isReference(selection)) refreshProperties();
        if (!detailViews.isEditing()) detailViewsForSelection();
        if (explicitReload) status.setText("已刷新元数据来源 · 找到 " + result.ids().size() + " 个引用对象");
    }

    private void loadRefInfo(Consumer<List<BmfRefInfoCatalog.Entry>> onReady) {
        loadingRefInfo = true;
        BmfRefInfoCatalog.load(project, false, items -> {
            loadingRefInfo = false;
            if (activeEditor.getAsBoolean()) onReady.accept(items);
        });
    }

    private String nodeTooltip(Element node) {
        if (BmfCanvasDocument.isReference(node)) return referenceTooltip(attr(node, "refId"));
        return "<html>" + escape(kind(node) + " · " + BmfCanvasDocument.label(node)) + "<br>"
                + escape(attr(node, "fullClassName")) + "</html>";
    }

    private String referenceTooltip(String id) {
        PropertyDataTypeEnum primitive = PropertyDataTypeEnum.ofType(id);
        if (primitive != null) return primitive.getTypeDisplayName();
        if (id.isBlank()) return null;
        StringBuilder result = new StringBuilder("<html>");
        boolean found = false;
        for (Element local : document.nodes()) {
            if (attr(local, "id").equals(id)) {
                result.append("版本 ").append(escape(version(attr(document.root, "version"))))
                        .append(" · 当前 BMF（采用） · ").append(escape(BmfCanvasDocument.label(local)));
                found = true;
                break;
            }
        }
        if (referenceMatches == null) return found ? result.append("<br>正在查找其它来源</html>").toString() : "正在查找引用来源";
        for (BmfReferenceLookup.Match match : referenceMatches.matches(id)) {
            if (found && match.location.equals(file.getPath())) continue;
            if (found) result.append("<br>");
            result.append("版本 ").append(escape(version(match.version))).append(" · ").append(escape(match.source))
                    .append(found ? "" : "（采用）").append(" · ").append(escape(match.name))
                    .append("<br>").append(escape(match.location));
            found = true;
        }
        if (!found) result.append("未找到引用来源 · ").append(escape(id));
        for (String note : referenceMatches.notes) result.append("<br>").append(escape(note));
        return result.append("</html>").toString();
    }

    private String typeName(Element row) {
        String id = attr(row, "dataType");
        PropertyDataTypeEnum primitive = PropertyDataTypeEnum.ofType(id);
        if (primitive != null) return primitive.getTypeDisplayName();
        for (Element node : document.nodes()) {
            if (attr(node, "id").equals(id)) return BmfCanvasDocument.label(node);
        }
        if (referenceMatches != null && !referenceMatches.matches(id).isEmpty())
            return referenceMatches.matches(id).get(0).name;
        String label = attr(row, "typeDisplayName");
        return label.isBlank() ? id : label;
    }

    private void markChanged() {
        // 只有当 XML 真正变化时才记一条历史；连续多次 markChanged（属性提交回调等）不会灌满撤销栈。
        // Record history only when XML actually changed; repeated markChanged calls won't flood the stack.
        String current = document.snapshot();
        if (!current.equals(lastSnapshot)) {
            undoStack.push(lastSnapshot);
            if (undoStack.size() > MAX_HISTORY) undoStack.removeLast();
            redoStack.clear();
            lastSnapshot = current;
        }
        changed.run();
        graph.revalidate();
        graph.repaint();
        status.setText("有未保存的修改 · Ctrl+S 保存");
    }

    private void undo() {
        if (undoStack.isEmpty()) {
            status.setText("没有可撤销的操作");
            return;
        }
        if (!commitCell()) return;
        String target = undoStack.pop();
        redoStack.push(lastSnapshot);
        applyHistory(target);
        status.setText("已撤销 · Ctrl+Y 重做");
    }

    private void redo() {
        if (redoStack.isEmpty()) {
            status.setText("没有可重做的操作");
            return;
        }
        if (!commitCell()) return;
        String target = redoStack.pop();
        undoStack.push(lastSnapshot);
        applyHistory(target);
        status.setText("已重做 · Ctrl+Z 撤销");
    }

    // 恢复历史快照：root 元素引用不变但子元素是新建的，因此必须重建选中态和大纲。
    // Restore a snapshot: root identity survives but children are new, so rebuild selection and outline.
    private void applyHistory(String snapshot) {
        try {
            document.restore(snapshot);
        } catch (org.dom4j.DocumentException error) {
            showNotice("恢复历史失败：" + error.getMessage(), "撤销/重做");
            return;
        }
        lastSnapshot = snapshot;
        selection = null;
        relationTool = null;
        relationSource = null;
        graph.setConnectionTool(null, null);
        graph.setSearchMatches(java.util.Set.of());
        graph.select(null, false);
        rebuildOutline();
        searchHits.clear();
        searchIndex = -1;
        refreshRows();
        refreshProperties();
        refreshReferences(false);
        graph.revalidate();
        graph.repaint();
        changed.run();
    }

    /** XML 视图直接编辑后应用到画板：先安全校验，记录一次撤销点，再走统一的 restore + 全量重建。 */
    void applyXmlFromView(String xml) {
        if (!commitCell()) throw new IllegalArgumentException("请先结束当前单元格编辑");
        String selectedId = selection == null ? "" : attr(selection, "id");
        try {
            // 复用禁 DOCTYPE 的安全解析，仅校验；不合法时直接抛出，画板保持原样。
            BmfCanvasDocument.read(xml);
        } catch (Exception e) {
            throw new IllegalArgumentException("XML 不合法：" + e.getMessage(), e);
        }
        // 让 XML 编辑也纳入同一撤销栈，切回画板后 Ctrl+Z 可撤销这次应用。
        undoStack.push(lastSnapshot);
        if (undoStack.size() > MAX_HISTORY) undoStack.removeLast();
        redoStack.clear();
        // 内部 document.restore + 全量重建 + changed.run() → fireXmlChanged → XML视图刷新。
        applyHistory(xml);
        // XML 应用会重建 DOM 节点，按持久 ID 恢复原来的画板选择。
        // XML replaces DOM nodes, so restore the canvas selection by its persistent ID.
        if (!selectedId.isEmpty()) java.util.stream.Stream.concat(document.nodes().stream(), document.relations().stream())
                .filter(node -> selectedId.equals(attr(node, "id"))).findFirst().ifPresent(node -> select(node, false));
        status.setText("已应用 XML 视图的修改 · Ctrl+S 保存");
    }

    void markSaved(String version) {
        status.setText("已保存 · BMF 版本 " + version);
        // 保存会写入新 version 且改变 model，需同步撤销 baseline，否则下次会多记一条伪历史。
        // Saving writes a new version into the model; resync the undo baseline to avoid a phantom history entry.
        lastSnapshot = document.snapshot();
        if (selection == null) refreshProperties();
    }

    private boolean isFieldSelection() {
        return selection != null && isEntity(selection);
    }

    private static String kind(Element node) {
        for (BmfCanvasRelations.Tool relation : BmfCanvasRelations.Tool.values()) {
            if (relation.tag.equalsIgnoreCase(node.getName())) return relation.label;
        }
        return isEntity(node) ? "实体" : isEnum(node) ? "枚举" : BmfCanvasDocument.isInterface(node) ? "业务接口"
                : BmfCanvasDocument.isReference(node) ? "引用" : BmfCanvasDocument.isNote(node) ? "注释" : node.getName();
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String version(String version) {
        return version == null || version.isBlank() ? "未标注" : version;
    }

    private static boolean identifier(String name) {
        return name.matches("[A-Za-z_][A-Za-z0-9_]*");
    }

    private static JButton button(String label, Runnable action) {
        JButton button = new JButton(label);
        button.addActionListener(event -> action.run());
        return button;
    }

    private static int fieldColumn(String key) {
        return java.util.Arrays.asList(FIELD_KEYS).indexOf(key) + 1;
    }

    private boolean isPrimaryField(Element item) {
        String id = attr(item, "id");
        return !id.isBlank() && id.equals(attr(selection, "keyAttributeId")) || Boolean.parseBoolean(attr(item,
                "isKey"));
    }

    private final class RowModel extends AbstractTableModel {
        List<Element> items = List.of();

        private String[] keys() {
            return isFieldSelection() ? FIELD_KEYS : ENUM_KEYS;
        }

        private String[] headers() {
            return isFieldSelection() ? FIELD_HEADERS : ENUM_HEADERS;
        }

        @Override
        public int getRowCount() {
            return items.size();
        }

        int rankColumn() {
            return headers().length + offset();
        }

        private int offset() {
            return isFieldSelection() ? 1 : 0;
        }

        @Override
        public int getColumnCount() {
            return rankColumn() + 1;
        }

        @Override
        public String getColumnName(int column) {
            return column < offset() || column == rankColumn() ? "" : headers()[column - offset()];
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return column >= offset() && column < rankColumn() && selection != null && file.isWritable()
                    && (isFieldSelection() || isEnum(selection));
        }

        @Override
        public Class<?> getColumnClass(int column) {
            if (column == rankColumn()) return Integer.class;
            if (column < offset()) return Icon.class;
            String key = keys()[column - offset()];
            return BmfFieldEditing.isFlag(key) || "hidden".equals(key) ? Boolean.class : Object.class;
        }

        @Override
        public Object getValueAt(int row, int column) {
            if (column == rankColumn()) {
                if (fieldQuery.isEmpty()) return 0;
                Object[] values = new Object[rankColumn()];
                // 中文列（显示名称/名称/类型/参照/描述）扩展出全拼与首字母，
                // 让用户既能用中文也能用拼音、拼音首字母过滤。
                // Extend Chinese columns with full pinyin and initials so Chinese, pinyin and
                // pinyin-initial queries all match the same fields.
                for (int i = offset(); i < values.length; i++) {
                    Object value = getValueAt(row, i);
                    if (value instanceof String) {
                        values[i] = PinyinSearchUtil.searchable((String) value);
                    } else {
                        values[i] = value;
                    }
                }
                return fieldQuery.score(values);
            }
            Element item = items.get(row);
            if (column < offset()) return isPrimaryField(item) ? AllIcons.Nodes.FieldPK : AllIcons.Nodes.Field;
            String key = keys()[column - offset()];
            if ("dataType".equals(key)) return typeName(item);
            String value = isFieldSelection() ? BmfFieldEditing.readValue(item, key) : attr(item, key);
            if (getColumnClass(column) == Boolean.class) return Boolean.parseBoolean(value);
            return value;
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            if (value == null || !isCellEditable(row, column)) return;
            Element item = items.get(row);
            String key = keys()[column - offset()];
            if ("dataType".equals(key)) {
                if (!BmfFieldEditing.changeType(document, item, value)) return;
            } else if (isFieldSelection()) {
                try {
                    if (!BmfFieldEditing.editCell(items, item, key, value.toString())) return;
                } catch (IllegalArgumentException error) {
                    status.setText(error.getMessage());
                    fireTableCellUpdated(row, column);
                    return;
                }
            } else {
                String text = value.toString().trim();
                if (text.equals(attr(item, key))) return;
                try {
                    if ("enumValue".equals(key)) document.checkEnumItem(selection, item, text);
                    if ("name".equals(key) && (!identifier(text) || items.stream().anyMatch(other ->
                            other != item && attr(other, key).equalsIgnoreCase(text)))) {
                        throw new IllegalArgumentException("字段编码无效或已存在：" + text);
                    }
                } catch (IllegalArgumentException error) {
                    status.setText(error.getMessage());
                    fireTableCellUpdated(row, column);
                    return;
                }
                item.addAttribute(key, text);
                if ("name".equals(key)) BmfAttributePath.refreshAfterRename(item);
            }
            markChanged();
            fireTableRowsUpdated(row, row);
        }
    }

    private static <T> JPopupMenu choiceMenu(List<T> choices, Function<T, String> label, Consumer<T> apply) {
        JPopupMenu menu = new JPopupMenu();
        for (T choice : choices) {
            JMenuItem item = new JMenuItem(label.apply(choice));
            item.addActionListener(event -> apply.accept(choice));
            menu.add(item);
        }
        return menu;
    }

    private Map<String, String> enumDefaults(Element field) {
        String id = attr(field, "dataType");
        for (Element node : document.nodes()) {
            if (!id.equals(attr(node, "id")) || !isEnum(node)) continue;
            Map<String, String> values = new java.util.LinkedHashMap<>();
            document.items(node).forEach(item -> values.put(attr(item, "enumValue"), attr(item, "enumDisplay")));
            return values;
        }
        if (referenceMatches != null) for (BmfReferenceLookup.Match match : referenceMatches.matches(id)) {
            if (!match.enumValues().isEmpty()) return match.enumValues();
        }
        return Map.of();
    }

    private final class DefaultValueEditor extends AbstractCellEditor implements TableCellEditor {
        private final JBTextField text = new JBTextField();
        private final JButton choice = new JButton();
        private Map<String, String> values = Map.of();
        private String value;

        DefaultValueEditor() {
            text.addActionListener(event -> stopCellEditing());
            choice.setHorizontalAlignment(SwingConstants.LEFT);
            choice.addActionListener(event -> choiceMenu(new ArrayList<>(values.keySet()),
                    key -> BmfFieldEditing.enumDefaultLabel(key, values.get(key)), selected -> {
                        value = selected;
                        stopCellEditing();
                    }).show(choice, 0, choice.getHeight()));
        }

        @Override
        public Component getTableCellEditorComponent(JTable owner, Object current, boolean selected, int row,
                                                     int column) {
            value = Objects.toString(current, "");
            values = enumDefaults(rowModel.items.get(owner.convertRowIndexToModel(row)));
            if (values.isEmpty()) {
                text.setText(value);
                return text;
            }
            // 枚举缺省值显示名称，XML 持久化对应的值。 Show enum labels and persist the corresponding wire values.
            values = new java.util.LinkedHashMap<>(values);
            values.putIfAbsent("", "");
            choice.setText(BmfFieldEditing.enumDefaultLabel(value, values.get(value)) + " ▾");
            return choice;
        }

        @Override
        public Object getCellEditorValue() {
            return values.isEmpty() ? text.getText() : value;
        }
    }

    private final class RefNameEditor extends AbstractCellEditor implements TableCellEditor {
        private final JBTextField text = new JBTextField();
        private final JButton options = button("▾", this::showCandidates);
        private final JPanel editor = new JPanel(new BorderLayout());
        private List<BmfRefInfoCatalog.Entry> candidates = List.of();
        private Element field;
        private String original;
        private int editRevision;
        private Runnable refreshOpenChoices = () -> {};

        RefNameEditor() {
            options.setToolTipText("从参照目录选择；可在左侧输入名称或编码筛选");
            text.addActionListener(event -> stopCellEditing());
            editor.add(text, BorderLayout.CENTER);
            editor.add(options, BorderLayout.EAST);
        }

        @Override
        public Object getCellEditorValue() {
            return text.getText();
        }

        @Override
        public Component getTableCellEditorComponent(JTable owner, Object value, boolean selected, int row, int col) {
            field = rowModel.items.get(owner.convertRowIndexToModel(row));
            String type = attr(field, "dataType");
            original = Objects.toString(value, "");
            text.setText(original);
            candidates = List.of();
            refreshOpenChoices = () -> {};
            int revision = ++editRevision;
            Element selectedField = field;
            // 等 JTable 安装编辑控件后再加载，旧结果不能覆盖正在编辑的下一行。
            // Load once JTable has installed the editor and discard results from a previous edit.
            SwingUtilities.invokeLater(() -> {
                if (revision != editRevision || table.getEditorComponent() != editor) return;
                text.requestFocusInWindow();
                loadCandidates(selectedField, type, revision);
            });
            return editor;
        }

        private void loadCandidates(Element field, String type, int revision) {
            loadRefInfo(items -> {
                if (revision != editRevision || table.getEditorComponent() != editor) return;
                Set<String> typeNames = new java.util.HashSet<>();
                for (String name : List.of(type, attr(field, "typeName"), attr(field, "typeDisplayName"))) {
                    if (!name.isBlank()) typeNames.add(name.toLowerCase(Locale.ROOT));
                }
                document.nodes().stream().filter(node -> type.equals(attr(node, "id"))).forEach(node -> {
                    if (!attr(node, "fullClassName").isBlank())
                        typeNames.add(attr(node, "fullClassName").toLowerCase(Locale.ROOT));
                    if (!attr(node, "name").isBlank()) typeNames.add(attr(node, "name").toLowerCase(Locale.ROOT));
                });
                if (referenceMatches != null) referenceMatches.matches(type).forEach(match -> {
                    if (match.className != null) typeNames.add(match.className.toLowerCase(Locale.ROOT));
                    if (match.code != null) typeNames.add(match.code.toLowerCase(Locale.ROOT));
                });
                candidates = BmfRefInfoCatalog.ordered(items, typeNames);
                refreshOpenChoices.run();
            });
        }

        private List<BmfRefInfoCatalog.Entry> referenceChoices() {
            Map<String, BmfRefInfoCatalog.Entry> available = new java.util.LinkedHashMap<>();
            String type = attr(field, "dataType");
            // 文件中的参照与数据库目录合并，离线时仍可选已有的元数据参照。
            // Merge file-defined references with the database catalog so known choices also work offline.
            addFileChoice(available, original, "当前字段");
            for (Element entity : document.nodes()) {
                if (type.equals(attr(entity, "id")) && entity.element("canzhaolist") != null) {
                    entity.element("canzhaolist").elements("canzhao").forEach(ref ->
                            addFileChoice(available, attr(ref, "name"), "当前 BMF"));
                }
            }
            addReferenceFileChoices(available, type, "工程");
            candidates.forEach(item -> available.putIfAbsent(item.name, item));
            addReferenceFileChoices(available, type, "NC HOME");
            return new ArrayList<>(available.values());
        }

        private void showCandidates() {
            String input = text.getText();
            String keyword = input.equals(original) ? "" : input;

            // 弹层自带搜索框：可检索全部候选（不再只限于原先的 16 项），输入即时过滤名称/编码/模块。
            // The popup owns a search field so the whole catalog stays searchable, not just the old 16 items.
            JBTextField filter = new JBTextField();
            filter.getEmptyText().setText("输入名称 / 编码 / 模块筛选");
            DefaultListModel<BmfRefInfoCatalog.Entry> model = new DefaultListModel<>();
            JList<BmfRefInfoCatalog.Entry> list = new com.intellij.ui.components.JBList<BmfRefInfoCatalog.Entry>(model) {
                @Override public void updateUI() {
                    if (UIManager.get("ListUI") == null) setUI(new BasicListUI());
                    else super.updateUI();
                }
            };
            JPanel content = new JPanel(new BorderLayout(JBUI.scale(4), JBUI.scale(4)));
            // 使用 IDEA 弹层管理搜索框焦点。 Let the IDE popup keep the search field focused.
            var popup = com.intellij.openapi.ui.popup.JBPopupFactory.getInstance()
                    .createComponentPopupBuilder(content, filter).setRequestFocus(true)
                    .setCancelOnClickOutside(true).createPopup();
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setCellRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> source, Object value, int index,
                                                              boolean selected, boolean focus) {
                    super.getListCellRendererComponent(source, value, index, selected, focus);
                    if (value instanceof BmfRefInfoCatalog.Entry)
                        setText(((BmfRefInfoCatalog.Entry) value).toString());
                    return this;
                }
            });
            Consumer<BmfRefInfoCatalog.Entry> apply = choice -> {
                if (choice == null || table.getEditorComponent() != editor) return;
                popup.cancel();
                text.setText(choice.name);
                stopCellEditing();
            };
            list.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent event) {
                    if (event.getButton() == MouseEvent.BUTTON1) apply.accept(list.getSelectedValue());
                }
            });
            list.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent event) {
                    if (event.getKeyCode() == KeyEvent.VK_ENTER) apply.accept(list.getSelectedValue());
                }
            });
            CardLayout cards = new CardLayout();
            JPanel results = new JPanel(cards);
            JBScrollPane scroll = new JBScrollPane(list);
            scroll.setPreferredSize(JBUI.size(320, 240));
            results.add(scroll, "list");
            JBLabel empty = new JBLabel(loadingRefInfo ? "正在读取参照目录…" : "没有匹配参照，可手动输入");
            empty.setEnabled(false);
            empty.setHorizontalAlignment(SwingConstants.CENTER);
            results.add(empty, "empty");

            // 按当前搜索词排序并过滤全部候选，最多展示 200 条，避免大目录卡住 UI。
            // Rank and filter the full catalog, capped at 200 rows so a large catalog stays responsive.
            Runnable refill = () -> {
                NcSearchQuery query = new NcSearchQuery(filter.getText());
                List<BmfRefInfoCatalog.Entry> shown = referenceChoices().stream()
                        .map(item -> Map.entry(item, query.score(item.name, item.code, item.module)))
                        .filter(scored -> scored.getValue() >= 0)
                        .sorted(Map.Entry.<BmfRefInfoCatalog.Entry, Integer>comparingByValue(Comparator.reverseOrder()))
                        .limit(200).map(Map.Entry::getKey).collect(java.util.stream.Collectors.toList());
                model.clear();
                shown.forEach(model::addElement);
                empty.setText(loadingRefInfo ? "正在读取参照目录…" : "没有匹配参照，可手动输入");
                cards.show(results, shown.isEmpty() ? "empty" : "list");
                if (!shown.isEmpty()) list.setSelectedIndex(0);
            };
            filter.getDocument().addDocumentListener(new DocumentAdapter() {
                @Override
                protected void textChanged(@NotNull DocumentEvent event) {
                    refill.run();
                }
            });
            filter.addActionListener(event -> {
                BmfRefInfoCatalog.Entry selected = list.getSelectedValue();
                if (selected != null) apply.accept(selected);
            });
            filter.setText(keyword); // 继承单元格里已输入的关键字，保持原有预过滤行为。
            refill.run();

            content.add(filter, BorderLayout.NORTH);
            content.add(results, BorderLayout.CENTER);
            refreshOpenChoices = () -> { if (popup.isVisible()) refill.run(); };
            popup.showUnderneathOf(options);
        }

        private void addReferenceFileChoices(Map<String, BmfRefInfoCatalog.Entry> choices, String type, String source) {
            if (referenceMatches == null) return;
            referenceMatches.matches(type).stream().filter(match -> source.equals(match.source))
                    .forEach(match -> match.referenceNames().forEach(name -> addFileChoice(choices, name, source)));
        }

        private void addFileChoice(Map<String, BmfRefInfoCatalog.Entry> choices, String name, String source) {
            if (!name.isBlank()) choices.putIfAbsent(name, new BmfRefInfoCatalog.Entry(name, "", source, ""));
        }
    }

    static class ChoiceEditor<T> extends AbstractCellEditor implements TableCellEditor {
        final JButton choice = new JButton();
        private final List<T> values;
        private T value;

        ChoiceEditor(List<T> values, Function<T, String> label) {
            this.values = values;
            choice.setHorizontalAlignment(SwingConstants.LEFT);
            choice.addActionListener(event -> {
                Consumer<T> apply = selected -> {
                    value = selected;
                    stopCellEditing();
                };
                showOptions(options(), label, apply);
            });
        }

        List<T> options() {
            return values;
        }

        void showOptions(List<T> options, Function<T, String> label, Consumer<T> apply) {
            choiceMenu(options, label, apply).show(choice, 0, choice.getHeight());
        }

        @Override
        public Object getCellEditorValue() {
            return value;
        }

        @Override
        public Component getTableCellEditorComponent(JTable owner, Object current, boolean selected, int row, int col) {
            value = null;
            choice.setText(Objects.toString(current, "") + "  ▾");
            return choice;
        }
    }

    private final class TypeEditor extends ChoiceEditor<PropertyDataTypeEnum> {
        private final JPanel editor = new JPanel(new BorderLayout());
        private Element field;

        TypeEditor() {
            super(BmfFieldEditing.baseTypes(), PropertyDataTypeEnum::getTypeDisplayName);
            choice.setToolTipText("选择基础类型");
            editor.add(choice, BorderLayout.CENTER);
            JButton reference = button("…", () -> {
                Element selected = field;
                cancelCellEditing();
                SwingUtilities.invokeLater(() -> chooseReference(selected));
            });
            reference.getAccessibleContext().setAccessibleName("选择引用类型");
            reference.setToolTipText("搜索并选择实体、枚举或业务接口");
            // 压窄引用按钮：宽度锁到省略号大小，高度仍随 BorderLayout 拉伸到行高。
            reference.setMargin(new java.awt.Insets(0, 2, 0, 2));
            java.awt.Dimension small = new java.awt.Dimension(JBUI.scale(20), JBUI.scale(20));
            reference.setPreferredSize(small);
            reference.setMinimumSize(small);
            reference.setMaximumSize(new java.awt.Dimension(JBUI.scale(20), Integer.MAX_VALUE));
            editor.add(reference, BorderLayout.EAST);
        }

        @Override
        public Component getTableCellEditorComponent(JTable source, Object current, boolean selected, int row,
                                                     int col) {
            super.getTableCellEditorComponent(source, current, selected, row, col);
            field = rowModel.items.get(source.convertRowIndexToModel(row));
            return editor;
        }
    }


    private static final class NodeForm extends DialogWrapper {
        private final boolean enumeration;
        private final JBTextField name = new JBTextField(28);
        private final JBTextField label = new JBTextField(28);
        private final JBTextField table = new JBTextField(28);
        private final JBTextField className = new JBTextField(36);
        private final JCheckBox primaryKey = new JCheckBox("同时建立主键字段", true);
        private Runnable onOk = () -> { };

        NodeForm(Project project, boolean enumeration) {
            super(project);
            setModal(false);
            this.enumeration = enumeration;
            setTitle("新增" + (enumeration ? "枚举" : "实体"));
            setOKButtonText("应用");
            init();
        }

        @Override
        protected void doOKAction() {
            super.doOKAction();
            if (getExitCode() == OK_EXIT_CODE) onOk.run();
        }

        void setOnOk(Runnable onOk) {
            this.onOk = onOk != null ? onOk : () -> { };
        }

        @Override
        protected JComponent createCenterPanel() {
            DialogForm form = new DialogForm();
            form.addField("名称", name);
            form.addField("显示名", label);
            if (!enumeration) form.addField("表名", table);
            form.addField("Java 类名", className);
            if (!enumeration) form.addRow(primaryKey);
            form.setPreferredSize(JBUI.size(760, 520));
            return form;
        }

        @Override
        protected ValidationInfo doValidate() {
            if (!identifier(name())) return new ValidationInfo("请输入有效的名称", name);
            if (label().isEmpty()) return new ValidationInfo("请输入显示名称", label);
            if (!enumeration && !identifier(table())) {
                return new ValidationInfo("请输入有效的表名", table);
            }
            if (!className().isEmpty() && !className().matches("[A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)*")) {
                return new ValidationInfo("请输入有效的 Java 类名", className);
            }
            return null;
        }

        String name() {
            return name.getText().trim();
        }

        String label() {
            return label.getText().trim();
        }

        String table() {
            return table.getText().trim();
        }

        String className() {
            return className.getText().trim();
        }
    }

    /** 画板关闭时注销双向定位监听，避免会话持有已销毁面板。由 BmfFileEditor.dispose 调用。 */
    void dispose() {
        if (session != null) session.removeSelectionListener(xmlSelectionListener);
    }
}
