package com.air.nc5dev.ui;

import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.ExceptionUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.alibaba.fastjson.JSON;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextField;
import lombok.Data;
import org.jetbrains.annotations.Nullable;
import org.tangsu.mstsc.dao.BaseDao;
import org.tangsu.mstsc.entity.MstscEntity;
import org.tangsu.mstsc.rdp.RDPCompile;
import org.tangsu.mstsc.service.MstscEntitServiceImpl;
import org.tangsu.mstsc.ui.BaseSimpleListTable;
import org.tangsu.mstsc.ui.MainPanel;
import org.tangsu.mstsc.ui.listeners.SearchInputMouseListenerImpl2;
import org.tangsu.mstsc.ui.listeners.TableMouseListenerImpl2;
import org.tangsu.mstsc.vo.WindowSizeVO;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.File;
import java.lang.reflect.Field;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicBoolean;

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
public class MstscDialog extends DialogWrapper {
    public static String[] tableNames = new String[]{
            "序号", "编码", "标题", "IP", "端口"
            , "用户名", "备注", "ID"
    };
    public static int pk_index = 7;
    public static String[] tableAttrs = new String[]{
            "order1", "code", "title", "ip", "port"
            , "user", "memo", "pk"
    };

    JBTabbedPane contentPane;
    JBPanel panel_mstsc;
    JBTextField textField_dbfile;
    BaseSimpleListTable table;
    JTextField textField_search;
    JTextField textField_code;
    JTextField textField_name;
    JTextField textField_ip;
    JTextField textField_port;
    JTextField textField_user;
    JTextField textField_pass;
    JTextField textField_order;
    JTextField textField_memo;
    JTextField textField_width;
    JTextField textField_higth;
    JTextField textField_id;
    DefaultComboBoxModel<WindowSizeVO> comboBoxSizeModel;
    JComboBox comboBox_size;
    JScrollPane panel_table;
    JCheckBox checkBox_full;
    JCheckBox checkBox_disk;
    JCheckBox checkBox_relink;
    JButton btnNewButton_link;
    JButton btnNewButton_add;
    JButton btnNewButton_del;
    JButton btnNewButton_save;
    JButton btnNewButton_reload;
    DefaultTableModel tableModel;
    JCheckBox checkBox_wapper;
    MstscEntitServiceImpl mstscEntitService;
    List<MstscEntity> es;
    AtomicBoolean update = new AtomicBoolean(false);
    JButton btnNewButton_export;
    JButton btnNewButton_import;
    int height = 800;
    int width = 1200;
    JBPanel panel_info;
    Project project;

    public MstscDialog(Project project) {
        super(project);
        this.project = project;
        createCenterPanel();
        init();
        setTitle("Mstsc远程桌面管理");
    }

    @Override
    public void doCancelAction() {
        onClose();
        super.doCancelAction();
    }

    public JComponent getContentPane() {
        return createCenterPanel();
    }

    private void onClose() {
        try {
            getMstscEntitService().getDao().submit();
        } catch (Throwable ex) {
            ex.printStackTrace();
            LogUtil.error(ex.getMessage(), ex);
        }
    }

    @Override
    protected void doOKAction() {
        onClose();
        super.doOKAction();
    }

    @Override
    protected JComponent createCenterPanel() {
        if (contentPane == null) {
            try {
                mstscEntitService = new MstscEntitServiceImpl(null);
                createCenterPanel0();
            } catch (Throwable e) {
                e.printStackTrace();
                LogUtil.error(e.getMessage(), e);
                contentPane = new JBTabbedPane();
                contentPane.addTab("出错啦", new JTextArea(ExceptionUtil.getExcptionDetall(e)));
            }
        }

        return this.contentPane;
    }

