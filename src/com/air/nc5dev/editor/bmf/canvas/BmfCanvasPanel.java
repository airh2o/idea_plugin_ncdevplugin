package com.air.nc5dev.editor.bmf.canvas;

import com.air.nc5dev.editor.bmf.clipboard.BmfFieldClipboard;
import com.air.nc5dev.editor.bmf.database.BmfDatabaseDiff;
import com.air.nc5dev.editor.bmf.database.BmfDatabaseDiffDialog;
import com.air.nc5dev.editor.bmf.database.BmfDatabaseMetadata;
import com.air.nc5dev.editor.bmf.database.BmfPasteUniqueness;
import com.air.nc5dev.editor.bmf.generation.BmfCanvasCodeGeneration;
import com.air.nc5dev.editor.bmf.generation.BmfGeneratedFilesDialog;
import com.air.nc5dev.editor.bmf.publish.ncc.BmfLcdpDialog;
import com.air.nc5dev.editor.bmf.publish.ncc.BmfLcdpPlan;
import com.air.nc5dev.editor.bmf.publish.metadata.BmfDatabaseOperationDialog;
import com.air.nc5dev.editor.bmf.publish.metadata.BmfOfficialOperations;
import com.air.nc5dev.editor.bmf.publish.generate_nc6.BmfSwingPublishDialog;
import com.air.nc5dev.editor.bmf.reference.BmfRefInfoCatalog;
import com.air.nc5dev.editor.bmf.reference.BmfReferenceNavigation;
import com.air.nc5dev.editor.bmf.validation.BmfMetadataLint;
import com.air.nc5dev.editor.bmf.validation.BmfMetadataLintDialog;
import com.air.nc5dev.editor.common.CanvasSideRail;
import com.air.nc5dev.editor.common.SwingDefaults;
import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.ImportTableFieldsDialog;
import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.air.nc5dev.ui.compoment.TableColumnWidths;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.NcSearchQuery;
import com.air.nc5dev.util.PinyinSearchUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.meta.BmfAttributePath;
import com.air.nc5dev.util.meta.BmfReferenceLookup;
import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.air.nc5dev.vo.meta.PropertyDTO;
import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.progress.*;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.JBPopupListener;
import com.intellij.openapi.ui.popup.LightweightWindowEvent;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.*;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.dom4j.Element;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.plaf.basic.BasicListUI;
import javax.swing.plaf.basic.BasicPopupMenuSeparatorUI;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.event.*;
import java.beans.PropertyChangeListener;
import java.util.List;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

import static com.air.nc5dev.editor.bmf.canvas.BmfCanvasDocument.*;

/**
 * 编辑器画板直接操作独立文档模型，节点、属性和表格联动。
 * The canvas edits its own document model and keeps the graph, inspector, and table in sync.
 */
final class BmfCanvasPanel extends JPanel {
    // 主题缺少 Swing UI 委托时先补齐，否则画板内字段初始化器里的 JComboBox/JBList 会在构造期抛 Error。
    static {
        SwingDefaults.install();
    }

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
        private Runnable okAction = () -> {
        };
        /**
         * 返回 boolean 的确认回调：返回 false（新增失败）时不关闭弹框，保留用户输入。
         */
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

        /**
         * 批量新增等场景：回调返回 true 才关闭弹框，返回 false 时弹框保持打开。
         */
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

    /**
     * 非模态提示框：显示消息 + 「确定」，不阻断流程。替代模态 Messages.showWarningDialog/showErrorDialog。
     */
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

    /**
     * 非模态输入框：确认后把文本交给 onText，取消则不调用。替代模态 Messages.showInputDialog。
     */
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
    /** 画板显式保存入口，由 BmfFileEditor 注入真正写盘逻辑；Ctrl+S 与右键菜单共用。 */
    private final Runnable saveDraftAction;
    private final BmfCanvasGraph graph;
    private final DefaultListModel<Element> outlineModel = new DefaultListModel<>();
    private final JList<Element> outline = createOutlineList(outlineModel);
    private final RowModel rowModel = new RowModel();
    /**
     * 属性/枚举行拖拽排序状态：按住左键拖动已选行，松开后按落点重排。
     */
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
    /** 工具栏默认数据源提示：悬浮显示连接详情。 */
    private final JBLabel defaultSourceLabel = new JBLabel();
    private final JButton readTable = button("根据数据库表拉取字段…", this::importFields);
    private final JButton compareDatabase = button("对比数据库差异…", this::compareDatabase);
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

    /**
     * 布局状态：停靠 / 收起 / 最大化。悬浮能力留到 P1 扩展。
     */
    private enum PanelState {DOCKED, COLLAPSED, MAXIMIZED}

    private enum PanelId {NAV, DETAILS, INSPECTOR, CANVAS}

    private static final String SPLIT_NAV_KEY = "nc.bmf.canvas.split.nav";
    private static final String SPLIT_INSPECTOR_KEY = "nc.bmf.canvas.split.inspector";
    private static final String SPLIT_VERTICAL_KEY = "nc.bmf.canvas.split.vertical";
    private static final String PANEL_STATE_KEY_PREFIX = "nc.bmf.canvas.state.";
    /** 属性列表"固定名称列"开关；默认勾选，持久化到项目 PropertiesComponent。 */
    private static final String FREEZE_NAME_COLUMNS_KEY = "nc.bmf.canvas.freeze.name.columns";
    /** 冻结表保留的视图列数：字段模式为图标/名称/显示名称，枚举模式为枚举值/显示名/描述。 */
    private static final int FROZEN_COLUMN_COUNT = 3;
    private static final float DEFAULT_NAV_PROPORTION = 0.17f;
    private static final float DEFAULT_INSPECTOR_PROPORTION = 0.80f;
    private static final float DEFAULT_VERTICAL_PROPORTION = 0.54f;

