package com.air.nc5dev.ui;

import com.air.nc5dev.enums.NcVersionEnum;
import com.air.nc5dev.ui.listener.NC5HomeConfigDialogUIListener;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.project.Project;
import com.intellij.util.ui.JBUI;
import lombok.Data;
import lombok.experimental.Accessors;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;

@Data
@Accessors(chain = true)
public class NC5HomeConfigDiaLogPanel extends JScrollPane {
    public JComboBox comboBox_libScope;
    public JComboBox comboBox_ncversion;
    public JTextField textField_home;
    public JTextField textField_ip;
    public JTextField textField_port;
    public JTextField textField_oidmark;
    public JTextField textField_sid;
    public JTextField textField_user;
    public JTextField textField_pass;
    public JTextField textField_clientip;
    public JTextField textField_cientport;
    public JButton button_testdb;
    public JButton button_tempInputPass;
    public JButton button_choseDir;
    public JButton button_adddesign;
    public JButton button_yes;
    public JButton button_canel;
    public JLabel label_3;
    public JComboBox comboBox_datasource;
    public JComboBox comboBox_dbtype;
    public JTextField textField_minConCout;
    public JTextField textField_maxConCount;
    public NC5HomeConfigDialogUIListener nc5HomeConfigDialogUIListner;
    Project project;
    // 保留仅用于本窗口连接测试的临时配置，工程默认源仍取原下拉框。
    // Keep a connection override for testing in this window while the dropdown continues to define the project default.
    private NCDataSourceVO temporaryConnection;

    /**
     * Create the dialog.
     */
    public NC5HomeConfigDiaLogPanel(Project project) {
        this.project = project;
        // 将工程、客户端和数据源设置分组并滚动显示，适应窗口大小和系统缩放。
        // Group project, client, and data source settings in a scrollable form that adapts to window size and scaling.
        DialogForm sections = new DialogForm();
        setViewportView(sections.atTop());
        getVerticalScrollBar().setUnitIncrement(JBUI.scale(16));

        DialogForm projectForm = new DialogForm();
        projectForm.setBorder(JBUI.Borders.empty());
        textField_home = new JTextField(36);
        button_choseDir = new JButton("选择目录");
        comboBox_ncversion = new JComboBox(NcVersionEnum.values());
        comboBox_libScope = new JComboBox(ProjectNCConfigUtil.LIB_SCOPES);
        projectForm.addField("NC HOME", textField_home, button_choseDir);
        projectForm.addField("NC 版本", comboBox_ncversion);
        projectForm.addField("依赖 Scope", comboBox_libScope);
        sections.addRow(projectForm);

        DialogForm clientForm = new DialogForm();
        clientForm.setBorder(BorderFactory.createTitledBorder("客户端"));
        textField_clientip = new JTextField(18);
        textField_cientport = new JTextField(8);
        clientForm.addField("客户端地址", textField_clientip);
        clientForm.addField("客户端端口", textField_cientport);
        sections.addRow(clientForm);

        DialogForm databaseForm = new DialogForm();
        databaseForm.setBorder(BorderFactory.createTitledBorder("数据源"));
        label_3 = new JLabel("数据源");
        comboBox_datasource = new JComboBox();
        comboBox_dbtype = new JComboBox(ProjectNCConfigUtil.dsTypes);
        button_testdb = new JButton("测试连接");
        button_tempInputPass = new JButton("指定密码");
        button_tempInputPass.setToolTipText("为当前数据源指定密码，保存后可跨重启使用；留空确定则恢复自动解密。"
                + "密码以明文保存在项目 nc.properties，请勿提交到版本库");
        button_adddesign = new JButton("新增开发源");
        button_adddesign.setVisible(false);

        textField_ip = new JTextField(18);
        textField_port = new JTextField(8);
        textField_oidmark = new JTextField(12);
        textField_sid = new JTextField(18);
        textField_user = new JTextField(18);
        textField_pass = new JTextField(18);
        textField_minConCout = new JTextField(8);
        textField_maxConCount = new JTextField(8);
        databaseForm.addField(label_3, comboBox_datasource, button_testdb);
        JLabel temporaryStatus = new JLabel("使用 NC 配置的数据源");
        JButton clearTemporaryConnection = new JButton("恢复 NC 数据源");
        clearTemporaryConnection.setEnabled(false);
        clearTemporaryConnection.addActionListener(event -> {
            temporaryConnection = null;
            temporaryStatus.setText("使用 NC 配置的数据源");
            clearTemporaryConnection.setEnabled(false);
        });
        databaseForm.addField("连接方式", temporaryStatus,
                TemporaryDatabaseDialog.button(project, connection -> {
                    temporaryConnection = connection;
                    temporaryStatus.setText("测试将使用临时连接");
                    clearTemporaryConnection.setEnabled(true);
                }), clearTemporaryConnection);
        databaseForm.addField("数据库类型", comboBox_dbtype, button_adddesign);
        databaseForm.addField("数据库地址", textField_ip);
        databaseForm.addField("数据库端口", textField_port);
        databaseForm.addField("OIDMark", textField_oidmark);
        databaseForm.addField("数据库名 / SID", textField_sid);
        databaseForm.addField("用户名", textField_user);
        databaseForm.addField("密码", textField_pass, button_tempInputPass);
        databaseForm.addField("最小连接数", textField_minConCout);
        databaseForm.addField("最大连接数", textField_maxConCount);
        sections.addRow(databaseForm);

        nc5HomeConfigDialogUIListner = NC5HomeConfigDialogUIListener.build(this);

        //不允许编辑 数据源信息
        textField_maxConCount.setEditable(false);
        textField_ip.setEditable(false);
        textField_minConCout.setEditable(false);
        textField_user.setEditable(false);
        textField_oidmark.setEditable(false);
        textField_sid.setEditable(false);
    }
}