    private void createCenterPanel0() throws Exception {
        JBTabbedPane jtab = new JBTabbedPane();
        contentPane = jtab;
        JBLabel label;

        {

            panel_mstsc = new JBPanel();
            // 让远程地址表占用剩余空间，选中的连接仍可通过下方表单编辑。
            // Let the remote address table grow while keeping the selected connection editable in the form below.
            DialogForm.install(panel_mstsc);
            jtab.addTab("远程地址列表", DialogForm.scroll(panel_mstsc));

            tableModel = new DefaultTableModel(null, tableNames);
            table = new BaseSimpleListTable(tableModel);
            panel_table = new JBScrollPane(table);
            panel_table.setAutoscrolls(true);
            DialogForm.addContent(panel_mstsc, panel_table, 1);

            label = new JBLabel("编码:");
            DialogForm.addControl(panel_mstsc, label, 0, 2, 1);

            textField_code = new JBTextField();
            DialogForm.addInput(panel_mstsc, textField_code, 1, 2, 0);
            textField_code.setColumns(10);

            label = new JBLabel("名称:");
            DialogForm.addControl(panel_mstsc, label, 0, 3, 1);

            textField_name = new JBTextField();
            textField_name.setColumns(10);
            DialogForm.addInput(panel_mstsc, textField_name, 1, 3, 0);

            label = new JBLabel("IP:");
            DialogForm.addControl(panel_mstsc, label, 0, 4, 1);

            textField_ip = new JBTextField();
            textField_ip.setColumns(10);
            DialogForm.addInput(panel_mstsc, textField_ip, 1, 4, 0);

            label = new JBLabel("端口:");
            DialogForm.addControl(panel_mstsc, label, 0, 5, 1);

            textField_port = new JBTextField();
            textField_port.setColumns(10);
            textField_port.setText("3389");
            DialogForm.addInput(panel_mstsc, textField_port, 1, 5, 0);

            label = new JBLabel("用户名:");
            DialogForm.addControl(panel_mstsc, label, 0, 6, 1);

            textField_user = new JBTextField();
            textField_user.setColumns(10);
            textField_user.setText("Administrator");
            DialogForm.addInput(panel_mstsc, textField_user, 1, 6, 0);


            label = new JBLabel("密码:");
            DialogForm.addControl(panel_mstsc, label, 0, 7, 1);

            textField_pass = new JBTextField();
            textField_pass.setColumns(10);
            DialogForm.addInput(panel_mstsc, textField_pass, 1, 7, 0);

            label = new JBLabel("排序:");
            DialogForm.addControl(panel_mstsc, label, 0, 8, 1);

            textField_order = new JBTextField();
            textField_order.setColumns(10);
            DialogForm.addInput(panel_mstsc, textField_order, 1, 8, 0);

            label = new JBLabel("备注:");
            DialogForm.addControl(panel_mstsc, label, 0, 9, 1);

            textField_memo = new JBTextField();
            textField_memo.setColumns(10);
            DialogForm.addInput(panel_mstsc, textField_memo, 1, 9, 0);


            label = new JBLabel("分辨率:");
            DialogForm.addControl(panel_mstsc, label, 0, 10, 1);

            initSizeCombobox();
            DialogForm.addInput(panel_mstsc, comboBox_size, 1, 10, 1);

            textField_width = new JBTextField();
            textField_width.setColumns(10);
            DialogForm.addInput(panel_mstsc, textField_width, 2, 10, 0);

            label = new JBLabel("*");
            DialogForm.addControl(panel_mstsc, label, 0, 11, 1);

            textField_higth = new JBTextField();
            textField_higth.setColumns(10);
            DialogForm.addInput(panel_mstsc, textField_higth, 1, 11, 0);

            checkBox_full = new JBCheckBox("是否全屏");
            checkBox_full.setSelected(true);
            DialogForm.addControl(panel_mstsc, checkBox_full, 0, 12, 1);

            checkBox_disk = new JBCheckBox("映射本地硬盘");
            DialogForm.addControl(panel_mstsc, checkBox_disk, 1, 12, 0);

            checkBox_relink = new JBCheckBox("断开自动重连");
            DialogForm.addControl(panel_mstsc, checkBox_relink, 0, 13, 1);

            checkBox_wapper = new JBCheckBox("是否真实桌面");
            DialogForm.addControl(panel_mstsc, checkBox_wapper, 1, 13, 0);


            label = new JBLabel("行ID:");
            DialogForm.addControl(panel_mstsc, label, 0, 14, 1);

            textField_id = new JBTextField();
            textField_id.setColumns(10);
            DialogForm.addInput(panel_mstsc, textField_id, 1, 14, 0);

            btnNewButton_add = new JButton("新增");
            DialogForm.addControl(panel_mstsc, btnNewButton_add, 0, 15, 1);

            btnNewButton_del = new JButton("删除");
            // btnNewButton_del.setForeground(new Color(0, 0, 0));
            // btnNewButton_del.setBackground(new Color(255, 0, 0));
            DialogForm.addControl(panel_mstsc, btnNewButton_del, 1, 15, 1);

            textField_search = new JBTextField();
            DialogForm.addInput(panel_mstsc, textField_search, 1, 0, 0);
            textField_search.setColumns(10);

            label = new JBLabel("过滤:");
            DialogForm.addControl(panel_mstsc, label, 0, 0, 1);

            btnNewButton_save = new JButton("保存");
            DialogForm.addControl(panel_mstsc, btnNewButton_save, 2, 15, 1);

            btnNewButton_reload = new JButton("刷新");
            DialogForm.addControl(panel_mstsc, btnNewButton_reload, 3, 15, 0);
            btnNewButton_link = new JButton("连接");

            // btnNewButton_link.setForeground(new Color(0, 255, 0));
            //  btnNewButton_link.setFont(UIManager.getFont("Button.font"));
            DialogForm.addControl(panel_mstsc, btnNewButton_link, 0, 16, 1);

            btnNewButton_export = new JButton("导出");
            DialogForm.addControl(panel_mstsc, btnNewButton_export, 1, 16, 1);

            btnNewButton_import = new JButton("导入");
            DialogForm.addControl(panel_mstsc, btnNewButton_import, 2, 16, 0);

            initListeners();
        }

        {

            panel_info = new JBPanel();
            // 数据库文件设置单独滚动，路径过长时仍能使用目录按钮。
            // Keep database-file settings scrollable so long paths do not crowd out the directory action.
            DialogForm.install(panel_info);
            jtab.addTab("数据库地址", DialogForm.scroll(panel_info));

            label = new JBLabel("远程桌面管理(双击行立即连接),数据库文件地址:");
            DialogForm.addControl(panel_info, label, 0, 0, 0);
            textField_dbfile = new JBTextField(BaseDao.getDefualtDBFile());
            DialogForm.addInput(panel_info, textField_dbfile, 0, 1, 0);

            JButton openDir = new JButton("打开数据库文件所在文件夹");
            openDir.addActionListener(e -> {
                try {
                    IoUtil.tryOpenFileExpolor(new File(textField_dbfile.getText()));
                } catch (Exception ex) {
                    LogUtil.error(ex.getMessage(), ex);
                }
            });
            DialogForm.addControl(panel_info, openDir, 0, 2, 0);
        }

        //设置点默认值
        initDefualtValues();
    }

