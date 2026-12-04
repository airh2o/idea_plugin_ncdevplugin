package com.air.nc5dev.ui.exportbmf;

import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.ui.DialogForm;
import cn.hutool.core.io.FileUtil;
import com.air.nc5dev.enums.NcVersionEnum;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.ReflectUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.V;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.util.jdbc.resulthandel.VOArrayListResultSetExtractor;
import com.air.nc5dev.util.meta.database.MetaBFMReadFromDatabaseUtil;
import com.air.nc5dev.util.meta.xml.MetaBFMReadFromBmfFileUtil;
import com.air.nc5dev.util.meta.xml.MetaAggVOConvertToXmlUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.air.nc5dev.vo.meta.ClassDTO;
import com.air.nc5dev.vo.meta.ComponentAggVO;
import com.air.nc5dev.vo.meta.ComponentDTO;
import com.air.nc5dev.vo.meta.SearchComponentVO;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextArea;
import lombok.Data;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JScrollPane;
import javax.swing.table.DefaultTableModel;
import java.awt.event.ActionEvent;
import java.io.File;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Vector;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/***
 *     弹框UI        <br>
 *           <br>
 *           <br>
 *           <br>
 * @author air Email: 209308343@qq.com
 * @date 2019/12/25 0025 15:29
 * @Param
 * @return
 */
@Data
public class ExportbmfDialog extends DialogWrapper {
    public static String[] tableNames = new String[]{
            "序号", "组件名", "组件显示名", "模块", "名称空间"
            , "版本号", "ID", "文件版本号", "文件名", "组件类型"
            , "文件路径"
    };
    public static String[] tableAttrs = new String[]{
            "order1", "name", "displayName", "ownModule", "namespace"
            , "version", "id", "fileVersion", "fileName", "metaType"
            , "filePath"
    };

    public static Map<String, AtomicBoolean> HOME_CACHEED_MAP = new ConcurrentHashMap<>();
    /**
     * key = 项目， value=(key= componentId，value= 组织基本信息)
     */
    public static Map<Project, Map<String, SearchComponentVO>> CACHE_COMPONENTID2COMVOMAP = new ConcurrentHashMap<>();
    /**
     * key = 项目， value=(key= 实体id，value= 组织基本信息)
     */
    public static Map<Project, Map<String, SearchComponentVO>> CACHE_ENTITYID2COMVOMAP = new ConcurrentHashMap<>();

    JBTabbedPane contentPane;
    JBPanel panel_main;
    BmfListTable table;
    DefaultComboBoxModel<NcVersionEnum> comboBoxModelNCVersion;
    DefaultComboBoxModel<NCDataSourceVO> comboBoxModelDb;
    ComboBox comboBoxNCVersion;
    ComboBox comboBoxDb;
    JBTextArea textFieldSerach;
    JBCheckBox checkBoxOnlyNoMatch;
    JBCheckBox checkBoxOnlyHasFile;
    JBCheckBox checkBoxOnlyBmf;
    JButton buttonSearch;
    JBLabel labelInfo;
    JScrollPane panel_table;
    DefaultTableModel tableModel;
    AtomicBoolean update = new AtomicBoolean(false);
    int height = 800;
    int width = 1200;
    Project project;
    AtomicBoolean runing = new AtomicBoolean(false);
    volatile List<SearchComponentVO> result;
    /** 导出目录选择框的默认目录；null 时回退到项目根目录。 */
    private File defaultExportDir;

    public ExportbmfDialog(Project project) {
        this(project, null);
    }

    /**
     * @param defaultExportDir Project 视图右键选中的文件夹（或文件所在文件夹），作为导出目录选择框的默认位置。
     */
    public ExportbmfDialog(Project project, File defaultExportDir) {
        super(project);
        this.project = project;
        this.defaultExportDir = defaultExportDir;
        createCenterPanel();
        init();
        setOKButtonText("导出全部结果");
        setCancelButtonText("关闭窗口");
        setTitle("从数据库抽取生成BMF最新文件");
    }

