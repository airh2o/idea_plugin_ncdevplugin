package com.air.nc5dev.ui;

import com.air.nc5dev.ui.compoment.TableColumnWidths;

import com.air.nc5dev.ui.listener.Nc5xRootUserAddLineListener;
import com.air.nc5dev.ui.listener.Nc5xRootUserDelLineListener;
import com.air.nc5dev.ui.listener.Nc5xRootUserSaveListener;
import com.air.nc5dev.ui.listener.Nc5xSelectRootXmlPathListener;
import com.air.nc5dev.ui.listener.Nc6xRootUserSaveListener;
import com.air.nc5dev.ui.listener.Nc6xSelectRootXmlPathListener;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.ncutils.NC5xEncode;
import nc.bcmanage.vo.SuperAdminVO;
import nc.hb.account.AccountXMLUtil;
import nc.vo.sm.config.Account;
import nc.vo.sm.config.AccountAdm;
import nc.vo.sm.config.ConfigParameter;
import nc.vo.sm.config.SysAdm;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.awt.BorderLayout;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumnModel;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.awt.Component;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;

/**
 * 重置NC操作员密码的 panel <br/>
 * <br/>
 * <br/>
 *
 * @author 唐粟 Email:209308343@qq.com
 * @date 2020/11/9 11:14
 * @project
 * @Version
 */
public class ResetNCUserPassWordPanel extends JPanel {
    public JTabbedPane tabbedPane;
    public JPanel panel_smUser;
    public JComboBox comboBox_dataSource;
    public JTextArea textArea_queryUserSql;
    public JButton btn_loadUserList;
    public JPanel panel_root;
    public JList list_selectUsers;
    public DefaultListModel listModel_selectUsers = new DefaultListModel();
    public JLabel label_2;
    public JTextField textInput_newPass;
    public JButton btn_executeOk;
    public JButton btn_copyExecuteSqls;
    public JLabel label_3;
    public JTextPane txtpnSql;
    public JTabbedPane tabbedPane_rootUser;
    public JPanel jPanel_rootUser_nc6;
    public JPanel jPanel_rootUser_ncc;
    public JPanel jPanel_rootUser_nc5x;
    public JLabel lblactio;
    public JTextField textField_nc5x_xmlpath;
    public JButton btn_nc5x_selectRootXmlPath;
    public JTable table_nc5x_rootuser;
    public DefaultTableModel tableModel_nc5x_rootuser;
    public DefaultTableModel tableModel_nc6x_rootuser;
    public JLabel lblactio_1;
    public JComboBox comboBox_nc5x_rootuserSelectzt;
    public JButton btn_nc5x_rootuserSave;
    public JTextArea textArea_nc5x_rootuserZtInfo;
    public JButton btn_nc5x_rootuserAddLine;
    public JButton btn_nc5x_rootuserDelLine;
    public JLabel lblsuperadminxml;
    public JTextField textField_nc6x_rootuserXmlPath;
    public JButton btn_nc6x_selectRootXmlPath;
    public JButton btn_nc6x_rootuserSave;
    public JTable table_nc6x_rootuser;
    public ConfigParameter config5x;
    public ArrayList<SuperAdminVO> nc6xAdminVOList;


    public ResetNCUserPassWordPanel() {
        createSmUserPanel();

        createRootUserPanel();

        initLayout();

        addRootUserElementListeners();

        initUIValues();
    }

    private void initUIValues() {
        File xml = new File(ProjectNCConfigUtil.getNCHome(), "ierp"
                + File.separatorChar + "bin" + File.separatorChar + "account.xml");
        if (xml.isFile()) {
            textField_nc5x_xmlpath.setText(xml.getAbsolutePath());
        }

        xml = new File(ProjectNCConfigUtil.getNCHome(), "ierp"
                + File.separatorChar + "sf" + File.separatorChar + "superadmin.xml");
        if (xml.isFile()) {
            textField_nc6x_rootuserXmlPath.setText(xml.getAbsolutePath());
        }

        reloadRootXml();
    }

    /**
     * 重载 xml配置信息
     */
    public void reloadRootXml() {
        reloadNc5RootXml();
        reloadNc6RootXml();
    }