    private PanelState navState;
    private PanelState detailsState;
    private PanelState inspectorState;
    private PanelState canvasState;
    private JPanel workspace;
    private JPanel navigation;
    private JPanel tools;
    private JButton zoomButton;
    private PanelHeader navHeader;
    private PanelHeader detailsHeader;
    private PanelHeader inspectorHeader;
    private JPanel navRail;
    private JPanel detailsRail;
    private JPanel inspectorRail;
    private JPanel rightRail;
    private JPanel inspector;
    private JComponent canvasArea;
    private JPanel grid;
    private JBSplitter vertical;
    private JBSplitter details;
    private JBSplitter layout;
    private JPanel collapsedPlaceholder;
    private boolean applyingLayout;
    private boolean layoutDisposed;
    private float navProportion;
    private float inspectorProportion;
    private float verticalProportion;
    private NcSearchQuery fieldQuery = new NcSearchQuery("");
    private List<? extends RowSorter.SortKey> previousFieldSort = List.of();
    private final JBTable table = new AutoFitJBTable(rowModel) {
        @Override
        protected void processMouseEvent(MouseEvent event) {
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
                    try {
                        finishRowDrag();
                    } finally {
                        resetRowDrag();
                    }
                    return;
                }
                super.processMouseEvent(press);
            }
            super.processMouseEvent(event);
        }

        @Override
        protected void processMouseMotionEvent(MouseEvent event) {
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
    /** 属性列表水平滚动时固定在左侧的冻结表（共享 rowModel / RowSorter / SelectionModel）。 */
    private JTable frozenTable;
    /** 承载主表 + 冻结表的滚动容器；冻结表作为 rowHeaderView 由 JScrollPane 原生同步垂直滚动。 */
    private JBScrollPane fieldScroll;
    /** 冻结表表头的左上角容器：强制与主表表头等高，宽度仍由冻结列宽实时决定。 */
    private JPanel frozenHeaderCorner;
    /** 是否固定名称/显示名称列；从 PropertiesComponent 读回，默认 true。 */
    private boolean freezeNameColumns = true;

    private Element selection;
    /**
     * 与独立 XML视图共享的会话：双向定位跳转通道。
     */
    private final BmfEditorSession session;
    /**
     * 抑制回环：响应 XML视图定位而 select 时，不再把选中广播回去。
     */
    private final AtomicBoolean applyingRemoteSelection = new AtomicBoolean(false);
    /**
     * XML视图光标定位到某节点 → 画板反向选中。
     */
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
                   BooleanSupplier activeEditor, BooleanSupplier unsaved, Runnable saveDraftAction) {
        super(new BorderLayout(0, JBUI.scale(8)));
        this.project = project;
        this.file = file;
        this.document = document;
        this.changed = changed;
        this.activeEditor = activeEditor;
        this.unsaved = unsaved;
        this.saveDraftAction = saveDraftAction;
        // 读取"固定名称列"开关，默认 true（勾选）。
        this.freezeNameColumns = PropertiesComponent.getInstance(project).getBoolean(FREEZE_NAME_COLUMNS_KEY, true);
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
        tools.add(button("元数据体检…", this::lintMetadata));
        tools.add(button("发布元数据…", "按官方逻辑把当前 BMF 元数据发布到数据库",
                () -> openDatabaseOperation(BmfOfficialOperations.Operation.PUBLISH)));
        tools.add(button("重新加载元数据信息", "清空所有元数据读取缓存 重新读取整个缓存", this::confirmReloadMetadata));
        // 缩放使用轻量菜单，避免创建依赖 ScrollBarUI 的 Swing 下拉列表。
        // Use a lightweight zoom menu to avoid creating a Swing combo popup that needs ScrollBarUI.
        zoomButton = new JButton("100% ▾");
        zoomButton.setToolTipText("缩放画板，也可按住 Ctrl 用鼠标滚轮以 1% 步进调整");
        zoomButton.addActionListener(event -> choiceMenu(List.of(50, 65, 80, 100, 125, 150, 200),
                percent -> percent + "%", graph::setZoom).show(zoomButton, 0, zoomButton.getHeight()));
        graph.setZoomListener(percent -> zoomButton.setText(percent + "% ▾"));
        tools.add(new JBLabel("缩放"));
        tools.add(zoomButton);
        // 工具栏提示当前默认数据源；悬浮提示引导用户到 配置NC HOME 弹框的数据源下拉框里选择并保存为最优先。
        updateDefaultSourceLabel();
        tools.add(defaultSourceLabel);
        // 真正的保存按钮：点击走统一入口 saveDraft（commitCell + saveDraftAction），与右键保存、Ctrl+S 完全一致。
        tools.add(button("保存", "保存当前 BMF 草稿（等同右键保存）", this::saveDraft));
        add(tools, BorderLayout.NORTH);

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
        navHeader = createPanelHeader("模型对象",
                () -> togglePanelCollapsed(PanelId.NAV),
                () -> togglePanelMaximized(PanelId.NAV),
                this::resetLayout);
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
        // “固定名称列”开关已并入表格工具栏的“更多 ▾”菜单，不再占用独立按钮。
        grid = new JPanel(new BorderLayout(0, JBUI.scale(5)));
        detailsHeader = createPanelHeader("属性列表",
                () -> togglePanelCollapsed(PanelId.DETAILS),
                () -> togglePanelMaximized(PanelId.DETAILS),
                this::resetLayout);
        detailsHeader.setTitleComponent(detailTitle);
        grid.add(detailsHeader, BorderLayout.NORTH);
        JPanel fields = new JPanel(new BorderLayout(0, JBUI.scale(5)));
        fields.add(gridTools, BorderLayout.NORTH);
        // 属性表放进显式字段的滚动容器：主表作为 viewport，冻结表作为 rowHeaderView，
        // 垂直滚动由 JScrollPane 原生同步；两表共享 rowModel / RowSorter / SelectionModel。
        fieldScroll = new JBScrollPane(table);
        // 保持默认策略：只有列真实宽于视口时才显示水平滚动条；枚举表列少时不应出现多余滚动条。
        fieldScroll.setHorizontalScrollBarPolicy(JBScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        frozenTable = createFrozenTable();
        fields.add(fieldScroll, BorderLayout.CENTER);
        fieldTab = fields;
        grid.add(detailTabs, BorderLayout.CENTER);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setFillsViewportHeight(true);
        // 冻结表与主表共用行选择模型：在任一侧点选、多选都保持同一批行高亮。
        frozenTable.setSelectionModel(table.getSelectionModel());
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
                try {
                    if (dragging) finishRowDrag();
                } finally {
                    resetRowDrag();
                }
            }
        });
        table.addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseDragged(MouseEvent event) {
                updateRowDrag(event);
            }
        });
        table.getEmptyText().setText("当前节点暂无字段或枚举值");

        vertical = new JBSplitter(true, DEFAULT_VERTICAL_PROPORTION);
        canvasArea = graphWithTools();
        vertical.setFirstComponent(canvasArea);
        vertical.setSecondComponent(grid);
        details = new JBSplitter(false, DEFAULT_INSPECTOR_PROPORTION);
        details.setFirstComponent(vertical);
        buildInspector(details);
        layout = new JBSplitter(false, 1f - DEFAULT_NAV_PROPORTION);
        layout.setFirstComponent(details);
        layout.setSecondComponent(navigation);

        // 不依赖 2021.2 不确定的 setMinProportion/setHonorComponentsMinimumSize，
        // 统一用 minimumSize + proportion 属性监听兜底，保证 2021.2.1~2026 编译与行为兼容。
        navigation.setMinimumSize(JBUI.size(100, 80));
        grid.setMinimumSize(JBUI.size(320, 120));
        inspector.setMinimumSize(JBUI.size(220, 120));
        collapsedPlaceholder = new JPanel();
        collapsedPlaceholder.setMinimumSize(JBUI.size(0, 0));
        navProportion = DEFAULT_NAV_PROPORTION;
        inspectorProportion = DEFAULT_INSPECTOR_PROPORTION;
        verticalProportion = DEFAULT_VERTICAL_PROPORTION;
        installSplitterConstraints(layout, 0.65f, 0.92f, value -> navProportion = 1f - value);
        installSplitterConstraints(details, 0.62f, 0.88f, value -> inspectorProportion = value);
        installSplitterConstraints(vertical, 0.20f, 0.80f, value -> verticalProportion = value);

        workspace = new JPanel(new BorderLayout());
        navRail = CanvasSideRail.create("‹", "展开模型列表",
                () -> setPanelState(PanelId.NAV, PanelState.DOCKED));
        inspectorRail = CanvasSideRail.create("‹", "展开右侧属性",
                () -> setPanelState(PanelId.INSPECTOR, PanelState.DOCKED));
        detailsRail = CanvasSideRail.create("⌃", "展开下方属性列表",
                () -> setPanelState(PanelId.DETAILS, PanelState.DOCKED));
        rightRail = CanvasSideRail.stack(navRail, inspectorRail, detailsRail);

        JButton resetLayout = button("恢复默认布局", this::resetLayout);
        resetLayout.setToolTipText("恢复三块面板的默认比例、展开状态与停靠布局");
        tools.add(resetLayout);

        try {
            loadSplitProportions();
            loadLayoutState();
        } catch (Throwable ignored) {
            // 布局偏好不可用时使用默认状态，不影响画板打开。
            navProportion = DEFAULT_NAV_PROPORTION;
            inspectorProportion = DEFAULT_INSPECTOR_PROPORTION;
            verticalProportion = DEFAULT_VERTICAL_PROPORTION;
            navState = PanelState.DOCKED;
            detailsState = PanelState.DOCKED;
            inspectorState = PanelState.DOCKED;
            canvasState = PanelState.DOCKED;
        }
        applyLayoutState();
        add(workspace, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        rebuildOutline();
        select(outlineModel.isEmpty() ? null : outlineModel.get(0), false);
        refreshReferences(false);
        lastSnapshot = document.snapshot();
        installShortcuts();
    }

    /** 当前工程的最高优先级默认数据源；读取失败时返回 null，不影响画板打开。 */
    private NCDataSourceVO currentDefaultSource() {
        try {
            List<NCDataSourceVO> sources = NCPropXmlUtil.readDataSources(project);
            int index = NCPropXmlUtil.getDefaultDataSourceIndex(project, sources);
            return index >= 0 && index < sources.size() ? sources.get(index) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 刷新工具栏默认源提示；悬浮提示固定为引导语，指向 配置NC HOME 弹框里的数据源下拉框。 */
    private void updateDefaultSourceLabel() {
        // 悬浮提示按用户要求固定为原文，画板内不做选择/保存动作。
        defaultSourceLabel.setToolTipText("配置NCHOME弹框数据源下拉框选择要用的数据源 确定 后保存为最优先");
        NCDataSourceVO source = currentDefaultSource();
        if (source == null) {
            defaultSourceLabel.setText("默认源：未配置");
            return;
        }
        defaultSourceLabel.setText("默认源：" + Objects.toString(source.getDataSourceName(), ""));
    }

    // Ctrl+S 保存 / Ctrl+Z 撤销 / Ctrl+Y（含 Ctrl+Shift+Z）重做 / Ctrl+F 查找节点，全局作用于画板焦点链。
    // Save, undo/redo and find shortcuts active across the canvas focus hierarchy.
    private void installShortcuts() {
        int ctrl = InputEvent.CTRL_DOWN_MASK;
        // Ctrl+S 用 WHEN_IN_FOCUSED_WINDOW 注册：焦点落在画板内任意子组件（表格单元格、搜索框、属性编辑区）时都能命中，
        // 不再单纯依赖 IDEA 全局 SaveAllAction 经 AnActionListener 转调——那条链路在画板焦点下并不稳定。
        // Use the highest-priority InputMap condition so every child component of the canvas is covered.
        registerAction("bmf.save", KeyStroke.getKeyStroke(KeyEvent.VK_S, ctrl), new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                // 加固：原 isDescendingFrom(focus, this) 只要焦点短暂离开画板（工具窗、弹层、XML视图页签、
                // 对话框）就直接放弃保存，是"时好时坏"的主因。现在放宽为——只有当焦点明确落在"另一个"
                // BmfCanvasPanel 里时才让位（分屏场景）；焦点在本画板任意子件或画板外都照常保存。
                // 链路B的 ManualSave 与本链路最终都调 BmfFileEditor.save()，其 saving AtomicBoolean
                // 保证重复触发只写一次盘，因此放宽不会重复写盘。
                Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                if (focus != null) {
                    BmfCanvasPanel owner = (BmfCanvasPanel) SwingUtilities.getAncestorOfClass(
                            BmfCanvasPanel.class, focus);
                    if (owner != null && owner != BmfCanvasPanel.this) return;
                }
                saveDraft();
            }
        }, JComponent.WHEN_IN_FOCUSED_WINDOW);
        registerAction("bmf.undo", KeyStroke.getKeyStroke(KeyEvent.VK_Z, ctrl), new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                undo();
            }
        });
        registerAction("bmf.redo", KeyStroke.getKeyStroke(KeyEvent.VK_Y, ctrl), new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                redo();
            }
        });
        registerAction("bmf.redo2", KeyStroke.getKeyStroke(KeyEvent.VK_Z, ctrl | InputEvent.SHIFT_DOWN_MASK),
                new AbstractAction() {
                    @Override
                    public void actionPerformed(java.awt.event.ActionEvent e) {
                        redo();
                    }
                });
        registerAction("bmf.find", KeyStroke.getKeyStroke(KeyEvent.VK_F, ctrl), new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                openSearch();
            }
        });
    }

    private void registerAction(String name, KeyStroke stroke, Action action) {
        registerAction(name, stroke, action, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
    }

    /** 可指定 InputMap 条件；保存用 WHEN_IN_FOCUSED_WINDOW 覆盖画板内全部子组件的焦点。 */
    private void registerAction(String name, KeyStroke stroke, Action action, int condition) {
        getActionMap().put(name, action);
        getInputMap(condition).put(stroke, name);
    }

    /** 统一保存入口：先提交正在编辑的单元格，再交给编辑器写盘。Ctrl+S 与右键菜单共用同一方法。 */
    private void saveDraft() {
        if (!commitCell()) return;
        saveDraftAction.run();
    }

    // 布局状态机与持久化实现集中在文件末尾，避免与表格/参照编辑区域耦合。

    // 某些 IDEA 沙箱/主题下 UIManager 缺少这些 Swing UI key，裸 JComboBox 弹层、
    // JPopupMenu 分隔线在构造时会抛 “no ComponentUI class for ...”。只在缺失时补，
    // 不覆盖平台已安装的 Darcula UI。
    static void ensureSwingUiKeys() {
        SwingDefaults.install();
    }

    private static void registerUiIfMissing(String key, Class<?> uiClass) {
        if (UIManager.get(key) == null) UIManager.put(key, uiClass.getName());
    }

    static <T> JList<T> createOutlineList(ListModel<T> model) {
        return new JList<T>(model) {
            @Override
            public void updateUI() {
                // JList 构造时就会调用 updateUI，主题切换期间也可能暂时缺少 ListUI。
                if (UIManager.get(getUIClassID()) == null) {
                    setUI(new BasicListUI());
                    return;
                }
                super.updateUI();
            }
        };
    }

    // 右侧属性区与三块面板标题条统一在文件末尾 buildWideDetails/createPanelHeader 中装配。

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
        palette.add(button("生成 Java…", "生成实体的VO类等", () -> generateArtifacts(true)));
        palette.add(button("建表 SQL…", "生成实体的建表sql或直接执行", () -> generateArtifacts(false)));
        palette.add(button("代码定制:重量端(NC6系列)节点…", "这个和NC6的Uapstiudio官方开发工具的发布节点功能一样", this::publishSwingNode));
        if (BmfLcdpDialog.supports(project)) {
            for (BmfLcdpPlan.Kind kind : BmfLcdpPlan.Kind.values()) {
                palette.add(button(kind + "…", kind.getDesc(), () -> {
                    if (commitCell()) {
                        BmfLcdpDialog.open(project, file, kind, document::snapshot);
                    }
                }));
            }
        }
        palette.add(new JBLabel("关联关系"));
        for (BmfCanvasRelations.Tool tool : BmfCanvasRelations.Tool.values()) {
            palette.add(button(tool.label, () -> setRelationTool(tool)));
        }
        JPanel paletteArea = new JPanel(new BorderLayout());
        JPanel expanded = new JPanel(new BorderLayout());
        JPanel rail = CanvasSideRail.create("‹", "展开画板工具", () -> {
            paletteArea.removeAll();
            paletteArea.add(expanded, BorderLayout.CENTER);
            paletteArea.revalidate();
            paletteArea.repaint();
        });
        JButton collapse = button("收起工具 ›", () -> {
            paletteArea.removeAll();
            paletteArea.add(rail, BorderLayout.CENTER);
            rail.setVisible(true);
            paletteArea.revalidate();
            paletteArea.repaint();
        });
        collapse.setToolTipText("收起画板工具");
        expanded.add(collapse, BorderLayout.NORTH);
        expanded.add(palette, BorderLayout.CENTER);
        paletteArea.add(expanded, BorderLayout.CENTER);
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
            @Override
            protected void textChanged(DocumentEvent e) {
                if (!searchBar.isVisible()) return;
                runNodeSearch();
            }
        });
        java.awt.event.KeyAdapter keys = new java.awt.event.KeyAdapter() {
            @Override
            public void keyPressed(java.awt.event.KeyEvent e) {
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
        addRowMenuItem(menu, canvasState == PanelState.MAXIMIZED ? "还原画布布局" : "最大化画布", this::toggleCanvasMaximize,
                true);
        addRowMenuItem(menu, "元数据体检…", this::lintMetadata, true);
        JMenuItem generateJava = new JMenuItem("生成 Java 源代码…");
        generateJava.addActionListener(event -> generateArtifacts(true));
        menu.add(generateJava);
        JMenuItem generateSql = new JMenuItem("生成建表语句…");
        generateSql.addActionListener(event -> generateArtifacts(false));
        menu.add(generateSql);
        menu.add(menuSeparator());
        JMenuItem reload = new JMenuItem("重新加载元数据信息");
        reload.addActionListener(event -> confirmReloadMetadata());
        menu.add(reload);
        for (BmfOfficialOperations.Operation operation : BmfOfficialOperations.Operation.values()) {
            JMenuItem item = new JMenuItem(operation.label + "…");
            item.addActionListener(event -> openDatabaseOperation(operation));
            menu.add(item);
        }
        // 保存放到右键菜单，点击走与 Ctrl+S 完全相同的保存入口。
        menu.add(menuSeparator());
        addRowMenuItem(menu, "保存", this::saveDraft, file.isWritable());
        return menu;
    }

    /** 打开数据库元数据操作对话框（发布/强制发布/删除），右键菜单与顶部工具栏共用。 */
    private void openDatabaseOperation(BmfOfficialOperations.Operation operation) {
        BmfDatabaseOperationDialog.open(project, file, operation,
                BmfDatabaseOperationDialog.targetLabel(attr(document.root, "displayName"),
                        attr(document.root, "name"), file.getName()),
                activeEditor, unsaved, (result, target) -> {
                    status.setText(result);
                    refreshReferences(true, false, false, target);
                });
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

    private void publishSwingNode() {
        if (commitCell()) BmfSwingPublishDialog.open(project, file, document.snapshot(), document::snapshot);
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
                // 生成范围默认当前选中实体/枚举，也可以切到全部；Lombok 模式用注解代替 get/set 文本。
                // Default to the selected entity/enum, allow switching to all, and let Lombok replace accessors.
                Element current = selection != null && (isEntity(selection) || isEnum(selection)) ? selection : null;
                String currentId = current == null ? null : attr(current, "id");
                String currentLabel = current == null ? "" : BmfCanvasDocument.label(current);
                new BmfGeneratedFilesDialog(project, "生成 Java 源代码",
                        options -> BmfCanvasCodeGeneration.javaFiles(document, options.lombok,
                                options.all || currentId == null ? null : Set.of(currentId)),
                        currentId != null, currentLabel, file).show();
            } else {
                String name = attr(document.root, "name").replaceAll("[^A-Za-z0-9_-]", "_");
                // 方言在预览弹框里切换，每次切换都按当前草稿重新生成。
                // The dialect is chosen in the preview dialog and regenerates from the current draft each time.
                new BmfGeneratedFilesDialog(project, name.isBlank() ? "metadata" : name,
                        dialect -> BmfCanvasCodeGeneration.ddlPlan(document, dialect)).show();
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
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) return false;
        if (frozenTable != null && frozenTable.isEditing() && !frozenTable.getCellEditor().stopCellEditing())
            return false;
        return detailViews.commit();
    }

    boolean isEditing() {
        return table.isEditing() || (frozenTable != null && frozenTable.isEditing()) || detailViews.isEditing();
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

    /**
     * XML视图光标移动到某元素 → 在画板中按持久 id 找到对应节点并选中（不回播，避免回环）。
     */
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

    /**
     * 在画板模型里按持久 id 查找节点或字段；字段 id 与节点 id 均可能命中。
     */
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

    /**
     * 创建冻结表：与主表共享 rowModel / RowSorter / SelectionModel 的轻量 JTable。
     * 只显示最左侧 3 个视图列（字段模式为 图标/名称/显示名称），垂直滚动由 JScrollPane 的 rowHeader 原生同步。
     * 不安装 TableColumnWidths，列宽在 configureFrozenColumns 中从主表复制，避免双表自动适配互相干扰。
     */
    private JTable createFrozenTable() {
        ensureSwingUiKeys();
        JTable frozen = new JTable(rowModel) {
            @Override
            public JPopupMenu getComponentPopupMenu() {
                return hasRowActions() ? createRowMenu() : null;
            }

            @Override
            public String getToolTipText(java.awt.event.MouseEvent event) {
                int row = rowAtPoint(event.getPoint());
                int column = columnAtPoint(event.getPoint());
                if (row < 0 || column < 0) return null;
                // 图标列在主表中被冻结后已从主表列模型移除，主键/属性提示放到冻结表这里。
                if (isFieldSelection() && convertColumnIndexToModel(column) == 0) {
                    int modelRow = convertRowIndexToModel(row);
                    // 结构重建/首次渲染瞬间 sorter 映射可能与 items 不同步，越界直接忽略 tooltip。
                    if (modelRow < 0 || modelRow >= rowModel.items.size()) return null;
                    Element item = rowModel.items.get(modelRow);
                    return isPrimaryField(item) ? "主键" : "属性";
                }
                Object value = getValueAt(row, column);
                return value == null ? null : value.toString();
            }
        };
        frozen.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        frozen.setFillsViewportHeight(true);
        // 右键先选中行再弹菜单，和主表保持一致；行拖拽排序仍由主表负责。
        frozen.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                if (!SwingUtilities.isRightMouseButton(event) && !event.isPopupTrigger()) return;
                JTable source = BmfCanvasPanel.this.frozenTable;
                if (source == null) return;
                int row = source.rowAtPoint(event.getPoint());
                if (row >= 0 && !source.isRowSelected(row) && commitCell()) source.setRowSelectionInterval(row, row);
            }
        });
        return frozen;
    }

    /** 在列模型中按模型列下标查找 TableColumn；列顺序变化时视图下标不可靠。 */
    private static TableColumn columnByModelIndex(JTable target, int modelIndex) {
        TableColumnModel columns = target.getColumnModel();
        for (int i = 0; i < columns.getColumnCount(); i++) {
            TableColumn column = columns.getColumn(i);
            if (column.getModelIndex() == modelIndex) return column;
        }
        return null;
    }

    /**
     * 每次表格结构变化后重建冻结列，必须在 fireTableStructureChanged/fitNow 之后调用：
     * 1) 两表都移除隐藏的 rank 列；2) 冻结表只留前 3 列并从主表复制列宽；
     * 3) 从主表视图移除这 3 列避免重复；4) 共享排序器/选择模型并挂载 rowHeader。
     * 枚举模式（非字段选择）不冻结，保持完整列，避免仅剩 1 列可编辑。
     */
    private void configureFrozenColumns() {
        if (frozenTable == null || fieldScroll == null) return;
        // 隐藏的相关度列不参与展示：两表都按模型下标移除。
        TableColumn mainRank = columnByModelIndex(table, rowModel.rankColumn());
        if (mainRank != null) table.removeColumn(mainRank);
        TableColumn frozenRank = columnByModelIndex(frozenTable, rowModel.rankColumn());
        if (frozenRank != null) frozenTable.removeColumn(frozenRank);

        boolean freeze = freezeNameColumns && isFieldSelection();
        if (!freeze) {
            setFrozenRowHeaderSafely(null);
            setFrozenCornerHeader(null);
            if (frozenTable.getRowSorter() != null) frozenTable.setRowSorter(null);
            return;
        }

        // 在主表移除冻结列之前复制列宽与行高，保证两表左右视觉一致。
        int totalWidth = 0;
        for (int model = 0; model < FROZEN_COLUMN_COUNT; model++) {
            TableColumn source = columnByModelIndex(table, model);
            TableColumn target = columnByModelIndex(frozenTable, model);
            if (source == null || target == null) continue;
            int width = source.getPreferredWidth() > 0 ? source.getPreferredWidth() : source.getWidth();
            if (width <= 0) width = JBUI.scale(model == 0 ? 30 : 120);
            target.setWidth(width);
            target.setPreferredWidth(width);
            target.setMinWidth(width);
            target.setMaxWidth(width);
            totalWidth += width;
        }
        // 冻结表只保留前 3 个模型列；结构变化后列模型被重建，这里从尾到头裁剪。
        while (frozenTable.getColumnModel().getColumnCount() > FROZEN_COLUMN_COUNT) {
            frozenTable.removeColumn(frozenTable.getColumnModel().getColumn(
                    frozenTable.getColumnModel().getColumnCount() - 1));
        }
        // 主表移除这 3 列，水平滚动区只展示其余列，避免与冻结表重复。
        for (int model = FROZEN_COLUMN_COUNT - 1; model >= 0; model--) {
            TableColumn column = columnByModelIndex(table, model);
            if (column != null) table.removeColumn(column);
        }
        frozenTable.setRowHeight(table.getRowHeight());
        // 关键：共享同一 RowSorter 保证视图行号一致，共享 SelectionModel 保证点选同步。
        frozenTable.setRowSorter(table.getRowSorter());
        frozenTable.setSelectionModel(table.getSelectionModel());
        frozenTable.setPreferredScrollableViewportSize(new Dimension(Math.max(1, totalWidth), 1));
        setFrozenRowHeaderSafely(frozenTable);
        // 冻结表自己的表头从不显示（JScrollPane 只渲染主表 columnHeaderView），
        // 必须挂到左上角才能看到“图标/名称/显示名称”三列标题。
        setFrozenCornerHeader(frozenTable.getTableHeader());
    }

    /**
     * 安全设置冻结列表头视图：JScrollPane.getRowHeader() 在从未 setRowHeaderView 时返回 null，
     * 禁止链式 .getView() 解引用——构造阶段首次 refreshRows 就会走到这里，否则直接 NPE。
     * view 为 null 表示卸载冻结列；此时若尚未挂过 rowHeader，就不必创建空 viewport。
     */
    private void setFrozenRowHeaderSafely(Component view) {
        if (fieldScroll == null) return;
        JViewport header = fieldScroll.getRowHeader();
        if (header == null) {
            if (view != null) fieldScroll.setRowHeaderView(view);
            return;
        }
        if (header.getView() != view) fieldScroll.setRowHeaderView(view);
    }

    /**
     * 把冻结表自己的 JTableHeader 挂到 JScrollPane 左上角，否则两列标题永远不可见。
     * 用轻量 JPanel 包装：宽度跟冻结列实际 preferredWidth 实时变化，高度强制与主表表头一致；
     * 避免直接 JTableHeader.setPreferredSize() 把宽度钉死导致列宽变化后表头错位。
     * corner 为 null 时清除组件，用于关闭冻结 / 枚举模式，防止残留空表头。
     */
    private void setFrozenCornerHeader(Component corner) {
        if (fieldScroll == null) return;
        if (corner == null) {
            if (fieldScroll.getCorner(JScrollPane.UPPER_LEFT_CORNER) != null) {
                fieldScroll.setCorner(JScrollPane.UPPER_LEFT_CORNER, null);
            }
            frozenHeaderCorner = null;
            return;
        }
        if (frozenHeaderCorner == null
                || fieldScroll.getCorner(JScrollPane.UPPER_LEFT_CORNER) != frozenHeaderCorner) {
            final Component header = corner;
            frozenHeaderCorner = new JPanel(new BorderLayout(0, 0)) {
                @Override
                public Dimension getPreferredSize() {
                    Dimension natural = header.getPreferredSize();
                    JViewport mainPort = fieldScroll == null ? null : fieldScroll.getColumnHeader();
                    Component mainHeader = mainPort == null ? null : mainPort.getView();
                    int height = mainHeader == null ? natural.height : mainHeader.getPreferredSize().height;
                    return new Dimension(natural.width, height);
                }
            };
            frozenHeaderCorner.add(header, BorderLayout.CENTER);
            fieldScroll.setCorner(JScrollPane.UPPER_LEFT_CORNER, frozenHeaderCorner);
        }
        frozenHeaderCorner.revalidate();
        frozenHeaderCorner.repaint();
    }

    /**
     * 数据加载完成后把字段表钉死在 AUTO_RESIZE_OFF，并让滚动容器按真实列宽重算水平滚动条。
     *
     * <p>TableColumnWidths.Sizing.updateResizeMode()（TableColumnWidths.java:155-166）会在表格显示后
     * 按「列 preferredWidth 总和 vs 视口宽度」动态切换 autoResizeMode。数据未就绪/初始 fit 阶段若判定
     * 列宽小于等于视口，会切成 AUTO_RESIZE_LAST_COLUMN；该模式把列压缩填满视口，使表宽恒等于视口，
     * JScrollPane 因此永远判定不需要水平滚动条。用户拖列宽/双击表头触发 columnMarginChanged 后才会
     * 重新 fit 切回 OFF，这正是「初始看不到滚动条、动一下才出现」的根因。
     *
     * <p>这里在 fitNow（异步 invokeLater）之后排队的 invokeLater 中重新 assert OFF，并 revalidate
     * 滚动容器，让 ScrollPaneLayout 按真实列宽决定水平滚动条显隐。不修改 TableColumnWidths 全局类，
     * 缩小影响面；枚举表列少、列宽总和不超过视口时，OFF 模式下表宽小于视口，也不会出现多余滚动条。
     */
    private void assertFieldTableScrollWidth() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(this::assertFieldTableScrollWidth);
            return;
        }
        forceFieldTableResizeOff();
        if (fieldScroll != null) {
            JViewport viewport = fieldScroll.getViewport();
            if (viewport != null) {
                viewport.revalidate();
                viewport.repaint();
            }
            fieldScroll.revalidate();
            fieldScroll.repaint();
        }
        // revalidate 可能同步触发一次 resize 回调，再钉一次，保证落到探针里的是最终状态。
        forceFieldTableResizeOff();
        probeFieldTableScrollbar();
    }

    private void forceFieldTableResizeOff() {
        if (table.getAutoResizeMode() != JTable.AUTO_RESIZE_OFF) {
            table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        }
    }

    /**
     * 运行时探针：启动 IDEA 时加 -Dnc.bmf.debug.scroll=true，把滚动条判定数据写进 IDEA 日志，
     * 便于核对「模式=OFF / 列宽总和>视口 / 水平滚动条可见」而不只靠肉眼。默认关闭，不产生日志开销。
     */
    private void probeFieldTableScrollbar() {
        if (!Boolean.getBoolean("nc.bmf.debug.scroll") || fieldScroll == null) return;
        int preferred = 0;
        for (int i = 0; i < table.getColumnCount(); i++) {
            preferred += table.getColumnModel().getColumn(i).getPreferredWidth();
        }
        JViewport viewport = fieldScroll.getViewport();
        int extent = viewport == null ? -1 : viewport.getExtentSize().width;
        JScrollBar horizontal = fieldScroll.getHorizontalScrollBar();
        LogUtil.LOGGER.info("[BMF-SCROLL-PROBE] mode=" + table.getAutoResizeMode()
                + " (AUTO_RESIZE_OFF=" + JTable.AUTO_RESIZE_OFF + ")"
                + " columnCount=" + table.getColumnCount()
                + " preferredWidthSum=" + preferred
                + " viewportExtentWidth=" + extent
                + " horizontalPolicy=" + fieldScroll.getHorizontalScrollBarPolicy()
                + " horizontalVisible=" + (horizontal != null && horizontal.isVisible()));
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
        // 依据当前开关重建冻结列（必须在列宽计算完成后裁列）。
        configureFrozenColumns();
        // fitNow / TableColumnWidths 的 fit 是异步的：数据未就绪阶段它可能把 resize 模式临时切成
        // AUTO_RESIZE_LAST_COLUMN，导致 JScrollPane 永远认为不需要水平滚动条。这里在 fit 之后
        // 重新钉回 AUTO_RESIZE_OFF 并 revalidate，让水平滚动条按真实列宽重新计算显隐。
        assertFieldTableScrollWidth();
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
        // 表格行右键也能保存，复用画板统一入口。
        menu.add(menuSeparator());
        addRowMenuItem(menu, "保存", this::saveDraft, file.isWritable());
        // 显示选项从独立的“列设置”按钮搬到这里：不依赖任何行选中状态，字段表格显示即可用。
        // 用 JMenuItem + ☑/☐ 文字前缀而非 JCheckBoxMenuItem，规避部分 JBR/主题缺少
        // CheckBoxMenuItemUI 时勾选项渲染/点击失效的问题（用户实测原按钮点不开）。
        menu.add(menuSeparator());
        JMenuItem freezeToggle = new JMenuItem((freezeNameColumns ? "☑ " : "☐ ") + "固定名称列");
        freezeToggle.setToolTipText("水平滚动时保持左侧 图标 / 名称 / 显示名称 三列可见");
        freezeToggle.addActionListener(event -> {
            freezeNameColumns = !freezeNameColumns;
            PropertiesComponent.getInstance(project).setValue(FREEZE_NAME_COLUMNS_KEY, freezeNameColumns);
            refreshRows();
        });
        menu.add(freezeToggle);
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

    /**
     * 找下一个未占用的自定义项序号，供单个新增与批量新增共用。
     */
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

    /**
     * 返回是否成功写入；失败时返回 false 让弹框保持打开，输入不丢失。
     */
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
                setOKButtonText("查询并对比差异");
                init();
            }

            @Override
            protected JComponent createCenterPanel() {
                DialogForm form = new DialogForm();
                form.addField("数据库", connections, TemporaryDatabaseDialog.selectorButton(project, connections));
                form.addRow(new JBLabel("文件版本 " + fileVersion + " · 对比结果先进入草稿，可勾选应用"));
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
        status.setText("正在读取数据库组件结构…");
        // 比对期间允许继续编辑；差异在拿到快照后用最新草稿现算，避免引用已失效的节点。
        // Keep editing during the query; the diff is computed from the latest draft once the snapshot arrives.
        new Task.Backgroundable(project, "读取数据库元数据快照", true) {
            private BmfDatabaseMetadata.Snapshot snapshot;
            private Map<String, String> refLabels = Map.of();

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    indicator.checkCanceled();
                    snapshot = BmfDatabaseMetadata.snapshot(project, source, id);
                    indicator.checkCanceled();
                    Set<String> ids = new LinkedHashSet<>();
                    collectReferenceIds(document.nodes(), ids);
                    collectReferenceIds(snapshot.document.nodes(), ids);
                    if (!ids.isEmpty()) {
                        indicator.checkCanceled();
                        try {
                            BmfReferenceLookup.Result result =
                                    BmfReferenceLookup.load(project, file, ids, indicator);
                            Map<String, String> labels = new LinkedHashMap<>();
                            for (String refId : ids) labels.put(refId, readableRefLabel(refId, result));
                            refLabels = labels;
                        } catch (ProcessCanceledException canceled) {
                            throw canceled;
                        } catch (Exception error) {
                            // 引用标签只是展示增强，查询失败时退回原始 refId，不影响差异对比。
                            LogUtil.error("解析 BMF 引用标签失败", error);
                            refLabels = Map.of();
                        }
                    }
                } catch (ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException(error.getMessage(), error);
                }
            }

            private void collectReferenceIds(List<Element> nodes, Set<String> ids) {
                for (Element node : nodes) {
                    if (!BmfCanvasDocument.isReference(node)) continue;
                    String refId = attr(node, "refId").trim();
                    if (!refId.isEmpty()) ids.add(refId);
                }
            }

            private String readableRefLabel(String refId, BmfReferenceLookup.Result result) {
                List<BmfReferenceLookup.Match> matches = result.matches(refId);
                if (matches.isEmpty()) return refId;
                BmfReferenceLookup.Match match = matches.get(0);
                for (String candidate : new String[]{match.name, match.code, match.className}) {
                    if (candidate != null && !candidate.trim().isEmpty()) return candidate.trim();
                }
                return refId;
            }

            @Override
            public void onSuccess() {
                if (!activeEditor.getAsBoolean() || !commitCell()) return;
                long currentVersion = BmfDatabaseMetadata.versionNumber(attr(document.root, "version"), "文件");
                boolean newer = snapshot.version > currentVersion;
                List<BmfDatabaseDiff.Change> changes;
                try {
                    changes = BmfDatabaseDiff.compare(document, snapshot.document,
                            refId -> refLabels.getOrDefault(refId, refId));
                } catch (RuntimeException error) {
                    LogUtil.error("对比数据库 BMF 失败", error);
                    status.setText("对比失败：" + error.getMessage());
                    return;
                }
                if (changes.isEmpty()) {
                    status.setText("数据库版本 " + snapshot.version + " · 文件版本 " + currentVersion + " · 无结构差异");
                    return;
                }
                status.setText("数据库版本 " + snapshot.version + " · 文件版本 " + currentVersion + " · 发现 "
                        + changes.size() + " 项差异");
                BmfDatabaseDiffDialog.open(project, changes, newer, BmfCanvasPanel.this::locateField,
                        dialog -> applyDatabaseDiff(snapshot, dialog));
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

    /**
     * 应用勾选的字段差异；新增项按原合并逻辑追加，删除类差异不执行。
     */
    private void applyDatabaseDiff(BmfDatabaseMetadata.Snapshot snapshot, BmfDatabaseDiffDialog dialog) {
        if (!activeEditor.getAsBoolean() || !commitCell()) return;
        int applied = BmfDatabaseDiff.apply(document, dialog.selected());
        int merged = 0;
        if (dialog.mergeAdditions()) {
            try {
                BmfCanvasDocument.Additions additions = document.mergeDatabaseAdditions(snapshot.document,
                        snapshot.version);
                merged = additions.entities + additions.enums + additions.fields + additions.enumValues;
            } catch (RuntimeException error) {
                status.setText("合并新增项失败：" + error.getMessage());
            }
        }
        if (applied == 0 && merged == 0) {
            status.setText("没有应用任何差异");
            return;
        }
        markChanged();
        rebuildOutline();
        // 属性面板也要跟着刷新：选中实体时走 select，未选中时只重建字段表。
        if (selection != null) select(selection, false);
        else refreshRows();
        refreshReferences(false);
        status.setText("已覆盖 " + applied + " 项字段差异" + (merged > 0 ? "、合并 " + merged + " 项新增" : "")
                + " · Ctrl+S 保存");
    }

    /**
     * 元数据体检：建表/Java 生成相关问题一次性列出，可定位、可一键修复。
     */
    private void lintMetadata() {
        if (!commitCell()) return;
        List<BmfMetadataLint.Issue> issues;
        try {
            issues = BmfMetadataLint.check(document);
        } catch (RuntimeException error) {
            showNotice("体检失败：" + error.getMessage(), "元数据体检");
            return;
        }
        if (issues.isEmpty()) status.setText("元数据体检通过 · 未发现建表/Java 生成问题");
        BmfMetadataLintDialog.open(project, issues, this::locateField, this::applyLintFixes);
    }

    private void applyLintFixes(List<BmfMetadataLint.Issue> fixes) {
        int done = 0;
        for (BmfMetadataLint.Issue issue : fixes) {
            try {
                issue.fix.run();
                done++;
            } catch (RuntimeException ignored) {
                // 修复动作只做属性写入，失败时保持其余项继续。
            }
        }
        if (done == 0) return;
        markChanged();
        rebuildOutline();
        if (selection != null) select(selection, false);
        else refreshRows();
        refreshReferences(false);
        status.setText("已修复 " + done + " 项 · Ctrl+S 保存");
    }

    /**
     * 体检/差异双击定位：选中所属实体，并把字段行滚动到可见位置。
     */
    private void locateField(Element node, Element field) {
        if (node == null || !document.nodes().contains(node)) return;
        select(node, true);
        if (field == null) return;
        int index = rowModel.items.indexOf(field);
        if (index < 0) return;
        int view = table.convertRowIndexToView(index);
        if (view < 0) return;
        table.setRowSelectionInterval(view, view);
        table.scrollRectToVisible(table.getCellRect(view, 0, true));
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
            // 记录当前选中行，新增后把新字段移到它后面；无选中行时保持追加到末尾。
            Element anchor = selectedItem();
            int anchorIndex = anchor == null ? -1 : document.items(selection).indexOf(anchor);
            Element field = document.addField(selection, name, label, type);
            if (anchorIndex >= 0 && field != null) {
                BmfFieldEditing.moveTo(document.items(selection), Set.of(field), anchorIndex + 1);
            }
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

    /**
     * 返回是否成功写入；失败时返回 false 让弹框保持打开，输入不丢失。
     */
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

    /**
     * 拖拽插入线呼吸动画：定时推进相位并重绘表格。
     */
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

    /**
     * 松开左键：把拖拽的行移动到落点位置（视图行换算为模型下标）。
     */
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
        if (global) BmfRefInfoCatalog.load(project, true, items -> {
        });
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
                if (force && reportStatus && activeEditor.getAsBoolean() && revision == referenceRequest)
                    status.setText("已取消元数据扫描");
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

    /**
     * XML 视图直接编辑后应用到画板：先安全校验，记录一次撤销点，再走统一的 restore + 全量重建。
     */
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
        if (!selectedId.isEmpty())
            java.util.stream.Stream.concat(document.nodes().stream(), document.relations().stream())
                    .filter(node -> selectedId.equals(attr(node, "id"))).findFirst().ifPresent(node -> select(node,
                            false));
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
        return button(label, label, action);
    }

    private static JButton button(String label, String toolTipText, Runnable action) {
        JButton button = new JButton(label);
        button.setToolTipText(toolTipText);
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
                try {
                    if (!BmfFieldEditing.changeType(document, item, value)) {
                        // 没有真正写进草稿时立刻重画该格，避免界面显示新类型而草稿仍是旧类型，
                        // 让用户误以为已改好（保存后重新打开又变回旧类型）。
                        // Repaint when nothing was written so the grid never shows a type the draft lacks.
                        fireTableCellUpdated(row, column);
                        return;
                    }
                } catch (IllegalArgumentException error) {
                    status.setText(error.getMessage());
                    fireTableCellUpdated(row, column);
                    return;
                }
            } else if (isFieldSelection()) {
                try {
                    if (!BmfFieldEditing.editCell(items, item, key, value.toString())) return;
                } catch (IllegalArgumentException error) {
                    status.setText(error.getMessage());
                    fireTableCellUpdated(row, column);
                    return;
                }
                // 单向同步：用户编辑“名称”后，把同一个值按字段编码约定（trim + 小写）
                // 写进“字段名称”列。走 editCell 复用其校验/规范化，不直接 attr 赋值。
                // editCell 只改 Element，不回调 setValueAt，因此不会递归；主表与冻结表共享
                // rowModel，下面只通知一次，两表都会刷新。
                if ("name".equals(key)) {
                    try {
                        BmfFieldEditing.editCell(items, item, "fieldName", value.toString());
                    } catch (IllegalArgumentException error) {
                        // 字段名称重复等校验失败不能回滚已成功写入的名称，只提示并保留原值。
                        status.setText(error.getMessage());
                    }
                    fireTableCellUpdated(row, fieldColumn("fieldName"));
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
        private Runnable refreshOpenChoices = () -> {
        };

        RefNameEditor() {
            options.setToolTipText("从参照目录选择；弹层内可按名称 / 编码 / 类名 / 表名 / 拼音筛选");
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
            refreshOpenChoices = () -> {
            };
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

            // 弹层自带搜索框：可检索全部候选（不再只限于原先的 16 项），输入即时过滤名称/编码/模块/类型与拼音。
            // The popup owns a search field so the whole catalog stays searchable, not just the old 16 items.
            JBTextField filter = new JBTextField();
            filter.getEmptyText().setText("输入名称 / 编码 / 类名 / 表名 / 拼音筛选");
            filter.setToolTipText("按名称、编码、模块、元数据类型筛选；支持中文、全拼与拼音首字母，↑↓ 选择、Enter 确认、Esc 关闭");
            DefaultListModel<BmfRefInfoCatalog.Entry> model = new DefaultListModel<>();
            registerUiIfMissing("ListUI", BasicListUI.class);
            JList<BmfRefInfoCatalog.Entry> list = new JBList<>(model);
            JPanel content = new JPanel(new BorderLayout(JBUI.scale(4), JBUI.scale(4)));
            // 使用 IDEA 弹层管理搜索框焦点。 Let the IDE popup keep the search field focused.
            JBPopup popup = JBPopupFactory.getInstance()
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
                    if (event.getButton() != MouseEvent.BUTTON1) return;
                    // 只有点在真实的候选行上才落值，点在空白处不做处理。
                    // Only a click on a real row applies a value; clicks on the blank area are ignored.
                    int index = list.locationToIndex(event.getPoint());
                    if (index < 0 || index >= model.getSize()) return;
                    Rectangle bounds = list.getCellBounds(index, index);
                    if (bounds == null || !bounds.contains(event.getPoint())) return;
                    list.setSelectedIndex(index);
                    apply.accept(model.getElementAt(index));
                }
            });
            list.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent event) {
                    if (event.getKeyCode() == KeyEvent.VK_ENTER) {
                        apply.accept(list.getSelectedValue());
                        event.consume();
                    } else if (event.getKeyCode() == KeyEvent.VK_ESCAPE) {
                        popup.cancel();
                        event.consume();
                    }
                }
            });
            CardLayout cards = new CardLayout();
            JPanel results = new JPanel(cards);
            JBScrollPane scroll = new JBScrollPane(list);
            // 限高避免候选很多时弹层撑满屏幕，超出部分滚动查看。
            // Cap the height so a large catalog scrolls instead of covering the whole canvas.
            scroll.setPreferredSize(JBUI.size(420, 320));
            results.add(scroll, "list");
            JBLabel empty = new JBLabel(loadingRefInfo ? "正在查找候选…" : "无匹配项，可手动输入参照名称");
            empty.setEnabled(false);
            empty.setHorizontalAlignment(SwingConstants.CENTER);
            results.add(empty, "empty");
            // 候选仍在异步装载时给出提示；装载完成后 refreshOpenChoices 会自动重新过滤。
            // Show a hint while the catalog is still loading; refill runs again once it arrives.
            JBLabel pending = new JBLabel(loadingRefInfo ? "正在查找候选…" : "");
            pending.setEnabled(false);

            // 按当前搜索词排序并过滤全部候选，名称/模块/类型都扩展出拼音形态，
            // 因此中文、全拼、拼音首字母都能命中；列表按需绘制并可滚动，不再截断前 16 条。
            // Rank and filter the whole catalog; Chinese columns are extended with pinyin forms so
            // Chinese, full pinyin and initials all match. The list is virtualized and scrolls, so no rows
            // are truncated any more.
            Runnable refill = () -> {
                // 当前 BMF 里的对象额外补充显示名/类名/表名，让这些字段也能参与筛选。
                // Coordinates known to the current BMF contribute label/class/table text to the match.
                Map<String, String> localText = new java.util.HashMap<>();
                for (Element node : document.nodes()) {
                    String nodeName = attr(node, "name");
                    if (nodeName.isBlank()) continue;
                    localText.put(nodeName, PinyinSearchUtil.searchable(BmfCanvasDocument.label(node) + " "
                            + attr(node, "tableName") + " " + attr(node, "fullClassName")));
                }
                NcSearchQuery query = new NcSearchQuery(filter.getText());
                List<BmfRefInfoCatalog.Entry> shown = referenceChoices().stream()
                        .map(item -> Map.<BmfRefInfoCatalog.Entry, Integer>entry(item,
                                query.score(PinyinSearchUtil.searchable(item.name),
                                        item.code, PinyinSearchUtil.searchable(item.module),
                                        PinyinSearchUtil.searchable(item.type),
                                        Objects.toString(localText.get(item.name), ""))))
                        .filter(scored -> scored.getValue() >= 0)
                        .sorted(Map.Entry.<BmfRefInfoCatalog.Entry, Integer>comparingByValue(Comparator.reverseOrder()))
                        .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toList());
                model.clear();
                shown.forEach(model::addElement);
                empty.setText(loadingRefInfo ? "正在查找候选…" : "无匹配项，可手动输入参照名称");
                pending.setText(loadingRefInfo ? "正在查找候选…" : "");
                cards.show(results, shown.isEmpty() ? "empty" : "list");
                if (!shown.isEmpty()) list.setSelectedIndex(0);
            };
            filter.getDocument().addDocumentListener(new DocumentAdapter() {
                @Override
                protected void textChanged(@NotNull DocumentEvent event) {
                    refill.run();
                }
            });
            // 键盘操作在搜索框里完成：↑↓ 移动候选、Enter 确认、Esc 关闭。
            // Keyboard support lives in the search field: arrows move, Enter applies, Esc closes.
            filter.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent event) {
                    int code = event.getKeyCode();
                    if (code == KeyEvent.VK_DOWN || code == KeyEvent.VK_UP) {
                        moveSelection(list, code == KeyEvent.VK_DOWN ? 1 : -1);
                        event.consume();
                    } else if (code == KeyEvent.VK_ESCAPE) {
                        popup.cancel();
                        event.consume();
                    }
                }
            });
            filter.addActionListener(event -> {
                // 有候选时确认当前项；没有候选时直接关闭并保留手输内容。
                // Apply the highlighted row, or close and keep the typed text when nothing matches.
                BmfRefInfoCatalog.Entry selected = list.getSelectedValue();
                if (selected != null) apply.accept(selected);
                else popup.cancel();
            });
            filter.setText(keyword); // 继承单元格里已输入的关键字，保持原有预过滤行为。
            refill.run();

            content.add(filter, BorderLayout.NORTH);
            content.add(results, BorderLayout.CENTER);
            content.add(pending, BorderLayout.SOUTH);
            refreshOpenChoices = () -> {
                if (popup.isVisible()) refill.run();
            };
            // 关闭后断开刷新回调与候选数据，避免弹层的组件被长期持有。
            // Drop the refresh callback and row data on close so the popup components are not retained.
            popup.addListener(new JBPopupListener() {
                @Override
                public void onClosed(@NotNull LightweightWindowEvent event) {
                    refreshOpenChoices = () -> {
                    };
                    model.clear();
                }
            });
            popup.showUnderneathOf(options);
        }

        /**
         * 在候选列表内上下移动选中项，越界时停在首尾。 Move the list selection within bounds.
         */
        private void moveSelection(JList<BmfRefInfoCatalog.Entry> list, int delta) {
            int size = list.getModel().getSize();
            if (size == 0) return;
            int index = Math.max(0, Math.min(size - 1, list.getSelectedIndex() + delta));
            list.setSelectedIndex(index);
            list.ensureIndexIsVisible(index);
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
        private Runnable onOk = () -> {
        };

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
            this.onOk = onOk != null ? onOk : () -> {
            };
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

    /**
     * 画板关闭时写回布局偏好并注销双向定位监听，避免会话持有已销毁面板。由 BmfFileEditor.dispose 调用。
     */
    void dispose() {
        if (layoutDisposed) return;
        layoutDisposed = true;
        persistSplitProportions();
        persistLayoutState();
        if (session != null) session.removeSelectionListener(xmlSelectionListener);
    }

    /**
     * 装配右侧属性区的标题条和属性表单。
     */
    private void buildInspector(JBSplitter detailsSplitter) {
        inspector = new JPanel(new BorderLayout());
        inspectorHeader = createPanelHeader("属性",
                () -> togglePanelCollapsed(PanelId.INSPECTOR),
                () -> togglePanelMaximized(PanelId.INSPECTOR),
                this::resetLayout);
        inspector.add(inspectorHeader, BorderLayout.NORTH);
        inspector.add(properties, BorderLayout.CENTER);
        detailsSplitter.setSecondComponent(inspector);

    }

    /**
     * 创建三块面板共用的标题条；所有按钮均在运行时创建，避免 JRebel 热更新残留旧实例。
     */
    private PanelHeader createPanelHeader(String title, Runnable onCollapse, Runnable onMaximize,
                                          Runnable onRestoreDefault) {
        return new PanelHeader(title, onCollapse, onMaximize, onRestoreDefault);
    }

    /**
     * 统一标题条：标题、收起/展开、最大化/还原、恢复默认布局。
     */
    private static final class PanelHeader extends JPanel {
        private JComponent titleComponent;
        private final JButton collapseButton;
        private final JButton maximizeButton;

        PanelHeader(String title, Runnable onCollapse, Runnable onMaximize, Runnable onRestoreDefault) {
            super(new BorderLayout(JBUI.scale(8), 0));
            titleComponent = new JBLabel(title);
            add(titleComponent, BorderLayout.CENTER);

            JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0));
            JButton restoreButton = new JButton("复位");
            restoreButton.setToolTipText("恢复默认布局");
            restoreButton.addActionListener(event -> onRestoreDefault.run());
            actions.add(restoreButton);

            collapseButton = new JButton("收起");
            collapseButton.addActionListener(event -> onCollapse.run());
            actions.add(collapseButton);

            maximizeButton = new JButton("最大化");
            maximizeButton.addActionListener(event -> onMaximize.run());
            actions.add(maximizeButton);
            add(actions, BorderLayout.EAST);
        }

        void setTitleComponent(JComponent component) {
            if (titleComponent != null) remove(titleComponent);
            titleComponent = component;
            add(titleComponent, BorderLayout.CENTER);
            revalidate();
            repaint();
        }

        void refresh(PanelState state) {
            PanelState safeState = state == null ? PanelState.DOCKED : state;
            boolean maximized = safeState == PanelState.MAXIMIZED;
            boolean collapsed = safeState == PanelState.COLLAPSED;
            collapseButton.setEnabled(!maximized);
            collapseButton.setText(collapsed ? "展开" : "收起");
            collapseButton.setToolTipText(collapsed ? "展开此面板" : "收起此面板");
            maximizeButton.setText(maximized ? "还原" : "最大化");
            maximizeButton.setToolTipText(maximized ? "还原画板布局" : "最大化此面板");
        }
    }

    /**
     * 统一状态入口：最大化全局互斥，任何变更立即持久化并重建布局。
     */
    private void setPanelState(PanelId id, PanelState state) {
        PanelState safeState = state == null ? PanelState.DOCKED : state;
        if (safeState == PanelState.MAXIMIZED) {
            // 只清除其它最大化状态，保留 COLLAPSED，还原后恢复用户之前的收起布局。
            if (navState == PanelState.MAXIMIZED) navState = PanelState.DOCKED;
            if (detailsState == PanelState.MAXIMIZED) detailsState = PanelState.DOCKED;
            if (inspectorState == PanelState.MAXIMIZED) inspectorState = PanelState.DOCKED;
            if (canvasState == PanelState.MAXIMIZED) canvasState = PanelState.DOCKED;
        }
        if (safeState == PanelState.COLLAPSED) {
            // 收起与最大化互斥，防御异常调用导致状态冲突。
            if (navState == PanelState.MAXIMIZED) navState = PanelState.DOCKED;
            if (detailsState == PanelState.MAXIMIZED) detailsState = PanelState.DOCKED;
            if (inspectorState == PanelState.MAXIMIZED) inspectorState = PanelState.DOCKED;
            if (canvasState == PanelState.MAXIMIZED) canvasState = PanelState.DOCKED;
        }
        switch (id) {
            case NAV:
                navState = safeState;
                break;
            case DETAILS:
                detailsState = safeState;
                break;
            case INSPECTOR:
                inspectorState = safeState;
                break;
            case CANVAS:
            default:
                canvasState = safeState == PanelState.COLLAPSED ? PanelState.DOCKED : safeState;
                break;
        }
        persistLayoutState();
        applyLayoutState();
    }

    private PanelState stateOf(PanelId id) {
        switch (id) {
            case NAV:
                return navState;
            case DETAILS:
                return detailsState;
            case INSPECTOR:
                return inspectorState;
            case CANVAS:
            default:
                return canvasState;
        }
    }

    private void togglePanelCollapsed(PanelId id) {
        PanelState current = stateOf(id);
        if (current == PanelState.MAXIMIZED) return;
        setPanelState(id, current == PanelState.COLLAPSED ? PanelState.DOCKED : PanelState.COLLAPSED);
    }

    private void togglePanelMaximized(PanelId id) {
        if (!commitCell()) return;
        setPanelState(id, stateOf(id) == PanelState.MAXIMIZED ? PanelState.DOCKED : PanelState.MAXIMIZED);
    }

    /**
     * 画布最大化入口，供右键菜单调用。
     */
    private void toggleCanvasMaximize() {
        togglePanelMaximized(PanelId.CANVAS);
    }

    private PanelId maximizedPanel() {
        if (navState == PanelState.MAXIMIZED) return PanelId.NAV;
        if (detailsState == PanelState.MAXIMIZED) return PanelId.DETAILS;
        if (inspectorState == PanelState.MAXIMIZED) return PanelId.INSPECTOR;
        if (canvasState == PanelState.MAXIMIZED) return PanelId.CANVAS;
        return null;
    }

    private JComponent componentOf(PanelId id) {
        switch (id) {
            case NAV:
                return navigation;
            case DETAILS:
                return grid;
            case INSPECTOR:
                return inspector;
            case CANVAS:
            default:
                return canvasArea;
        }
    }

    /**
     * 最大化前先从 splitter 摘下目标，避免同一组件同时挂在 splitter 与 workspace。
     */
    private void detachFromSplitter(PanelId id) {
        switch (id) {
            case NAV:
                layout.setSecondComponent(collapsedPlaceholder);
                break;
            case DETAILS:
                vertical.setSecondComponent(collapsedPlaceholder);
                break;
            case INSPECTOR:
                details.setSecondComponent(collapsedPlaceholder);
                break;
            case CANVAS:
            default:
                vertical.setFirstComponent(collapsedPlaceholder);
                break;
        }
    }

    /**
     * 单一布局入口：根据四块区域状态从基线重建 workspace 组件树。
     * 只改变固定组件的挂载位置与可见性，不重新创建，保留表格选中、编辑态、滚动位置与 splitter 比例。
     */
    private void applyLayoutState() {
        if (workspace == null || layout == null || details == null || vertical == null
                || rightRail == null
                || navHeader == null || detailsHeader == null || inspectorHeader == null) {
            return;
        }
        applyingLayout = true;
        try {
            PanelId maximized = maximizedPanel();

            // 先恢复三个 splitter 的完整组件引用与缓存比例，清除上一轮收起/最大化留下的占位。
            layout.setFirstComponent(details);
            layout.setSecondComponent(navigation);
            details.setFirstComponent(vertical);
            details.setSecondComponent(inspector);
            vertical.setFirstComponent(canvasArea);
            vertical.setSecondComponent(grid);
            layout.setProportion(1f - navProportion);
            details.setProportion(inspectorProportion);
            vertical.setProportion(verticalProportion);

            workspace.removeAll();
            workspace.add(layout, BorderLayout.CENTER);
            workspace.add(rightRail, BorderLayout.EAST);
            tools.setVisible(true);
            navRail.setVisible(false);
            detailsRail.setVisible(false);
            inspectorRail.setVisible(false);

            if (maximized != null) {
                JComponent target = componentOf(maximized);
                detachFromSplitter(maximized);
                workspace.removeAll();
                workspace.add(target, BorderLayout.CENTER);
                // 沿用旧行为：属性列表最大化时隐藏顶部工具栏，给表格更多空间。
                tools.setVisible(maximized != PanelId.DETAILS);
            } else {
                // 模型列表收起后，画板和属性区接管主区，展开入口统一留在右侧。
                if (navState == PanelState.COLLAPSED) {
                    layout.setFirstComponent(null);
                    workspace.remove(layout);
                    workspace.add(details, BorderLayout.CENTER);
                    navRail.setVisible(true);
                }
                // 右侧属性收起：释放 inspector 宽度，保留 details 比例供展开时恢复。
                if (inspectorState == PanelState.COLLAPSED) {
                    details.setSecondComponent(null);
                    inspectorRail.setVisible(true);
                }
                // 下方属性列表收起后释放高度，展开入口放进右侧栏。
                if (detailsState == PanelState.COLLAPSED) {
                    vertical.setSecondComponent(null);
                    detailsRail.setVisible(true);
                }
            }

            navHeader.refresh(navState);
            detailsHeader.refresh(detailsState);
            inspectorHeader.refresh(inspectorState);
            workspace.revalidate();
            workspace.repaint();
        } finally {
            applyingLayout = false;
        }
    }

    /**
     * 一键恢复默认比例、展开状态与停靠布局，并清除旧持久化值。
     */
    private void resetLayout() {
        if (!commitCell()) return;
        navState = PanelState.DOCKED;
        detailsState = PanelState.DOCKED;
        inspectorState = PanelState.DOCKED;
        canvasState = PanelState.DOCKED;
        navProportion = DEFAULT_NAV_PROPORTION;
        inspectorProportion = DEFAULT_INSPECTOR_PROPORTION;
        verticalProportion = DEFAULT_VERTICAL_PROPORTION;
        applyingLayout = true;
        try {
            layout.setProportion(1f - DEFAULT_NAV_PROPORTION);
            details.setProportion(DEFAULT_INSPECTOR_PROPORTION);
            vertical.setProportion(DEFAULT_VERTICAL_PROPORTION);
        } finally {
            applyingLayout = false;
        }
        clearLayoutPreferences();
        applyLayoutState();
    }

    private void loadSplitProportions() {
        PropertiesComponent propertiesComponent = PropertiesComponent.getInstance(project);
        navProportion = readProportion(propertiesComponent, SPLIT_NAV_KEY,
                DEFAULT_NAV_PROPORTION, 0.08f, 0.35f);
        inspectorProportion = readProportion(propertiesComponent, SPLIT_INSPECTOR_KEY,
                DEFAULT_INSPECTOR_PROPORTION, 0.62f, 0.88f);
        verticalProportion = readProportion(propertiesComponent, SPLIT_VERTICAL_KEY,
                DEFAULT_VERTICAL_PROPORTION, 0.20f, 0.80f);
        applyingLayout = true;
        try {
            layout.setProportion(1f - navProportion);
            details.setProportion(inspectorProportion);
            vertical.setProportion(verticalProportion);
        } finally {
            applyingLayout = false;
        }
    }

    private static float readProportion(PropertiesComponent propertiesComponent, String key,
                                        float defaultValue, float min, float max) {
        try {
            float value = Float.parseFloat(propertiesComponent.getValue(key, Float.toString(defaultValue)));
            if (!Float.isFinite(value)) return defaultValue;
            return Math.max(min, Math.min(max, value));
        } catch (NumberFormatException error) {
            return defaultValue;
        }
    }

    private void persistSplitProportions() {
        if (layout == null || details == null || vertical == null) return;
        try {
            PropertiesComponent propertiesComponent = PropertiesComponent.getInstance(project);
            // 直接读 Splitter.myProportion 的实时值，避免拖拽后缓存未及时更新导致写回旧比例。
            propertiesComponent.setValue(SPLIT_NAV_KEY, Float.toString(layout.getProportion()));
            propertiesComponent.setValue(SPLIT_INSPECTOR_KEY, Float.toString(details.getProportion()));
            propertiesComponent.setValue(SPLIT_VERTICAL_KEY, Float.toString(vertical.getProportion()));
        } catch (Throwable ignored) {
            // 布局偏好写回失败不影响编辑器关闭。
        }
    }

    private void loadLayoutState() {
        PropertiesComponent propertiesComponent = PropertiesComponent.getInstance(project);
        navState = readPanelState(propertiesComponent, "nav");
        detailsState = readPanelState(propertiesComponent, "details");
        inspectorState = readPanelState(propertiesComponent, "inspector");
        canvasState = readPanelState(propertiesComponent, "canvas");
        if (canvasState == PanelState.COLLAPSED) canvasState = PanelState.DOCKED;
        ensureSingleMaximized();
    }

    private static PanelState readPanelState(PropertiesComponent propertiesComponent, String name) {
        try {
            return PanelState.valueOf(propertiesComponent.getValue(PANEL_STATE_KEY_PREFIX + name,
                    PanelState.DOCKED.name()));
        } catch (IllegalArgumentException error) {
            return PanelState.DOCKED;
        }
    }

    /**
     * 防止手工修改配置导致多个面板同时最大化；保留第一个，其余降级为停靠。
     */
    private void ensureSingleMaximized() {
        PanelState[] states = {navState, detailsState, inspectorState, canvasState};
        boolean found = false;
        for (int i = 0; i < states.length; i++) {
            if (states[i] == PanelState.MAXIMIZED) {
                if (found) states[i] = PanelState.DOCKED;
                else found = true;
            }
        }
        navState = states[0];
        detailsState = states[1];
        inspectorState = states[2];
        canvasState = states[3];
    }

    private void persistLayoutState() {
        try {
            PropertiesComponent propertiesComponent = PropertiesComponent.getInstance(project);
            propertiesComponent.setValue(PANEL_STATE_KEY_PREFIX + "nav", navState.name());
            propertiesComponent.setValue(PANEL_STATE_KEY_PREFIX + "details", detailsState.name());
            propertiesComponent.setValue(PANEL_STATE_KEY_PREFIX + "inspector", inspectorState.name());
            propertiesComponent.setValue(PANEL_STATE_KEY_PREFIX + "canvas", canvasState.name());
        } catch (Throwable ignored) {
            // 布局状态写回失败不影响当前画板交互。
        }
    }

    private void clearLayoutPreferences() {
        try {
            PropertiesComponent propertiesComponent = PropertiesComponent.getInstance(project);
            propertiesComponent.unsetValue(SPLIT_NAV_KEY);
            propertiesComponent.unsetValue(SPLIT_INSPECTOR_KEY);
            propertiesComponent.unsetValue(SPLIT_VERTICAL_KEY);
            propertiesComponent.unsetValue(PANEL_STATE_KEY_PREFIX + "nav");
            propertiesComponent.unsetValue(PANEL_STATE_KEY_PREFIX + "details");
            propertiesComponent.unsetValue(PANEL_STATE_KEY_PREFIX + "inspector");
            propertiesComponent.unsetValue(PANEL_STATE_KEY_PREFIX + "canvas");
        } catch (Throwable ignored) {
            // 恢复默认时偏好不可用也只影响持久化，不影响当前布局。
        }
    }

    /**
     * 用 proportion 属性/组件尺寸监听 + minimumSize 兜底最小比例。
     * 不调用 setMinProportion/setHonorComponentsMinimumSize，避免 2021.2.1~2026 API 差异。
     */
    private void installSplitterConstraints(JBSplitter splitter, float min, float max,
                                            Consumer<Float> onProportion) {
        // JBSplitter 的父类 Splitter 只 fire "proportion"；"dividerLocation" 属于 JSplitPane，
        // 写错会导致拖拽约束与比例缓存失效。
        splitter.addPropertyChangeListener("proportion",
                event -> updateSplitterProportion(splitter, min, max, onProportion));
        splitter.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent event) {
                updateSplitterProportion(splitter, min, max, onProportion);
            }
        });
    }

    private void updateSplitterProportion(JBSplitter splitter, float min, float max,
                                          Consumer<Float> onProportion) {
        if (applyingLayout || layoutDisposed) return;
        float current = splitter.getProportion();
        if (!Float.isFinite(current) || current <= 0f || current > 1f) return;
        float clamped = Math.max(min, Math.min(max, current));
        onProportion.accept(clamped);
        if (Math.abs(current - clamped) >= 0.001f) {
            // 同步钳制，避免 invokeLater 与连续鼠标拖动竞争造成抖动；
            // applyingLayout 保护 setProportion 再次 fire "proportion" 时不会递归。
            applyingLayout = true;
            try {
                splitter.setProportion(clamped);
            } finally {
                applyingLayout = false;
            }
        }
    }
}