    private void createCenterPanel0() throws Exception {
        JBTabbedPane jtab = new JBTabbedPane();
        contentPane = jtab;
        {

            panel_main = new JBPanel();
            // 把数据库和筛选选项放在组件表上方，让大量组件可以在可伸缩的表格中浏览。
            // Keep the database and filters above a resizable component table for browsing larger result sets.
            DialogForm.install(panel_main);
            jtab.addTab("元数据列表", panel_main);

            comboBoxModelNCVersion = new DefaultComboBoxModel<>(NcVersionEnum.values());
            final List<NCDataSourceVO> dataSourceVOS = NCPropXmlUtil.readDataSources(getProject());
            comboBoxModelDb = new DefaultComboBoxModel<>(new Vector(
                    dataSourceVOS.stream()
                            .map(v -> v.getDataSourceName() + '/' + v.getUser())
                            .collect(Collectors.toList())
            ));

            JBLabel label = new JBLabel("NC版本:");
            DialogForm.addControl(panel_main, label, 0, 0, 1);
            comboBoxNCVersion = new ComboBox(comboBoxModelNCVersion);
            DialogForm.addInput(panel_main, comboBoxNCVersion, 1, 0, 0);

            label = new JBLabel("数据源:");
            DialogForm.addControl(panel_main, label, 0, 1, 1);
            comboBoxDb = new ComboBox(comboBoxModelDb);
            comboBoxDb.setSelectedIndex(NCPropXmlUtil.getDefaultDataSourceIndex(getProject(), dataSourceVOS));
            DialogForm.addInput(panel_main, comboBoxDb, 1, 1, 1);
            DialogForm.addControl(panel_main,
                    TemporaryDatabaseDialog.selectorButton(getProject(), comboBoxDb), 2, 1, 0);

            checkBoxOnlyNoMatch = new JBCheckBox("只显示版本不一致的");
            DialogForm.addControl(panel_main, checkBoxOnlyNoMatch, 0, 2, 1);

            checkBoxOnlyHasFile = new JBCheckBox("只显示能找到文件的");
            DialogForm.addControl(panel_main, checkBoxOnlyHasFile, 1, 2, 1);

            checkBoxOnlyBmf = new JBCheckBox("只显示BMF");
            DialogForm.addControl(panel_main, checkBoxOnlyBmf, 2, 2, 0);

            textFieldSerach = new JBTextArea();
            textFieldSerach.setEditable(true);
            textFieldSerach.setLineWrap(true);
            DialogForm.addInput(panel_main, textFieldSerach, 0, 3, 1);

            buttonSearch = new JButton("搜索");
            DialogForm.addControl(panel_main, buttonSearch, 1, 3, 0);

            labelInfo = new JBLabel();
            DialogForm.addControl(panel_main, labelInfo, 0, 4, 0);
            tableModel = new DefaultTableModel(null, tableNames);
            table = new BmfListTable(tableModel, this);
            panel_table = new JBScrollPane(table);
            panel_table.setAutoscrolls(true);
            DialogForm.addContent(panel_main, panel_table, 5);

            initListeners();
        }

        //设置点默认值
        initDefualtValues();
    }

    /**
     * 搜索
     *
     * @param e
     */
    public void onSearch(ActionEvent e) {
        ConnectionUtil.initDataSourceClass(
                selectedDataSource()
                , project
                , contentPane);

        if (CACHE_COMPONENTID2COMVOMAP.get(getProject()) == null) {
            initFiles(1);
        } else {
            initFiles(0);
        }
    }

    private void doSearch() {
        Connection con = null;
        Statement st = null;
        ResultSet rs = null;
        try {
            String sql = textFieldSerach.getText().trim();
            NCDataSourceVO ds = selectedDataSource();
            con = ConnectionUtil.getConn(ds);
            st = con.createStatement();
            rs = st.executeQuery(sql);
            result = new VOArrayListResultSetExtractor<SearchComponentVO>(SearchComponentVO.class).extractData(rs);
            if (CollUtil.isEmpty(result)) {
                loadDatas(null);
                return;
            }

            result.sort((r1, r2) -> V.get(r1.getOrder1(), 0).compareTo(V.get(r2.getOrder1(), 0)));

            //匹配 bmf文件这些
            Map<String, SearchComponentVO> bmfmap = CACHE_COMPONENTID2COMVOMAP.get(getProject());
            if (bmfmap != null) {
                boolean onlyNoMatch = checkBoxOnlyNoMatch.isSelected();
                boolean onlyHasFile = checkBoxOnlyHasFile.isSelected();
                boolean onlyOnlyBmf = checkBoxOnlyBmf.isSelected();
                Iterator<SearchComponentVO> it = result.iterator();
                while (it.hasNext()) {
                    SearchComponentVO vo = it.next();

                    if (onlyOnlyBmf) {
                        if (Boolean.TRUE.equals(vo.getIsbizmodel())
                                /* || (
                                        StringUtil.isNotBlank(vo.getMetaType())
                                                && !".bmf".equalsIgnoreCase(vo.getMetaType())
                                )*/
                        ) {
                            it.remove();
                        }
                    }

                    SearchComponentVO b = bmfmap.get(vo.getId());
                    if (b == null) {
                        vo.setFileName(null);
                        vo.setFilePath(null);
                        vo.setFileVersion(null);

                        if (onlyHasFile) {
                            it.remove();
                        }

                        continue;
                    }

                    vo.setFileName(b.getFileName());
                    vo.setFilePath(b.getFilePath());
                    vo.setFileVersion(b.getFileVersion());

                    if (onlyOnlyBmf && vo.getFileName() != null && !vo.getFileName().toLowerCase().endsWith(".bmf")) {
                        it.remove();
                    } else {
                        if (onlyNoMatch) {
                            if (StringUtil.equalsIgnoreCase(vo.getVersion(), vo.getFileVersion())) {
                                it.remove();
                            }
                        }
                    }
                }
            }

            loadDatas(result);
        } catch (Throwable e) {
            e.printStackTrace();
            LogUtil.error(e.getMessage(), e);
        } finally {
            IoUtil.close(rs);
            IoUtil.close(st);
            IoUtil.close(con);
        }
    }

