package com.air.nc5dev.ui.listener;

import com.air.nc5dev.acion.NC5HomePathConfigAction;
import com.air.nc5dev.ui.NC5HomeConfigDiaLogPanel;
import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.util.NCPassWordUtil;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.idea.ProjectUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.ItemEvent;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;

/**
 * NC5HomeConfigDialogUI 的监听器
 */
public class NC5HomeConfigDialogUIListener {
    private boolean reloadingDataSources;
    private NC5HomeConfigDiaLogPanel ui;

    /**
     * 当点击了  测试数据库链接
     *
     * @param e
     */
    private void OnTestDb(ActionEvent e) {
        NCDataSourceVO temporary = ui.getTemporaryConnection();
        if (temporary != null) {
            TemporaryDatabaseDialog.testConnection(ui.getProject(), ui, temporary);
            return;
        }
        NCDataSourceVO ds = NCPropXmlUtil.getDataSource(ui.getProject(), ui.comboBox_datasource.getSelectedIndex());
        if (ds == null) {
            Messages.showErrorDialog(ui.getProject(), "请先选择 NC 数据源", "数据库连接");
            return;
        }
        ds.setPassword(ui.getTextField_pass().getText());

        ConnectionUtil.initDataSourceClass(ds
                , ui.getProject()
                , ui);

        testConnectDb(ds);
    }

    private void OnTempInputPass(ActionEvent e) {
        NCDataSourceVO ds = NCPropXmlUtil.getDataSource(ui.getProject(), ui.comboBox_datasource.getSelectedIndex());
        if (ds == null) {
            Messages.showErrorDialog(ui.getProject(), "请先选择 NC 数据源", "数据库连接");
            return;
        }
        String dsname = ds.getDataSourceName();
        if (StringUtils.isBlank(dsname)) {
            Messages.showErrorDialog(ui.getProject(), "当前数据源名称为空，无法指定密码", "指定密码");
            return;
        }
        String password = JOptionPane.showInputDialog(ui, "指定密码（留空确定则恢复自动解密）",
                ui.getTextField_pass().getText());
        if (password == null) return; // 取消：什么都不改
        String projectKey = NCPassWordUtil.specifiedPasswordKey(dsname);
        String home = ProjectNCConfigUtil.getNCHomePath(ui.getProject());
        if (password.trim().isEmpty()) {
            // 留空确定：删除持久指定密码，清除内存覆盖，恢复自动解密结果。
            // 没有 remove API，写空串即可（decode 侧用 isNotBlank 判定，空串等同未指定）。
            ProjectNCConfigUtil.setNCConfigPropertice(ui.getProject(), projectKey, "");
            ProjectNCConfigUtil.saveConfig2File(ui.getProject());
            NCPassWordUtil.TEMP_PASS.remove(home + ":" + dsname);
            NCDataSourceVO reloaded = NCPropXmlUtil.getDataSource(ui.getProject(), ui.comboBox_datasource.getSelectedIndex());
            ui.getTextField_pass().setText(reloaded == null ? "" : StringUtils.defaultString(reloaded.getPassword()));
            return;
        }
        // 录入了值：持久化到 nc.properties（按 project 隔离），并让当前会话立即生效。
        ProjectNCConfigUtil.setNCConfigPropertice(ui.getProject(), projectKey, password);
        ProjectNCConfigUtil.saveConfig2File(ui.getProject());
        NCPassWordUtil.TEMP_PASS.put(home + ":" + dsname, password);
        ui.getTextField_pass().setText(password);
    }

    /**
     * 测试数据源链接
     *
     * @param ds
     */
    public void testConnectDb(NCDataSourceVO ds) {
        //final String ora11 = "ORACLE11G", ora10 = "ORACLE10G", sqlserver = "SQLSERVER2008", db297 = "DB297";
        Connection con;
        String user = ui.textField_user.getText();
        String password = ui.textField_pass.getText();
        String className = ds.getDriverClassName();
        String url = ui.textField_ip.getText();

        if (ds.getDatabaseUrl().toLowerCase().contains("jdbc:oracle:")) {
            try {
                Class.forName("oracle.jdbc.OracleDriver");
            } catch (ClassNotFoundException e) {
                e.printStackTrace();
            }
        }

        try {
            if (StringUtils.isNotBlank(className)) {
                Class.forName(className);
            }
            con = DriverManager.getConnection(url, user, password);
            con.close();
        } catch (Exception e) {
            LogUtil.error(e.toString(), e);
            Messages.showErrorDialog(ProjectUtil.getDefaultProject(), e.toString(), "连接失败");
            return;
        }

        Messages.showMessageDialog("连接成功", "提示", null);
    }