    public void reloadNc5RootXml() {
        try {
            File xml = new File(textField_nc5x_xmlpath.getText());
            if (!xml.isFile()) {
                return;
            }

            while (tableModel_nc5x_rootuser.getRowCount() > 0) {
                tableModel_nc5x_rootuser.removeRow(0);
            }
            textArea_nc5x_rootuserZtInfo.setText("");
            comboBox_nc5x_rootuserSelectzt.removeAllItems();

            config5x = AccountXMLUtil.getConfigParameter(xml.getAbsolutePath());
            SysAdm[] adms = config5x.getArySysAdms();

            for (int i = 0; i < adms.length; i++) {
                tableModel_nc5x_rootuser.addRow(new Object[]{adms[i].getSysAdmCode()
                        , adms[i].getPassword(), Boolean.valueOf(adms[i]
                        .isLocked())});
            }

            Account[] accounts = config5x.getAryAccounts();
            int selectedIndex = 0;
            for (int i = 0; i < accounts.length; i++) {
                if (!"0000".equals(accounts[i].getAccountCode())) {
                    comboBox_nc5x_rootuserSelectzt.addItem(accounts[i].getAccountName());
                    selectedIndex = i;
                }
            }
            if (comboBox_nc5x_rootuserSelectzt.getItemCount() >= 1) {
                comboBox_nc5x_rootuserSelectzt.setSelectedItem(accounts[selectedIndex].getAccountName());
            }

            textArea_nc5x_rootuserZtInfo.setText(getAccountInfo(comboBox_nc5x_rootuserSelectzt.getSelectedIndex()));
        } catch (Throwable e) {
            LogUtil.error(e.toString(), e);
        }
    }

    public void reloadNc6RootXml() {
        try {
            File xml = new File(textField_nc6x_rootuserXmlPath.getText());
            if (!xml.isFile()) {
                return;
            }

            DocumentBuilder builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
            String xmlContent = getXMLContentFromFile(xml.getAbsolutePath());
            File tempFile = generateTempFile(xmlContent);

            Document doc = builder.parse(tempFile);
            XPath xpath = XPathFactory.newInstance().newXPath();
            NodeList nodeList = (NodeList) xpath.evaluate("/admins/admin", doc, XPathConstants.NODESET);
            nc6xAdminVOList = new ArrayList<>(nodeList.getLength());
            for (int i = 0; i < nodeList.getLength(); i++) {
                Node node = nodeList.item(i);
                String admincode = xpath.evaluate("code", node);
                String adminname = xpath.evaluate("name", node);
                String password = xpath.evaluate("password", node);
                String pwdinuse = xpath.evaluate("pwdinuse", node);
                String pwdlvl = xpath.evaluate("pwdlvl", node);
                String identify = xpath.evaluate("identify", node);
                String isLocked = xpath.evaluate("isLocked", node);
                String oldpwd1 = xpath.evaluate("oldpwd1", node);
                String oldpwd2 = xpath.evaluate("oldpwd2", node);
                String oldpwd3 = xpath.evaluate("oldpwd3", node);

                SuperAdminVO admin = new SuperAdminVO();
                admin.setAdmCode(admincode == null ? "" : admincode);
                admin.setAdmName(adminname == null ? "" : adminname);
                admin.setPassword(password == null ? "" : password);
                admin.setPwdinuse(pwdinuse);
                admin.setPwdlvl(pwdlvl);
                admin.setIdentify(identify);
                admin.setIsLocked(isLocked == null ? false : isLocked.equalsIgnoreCase("Y"));
                admin.setOldpwd1(oldpwd1);
                admin.setOldpwd2(oldpwd2);
                admin.setOldpwd3(oldpwd3);
                nc6xAdminVOList.add(admin);
            }


            while (tableModel_nc6x_rootuser.getRowCount() > 0) {
                tableModel_nc6x_rootuser.removeRow(0);
            }

            int size = nc6xAdminVOList.size();
            SuperAdminVO[] vos = new SuperAdminVO[size];
            for (int i = 0; i < size; i++) {
                vos[i] = nc6xAdminVOList.get(i).clone();
                tableModel_nc6x_rootuser.addRow(new Object[]{vos[i].getAdmCode()
                        , ""
                        , Boolean.valueOf(vos[i].getIsLocked())});
            }
        } catch (Throwable e) {
            LogUtil.error(e.toString(), e);
        }
    }