    /**
     * 导出
     */
    @Override
    protected void doOKAction() {
        export2Files(getResult());
        // super.doOKAction();
    }

    // 在启动后台导出前确认组件、数据源和目录，并固定本次导出的选择。
    // Validate components, source, and destination before starting the job, then capture the selection for that export.
    public void export2Files(List<SearchComponentVO> components) {
        if (components == null || components.isEmpty()) {
            Messages.showInfoMessage(project, "请先查询或选择要导出的元数据组件", "导出元数据");
            return;
        }
        NCDataSourceVO source = selectedDataSource();
        if (source == null) {
            Messages.showErrorDialog(project, "请选择或录入数据库连接", "导出元数据");
            return;
        }
        // 从 Project 视图右键触发时，导出目录选择框默认落在选中的文件夹里。
        // Start the directory chooser in the folder selected in the Project tree when invoked from there.
        File start = defaultExportDir != null && defaultExportDir.isDirectory()
                ? defaultExportDir : new File(getProject().getBasePath());
        JFileChooser chooser = new JFileChooser(start);
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("选择元数据导出目录");
        if (chooser.showSaveDialog(contentPane) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File destination = chooser.getSelectedFile();
        ConnectionUtil.initDataSourceClass(source, project, contentPane);
        List<SearchComponentVO> selection = new ArrayList<>(components);
        ProgressManager.getInstance().run(new Task.Backgroundable(project, "正在导出元数据", true) {
            private final List<String> failures = new ArrayList<>();

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try (Connection connection = ConnectionUtil.getConn(source)) {
                    FileUtil.mkdir(destination);
                    MetaBFMReadFromDatabaseUtil reader = new MetaBFMReadFromDatabaseUtil(connection);
                    for (SearchComponentVO component : selection) {
                        indicator.checkCanceled();
                        indicator.setText2(component.getDisplayName());
                        try {
                            ComponentAggVO metadata = reader.readAggVO(component.getId(), project);
                            String name = StringUtil.get(component.getFileName(),
                                    component.getOwnModule() + '_' + component.getName() + ".bmf");
                            File output = new File(destination, new File(name).getName());
                            FileUtil.writeUtf8String(new MetaAggVOConvertToXmlUtil(metadata).toBmfStr(), output);
                        } catch (Exception error) {
                            failures.add(component.getName());
                            LogUtil.error("导出元数据组件失败 " + component.getName(), error);
                        }
                    }
                } catch (com.intellij.openapi.progress.ProcessCanceledException canceled) {
                    throw canceled;
                } catch (Exception error) {
                    throw new IllegalStateException("导出元数据失败", error);
                }
            }

            @Override
            public void onSuccess() {
                if (!failures.isEmpty()) {
                    Messages.showWarningDialog(project, "以下元数据组件导出失败，请查看插件日志。\n"
                            + String.join("、", failures), "元数据导出结果");
                }
                if (failures.size() < selection.size()) {
                    IoUtil.tryOpenFileExpolor(destination);
                }
            }

            @Override
            public void onThrowable(@NotNull Throwable error) {
                LogUtil.error(error.getMessage(), error);
                Messages.showErrorDialog(project, error.toString(), "导出元数据失败");
            }
        });
    }

    public static void searchAllBmfFile(ProgressIndicator indicator, Project project) {
        searchHomeBmfFileIfNeed(indicator, project);

        searchProjectBmfFile(indicator, project);
    }