    public void initDefualtValues() {
        try {
            loadDatas();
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

    private void initSizeCombobox() {
        comboBoxSizeModel = new DefaultComboBoxModel();
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1920).hight(1080).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1600).hight(900).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1680).hight(1050).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1280).hight(720).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(800).hight(600).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1024).hight(576).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1024).hight(768).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1280).hight(800).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1280).hight(1024).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1366).hight(768).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(1440).hight(900).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(2560).hight(1440).build());
        comboBoxSizeModel.addElement(WindowSizeVO.builder().width(3840).hight(2160).build());
        comboBox_size = new JComboBox(comboBoxSizeModel);
    }

    private void initListeners() {
        btnNewButton_save.addActionListener(this::save);
        btnNewButton_reload.addActionListener(this::reload);
        btnNewButton_del.addActionListener(this::delete);
        btnNewButton_link.addActionListener(this::link);
        btnNewButton_add.addActionListener(e -> clearConfig());
        btnNewButton_export.addActionListener(e -> export());
        btnNewButton_import.addActionListener(e -> imports());

        comboBox_size.addItemListener(e -> {
            WindowSizeVO s = (WindowSizeVO) e.getItem();
            textField_width.setText(s.getWidth() + "");
            textField_higth.setText(s.getHight() + "");
        });

        table.addMouseListener(new TableMouseListenerImpl2(this));
        textField_search.addMouseListener(new SearchInputMouseListenerImpl2(this));

        Field[] fs = MstscDialog.class.getDeclaredFields();
        for (Field f : fs) {
            if (f.getType().isAssignableFrom(JTextField.class)) {
                JTextField v = (JTextField) ReflectUtil.getFieldValue(this, f);
                if (v != null) {
                    v.addKeyListener(new KeyAdapter() {
                        @Override
                        public void keyReleased(KeyEvent e) {
                            update.set(true);
                        }
                    });
                }
            } else if (f.getType().isAssignableFrom(JCheckBox.class)) {
                JCheckBox v = (JCheckBox) ReflectUtil.getFieldValue(this, f);
                if (v != null) {
                    v.addActionListener(e -> update.set(true));
                }
            } else if (f.getType().isAssignableFrom(JComboBox.class)) {
                JComboBox v = (JComboBox) ReflectUtil.getFieldValue(this, f);
                if (v != null) {
                    v.addItemListener(e -> update.set(true));
                }
            }
        }
    }

    public void imports() {
        try {
            String json = StringUtil.getFromClipboard();
            if (StrUtil.isBlank(json)) {
                return;
            }

            List<MstscEntity> all = JSON.parseArray(json, MstscEntity.class);
            for (MstscEntity a : all) {
                if (StrUtil.isBlank(a.getPk())) {
                    a.setPk(UUID.fastUUID().toString(true));
                }
                mstscEntitService.insert(a);
            }
            loadDatas();
        } catch (Exception e) {
            e.printStackTrace();
            LogUtil.error(
                    "导入出错!请检查粘贴板里面的json文本格式:" + e.getMessage()
            );
        }
    }

    public void export() {
        StringUtil.setIntoClipboard(JSON.toJSONString(es));
    }

    public void link(ActionEvent actionEvent) {
        MstscEntity e = getConfigVO();
        System.out.println("正在连接..." + e.getTitle());

        RDPCompile.link(e, panel_mstsc);
    }

    public void delete(ActionEvent actionEvent) {
        int re = Messages.showYesNoDialog("你确定删除当前行?"
                , "警告", Messages.getQuestionIcon());
        if (re != Messages.OK) {
            return;
        }

        String id = textField_id.getText();
        if (StrUtil.isBlank(id)) {
            return;
        }

        try {
            mstscEntitService.delete(id);
        } catch (Exception e) {
            e.printStackTrace();
            LogUtil.error("删除失败:" + e.getMessage());
        }

        try {
            loadDatas();
        } catch (Exception e) {
            e.printStackTrace();
            LogUtil.error("刷新失败:" + e.getMessage());
        }

        LogUtil.infoAndHide("删除成功!" + textField_code.getText());

        select(-1);
    }

    public void select(int row) {
        update.set(false);
        if (row < 0 || row >= tableModel.getRowCount()) {
            clearConfig();
            return;
        }

        if (es == null) {
            es = new ArrayList<>();
        }

        String id = StringUtil.getSafeString(tableModel.getValueAt(row, pk_index));
        if (StrUtil.isBlank(id)) {
            clearConfig();
            return;
        }

        MstscEntity m = es.stream()
                .filter(e -> StrUtil.equals(e.getPk(), id))
                .findAny().orElse(null);

        if (m == null) {
            clearConfig();
            return;
        }

        textField_name.setText(m.getTitle());
        textField_id.setText(m.getPk());
        textField_code.setText(m.getCode());
        textField_higth.setText(m.getDesktopheight());
        textField_memo.setText(m.getMemo());
        textField_order.setText(m.getOrder1() + "");
        textField_pass.setText(m.getPass());
        textField_port.setText(m.getPort());
        textField_search.setText(null);
        textField_user.setText(m.getUser());
        textField_width.setText(m.getDesktopwidth());
        //  checkBox_full.setSelected("1".equals(m.getWinposstr()));
        checkBox_wapper.setSelected(!"0".equals(m.getDisable_wallpaper()));
        checkBox_relink.setSelected("1".equals(m.getAutoreconnection()));
        checkBox_disk.setSelected(true);
        textField_ip.setText(m.getIp());

    }

    public void clearConfig() {
        update.set(false);
        textField_name.setText(null);
        textField_id.setText(null);
        textField_code.setText(String.valueOf(CollUtil.size(es) + 1));
        textField_higth.setText(null);
        textField_memo.setText(null);
        textField_order.setText(String.valueOf(CollUtil.size(es) + 30));
        textField_pass.setText(null);
        textField_port.setText("3389");
        textField_search.setText(null);
        textField_user.setText("Administrator");
        textField_width.setText("1920");
        textField_higth.setText("1080");
    }

    public void reload(ActionEvent actionEvent) {
        int re = Messages.showYesNoDialog("你确定刷新数据?"
                , "警告", Messages.getQuestionIcon());
        if (re != Messages.OK) {
            return;
        }

        update.set(false);
        try {
            loadDatas();
        } catch (Exception e) {
            e.printStackTrace();
            LogUtil.error("读取数据库文件错误:" + e.getMessage(), e);
        }
    }

    public void save(ActionEvent actionEvent) {
        update.set(false);
        MstscEntity e = getConfigVO();

        boolean isnew = true;
        if (StrUtil.isBlank(e.getPk())) {
            e.setPk(UUID.fastUUID().toString(true));
        } else {
            isnew = false;
        }

        if (!StrUtil.isAllNotBlank(e.getIp(), e.getUser())) {
            if (actionEvent == null) {
                return;
            }
            LogUtil.error("填写内容不完整!");
            return;
        }

        if (actionEvent == null) {
            int re = Messages.showYesNoDialog("是否保存当前配置里的信息?"
                    , "警告", Messages.getQuestionIcon());
            if (re != Messages.OK) {
                return;
            }
        }

        try {
            if (isnew) {
                e = mstscEntitService.insert(e);
            } else {
                e = mstscEntitService.update(e);
            }

            loadDatas();
        } catch (Exception ex) {
            ex.printStackTrace();
            LogUtil.error("读写数据库文件失败:" + ex.getMessage(), ex);
        }
    }

    public void loadDatas() throws SQLException, InstantiationException, IllegalAccessException {
        es = mstscEntitService.findAll();
        update.set(false);
        DefaultTableModel tm = tableModel;
        removeAll(tm);
        for (MstscEntity e : es) {
            Vector row = new Vector();
            for (String arr : MainPanel.tableAttrs) {
                row.add(ReflectUtil.getFieldValue(e, arr));
            }
            tm.addRow(row);
        }
        table.fitTableColumns();
    }

    public void removeAll(DefaultTableModel tm) {
        update.set(false);
        while (tm.getRowCount() > 0) {
            tm.removeRow(0);
        }
    }


    private MstscEntity getConfigVO() {
        MstscEntity e = new MstscEntity();

        e.setDr(0);
        e.setPk(textField_id.getText());
        e.setCode(textField_code.getText());
        e.setTitle(textField_name.getText());
        e.setIp(textField_ip.getText());
        e.setPort(textField_port.getText());
        e.setUser(textField_user.getText());
        e.setPass(textField_pass.getText());
        e.setOrder1(StrUtil.isBlank(textField_order.getText()) ? 0
                : NumberUtil.parseInt(textField_order.getText()));
        e.setMemo(textField_memo.getText());
        e.setDesktopwidth(textField_width.getText());
        e.setDesktopheight(textField_higth.getText());
        e.setCompression("1");
        e.setDisable_themes(checkBox_wapper.isSelected() ? "0" : "1");
        e.setDisable_wallpaper(checkBox_wapper.isSelected() ? "1" : "0");
        e.setDisplayconnectionbar("1");
        e.setScreen_mode_id(checkBox_full.isSelected() ? "0" : "1");
        e.setSession_bpp("16");
        e.setWinposstr("s:2,3,0,0,800,600");
        e.setRedirectclipboard("1");
        e.setAutoreconnection(checkBox_relink.isSelected() ? "1" : "0");
        return e;
    }

    public void loadDatas(List<MstscEntity> vos) {
        update.set(false);
        DefaultTableModel tm = tableModel;
        removeAll(tm);
        for (MstscEntity e : vos) {
            Vector row = new Vector();
            for (String arr : MainPanel.tableAttrs) {
                row.add(ReflectUtil.getFieldValue(e, arr));
            }
            tm.addRow(row);
        }
        table.fitTableColumns();
    }
}
