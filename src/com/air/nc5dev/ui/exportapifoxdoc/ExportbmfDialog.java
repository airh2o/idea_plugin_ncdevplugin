package com.air.nc5dev.ui.exportapifoxdoc;

import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.ui.DialogForm;
import cn.hutool.core.io.FileUtil;
import com.air.nc5dev.enums.NcVersionEnum;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.ExceptionUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.ReflectUtil;
import com.air.nc5dev.util.V;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.util.jdbc.resulthandel.VOArrayListResultSetExtractor;
import com.air.nc5dev.util.meta.database.MetaBFMReadFromDatabaseUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.air.nc5dev.vo.meta.ComponentAggVO;
import com.air.nc5dev.vo.meta.SearchComponentVO;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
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
    /** 保存目录选择框的默认目录；null 时回退到项目根目录下的固定输出目录。 */
    private File defaultExportDir;

    public ExportbmfDialog(Project project) {
        this(project, null);
    }

    /**
     * @param defaultExportDir Project 视图右键选中的文件夹（或文件所在文件夹），作为保存目录选择框的默认位置。
     */
    public ExportbmfDialog(Project project, File defaultExportDir) {
        super(project);
        this.project = project;
        this.defaultExportDir = defaultExportDir;
        createCenterPanel();
        init();
        setOKButtonText("导出全部结果");
        setCancelButtonText("关闭窗口");
        setTitle("根据数据库元数据生成Apifox接口文档");
    }

    private void createCenterPanel0() throws Exception {
        JBTabbedPane jtab = new JBTabbedPane();
        contentPane = jtab;
        {

            panel_main = new JBPanel();
            // 将 Apifox 导出的数据源和筛选集中在结果表上方，主要空间留给查询结果。
            // Group the Apifox export source and filters above the results table so results can use the main area.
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

        if (runing.get()) {
            LogUtil.infoAndHide("请等待上一次搜索完成...再试");
            return;
        }

        long start = System.currentTimeMillis();
        runing.set(true);
        try {
            doSearch();

            long end = System.currentTimeMillis();
            labelInfo.setText("搜索完成,匹配数: " + CollUtil.size(result) + "   耗时: " + ((end - start) / 1000) + " 秒");
        } finally {
            runing.set(false);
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

    public void export2Files(List<SearchComponentVO> vs) {
        Task.Backgroundable backgroundable = new Task.Backgroundable(project, "正在导出...请耐心等待") {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                try {
                    export2Files0(vs, indicator);
                } finally {
                }
            }
        };
        backgroundable.setCancelText("停止任务");
        backgroundable.setCancelTooltipText("停止这个任务");
        ProgressManager.getInstance().run(backgroundable);
    }

    public void export2Files0(List<SearchComponentVO> vs, ProgressIndicator indicator) {
        //选择保存位置
        // 从 Project 视图右键触发时，保存目录选择框默认落在选中的文件夹里。
        // Start the directory chooser in the folder selected in the Project tree when invoked from there.
        File outDir = defaultExportDir != null && defaultExportDir.isDirectory()
                ? defaultExportDir
                : new File(getProject().getBasePath(), "根据数据库元数据生成Apifox接口文档");
        if (!outDir.exists()) {
            outDir.mkdirs();
        }

        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogType(JFileChooser.SAVE_DIALOG);
        fileChooser.setCurrentDirectory(outDir);
        fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fileChooser.setDialogTitle("选择保存路径(选择文件夹):");
        int flag = fileChooser.showSaveDialog(null);
        if (flag == JFileChooser.APPROVE_OPTION
                && fileChooser.getSelectedFile() != null) {
            outDir = fileChooser.getSelectedFile();
        } else {
            outDir = null;
        }

        if (outDir == null) {
            return;
        }

        Connection con = null;
        try {
            NCDataSourceVO ds = selectedDataSource();
            con = ConnectionUtil.getConn(ds);
            for (SearchComponentVO v : vs) {
                if (indicator.isCanceled()) {
                    LogUtil.infoAndHide("手工取消任务完成，导出文件: " + outDir.getPath());
                    return;
                }
                indicator.setText("导出： " + v.getName() + "  " + v.getDisplayName() + " 中...");
                ComponentAggVO agg = new MetaBFMReadFromDatabaseUtil(con).readAggVO(v.getId(), getProject());
                String str = toApifoxJSON(con, agg);
                FileUtil.writeUtf8String(str, new File(outDir, v.getOwnModule() + '_' + v.getName() + ".json"));
            }

            LogUtil.infoAndHide("导出文件完成: " + outDir.getPath());

            IoUtil.tryOpenFileExpolor(outDir);
        } catch (Throwable e) {
            e.printStackTrace();
            LogUtil.error(e.getMessage(), e);
        } finally {
            IoUtil.close(con);
        }
    }

    public String toApifoxJSON(Connection con, ComponentAggVO agg) {
        try {
            ApifoxObjVO apifoxObjVO = MakeApifoxJsonUtil.meta(con, agg);

            return JSON.toJSONString(apifoxObjVO, SerializerFeature.PrettyFormat);
        } catch (Throwable e) {
            e.printStackTrace();
            LogUtil.error(e.getMessage(), e);
            ExceptionUtil.wrapRuntime(e);
        } finally {
        }
        return null;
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

    // 查询、预览和导出统一使用当前下拉选项，避免临时连接只在部分步骤生效。
    // Resolve the same dropdown selection for query, preview, and export so a temporary connection applies throughout.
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