    public static void searchAllBmfFileForce(ProgressIndicator indicator, Project project) {
        File home = new File(ProjectNCConfigUtil.getNCHomePath(project));
        if (!home.isDirectory()) {
            return;
        }

        searchHomeBmfFile(indicator, project);

        searchProjectBmfFile(indicator, project);
    }

    /**
     * 只初始化一次！
     *
     * @param indicator
     * @param project
     */
    public static void searchHomeBmfFileIfNeed(ProgressIndicator indicator, Project project) {
        File home = new File(ProjectNCConfigUtil.getNCHomePath(project));
        if (!home.isDirectory()) {
            return;
        }

        AtomicBoolean initHome = HOME_CACHEED_MAP.get(home.getPath());
        if (initHome == null) {
            HOME_CACHEED_MAP.putIfAbsent(home.getPath(), new AtomicBoolean(false));
        }
        initHome = HOME_CACHEED_MAP.get(home.getPath());
        if (!initHome.get()) {
            return;
        }

        searchHomeBmfFile(indicator, project);
    }

    /**
     * 只初始化一次！
     *
     * @param indicator
     * @param project
     */
    public static void searchProjectBmfFileIfNeed(ProgressIndicator indicator, Project project) {
        File home = new File(ProjectNCConfigUtil.getNCHomePath(project));
        if (!home.isDirectory()) {
            return;
        }

        AtomicBoolean initHome = HOME_CACHEED_MAP.get(home.getPath());
        if (initHome == null) {
            HOME_CACHEED_MAP.putIfAbsent(home.getPath(), new AtomicBoolean(false));
        }
        initHome = HOME_CACHEED_MAP.get(home.getPath());
        if (!initHome.get()) {
            return;
        }
        searchProjectBmfFile(indicator, project);
    }

    public static void searchHomeBmfFile(ProgressIndicator indicator, Project project) {
        File home = new File(ProjectNCConfigUtil.getNCHomePath(project));
        if (!home.isDirectory()) {
            return;
        }

        AtomicBoolean initHome = HOME_CACHEED_MAP.get(home.getPath());
        if (initHome == null) {
            HOME_CACHEED_MAP.putIfAbsent(home.getPath(), new AtomicBoolean(false));
        }
        initHome = HOME_CACHEED_MAP.get(home.getPath());

        File modules = new File(home, "modules");
        if (!modules.isDirectory()) {
            return;
        }

        List<File> bmfs = V.get(IoUtil.getAllFiles(modules
                , true
                , f -> f.isFile() || !(
                        f.getName().equalsIgnoreCase(".idea")
                                || f.getName().equalsIgnoreCase(".git")
                                || f.getName().equalsIgnoreCase(".settings")
                                || f.getName().equalsIgnoreCase(".svn")
                )
                , ".bmf", ".bpf"), new ArrayList<>());

        readBmfFileInfo2Cache(bmfs, indicator, project);

        initHome.compareAndSet(initHome.get(), true);
    }

    public static void readBmfFileInfo2Cache(List<File> bmfs, ProgressIndicator indicator, Project project) {
        CACHE_COMPONENTID2COMVOMAP.putIfAbsent(project, new ConcurrentHashMap<>());
        CACHE_ENTITYID2COMVOMAP.putIfAbsent(project, new ConcurrentHashMap<>());
        Map<String, SearchComponentVO> componentIdMap = CACHE_COMPONENTID2COMVOMAP.get(project);
        Map<String, SearchComponentVO> entityIdMap = CACHE_ENTITYID2COMVOMAP.get(project);
        for (File bmf : bmfs) {
            try {
                if (indicator.isCanceled()) {
                    LogUtil.infoAndHide("取消缓存BMF任务完成");
                    return;
                }
                indicator.setText("正在读取BMF文件到缓存: " + bmf.getPath());

                ComponentDTO c = MetaBFMReadFromBmfFileUtil.readComponentBaseInfo(FileUtil.readUtf8String(bmf));
                SearchComponentVO s = ReflectUtil.copy2VO(c, SearchComponentVO.class);
                s.setFileName(bmf.getName());
                s.setFilePath(bmf.getPath());
                s.setFileVersion(c.getVersion());

                if (StringUtil.isBlank(c.getMetaType())) {
                    if (Boolean.FALSE.equals(c.getIsbizmodel()) || StringUtil.endWithIgnoreCase(s.getFileName(),
                            ".bmf")) {
                        c.setMetaType(".bmf");
                    } else {
                        c.setMetaType(".bpf");
                    }
                }

                componentIdMap.put(c.getId(), s);

                if (s.getClassDTOS() != null) {
                    for (ClassDTO entity : s.getClassDTOS()) {
                        entityIdMap.put(entity.getId(), s);
                    }
                }
            } catch (Throwable e) {
                System.err.println(bmf.getPath() + " error " + e.getMessage());
                e.printStackTrace();
            }
        }
    }