    private void createRootUserPanel() {
        this.tableModel_nc5x_rootuser = new DefaultTableModel();
        this.tableModel_nc5x_rootuser.addColumn("用户编码");
        this.tableModel_nc5x_rootuser.addColumn("登录密码");
        this.tableModel_nc5x_rootuser.addColumn("是否被锁定");

        this.tableModel_nc6x_rootuser = new DefaultTableModel();
        this.tableModel_nc6x_rootuser.addColumn("用户编码");
        this.tableModel_nc6x_rootuser.addColumn("登录密码");
        this.tableModel_nc6x_rootuser.addColumn("是否被锁定");

        panel_root = new JPanel();
        tabbedPane.addTab("Root系列用户", null, panel_root, null);
        // 分别布局 NC5 和 NC6 的管理员密码表单，切换版本时各组控件仍能按内容伸缩。
        // Lay out NC5 and NC6 administrator forms separately so each version's controls resize to their content.
        DialogForm.install(this.panel_root);

        this.tabbedPane_rootUser = new JTabbedPane(JTabbedPane.TOP);

        DialogForm.addContent(this.panel_root, this.tabbedPane_rootUser, 0);

        this.jPanel_rootUser_nc6 = new JPanel();
        this.tabbedPane_rootUser.addTab("NC6x 系列", DialogForm.scroll(this.jPanel_rootUser_nc6));
        DialogForm.install(this.jPanel_rootUser_nc6);

        this.lblsuperadminxml = new JLabel("\u9009\u62E9superadmin.xml\u6587\u4EF6:");

        DialogForm.addControl(this.jPanel_rootUser_nc6, this.lblsuperadminxml, 0, 0, 1);

        this.textField_nc6x_rootuserXmlPath = new JTextField();

        this.textField_nc6x_rootuserXmlPath.setColumns(10);
        DialogForm.addInput(this.jPanel_rootUser_nc6, this.textField_nc6x_rootuserXmlPath, 1, 0, 1);

        this.btn_nc6x_selectRootXmlPath = new JButton("\u6D4F\u89C8");

        DialogForm.addControl(this.jPanel_rootUser_nc6, this.btn_nc6x_selectRootXmlPath, 2, 0, 0);

        this.table_nc6x_rootuser = new JTable(this.tableModel_nc6x_rootuser);
        TableColumnWidths.install(this.table_nc6x_rootuser);
        JScrollPane jScrollPane_16 = new JScrollPane(table_nc6x_rootuser);
        DialogForm.addContent(this.jPanel_rootUser_nc6, jScrollPane_16, 1);

        this.btn_nc6x_rootuserSave = new JButton("\u4FDD\u5B58");


        DialogForm.addControl(this.jPanel_rootUser_nc6, this.btn_nc6x_rootuserSave, 0, 2, 0);

        this.jPanel_rootUser_ncc = new JPanel();
        this.tabbedPane_rootUser.addTab("NCC系列", null, this.jPanel_rootUser_ncc, null);


        this.jPanel_rootUser_nc5x = new JPanel();
        this.tabbedPane_rootUser.addTab("NC5x 系列", DialogForm.scroll(this.jPanel_rootUser_nc5x));
        DialogForm.install(this.jPanel_rootUser_nc5x);

        this.lblactio = new JLabel("\u9009\u62E9account.xml\u6587\u4EF6:");

        DialogForm.addControl(this.jPanel_rootUser_nc5x, this.lblactio, 0, 0, 1);

        this.textField_nc5x_xmlpath = new JTextField();

        DialogForm.addInput(this.jPanel_rootUser_nc5x, this.textField_nc5x_xmlpath, 1, 0, 1);
        this.textField_nc5x_xmlpath.setColumns(10);

        this.btn_nc5x_selectRootXmlPath = new JButton("\u6D4F\u89C8");

        DialogForm.addControl(this.jPanel_rootUser_nc5x, this.btn_nc5x_selectRootXmlPath, 2, 0, 0);
        this.table_nc5x_rootuser = new JTable(this.tableModel_nc5x_rootuser);
        TableColumnWidths.install(this.table_nc5x_rootuser);
        JScrollPane jScrollPane_15 = new JScrollPane(table_nc5x_rootuser);
        DialogForm.addContent(this.jPanel_rootUser_nc5x, jScrollPane_15, 1);

        this.lblactio_1 = new JLabel("\u4E1A\u52A1\u8D26\u5957:");

        DialogForm.addControl(this.jPanel_rootUser_nc5x, this.lblactio_1, 0, 2, 1);

        this.comboBox_nc5x_rootuserSelectzt = new JComboBox();
        DialogForm.addInput(this.jPanel_rootUser_nc5x, this.comboBox_nc5x_rootuserSelectzt, 1, 2, 0);

        this.btn_nc5x_rootuserSave = new JButton("\u4FDD\u5B58");


        DialogForm.addControl(this.jPanel_rootUser_nc5x, this.btn_nc5x_rootuserSave, 0, 4, 1);

        this.textArea_nc5x_rootuserZtInfo = new JTextArea();
        JScrollPane jScrollPane_17 = new JScrollPane(this.textArea_nc5x_rootuserZtInfo);
        DialogForm.addContent(this.jPanel_rootUser_nc5x, jScrollPane_17, 3);

        this.btn_nc5x_rootuserAddLine = new JButton("\u589E\u884C");

        DialogForm.addControl(this.jPanel_rootUser_nc5x, this.btn_nc5x_rootuserAddLine, 1, 4, 1);

        this.btn_nc5x_rootuserDelLine = new JButton("\u5220\u9664\u9009\u4E2D\u884C");

        DialogForm.addControl(this.jPanel_rootUser_nc5x, this.btn_nc5x_rootuserDelLine, 2, 4, 0);

        TableColumnModel tcm = table_nc5x_rootuser.getColumnModel();
        tcm.getColumn(2).setCellEditor(new DefaultCellEditor(new JCheckBox()));
        tcm.getColumn(2).setCellRenderer(new TestTableCellRenderer());
        tcm.getColumn(2).setPreferredWidth(80);
        tcm.getColumn(2).setWidth(80);
        tcm.getColumn(2).setMaxWidth(80);

        tcm = table_nc6x_rootuser.getColumnModel();
        tcm.getColumn(2).setCellEditor(new DefaultCellEditor(new JCheckBox()));
        tcm.getColumn(2).setCellRenderer(new TestTableCellRenderer());
        tcm.getColumn(2).setPreferredWidth(80);
        tcm.getColumn(2).setWidth(80);
        tcm.getColumn(2).setMaxWidth(80);
    }

