package com.air.nc5dev.ui;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.ZipUtil;
import com.air.nc5dev.enums.NcVersionEnum;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.ExceptionUtil;
import com.air.nc5dev.util.ExportNCPatcherUtil;
import com.air.nc5dev.util.exportpatcher.PatchPreviewEntry;
import com.air.nc5dev.util.IdeaProjectGenerateUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.ReflectUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.V;
import com.air.nc5dev.vo.FileContentVO;
import com.air.nc5dev.util.exportpatcher.output.HotwebNccloudFrontCopyOutPutFileImpl;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.vo.ExportConfigVO;
import com.air.nc5dev.vo.ExportContentVO;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.air.nc5dev.vo.PatcherSelectFileVO;
import com.alibaba.fastjson.JSON;
import com.google.common.collect.Lists;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.LangDataKeys;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ChangeListManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextField;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import org.apache.commons.compress.utils.Sets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.Checkbox;
import java.awt.Color;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/***
 *   导出NC 补丁包的 弹框UI        <br>
 *           <br>
 *           <br>
 *           <br>
 * @author air Email: 209308343@qq.com
 * @date 2019/12/25 0025 15:29
 * @Param
 * @return
 */
@Getter
@Setter
public class PatcherDialog extends DialogWrapper {
    //全局标识， 是否有导出任务未处理完
    private static boolean isRuning = false;
    private JComponent contentPane;
    private AnActionEvent event;
    private JTextField textField_saveName;
    private JTextField textField_hotwebsProject;
    private JTextField textField_savePath;
    private JTextField textField_npmRun;
    private PatchSqlConfigPanel sqlConfigPanel;
    JBCheckBox filtersql;
    JBCheckBox rebuild;
    JComboBox dataSourceIndex;
    private int defaultDataSourceIndex;
    JComboBox ncVersion;
    JBCheckBox reNpmBuild;
    JBCheckBox format4Ygj;
    JBCheckBox exportResources;
    JBCheckBox exportHotwebsClass;
    JBCheckBox exportModules;
    JBCheckBox exportSql;
    JBCheckBox onleyFullSql;
    JBCheckBox deleteDir;
    JBCheckBox reWriteSourceFile;
    JBCheckBox saveConfig;
    JBCheckBox no2Jar;
    JBCheckBox zip;
    JBCheckBox checkBox_OnlyTreeSelects;
    JBCheckBox checkBox_OnlySelectFiles;

    JBCheckBox exportModuleResources;
    JBCheckBox exportModuleLib;
    JBCheckBox exportModuleMeteinfo;
    JBCheckBox exportModuleMetadata;

    JBTable selectTable;
    DefaultTableModel defaultTableModel;

    JBTable selectModuleTable;
    DefaultTableModel selectModuleTableTableModel;

    JTextField textField_ygj_version;
    JTextField textField_ygj_no;
    JTextField textField_ygj_id;
    JTextField textField_ygj_applyVersion;
    JTextField textField_ygj_department;
    JTextField textField_ygj_provider;
    JBCheckBox checkBox_ygj_deploy;
    JBCheckBox checkBox_ygj_appleyjar;
    JButton button_reloadModules;
    JButton button_loadGitNotCommitFiles;

    public PatcherDialog(AnActionEvent event) {
        super(event.getProject());
        this.event = event;
        init();
        setTitle("导出NC补丁包..."
                       /* + (
                        ExportContentVO.EVENT_POPUP_CLICK.equals(event.getPlace())
                                ? "(项目树点击的导出:只导出选中的模块和文件。如果不想这样 可以点击 Tools菜单选中导出)"
                                : "(Tools菜单点击的导出:导出全部项目。如果不想这样 可以点击 左侧项目树 选中要导出的模块或具体文件)"
                )*/
        );
        setOKButtonText("执行导出");
    }

    @Override
    public boolean showAndGet() {
        return showAndGet(false);
    }

    public boolean showAndGet(boolean selectedFilesOnly) {
        //设置点默认值
        try {
            initDefualtValues();
        } catch (Throwable iae) {
            iae.printStackTrace();
            LogUtil.error(iae.toString(), iae);
        }
        if (selectedFilesOnly) {
            checkBox_OnlySelectFiles.setSelected(true);
            updateSelectFileTable2();
        }

        return super.showAndGet();
    }

    @NotNull
    @Override
    protected Action[] createActions() {
        Action preview = new AbstractAction("预览补丁") {
            @Override
            public void actionPerformed(ActionEvent e) {
                previewPatch();
            }
        };
        return new Action[]{preview, getOKAction(), getCancelAction()};
    }