    public static void searchProjectBmfFile(ProgressIndicator indicator, Project project) {
        List<File> bmfs = V.get(IoUtil.getAllFiles(
                new File(project.getBasePath())
                , true
                , f -> f.isFile() || !(
                        f.getName().equalsIgnoreCase(".idea")
                                || f.getName().equalsIgnoreCase(".git")
                                || f.getName().equalsIgnoreCase(".settings")
                                || f.getName().equalsIgnoreCase(".svn")
                )
                , ".bmf", ".bpf"), new ArrayList<>());

        readBmfFileInfo2Cache(bmfs, indicator, project);
    }

    public void initFiles(int type) {
        if (runing.get()) {
            LogUtil.infoAndHide("请等待上一次搜索完成...再试");
            return;
        }

        long start = System.currentTimeMillis();
        runing.set(true);
        Task.Backgroundable backgroundable = new Task.Backgroundable(project, "正在搜索...请耐心等待(第一次搜索会初始化扫描HOME中BMF文件.." +
                ".初始化只会运行一次)") {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    if (1 == type) {
                        searchAllBmfFileForce(indicator, project);
                    } else if (0 == type) {
                        searchProjectBmfFile(indicator, project);
                    }
                } finally {
                    runing.set(false);

                    doSearch();

                    long end = System.currentTimeMillis();
                    labelInfo.setText("搜索完成,匹配数: " + CollUtil.size(result) + "   耗时: " + ((end - start) / 1000) + " 秒");
                }
            }
        };
        backgroundable.setCancelText("停止任务");
        backgroundable.setCancelTooltipText("停止这个任务");
        ProgressManager.getInstance().run(backgroundable);
    }


    @Override
    public void doCancelAction() {
        super.doCancelAction();
    }

    @Override
    protected JComponent createCenterPanel() {
        if (contentPane == null) {
            try {
                createCenterPanel0();
            } catch (Exception e) {
                e.printStackTrace();
                LogUtil.error(e.getMessage(), e);
            }
        }

        return this.contentPane;
    }

    // 查询和导出共享当前连接，避免选中临时库后又从默认库读取组件。
    // Share the active connection between query and export so selecting a temporary database also applies to
    // component export.
    private NCDataSourceVO selectedDataSource() {
        return TemporaryDatabaseDialog.selected(comboBoxDb,
                index -> NCPropXmlUtil.getDataSource(getProject(), index));
    }

    public void initDefualtValues() {
        try {
            textFieldSerach.setText("select " +
                    "\n        1 as order1, name,displayname,ownmodule, namespace,version, id " +
                    "\nfrom md_component where 1=1 " +
                    "\n        and displayname like '%销售订单%' " +
                    "\norder by ts desc ");
            NcVersionEnum ncVersion = ProjectNCConfigUtil.getNCVersion(getProject());
            comboBoxNCVersion.setSelectedItem(ncVersion);
            labelInfo.setText("注意:粉红色背景意思是找不到bmf文件或版本和数据库不一致！(导出的元数据文件一定要自己测试是否正常哈！)" +
                    " 表格行点击鼠标右键可以导出指定行! 暂不支持导出bpf业务操作组件!");
        } catch (Throwable e) {
            e.printStackTrace();
            LogUtil.error(e.getMessage(), e);
        }
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return this.getClass().getName();
    }

    private void onCancel() {
        dispose();
    }


    private void initListeners() {
        table.addMouseListener(new ExportbmfTableMouseListenerImpl(this));
        buttonSearch.addActionListener(this::onSearch);
    }

    public void removeAll(DefaultTableModel tm) {
        update.set(false);
        while (tm.getRowCount() > 0) {
            tm.removeRow(0);
        }
    }

    public void loadDatas(List<SearchComponentVO> vs) {
        result = vs;
        update.set(false);
        DefaultTableModel tm = tableModel;
        removeAll(tm);

        if (CollUtil.isNotEmpty(vs)) {
            for (SearchComponentVO e : vs) {
                Vector row = new Vector();
                for (int i = 0; i < tableAttrs.length; i++) {
                    row.add(ReflectUtil.getFieldValue(e, tableAttrs[i]));
                }
                tm.addRow(row);
            }
            table.fitTableColumns();
        }
    }
}