    /**
     * 创建SM User表 panel
     */
    private void createSmUserPanel() {
        tabbedPane = new JTabbedPane(JTabbedPane.TOP);


        panel_smUser = new JPanel();
        tabbedPane.addTab("操作员密码", DialogForm.scroll(panel_smUser));
        // 将普通用户操作与管理员入口分开，连接和查询控件放在同一个表单。
        // Group regular-user connection and lookup controls separately from administrator actions.
        DialogForm.install(panel_smUser);

        comboBox_dataSource = new JComboBox();
        DialogForm.addInput(panel_smUser, comboBox_dataSource, 1, 0, 1);

        JLabel label_1 = new JLabel("选择数据源:");

        DialogForm.addControl(panel_smUser, label_1, 0, 0, 1);

        JLabel lblsql = new JLabel("用户查询SQL:");

        DialogForm.addControl(panel_smUser, lblsql, 0, 1, 1);

        textArea_queryUserSql = new JTextArea();
        DialogForm.addContent(panel_smUser, new JScrollPane(textArea_queryUserSql), 2);

        btn_loadUserList = new JButton("加载用户列表");

        DialogForm.addControl(panel_smUser, btn_loadUserList, 2, 0, 1);
        DialogForm.addControl(panel_smUser, TemporaryDatabaseDialog.selectorButton(null, comboBox_dataSource), 3, 0, 0);

        JLabel label = new JLabel("选择用户:");

        DialogForm.addControl(panel_smUser, label, 0, 3, 0);

        list_selectUsers = new JList(listModel_selectUsers);
        list_selectUsers.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list_selectUsers.setVisibleRowCount(5);
        list_selectUsers.setToolTipText("双击复制选中行文本");
        JScrollPane jScrollPane_11 = new JScrollPane();
        jScrollPane_11.setViewportView(list_selectUsers);
        DialogForm.addContent(panel_smUser, jScrollPane_11, 4);

        this.label_2 = new JLabel("输入新密码:");

        DialogForm.addControl(this.panel_smUser, this.label_2, 0, 5, 1);

        this.textInput_newPass = new JTextField();


        this.textInput_newPass.setText("1");
        DialogForm.addInput(this.panel_smUser, this.textInput_newPass, 1, 5, 0);
        this.textInput_newPass.setColumns(10);

        this.btn_executeOk = new JButton("保存到数据库");
        this.btn_executeOk.setToolTipText("点击后 直接执行update语句写入数据库!");


        DialogForm.addControl(this.panel_smUser, this.btn_executeOk, 0, 6, 1);

        this.btn_copyExecuteSqls = new JButton("复制SQL语句");
        this.btn_copyExecuteSqls.setToolTipText("点击后 复制update语句到剪切板!");


        DialogForm.addControl(this.panel_smUser, this.btn_copyExecuteSqls, 1, 6, 1);

        this.label_3 = new JLabel("或者");

        DialogForm.addControl(this.panel_smUser, this.label_3, 2, 6, 0);

        this.txtpnSql = new JTextPane();

        this.txtpnSql.setEditable(false);
        this.txtpnSql.setText("注意:\r\n" + "字段必须有别名列:\r\n" + "用户id as id，密码 as pass，用户编码 as code，用户名称 as name");
        DialogForm.addControl(this.panel_smUser, this.txtpnSql, 1, 1, 0);
    }