    /**
     * 当点击了  选择HOME文件夹
     *
     * @param e
     */
    private void OnChoseHomeDir(ActionEvent e) {
        VirtualFile virtualFile = FileChooser.chooseFile(new FileChooserDescriptor(false, true
                        , false, false, false, false), null
                , null);
        if (null == virtualFile) {
            return;
        }
        String path = virtualFile.getPath();
        File home = new File(path);
        if (home.exists() && home.isDirectory()) {
            ui.textField_home.setText(home.getPath());
            readNCConfig();
        } else {
            Messages.showMessageDialog("请选择正确的文件夹！", "错误", null);
        }
    }

    /**
     * 读取 NC的各种基本配置信息
     */
    private void readNCConfig() {
        ProjectNCConfigUtil.setNCConfigPropertice(ui.getProject(), ProjectNCConfigUtil.KEY_PROJECT_NC_CONFIG_NCHOME,
                ui.textField_home.getText());
        loadConf();
    }

    /**
     * 当点击了  新增开发数据源
     *
     * @param e
     */
    private void OnAddDesgin(ActionEvent e) {
        NCPropXmlUtil.loadConfFromFile(ProjectNCConfigUtil.getNCHomePath());
        if (NCPropXmlUtil.isDataSourceEmpty()) {
            return;
        }
        final String designName = "design";
        boolean hasDesign = NCPropXmlUtil.stream().anyMatch(ncDataSourceVO -> designName.equals(ncDataSourceVO
                .getDataSourceName()));
        if (hasDesign) {
            return;
        }

        try {
            NCDataSourceVO design = NCPropXmlUtil.get(ui.comboBox_datasource
                    .getSelectedIndex()).clone();
            design.setDataSourceName(designName);
            design.setIsBase("false");
            NCPropXmlUtil.add(design);
            putDataSourceVOs2UI(NCPropXmlUtil.getDataSourceVOS(ui.getProject()));

        } catch (CloneNotSupportedException e1) {
            e1.printStackTrace();
            Messages.showErrorDialog(ProjectUtil.getDefaultProject(), e.toString(), "新增design数据源错误");
        }

    }

    /**
     * 当点击了  保存确认
     *
     * @param e
     */
    public void OnSave(@Nullable ActionEvent e) {
        Project project = ui.getProject();
        ProjectNCConfigUtil.setNCConfigPropertice(project, ProjectNCConfigUtil.KEY_PROJECT_NC_CONFIG_NCHOME,
                ui.textField_home.getText());
        ProjectNCConfigUtil.setNCConfigPropertice(project, ProjectNCConfigUtil.KEY_PROJECT_NC_CONFIG_CLIENT_IP,
                ui.textField_clientip.getText());
        ProjectNCConfigUtil.setNCConfigPropertice(project, ProjectNCConfigUtil.KEY_PROJECT_NC_CONFIG_CLIENT_PORT,
                ui.textField_cientport.getText());
        ProjectNCConfigUtil.setNCConfigPropertice(project, "libScope",
                ui.comboBox_libScope.getSelectedItem().toString());
        ProjectNCConfigUtil.setNCConfigPropertice(project, "nc.version",
                ui.comboBox_ncversion.getSelectedItem().toString());
        // 按名称保存默认源，让 prop.xml 调整顺序后仍能恢复同一条连接。
        // Save the default by name so the same source can be restored even after prop.xml is reordered.
        Object selected = ui.comboBox_datasource.getSelectedItem();
        if (selected != null) {
            ProjectNCConfigUtil.setNCConfigPropertice(project, ProjectNCConfigUtil.KEY_DEFAULT_DATA_SOURCE,
                    selected.toString());
        }
        ProjectNCConfigUtil.saveConfig2File(project);
        com.air.nc5dev.listeners.NcHomeProjectTreeProvider.refresh(project);
    }

    /**
     * 数据源选择改变
     */
    private void onDataSourceSelectChange(ItemEvent event) {
        if (reloadingDataSources || event.getStateChange() != ItemEvent.SELECTED) {
            return;
        }

        if (event.getItem() == null) {
            return;
        }

        NCDataSourceVO ds = NCPropXmlUtil.getDataSource(ui.getProject(), ui.comboBox_datasource.getSelectedIndex());
        if (ds != null) {
            reloadingDataSources = true;
            try {
                showDataSource2UI(ds);
            } finally {
                reloadingDataSources = false;
            }
        }
    }

    /**
     * 数据库类型 下拉框改变         <br>
     * <br>
     * <br>
     * <br>
     *
     * @return void
     * @author air Email: 209308343@qq.com
     * @date 2020/1/17 0017 11:25
     * @Param [event]
     */
    private void onDbTypeSelectChange(ItemEvent event) {
        if (reloadingDataSources || ui.comboBox_datasource.getSelectedItem() == null
                || event.getStateChange() != ItemEvent.DESELECTED) {
            return;
        }
        //显示最新选择的
        String dataSourceName = ui.comboBox_datasource.getSelectedItem().toString();
        NCDataSourceVO ds = NCPropXmlUtil.get(dataSourceName);
        if (ds == null) return;
        String dataBaseType = ui.comboBox_dbtype.getSelectedItem().toString();
        ds.setDriverClassName(getJdbcClassNameByDbType(dataBaseType));
        ds.setDataSourceClassName(ds.getDriverClassName());
    }