    private void previewPatch() {
        if (awaitSqlConfig()) return;
        ExportContentVO options = getFromUI();
        if (options == null) {
            Messages.showErrorDialog(event.getProject(), "请输入补丁导出位置", "预览补丁");
            return;
        }
        ProgressManager.getInstance().run(new Task.Backgroundable(event.getProject(), "正在分析补丁内容", true) {
            private final Map<String, PatchPreviewEntry> files = new LinkedHashMap<>();

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                options.indicator = indicator;
                ExportNCPatcherUtil.previewEntries(options,
                        entry -> files.putIfAbsent(entry.path + "\u0000" + entry.source, entry));
            }

            @Override
            public void onSuccess() {
                if (!isDisposed()) {
                    List<PatchPreviewEntry> entries = new ArrayList<>(files.values());
                    PatchPreviewDialog preview = new PatchPreviewDialog(event.getProject(), entries, options.exportSql,
                            options.exportResources && options.reNpmBuild, selection -> {
                        Set<String> predicted = new LinkedHashSet<>();
                        boolean frontendSelected = false;
                        for (PatchPreviewEntry entry : entries) {
                            if (!entry.isFrontendResource() || !entry.source.equals(selection.get(entry.path)))
                                continue;
                            frontendSelected = true;
                            if (entry.predicted) predicted.add(entry.path);
                        }
                        if (!predicted.isEmpty() && !options.reNpmBuild) {
                            int choice = Messages.showDialog(event.getProject(),
                                    "勾选的前端入口需要运行构建。构建会清理 hotwebs/dist，是否继续？",
                                    "构建前端", new String[]{"构建并导出", "取消"}, 1, Messages.getQuestionIcon());
                            if (choice != 0) return false;
                        }
                        return startExport(options, selection, frontendSelected, predicted);
                    });
                    preview.show();
                    if (preview.isOK()) close(CANCEL_EXIT_CODE);
                }
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                LogUtil.error("生成补丁预览失败", error);
                Messages.showErrorDialog(event.getProject(), error.toString(), "生成补丁预览失败");
            }
        });
    }

    @Nullable
    @Override
    protected JComponent createCenterPanel() {
        if (contentPane == null) {
            contentPaneInit();
        }

        return this.contentPane;
    }

    // 按基本信息、前端 SQL、补丁结构和云管家分组，隔离各类导出选项的布局。
    // Lay out basic, frontend and SQL, patch structure, and cloud packaging options in separate groups.
    private void contentPaneInit() {
        JBTabbedPane tabs = new JBTabbedPane();
        contentPane = tabs;
        tabs.addTab("基本信息", scrollForm(createBasicForm().atTop()));
        tabs.addTab("前端和SQL脚本", scrollForm(createFrontendAndSqlForm().atTop()));
        sqlConfigPanel = new PatchSqlConfigPanel(event.getProject(), this::isDisposed);
        tabs.addTab("数据库脚本配置", sqlConfigPanel);
        tabs.addChangeListener(e -> {
            if (tabs.getSelectedComponent() == sqlConfigPanel) sqlConfigPanel.loadOnce();
        });
        tabs.addTab("补丁结构", scrollForm(createStructureForm()));
        tabs.addTab("云管家补丁信息", scrollForm(createCloudPatchForm().atTop()));
    }

    private DialogForm createBasicForm() {
        DialogForm form = new DialogForm();
        textField_saveName = new JBTextField(24);
        textField_hotwebsProject = new JBTextField(32);
        textField_savePath = new JBTextField(32);
        form.addField("补丁名称", textField_saveName);
        form.addField("前端工程路径", textField_hotwebsProject, directoryButton(textField_hotwebsProject, "hotwebs"));
        form.addField("导出位置", textField_savePath, directoryButton(textField_savePath, "patchers"));

        ncVersion = new JComboBox<NcVersionEnum>(NcVersionEnum.values());
        ncVersion.setSelectedItem(ProjectNCConfigUtil.getNCVersion());
        form.addField("导出使用的 NC 版本", ncVersion);

        exportSql = exportOption("导出 SQL", "exportSql", true);
        exportResources = exportOption("导出前端资源（resources）", "exportResources", true);
        exportHotwebsClass = new JBCheckBox("导出 client", true);
        exportModules = exportOption("导出 public 和 private", "exportModules", true);
        reWriteSourceFile = exportOption("覆写导出的 Java 和 JS 源码", "reWriteSourceFile", false);
        reWriteSourceFile.setToolTipText("将导出的 Java 和 JS 源码内容替换为 __SOURCE__CODE__");
        saveConfig = new JBCheckBox("保留本次导出配置");
        no2Jar = new JBCheckBox("不将类文件打包成 JAR");
        exportModuleMeteinfo = new JBCheckBox("导出模块的 META-INF 目录");
        exportModuleMetadata = new JBCheckBox("导出模块的 METADATA 目录");
        exportModuleResources = new JBCheckBox("导出模块的 resources 目录");
        exportModuleLib = new JBCheckBox("导出模块的 lib 目录");
        for (JBCheckBox option : new JBCheckBox[]{exportSql, exportResources, exportHotwebsClass,
                exportModules, reWriteSourceFile, saveConfig, no2Jar, exportModuleMeteinfo,
                exportModuleMetadata, exportModuleResources, exportModuleLib}) {
            form.addRow(option);
        }
        return form;
    }

    private JButton directoryButton(JTextField field, String defaultDirectory) {
        JButton button = new JButton("选择目录");
        button.addActionListener(e -> {
            File directory = new File(event.getProject().getBasePath(), defaultDirectory);
            JFileChooser chooser = new JFileChooser(directory.isDirectory() ? directory : directory.getParentFile());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (chooser.showOpenDialog(contentPane) == JFileChooser.APPROVE_OPTION) {
                field.setText(chooser.getSelectedFile().getAbsolutePath());
            }
        });
        return button;
    }

    private DialogForm createFrontendAndSqlForm() {
        DialogForm form = new DialogForm();
        filtersql = exportOption("汇总时过滤重复 SQL", "filtersql", true);
        onleyFullSql = exportOption("只保留全量 SQL 文件", "onleyFullSql", true);
        rebuild = exportOption("通过 IDEA 连接数据库导出 SQL", "rebuildsql", false);
        form.addRow(filtersql);
        form.addRow(onleyFullSql);
        form.addRow(rebuild);

        JComboBox<String> dataSources = new JComboBox<>();
        dataSourceIndex = dataSources;
        try {
            List<NCDataSourceVO> dataSourceVOS = NCPropXmlUtil.readDataSources(event.getProject());
            for (NCDataSourceVO source : dataSourceVOS) {
                dataSources.addItem(source.getDataSourceName() + '/' + source.getUser());
            }
            dataSources.setSelectedIndex(NCPropXmlUtil.getDefaultDataSourceIndex(event.getProject(), dataSourceVOS));
        } catch (Exception e) {
            LogUtil.error(e.getMessage(), e);
        }
        defaultDataSourceIndex = dataSources.getSelectedIndex();
        JButton test = TemporaryDatabaseDialog.testButton(event.getProject(),
                () -> TemporaryDatabaseDialog.selected(dataSourceIndex,
                        index -> NCPropXmlUtil.getDataSource(event.getProject(), index)));
        form.addField("导出 SQL 使用的数据源", dataSources, test,
                TemporaryDatabaseDialog.selectorButton(event.getProject(), dataSources));

        reNpmBuild = exportOption("删除 hotwebs 的 dist 后执行前端构建", "reNpmBuild", true);
        textField_npmRun = new JBTextField("npm run build", 24);
        form.addRow(reNpmBuild);
        form.addField("前端构建命令", textField_npmRun);
        return form;
    }

    private DialogForm createStructureForm() {
        DialogForm form = new DialogForm();
        format4Ygj = exportOption("导出云管家格式", "format4Ygj", true);
        zip = exportOption("生成 ZIP 压缩包", "zip", true);
        deleteDir = exportOption("只保留 ZIP（删除补丁目录）", "deleteDir", true);
        deleteDir.addActionListener(e -> {
            if (deleteDir.isSelected()) {
                zip.setSelected(true);
            }
        });
        form.addRow(format4Ygj);
        form.addRow(zip);
        form.addRow(deleteDir);

        boolean fromProjectTree = ExportContentVO.EVENT_POPUP_CLICK.equals(event.getPlace());
        checkBox_OnlyTreeSelects = new JBCheckBox("只导出选中的模块或文件", fromProjectTree);
        checkBox_OnlyTreeSelects.addItemListener(e -> updateSelectFileTable());
        checkBox_OnlySelectFiles = new JBCheckBox("只导出右键选择的文件", fromProjectTree);
        checkBox_OnlySelectFiles.addItemListener(e -> updateSelectFileTable2());
        form.addRow(checkBox_OnlyTreeSelects);
        form.addRow(checkBox_OnlySelectFiles);

        button_loadGitNotCommitFiles = new JButton("加载 Git 未提交文件");
        button_loadGitNotCommitFiles.addActionListener(this::onButton_loadGitNotCommitFiles);
        Vector heads = new Vector();
        heads.add("选择");
        heads.add("路径");
        heads.add("备注");
        defaultTableModel = new DefaultTableModel(heads, 0);
        selectTable = new AutoFitJBTable(defaultTableModel);
        selectTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        selectTable.addMouseListener(new MySelectFileTableMouseAdpaterImpl(this, selectTable));
        // 对每一列设置单元格渲染器
        MyTableRenderer cellRenderer = new MyTableRenderer();
        cellRenderer.getSelectColorIndex().put(0, new Color(170, 200, 140));
        cellRenderer.getUnSelectColorIndex().put(0, new Color(150, 50, 50));
        cellRenderer.getColumn2ToolTipTextMap().put(0, "只导出这个表格中的文件，且必须这行勾选了的");
        for (int i = 0; i < selectTable.getColumnCount(); i++) {
            selectTable.getColumnModel().getColumn(i).setCellRenderer(cellRenderer);
        }
        selectTable.getColumnModel().getColumn(0).setCellEditor(new MyTableCellEditor(this, new JBCheckBox()));

        form.addRow(tableHeader("待导出文件", selectTable, button_loadGitNotCommitFiles));
        form.addRow(scrollTable(selectTable), 1);
        updateSelectFileTable();

        button_reloadModules = new JButton("重新加载模块");
        button_reloadModules.addActionListener(this::onButton_reloadModules);
        heads = new Vector();
        heads.add("导出");
        heads.add("模块名");
        heads.add("指定导出的模块名");
        heads.add("生成jar文件");
        heads.add("路径");
        selectModuleTableTableModel = new DefaultTableModel(heads, 0);
        selectModuleTable = new AutoFitJBTable(selectModuleTableTableModel);
        selectModuleTable.getEmptyText().setText("当前项目没有可导出的模块");
        selectModuleTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        selectModuleTable.addMouseListener(new MySelectFileTableMouseAdpaterImpl(this, selectModuleTable));
        // 对每一列设置单元格渲染器
        cellRenderer = new MyTableRenderer();
        cellRenderer.getSelectColorIndex().put(0, new Color(170, 200, 140));
        cellRenderer.getUnSelectColorIndex().put(0, new Color(150, 50, 50));
        cellRenderer.getColumn2ToolTipTextMap().put(0, "勾选:导出模块|不勾选:不导出这个模块啦");

        cellRenderer.getJCheckBoxIndexs().add(3);
        cellRenderer.getSelectColorIndex().put(3, new Color(170, 200, 140));
        cellRenderer.getUnSelectColorIndex().put(3, new Color(150, 50, 50));
        cellRenderer.getColumn2ToolTipTextMap().put(3, "勾选:class文件打包成jar|不勾选:不打包啦");
        for (int i = 0; i < selectModuleTable.getColumnCount(); i++) {
            selectModuleTable.getColumnModel().getColumn(i).setCellRenderer(cellRenderer);
        }
        selectModuleTable.getColumnModel().getColumn(0).setCellEditor(new MyTableCellEditor(this,
                new JBCheckBox()));
        selectModuleTable.getColumnModel().getColumn(3).setCellEditor(new MyTableCellEditor(this,
                new JBCheckBox()));

        form.addRow(tableHeader("待导出模块", selectModuleTable, button_reloadModules));
        form.addRow(scrollTable(selectModuleTable), 1);
        return form;
    }

    private DialogForm createCloudPatchForm() {
        DialogForm form = new DialogForm();
        textField_ygj_version = new JBTextField(24);
        textField_ygj_no = new JBTextField(24);
        textField_ygj_id = new JBTextField(24);
        textField_ygj_applyVersion = new JBTextField(24);
        textField_ygj_department = new JBTextField(24);
        textField_ygj_provider = new JBTextField(24);
        checkBox_ygj_deploy = new JBCheckBox("需要部署");
        checkBox_ygj_appleyjar = new JBCheckBox("重新生成客户端 Applet JAR");
        form.addField("补丁版本", textField_ygj_version);
        form.addField("补丁编号", textField_ygj_no);
        form.addField("补丁 ID", textField_ygj_id);
        form.addField("补丁适用版本", textField_ygj_applyVersion);
        form.addField("部门", textField_ygj_department);
        form.addField("提供人", textField_ygj_provider);
        form.addRow(checkBox_ygj_deploy);
        form.addRow(checkBox_ygj_appleyjar);
        return form;
    }

    private static JBCheckBox exportOption(String label, String key, boolean defaultValue) {
        return new JBCheckBox(label, "true".equalsIgnoreCase(
                ProjectNCConfigUtil.getConfigValue(key, Boolean.toString(defaultValue))));
    }

    private static JPanel tableHeader(String title, JBTable table, JButton button) {
        JPanel header = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        JLabel label = new JLabel(title);
        label.setLabelFor(table);
        header.add(label, BorderLayout.CENTER);
        header.add(button, BorderLayout.LINE_END);
        return header;
    }

    private static JBScrollPane scrollTable(JBTable table) {
        table.setPreferredScrollableViewportSize(JBUI.size(640, 120));
        return new JBScrollPane(table);
    }

    private static JBScrollPane scrollForm(JComponent form) {
        JBScrollPane scroll = new JBScrollPane(form);
        scroll.getVerticalScrollBar().setUnitIncrement(JBUI.scale(16));
        return scroll;
    }

    private void onButton_reloadModules(ActionEvent actionEvent) {
        loadModulesSet2UI(ExportNCPatcherUtil.readConfig(event.getProject()));
    }

    private void onButton_loadGitNotCommitFiles(ActionEvent actionEvent) {
        // 获取当前项目中所有未提交的修改
        ChangeListManager changeListManager = ChangeListManager.getInstance(event.getProject());
        // 1. 获取已追踪但未提交的修改（Modified/Added/Deleted）
        Collection<Change> allChanges = changeListManager.getAllChanges();
        List<VirtualFile> modifiedFiles = allChanges.stream()
                .map(change -> change.getVirtualFile())
                .filter(file -> file != null)
                .collect(Collectors.toList());
        // 2. 获取未版本化的文件（Unversioned/Untracked Files）
        List<FilePath> unversionedFilesPaths = changeListManager.getUnversionedFilesPaths();

        checkBox_OnlyTreeSelects.setSelected(true);
        ArrayList<SelectDTO> rows = Lists.newArrayList();
        if (CollUtil.isNotEmpty(modifiedFiles)) {
            for (VirtualFile f : modifiedFiles) {
                SelectDTO s = new SelectDTO();
                s.setSelect(true);
                s.setPath(f.getPath());
                rows.add(s);
            }
        }
        if (CollUtil.isNotEmpty(unversionedFilesPaths)) {
            for (FilePath f : unversionedFilesPaths) {
                SelectDTO s = new SelectDTO();
                s.setSelect(true);
                s.setPath(f.getPath());
                rows.add(s);
            }
        }

        setSelectTableDatas(rows);
    }

    public void initDefualtValues() {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy年MM月dd日HH点mm分ss秒");
        this.textField_saveName.setText("patcher-" + event.getProject().getName() + "_" + LocalDateTime.now().format(formatter));

        this.textField_savePath.setText(event.getProject().getBasePath()
                + File.separatorChar + "patchers"
                + File.separatorChar + textField_saveName.getText()
        );

        File hotwebs = new File(event.getProject().getBasePath(), "hotwebs");
        if (hotwebs.isDirectory()) {
            textField_hotwebsProject.setText(hotwebs.getPath());
        }

        ExportContentVO c = ExportNCPatcherUtil.readConfig(event.getProject());
        loadModulesSet2UI(c);
        if (c != null) {
            set2UI(c);
        }

        textField_ygj_version.setText("1");
        textField_ygj_id.setText(UUID.randomUUID().toString());
        textField_ygj_no.setText(UUID.randomUUID().toString());
        textField_ygj_applyVersion.setText("5.0,5.01,5.011,5.02,5.3,5.5,5.6,5.7,5.75,6.0,6.1,6.3");
        textField_ygj_department.setText("air QQ 209308343, 微信: yongyourj");
        textField_ygj_provider.setText("QQ 209308343, 微信: yongyourj");
        checkBox_ygj_deploy.setSelected(true);
    }

    // 逐个加载模块的导出设置，单个模块出错时其余模块仍显示。
    // Load export options module by module so one faulty module does not hide the others.
    private void loadModulesSet2UI(ExportContentVO c) {
        Project project = event.getProject();
        selectModuleTableTableModel.setRowCount(0);
        selectModuleTable.getEmptyText().setText("当前项目没有可导出的模块，请在项目结构中检查模块配置");
        Module[] modules = IdeaProjectGenerateUtil.getProjectModules(project);
        Map<String, String> names = c == null || c.getModuleName2ExportModuleNameMap() == null
                ? Collections.emptyMap() : c.getModuleName2ExportModuleNameMap();

        List<Vector<Object>> rows = new ArrayList<>();
        for (Module module : modules) {
            try {
                String path = IdeaProjectGenerateUtil.getModuleBaseDir(module);
                ExportConfigVO config = ExportNCPatcherUtil.loadExportConfig(path, module);
                String name = module.getName();
                Vector<Object> row = new Vector<>(5);
                row.add(!config.ignoreModule);
                row.add(name);
                row.add(Objects.toString(names.get(name), name));
                row.add(config.toJar);
                row.add(path);
                rows.add(row);
            } catch (Exception e) {
                LogUtil.error("无法加载补丁导出模块 " + module.getName(), e);
                selectModuleTable.getEmptyText().setText("模块加载失败，请查看插件日志后重新加载");
            }
        }

        rows.sort(Comparator.<Vector<Object>, Boolean>comparing(row -> (Boolean) row.get(0))
                .reversed()
                .thenComparing(row -> row.get(2).toString()));
        for (Vector<Object> row : rows) {
            selectModuleTableTableModel.addRow(row);
        }
        fitTableColumns(selectModuleTable);
    }

    public void set2UI(ExportContentVO c) {
        String s = c.name;
        if (StringUtil.isNotBlank(s)) {
            if (s.contains("_")) {
                s = s.substring(0, s.lastIndexOf('_'));
            }
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy年MM月dd日HH点mm分ss秒");
            textField_saveName.setText(s + '_' + LocalDateTime.now().format(formatter));
        }

        this.textField_savePath.setText(event.getProject().getBasePath()
                + File.separatorChar + "patchers"
                + File.separatorChar + textField_saveName.getText()
        );

        if (StringUtil.isNotBlank(c.hotwebsResourcePath)) {
            if (!new File(c.hotwebsResourcePath).isDirectory()) {
                c.setHotwebsResourcePath(new File(ProjectNCConfigUtil.getNCHome(event.getProject()), "hotwebs").getPath());
            }
            textField_hotwebsProject.setText(c.hotwebsResourcePath);
        }
        filtersql.setSelected(c.filtersql);
        rebuild.setSelected(c.rebuildsql);
        reWriteSourceFile.setSelected(c.reWriteSourceFile);
        reNpmBuild.setSelected(c.reNpmBuild);
        deleteDir.setSelected(c.deleteDir);
        format4Ygj.setSelected(c.format4Ygj);
        exportResources.setSelected(c.exportResources);
        exportHotwebsClass.setSelected(c.exportHotwebsClass);
        exportModules.setSelected(c.exportModules);
        exportSql.setSelected(c.exportSql);
        onleyFullSql.setSelected(c.onleyFullSql);
        zip.setSelected(c.zip);
        saveConfig.setSelected(c.saveConfig);
        no2Jar.setSelected(c.no2Jar);
        if (StringUtil.isBlank(NCPropXmlUtil.getDefaultDataSourceName(event.getProject()))
                && c.data_source_index >= 0 && c.data_source_index < dataSourceIndex.getItemCount()) {
            dataSourceIndex.setSelectedIndex(c.data_source_index);
            defaultDataSourceIndex = c.data_source_index;
        }
        exportModuleResources.setSelected(c.exportModuleResources);
        exportModuleLib.setSelected(c.exportModuleLib);
        exportModuleMeteinfo.setSelected(c.exportModuleMeteinfo);
        exportModuleMetadata.setSelected(c.exportModuleMetadata);
        if (c.ncVersion != null) {
            NcVersionEnum[] vs = NcVersionEnum.values();
            for (int i = 0; i < vs.length; i++) {
                if (vs[i].equals(c.getNcVersion())) {
                    ncVersion.setSelectedIndex(i);
                    break;
                }
            }
        }

        if (StrUtil.isNotBlank(c.getV())) {
            textField_ygj_version.setText((V.getInt(c.getV()) + 1) + "");
        }
        if (StrUtil.isNotBlank(c.getNo())) {
            textField_ygj_no.setText(c.getNo());
        }
        if (StrUtil.isNotBlank(c.getNo())) {
            textField_ygj_id.setText(c.getNo());
        }
        if (StrUtil.isNotBlank(c.getApplyVersion())) {
            textField_ygj_applyVersion.setText(c.getApplyVersion());
        }
        if (StrUtil.isNotBlank(c.getDepartment())) {
            textField_ygj_department.setText(c.getDepartment());
        }
        if (StrUtil.isNotBlank(c.getProvider())) {
            textField_ygj_provider.setText(c.getProvider());
        }
        checkBox_ygj_deploy.setSelected(c.isDeploy());
        checkBox_ygj_appleyjar.setSelected(c.isAppleyjar());
        if (StrUtil.isNotBlank(c.getNpmRunCommand())) {
            getTextField_npmRun().setText(c.getNpmRunCommand());
        }
    }

    public ExportContentVO getFromUI() {
        for (JBTable table : new JBTable[]{selectTable, selectModuleTable}) {
            if (table.isEditing() && !table.getCellEditor().stopCellEditing()) {
                return null;
            }
        }
        /* if ((null == this.textField_saveName.getText()) || ("".equals(this.textField_saveName.getText()))) {
            LogUtil.error("请输入补丁包名字!");
            return;
        }*/
        if ((null == this.textField_savePath.getText()) || ("".equals(this.textField_savePath.getText()))) {
            LogUtil.error("请选择补丁要导出到的路径!");
            return null;
        }

        String dirName = "modules"; //this.textField_saveName.getText();
        dirName = null == dirName || dirName.trim().isEmpty() ? "export" : dirName;
        String exportPath = this.textField_savePath.getText() + File.separatorChar + dirName;

        ExportContentVO contentVO = new ExportContentVO();
        contentVO.name = textField_saveName.getText();
        contentVO.hotwebsResourcePath = textField_hotwebsProject.getText();
        contentVO.outPath = exportPath;
        contentVO.project = event.getProject();
        contentVO.event = event;
        contentVO.filtersql = filtersql.isSelected();
        contentVO.rebuildsql = rebuild.isSelected();
        if (contentVO.rebuildsql) contentVO.selectedSqlConfigFiles = sqlConfigPanel.checkedConfigs();
        contentVO.reWriteSourceFile = reWriteSourceFile.isSelected();
        contentVO.reNpmBuild = reNpmBuild.isSelected();
        contentVO.deleteDir = deleteDir.isSelected();
        contentVO.format4Ygj = format4Ygj.isSelected();
        contentVO.exportResources = exportResources.isSelected();
        contentVO.exportHotwebsClass = exportHotwebsClass.isSelected();
        contentVO.exportModules = exportModules.isSelected();
        contentVO.exportSql = exportSql.isSelected();
        contentVO.onleyFullSql = onleyFullSql.isSelected();
        contentVO.zip = zip.isSelected();
        contentVO.no2Jar = no2Jar.isSelected();
        contentVO.saveConfig = saveConfig.isSelected();
        contentVO.exportModuleLib = getExportModuleLib().isSelected();
        contentVO.exportModuleMetadata = getExportModuleMetadata().isSelected();
        contentVO.exportModuleMeteinfo = getExportModuleMeteinfo().isSelected();
        contentVO.temporaryDataSource = TemporaryDatabaseDialog.temporarySelection(dataSourceIndex);
        contentVO.data_source_index = contentVO.temporaryDataSource == null
                ? dataSourceIndex.getSelectedIndex() : defaultDataSourceIndex;
        contentVO.ncVersion = (NcVersionEnum) ncVersion.getSelectedItem();
        contentVO.setNpmRunCommand(textField_npmRun.getText());

        //要导出的文件们
        contentVO.init();
        contentVO.selectExport = checkBox_OnlyTreeSelects.isSelected() || checkBox_OnlySelectFiles.isSelected();
        if (contentVO.selectExport) {
            Vector<Vector> rows = defaultTableModel.getDataVector();
            contentVO.setSelectFiles(Lists.newArrayList());
            for (Vector row : rows) {
                if (("true".equals(row.get(0))
                        || Boolean.TRUE.equals(row.get(0)))
                        && StringUtil.isNotBlank((String) row.get(1))
                ) {
                    String path = StringUtil.replaceChars((String) row.get(1), "/", File.separator);
                    path = StringUtil.replaceChars(path, "\\", File.separator);
                    contentVO.getSelectFiles().add(path);
                }
            }
        }

        //要导出的模块
        contentVO.initSelectModules();
        Vector<Vector> rows = selectModuleTableTableModel.getDataVector();
        HashSet<String> skipModuleNames = Sets.newHashSet();
        Map<String, Module> modulesByName = new HashMap<>();
        for (Module module : contentVO.getSelectExportModules()) {
            modulesByName.put(module.getName(), module);
        }
        for (Vector row : rows) {
            if (!"true".equals(row.get(0))
                    && !Boolean.TRUE.equals(row.get(0))) {
                skipModuleNames.add((String) row.get(1));
            }

            ExportConfigVO exportConfigVO = contentVO.getModule2ExportConfigVoMap().get(modulesByName.get(row.get(1)));
            if (exportConfigVO != null) {
                exportConfigVO.setToJar("true".equals(row.get(3)) || Boolean.TRUE.equals(row.get(3)));
            }

            contentVO.getModuleName2ExportModuleNameMap().put((String) row.get(1), (String) row.get(2));
        }
        contentVO.setSelectExportModules(contentVO.getSelectExportModules().stream()
                .filter(m -> !skipModuleNames.contains(m.getName()))
                .collect(Collectors.toList()));

        contentVO.setV(textField_ygj_version.getText());
        contentVO.setNo(textField_ygj_no.getText());
        contentVO.setApplyVersion(textField_ygj_applyVersion.getText());
        contentVO.setDepartment(textField_ygj_department.getText());
        contentVO.setProvider(textField_ygj_provider.getText());
        contentVO.setDeploy(checkBox_ygj_deploy.isSelected());
        contentVO.setAppleyjar(checkBox_ygj_appleyjar.isSelected());

        return contentVO;
    }

    @Data
    @AllArgsConstructor
    public static class MySelectFileTableMouseAdpaterImpl extends MouseAdapter {
        PatcherDialog patcherDialog;
        JTable table;

        @Override
        public void mousePressed(MouseEvent me) {
            if (SwingUtilities.isRightMouseButton(me)) {
                final int row = table.rowAtPoint(me.getPoint());
                if (row < 0) {
                    return;
                }

                final int column = table.columnAtPoint(me.getPoint());
                boolean isCheckbox = false;
                Component tableCellRendererComponent =
                        table.getColumnModel().getColumn(column).getCellRenderer().getTableCellRendererComponent(table
                                , table.getValueAt(row, column)
                                , true
                                , true
                                , row
                                , column);
                if (tableCellRendererComponent != null) {
                    if (JCheckBox.class.isAssignableFrom(tableCellRendererComponent.getClass())
                            || Checkbox.class.isAssignableFrom(tableCellRendererComponent.getClass())) {
                        isCheckbox = true;
                    }
                }

                final JPopupMenu popup = new JPopupMenu();
                JMenuItem item = new JMenuItem("查找");
                popup.add(item);
                item.addActionListener(event -> {
                    new SearchTableFieldDialog(getPatcherDialog().getFromUI().getProject(), table).show();
                });

                JMenuItem selectAllOrNot = new JMenuItem("反选");
                final boolean isCheckboxFinal = isCheckbox;
                selectAllOrNot.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        //高亮选择指定的行
                        if (table == patcherDialog.getSelectTable()) {
                            List<SelectDTO> ds = patcherDialog.getSelectDtos();
                            if (ds != null) {
                                for (SelectDTO d : ds) {
                                    d.setSelect(!d.isSelect());
                                }
                                patcherDialog.setSelectTableDatas(ds);
                            }
                        } else {
                            DefaultTableModel tableModel = (DefaultTableModel) table.getModel();
                            for (int i = 0; i < tableModel.getRowCount(); i++) {
                                if ("true".equals(tableModel.getDataVector().get(i).get(column))
                                        || Boolean.TRUE.equals(tableModel.getDataVector().get(i).get(column))) {
                                    table.setValueAt(false, i, isCheckboxFinal ? column : 0);
                                } else {
                                    table.setValueAt(true, i, isCheckboxFinal ? column : 0);
                                }
                            }

                            patcherDialog.fitTableColumns(table);
                        }
                        // table.setRowSelectionInterval(row, row);
                    }
                });
                popup.add(selectAllOrNot);

                selectAllOrNot = new JMenuItem("全选/全消");
                selectAllOrNot.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        //高亮选择指定的行
                        if (table == patcherDialog.getSelectTable()) {
                            List<SelectDTO> ds = patcherDialog.getSelectDtos();
                            if (ds != null) {
                                boolean is = ds.get(0).isSelect();
                                for (SelectDTO d : ds) {
                                    d.setSelect(!is);
                                }
                                patcherDialog.setSelectTableDatas(ds);
                            }
                        } else {
                            DefaultTableModel tableModel = (DefaultTableModel) table.getModel();
                            boolean is = "true".equals(tableModel.getDataVector().get(0).get(column))
                                    || Boolean.TRUE.equals(tableModel.getDataVector().get(0).get(column));
                            for (int i = 0; i < tableModel.getRowCount(); i++) {
                                table.setValueAt(!is, i, isCheckboxFinal ? column : 0);
                            }

                            patcherDialog.fitTableColumns(table);
                        }
                        // table.setRowSelectionInterval(row, row);
                    }
                });
                popup.add(selectAllOrNot);
                popup.add(new JSeparator());

                JMenuItem edit = new JMenuItem("编辑");
                popup.add(edit);
                edit.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        table.clearSelection(); //清除高亮选择状态
                        table.editCellAt(row, column); //设置某列为可编辑
                    }
                });

                JMenuItem calcel = new JMenuItem("删行");
                calcel.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        if (table == patcherDialog.getSelectTable()) {
                            List<SelectDTO> ds = patcherDialog.getSelectDtos();
                            if (ds != null && ds.size() > row) {
                                ds.remove(row);
                                patcherDialog.setSelectTableDatas(ds);
                            }
                        } else {
                            ((DefaultTableModel) table.getModel()).removeRow(row);
                        }
                    }
                });
                popup.add(new JSeparator());
                popup.add(calcel);
                popup.show(me.getComponent(), me.getX(), me.getY());
            }
        }
    }

    public void fitTableColumns(JTable myTable) {
        if (myTable == null) {
            return;
        }
        JTableHeader header = myTable.getTableHeader();
        int rowCount = myTable.getRowCount();
        Enumeration columns = myTable.getColumnModel().getColumns();
        while (columns.hasMoreElements()) {
            TableColumn column = (TableColumn) columns.nextElement();
            int col = header.getColumnModel().getColumnIndex(column.getIdentifier());
            int width = (int) myTable.getTableHeader().getDefaultRenderer()
                    .getTableCellRendererComponent(myTable, column.getIdentifier()
                            , false, false, -1, col).getPreferredSize().getWidth();
            for (int row = 0; row < rowCount; row++) {
                int preferedWidth = (int) myTable.getCellRenderer(row, col).getTableCellRendererComponent(myTable,
                        myTable.getValueAt(row, col), false, false, row, col).getPreferredSize().getWidth();
                width = Math.max(width, preferedWidth);
            }
            column.setPreferredWidth(width + myTable.getIntercellSpacing().width + JBUI.scale(12));
        }
    }

    public static List<PatcherSelectFileVO> getForceAddSelectFiles(Project project) {
        List<PatcherSelectFileVO> vs = loadForceAddSelectFiles(project);

        return vs;
    }

    public static boolean addForceAddSelectFile(Project project, PatcherSelectFileVO file) {
        return addForceAddSelectFiles(project, Collections.singletonList(file)) == 1;
    }

    public static boolean containsForceAddSelectFile(Project project, PatcherSelectFileVO file) {
        return getForceAddSelectPaths(project).contains(patchSelectionKey(file.getPath()));
    }

    public static boolean removeForceAddSelectFile(Project project, VirtualFile file) {
        return removeForceAddSelectPaths(project, Collections.singletonList(file.getPath())) > 0;
    }

    public static boolean removeForceAddSelectFile(Project project, PatcherSelectFileVO file) {
        return removeForceAddSelectPaths(project, Collections.singletonList(file.getPath())) > 0;
    }

    public static synchronized int addForceAddSelectFiles(Project project, List<PatcherSelectFileVO> additions) {
        List<PatcherSelectFileVO> entries = readSelectFiles(project);
        // 备注和优先级不参与去重。 File identity is based on its normalized path.
        Set<String> existing =
                entries.stream().map(row -> patchSelectionKey(row.getPath())).collect(Collectors.toSet());
        int added = 0;
        for (PatcherSelectFileVO entry : additions) {
            if (StringUtil.isNotBlank(entry.getPath()) && existing.add(patchSelectionKey(entry.getPath()))) {
                entries.add(entry);
                added++;
            }
        }
        if (added > 0) flushForceAddSelectFiles(project, entries);
        return added;
    }

    public static synchronized int removeForceAddSelectPaths(Project project, List<String> paths) {
        Set<String> keys = paths.stream().map(PatcherDialog::patchSelectionKey).collect(Collectors.toSet());
        List<PatcherSelectFileVO> entries = readSelectFiles(project);
        int size = entries.size();
        if (entries.removeIf(row -> keys.contains(patchSelectionKey(row.getPath())))) {
            flushForceAddSelectFiles(project, entries);
        }
        return size - entries.size();
    }

    public static Set<String> getForceAddSelectPaths(Project project) {
        return readSelectFiles(project).stream().map(row -> patchSelectionKey(row.getPath())).collect(Collectors.toSet());
    }

    public static String patchSelectionKey(String path) {
        String normalized = com.intellij.openapi.util.io.FileUtil.toCanonicalPath(path);
        return com.intellij.openapi.util.SystemInfo.isFileSystemCaseSensitive ? normalized :
                normalized.toLowerCase(Locale.ROOT);
    }

    public static synchronized void setSelectFiles(Project project, List<PatcherSelectFileVO> files) {
        flushForceAddSelectFiles(project, files);
    }

    private static void flushForceAddSelectFiles(Project project, List<PatcherSelectFileVO> files) {
        Path file = Path.of(project.getBasePath(), ".idea", "ForceAddSelectFiles.json");
        try {
            Files.createDirectories(file.getParent());
            Path staging = Files.createTempFile(file.getParent(), "ForceAddSelectFiles", ".tmp");
            try {
                // 先完整写入再替换清单。 Write the complete list before replacing the saved file.
                Files.writeString(staging, JSON.toJSONString(files));
                try {
                    Files.move(staging, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(staging, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(staging);
            }
        } catch (IOException error) {
            throw new UncheckedIOException("无法保存指定补丁文件列表", error);
        }
    }

    // 按路径整理持久化清单，兼容旧记录的空优先级和重复路径。
    // Normalize the saved list by path and tolerate missing priorities or duplicate paths from older entries.
    private static List<PatcherSelectFileVO> readSelectFiles(Project project) {
        if (project == null || project.getBasePath() == null) return new ArrayList<>();
        File file = new File(new File(project.getBasePath(), ".idea"), "ForceAddSelectFiles.json");
        if (!file.isFile()) return new ArrayList<>();
        List<PatcherSelectFileVO> saved = JSON.parseArray(FileUtil.readUtf8String(file), PatcherSelectFileVO.class);
        Map<String, PatcherSelectFileVO> entries = new LinkedHashMap<>();
        if (saved != null) {
            for (PatcherSelectFileVO entry : saved) {
                if (entry == null || StringUtil.isBlank(entry.getPath())) continue;
                if (entry.getSort() == null) entry.setSort(0);
                entries.putIfAbsent(patchSelectionKey(entry.getPath()), entry);
            }
        }
        List<PatcherSelectFileVO> rows = new ArrayList<>(entries.values());
        rows.sort(Comparator.comparingInt(PatcherSelectFileVO::getSort).reversed());
        return rows;
    }

    public static List<PatcherSelectFileVO> loadForceAddSelectFiles(Project project) {
        List<PatcherSelectFileVO> entries = readSelectFiles(project);
        for (PatcherSelectFileVO entry : entries) {
            entry.setFile(LocalFileSystem.getInstance().findFileByPath(entry.getPath()));
        }
        return entries;
    }

    public static synchronized void clearForceAddSelectFile(Project project) {
        flushForceAddSelectFiles(project, Collections.emptyList());
    }

    private void updateSelectFileTable() {
        ArrayList<SelectDTO> rows = Lists.newArrayList();
        checkBox_OnlySelectFiles.setSelected(false);
        if (checkBox_OnlyTreeSelects.isSelected()) {
            VirtualFile[] selects = V.get(LangDataKeys.VIRTUAL_FILE_ARRAY.getData(event.getDataContext()),
                    new VirtualFile[0]);
            List<PatcherSelectFileVO> vs = getForceAddSelectFiles(event.getProject());
            for (VirtualFile select : selects) {
                if (StringUtil.isBlank(select.getPath())) {
                    continue;
                }

                SelectDTO s = new SelectDTO();
                s.setFile(select);
                s.setPath(select.getPath());
                rows.add(s);
            }
            for (PatcherSelectFileVO select : vs) {
                if (StringUtil.isBlank(select.getPath())) {
                    continue;
                }

                rows.add(ReflectUtil.copy2VO(select, SelectDTO.class));
            }
        } else {
            rows.add(new SelectDTO().path("全部"));
        }

        setSelectTableDatas(rows);
    }

    private void updateSelectFileTable2() {
        ArrayList<SelectDTO> rows = Lists.newArrayList();
        checkBox_OnlyTreeSelects.setSelected(false);
        if (checkBox_OnlySelectFiles.isSelected()) {
            List<PatcherSelectFileVO> vs = getForceAddSelectFiles(event.getProject());
            for (PatcherSelectFileVO select : vs) {
                if (StringUtil.isBlank(select.getPath())) {
                    continue;
                }

                rows.add(ReflectUtil.copy2VO(select, SelectDTO.class));
            }
        } else {
            rows.add(new SelectDTO().path("全部"));
        }

        setSelectTableDatas(rows);
    }

    @lombok.Data
    @Accessors(chain = true)
    public static class SelectDTO extends PatcherSelectFileVO {
        boolean select = true;

        public SelectDTO path(String path) {
            setPath(path);
            return this;
        }

        public SelectDTO file(VirtualFile f) {
            setFile(f);
            return this;
        }

        public SelectDTO setSelect(boolean select) {
            this.select = select;
            return this;
        }
    }

    List<SelectDTO> selectDtos;

    public void setSelectTableDatas(List<SelectDTO> rows) {
        setSelectDtos(rows);

        while (defaultTableModel.getRowCount() > 0) {
            defaultTableModel.removeRow(0);
        }

        for (SelectDTO row : rows) {
            Vector v = new Vector();
            v.add(row.isSelect());
            v.add(row.getPath());
            v.add(row.getMemo());
            defaultTableModel.addRow(v);
        }

        fitTableColumns(selectTable);
    }

    /***
     *   点击了确认，开始导出补丁包        <br>
     *           <br>
     *           <br>
     * @author air Email: 209308343@qq.com
     * @date 2019/12/25 0025 16:17
     * @Param []
     * @return void
     */
    public void onOK() {
        if (awaitSqlConfig()) return;
        ExportContentVO options = getFromUI();
        if (options != null && startExport(options, null, false, Collections.emptySet())) dispose();
    }

    private boolean awaitSqlConfig() {
        if (!rebuild.isSelected() || !exportSql.isSelected() || !sqlConfigPanel.isLoading()) return false;
        Messages.showInfoMessage(event.getProject(), "请等数据库脚本配置扫描完成后再继续。", "数据库脚本配置");
        return true;
    }

    private boolean startExport(ExportContentVO contentVO, Map<String, String> selection, boolean frontendSelected,
                                Set<String> predicted) {
        if (isRuning) {
            LogUtil.error("上一次导出任务还未处理完，请稍后再试!");
            return false;
        }

        try {
            if (selection != null) {
                validateSelectedOutput(contentVO);
                // 预览的扫描结果和进度对象只属于预览，保存配置前释放。
                // Clear preview-only scan results and progress before saving export settings.
                contentVO.indicator = null;
                contentVO.getOutFiles().clear();
            }

            if (contentVO.rebuildsql && contentVO.exportSql && contentVO.temporaryDataSource != null
                    && (contentVO.selectedSqlConfigFiles == null || !contentVO.selectedSqlConfigFiles.isEmpty())) {
                ConnectionUtil.initDataSourceClass(contentVO.temporaryDataSource, event.getProject(), contentPane);
            }

            if (contentVO.saveConfig) {
                ExportNCPatcherUtil.saveConfig(event.getProject(), contentVO);
            }

            Task.Backgroundable backgroundable = new Task.Backgroundable(event.getProject(), "导出中...请等待...") {
                @Override
                public void run(@NotNull ProgressIndicator indicator) {
                    indicator.setText("正在玩命导出NC补丁包中...");
                    indicator.setText2("导出成功后会自动打开文件夹： " + contentVO.outPath);
                    indicator.setIndeterminate(true);
                    long s = System.currentTimeMillis();
                    contentVO.indicator = indicator;
                    File opendir = null;
                    try {
                        // 仅勾选导出时，选中了前端文件才执行已有的重建选项。
                        // For checked exports, rebuild only if the selection contains frontend files.
                        if (contentVO.exportResources && (contentVO.reNpmBuild || !predicted.isEmpty()) &&
                                (selection == null || frontendSelected) && !contentVO.indicator.isCanceled()) {
                            //你懂得！
                            reBuildNpmPatcther(contentVO, indicator);
                        }

                        if (!contentVO.indicator.isCanceled()) {
                            if (selection == null) ExportNCPatcherUtil.export(contentVO);
                            else ExportNCPatcherUtil.exportSelected(contentVO, selection, predicted);
                        }

                        indicator.checkCanceled();

                        File dirToOpen = new File(contentVO.getOutPath());

                        LogUtil.infoAndHide("导出补丁原始目录： " + dirToOpen.getPath());

                        if (contentVO.zip) {
                            opendir = zipPathcers(contentVO, dirToOpen);
                            indicator.checkCanceled();
                            if (contentVO.isDeleteDir()) {
                                FileUtil.del(contentVO.isFormat4Ygj() ? dirToOpen : dirToOpen.getParentFile());
                            }
                        } else {
                            opendir = contentVO.isFormat4Ygj() ? dirToOpen : dirToOpen.getParentFile();
                        }
                        LogUtil.infoAndHide("补丁导出完成，用时 " + ((System.currentTimeMillis() - s) / 1000.0d)
                                + " 秒。位置 " + opendir.getPath());

                        if (opendir != null) {
                            try {
                                if (!opendir.exists()) {
                                    opendir = opendir.getParentFile();
                                    if (!opendir.exists()) {
                                        opendir = opendir.getParentFile();
                                    }
                                }

                                IoUtil.tryOpenFileExpolor(opendir);
                            } catch (Throwable ioException) {
                                ioException.printStackTrace();
                                LogUtil.infoAndHide("导出成功！路径: " + opendir.getPath());
                            }
                        }

                    } catch (com.intellij.openapi.progress.ProcessCanceledException canceled) {
                        LogUtil.infoAndHide("已取消补丁导出");
                        throw canceled;
                    } catch (Exception error) {
                        LogUtil.error("补丁导出失败", error);
                        if (selection != null) throw new IllegalStateException(error.getMessage(), error);
                    }
                }

                @Override
                public void onThrowable(@NotNull Throwable error) {
                    Messages.showErrorDialog(event.getProject(), Objects.toString(error.getMessage(),
                            error.toString()), "补丁导出失败");
                }

                @Override
                public void onFinished() {
                    isRuning = false;
                }
            };
            backgroundable.setCancelText("停止导出");
            backgroundable.setCancelTooltipText("立即停止导出");
            isRuning = true;
            ProgressManager.getInstance().run(backgroundable);
            return true;
        } catch (IOException error) {
            Messages.showWarningDialog(event.getProject(), error.getMessage(), "按预览勾选导出补丁");
        } catch (Throwable ex) {
            ex.printStackTrace();
            LogUtil.error(ex.toString(), ex);
            isRuning = false;
        }
        return false;
    }

    private static void validateSelectedOutput(ExportContentVO options) throws IOException {
        // 勾选导出拒绝复用已有内容的目录，旧文件否则也会被纳入 ZIP。
        // Reject an output directory with old contents, which would otherwise also enter the ZIP.
        Path output = Path.of(options.outPath).toAbsolutePath().normalize().getParent();
        if (Files.exists(output)) {
            if (!Files.isDirectory(output)) throw new IOException("导出位置不是目录：" + output);
            try (java.util.stream.Stream<Path> children = Files.list(output)) {
                if (children.findAny().isPresent()) throw new IOException("请选择空的导出目录：" + output);
            }
        }
        Path result = options.format4Ygj ? output.resolveSibling(output.getFileName() + "-云管家补丁") : output;
        if (!result.equals(output) && Files.exists(result)) {
            throw new IOException("云管家补丁目录已存在：" + result);
        }
        if (options.zip && Files.exists(result.resolveSibling(result.getFileName() + ".zip"))) {
            throw new IOException("同名补丁压缩包已存在：" + result.getFileName() + ".zip");
        }
    }

    private void reBuildNpmPatcther(ExportContentVO contentVO, @NotNull ProgressIndicator indicator) throws IOException {
        File dir = new File(contentVO.hotwebsResourcePath);
        if (contentVO.exportResources && dir.isDirectory()) {
            FileContentVO file = new FileContentVO()
                    .setFile(contentVO.hotwebsResourcePath)
                    .setFileTo(contentVO.hotwebsResourcePath + File.separatorChar + "dist")
                    .setName(FileContentVO.NAME_HOTWEBS_NCCLOUD_RESOURCE);
            new HotwebNccloudFrontCopyOutPutFileImpl().build(
                    contentVO
                    , file
            );
        }
    }

    private File zipPathcers(ExportContentVO contentVO, File dirToOpen) {
        File zip = null;
        if (contentVO.isFormat4Ygj()) {
            zip = new File(dirToOpen.getParentFile(), dirToOpen.getName() + ".zip");
            contentVO.indicator.setText("自动打包成zip压缩包中..." + zip.getPath());
            zip = ZipUtil.zip(dirToOpen);
        } else {
            zip = new File(dirToOpen.getParentFile().getParentFile(), dirToOpen.getParentFile().getName() + ".zip");
            contentVO.indicator.setText("自动打包成zip压缩包中..." + zip.getPath());
            zip = ZipUtil.zip(dirToOpen.getParentFile());
        }

        LogUtil.infoAndHide("自动打包成补丁zip压缩包的硬盘路径： " + zip.getPath() + " ,文件夹: " + dirToOpen.getPath());

        return zip;
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return "PatcherDialog";
    }

    private void onCancel() {
        dispose();
    }
}