    private void initLayout() {
        setLayout(new BorderLayout());
        add(tabbedPane, BorderLayout.CENTER);
    }

    private void addRootUserElementListeners() {
        btn_nc5x_selectRootXmlPath.addActionListener(new Nc5xSelectRootXmlPathListener(this));
        btn_nc5x_rootuserAddLine.addActionListener(new Nc5xRootUserAddLineListener(this));
        btn_nc5x_rootuserDelLine.addActionListener(new Nc5xRootUserDelLineListener(this));
        btn_nc5x_rootuserSave.addActionListener(new Nc5xRootUserSaveListener(this));
        comboBox_nc5x_rootuserSelectzt.addItemListener(new ItemListener() {
            @Override
            public void itemStateChanged(ItemEvent e) {
                textArea_nc5x_rootuserZtInfo.setText(getAccountInfo(comboBox_nc5x_rootuserSelectzt.getSelectedIndex()));
            }
        });

        btn_nc6x_selectRootXmlPath.addActionListener(new Nc6xSelectRootXmlPathListener(this));
        btn_nc6x_rootuserSave.addActionListener(new Nc6xRootUserSaveListener(this));
    }

    private String getAccountInfo(int index) {
        if (config5x == null) {
            return "请选择xml";
        }

        Account[] accounts = config5x.getAryAccounts();

        if (index < 0 || index > accounts.length) {
            return index + " 索引不处在 账套列表个数中: " + accounts.length;
        }

        StringBuffer infotemp = new StringBuffer();
        infotemp.append("账套编码：");
        infotemp.append(accounts[index].getAccountCode() + "\n");
        infotemp.append("账套名称：");
        infotemp.append(accounts[index].getAccountName() + "\n");
        infotemp.append("数据源：");
        infotemp.append(accounts[index].getDataSourceName() + "\n");

        infotemp.append("生效日期：");
        infotemp.append(accounts[index].getEffectDate() + "    ");
        infotemp.append("失效日期：");
        infotemp.append(accounts[index].getExpireDate() + "\n");

        AccountAdm[] adms = accounts[index].getAryAccountAdms();

        if ((adms != null) && (adms.length > 0)) {
            for (int i = 0; i < adms.length; i++) {
                infotemp.append("管理员编码：");
                infotemp.append(adms[i].getAccountAdmCode() + "    ");
                infotemp.append("管理员名称：");
                infotemp.append(adms[i].getAccountAdmName() + "    ");
                infotemp.append("登录密码：");
                infotemp.append(adms[i].getPassword() + "    ");
                infotemp.append("是否被锁定：");
                infotemp.append(adms[i].isLocked() ? "是" : "否");
                infotemp.append("\n");
            }
        }

        return infotemp.toString();
    }

    private String getXMLContentFromFile(String path) throws Exception {
        StringBuffer sb = new StringBuffer();
        File configFile = new File(path);
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(configFile);
            byte[] b = new byte[1024];
            for (; ; ) {
                int i = fis.read(b);
                if (i == -1)
                    break;
                sb.append(new String(b, 0, i));
            }
        } catch (Exception e) {
            throw new Exception(e);
        } finally {
            if (fis != null)
                fis.close();
        }
        String content = sb.toString();

        if (content.startsWith("<?xml")) {
            return content;
        }
        return new NC5xEncode().decode(content);
    }

    private File generateTempFile(String xmlContent) throws Exception {
        File directory = new File(System.getProperty("java.io.tmpdir"), "ideancplugin" + File.separatorChar + "temp");
        if (!directory.exists()) {
            directory.mkdirs();
        }
        File tempFile = File.createTempFile("superadm", "file", directory);
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(tempFile);
            fos.write(xmlContent.getBytes());
        } catch (Exception e) {
            throw new Exception(e);
        } finally {
            fos.close();
        }
        return tempFile;
    }

    /**
     * @author Administrator
     */
    class TestTableCellRenderer extends JCheckBox implements TableCellRenderer {
        private static final long serialVersionUID = 1L;

        TestTableCellRenderer() {
        }

        public Component getTableCellRendererComponent(JTable table, Object value
                , boolean isSelected, boolean hasFocus, int row, int column) {
            setHorizontalAlignment(0);
            if (value != null) {
                Boolean b = (Boolean) value;
                setSelected(b.booleanValue());
            }

            return this;
        }
    }
}