    /**
     * 根据下拉框的数据库类型获得jdbc class名字      <br>
     * <br>
     * <br>
     * <br>
     *
     * @return java.lang.String
     * @author air Email: 209308343@qq.com
     * @date 2019/12/25 0025 11:23
     * @Param [databaseType]
     */
    private String getJdbcClassNameByDbType(String databaseType) {
        int i = 0;
        for (; i < ProjectNCConfigUtil.dsTypes.length; i++) {
            if (ProjectNCConfigUtil.dsTypes[i].equals(databaseType)) {
                break;
            }
        }

        if (i < ProjectNCConfigUtil.dsTypeClasss.length) {
            return ProjectNCConfigUtil.dsTypeClasss[i];
        }

        return "";
    }

    /**
     * 显示指定的数据源 到ui界面
     *
     * @param ds
     */
    private void showDataSource2UI(@NotNull final NCDataSourceVO ds) {
        ui.textField_ip.setText(ds.getDatabaseUrl());
        ui.textField_oidmark.setText(ds.getOidMark());
        ui.textField_user.setText(ds.getUser());
        ui.textField_pass.setText(ds.getPassword());
        ui.textField_minConCout.setText(ds.getMinCon());
        ui.textField_maxConCount.setText(ds.getMaxCon());
        ui.comboBox_dbtype.setSelectedItem(ds.getDatabaseType());
    }

    /**
     * 当点击了  取消关闭
     *
     * @param e
     */
    private void OnCanel(ActionEvent e) {
        NC5HomePathConfigAction.ui.dispose();
    }

    /**
     * 载入NC配置到界面
     */
    private void loadConf() {
        Project project = ui.getProject();
        ui.textField_home.setText(ProjectNCConfigUtil.getNCHomePath(project));
        ui.textField_clientip.setText(ProjectNCConfigUtil.getNCClientIP(project));
        ui.textField_cientport.setText(ProjectNCConfigUtil.getNCClientPort(project));
        ui.comboBox_libScope.setSelectedItem(ProjectNCConfigUtil.getConfigValue(project, "libScope", "Provided"));
        ui.comboBox_ncversion.setSelectedItem(ProjectNCConfigUtil.getNCVersion(project));
        putDataSourceVOs2UI(NCPropXmlUtil.readDataSources(project));
    }

    /**
     * 把一堆数据源放入 界面
     *
     * @param dataSourceVOS
     */
    // 加载下拉框期间屏蔽选中事件，避免逐条插入时读取尚未完成的选择。
    // Suppress selection events while populating the dropdown to avoid reading a partially initialized selection.
    public void putDataSourceVOs2UI(List<NCDataSourceVO> dataSourceVOS) {
        reloadingDataSources = true;
        try {
            ui.comboBox_datasource.removeAllItems();
            dataSourceVOS.forEach(ds -> ui.comboBox_datasource.addItem(ds.getDataSourceName()));
            int index = NCPropXmlUtil.getDefaultDataSourceIndex(ui.getProject(), dataSourceVOS);
            ui.comboBox_datasource.setSelectedIndex(index);
            if (index >= 0) showDataSource2UI(dataSourceVOS.get(index));
        } finally {
            reloadingDataSources = false;
        }
    }

    /**
     * 初始化 按钮监听
     */
    private void initEventListeners() {
        ui.button_testdb.addActionListener(this::OnTestDb);
        ui.button_tempInputPass.addActionListener(this::OnTempInputPass);
        ui.button_choseDir.addActionListener(this::OnChoseHomeDir);
        ui.button_adddesign.addActionListener(this::OnAddDesgin);
        ui.comboBox_datasource.addItemListener(this::onDataSourceSelectChange);
        ui.comboBox_dbtype.addItemListener(this::onDbTypeSelectChange);
    }

    public static final NC5HomeConfigDialogUIListener build(NC5HomeConfigDiaLogPanel setUI) {
        //每次弹出窗口 自动重新加载一次 插件配置文件
        ProjectNCConfigUtil.initConfigFile(setUI.getProject());

        NC5HomeConfigDialogUIListener nC5HomeConfigDialogUIListner = new NC5HomeConfigDialogUIListener(setUI);

        nC5HomeConfigDialogUIListner.initEventListeners();
        nC5HomeConfigDialogUIListner.loadConf();

        return nC5HomeConfigDialogUIListner;
    }

    private NC5HomeConfigDialogUIListener(NC5HomeConfigDiaLogPanel setUI) {
        this.ui = setUI;
    }
}
