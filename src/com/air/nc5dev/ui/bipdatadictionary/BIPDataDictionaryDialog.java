package com.air.nc5dev.ui.bipdatadictionary;

import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.ui.datadictionary.DictionaryLookupPanel;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.ExceptionUtil;
import com.air.nc5dev.util.OfflineDictPinyinUtil;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.idea.ProjectUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.vo.DataDictionaryAggVO;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.credentialStore.Credentials;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.components.*;
import lombok.Data;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.File;
import java.util.HashSet;
import java.util.List;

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
public class BIPDataDictionaryDialog extends DialogWrapper {
    JBTabbedPane contentPane;
    JBPanel panel_main;
    private NCDataSourceVO rememberedConnection;
    JBTextField url;
    JBTextField user;
    com.intellij.ui.components.JBPasswordField pass;
    JBTextArea textFieldSerach;
    JButton buttonSearch;
    JBLabel labelInfo;
    int height = 200;
    int width = 300;
    Project project;
    long start;
    JButton buttonClose;
    JButton buttonCacheClear;
    JButton buttonTestDb;

    public BIPDataDictionaryDialog(Project project) {
        super(project);
        this.project = project;
        createCenterPanel();
        init();
        setOKButtonText("在浏览器查看字典");
        setCancelButtonText("关闭窗口");
        setTitle("BIP 旗舰版数据字典");

        loadValues();
    }

    private void createCenterPanel0() throws Exception {
        JBTabbedPane jtab = new JBTabbedPane();
        contentPane = jtab;
        {

            panel_main = new JBPanel();
            DialogForm.install(panel_main);
            jtab.addTab("连接与导出选项", panel_main);

            JBLabel label = new JBLabel("JDBC URL");
            DialogForm.addControl(panel_main, label, 0, 0, 1);

            url = new JBTextField();
            url.getEmptyText().setText("留空使用 NC HOME 默认数据源");
            DialogForm.addInput(panel_main, url, 1, 0, 1);
            DialogForm.addControl(panel_main, TemporaryDatabaseDialog.button(getProject(), connection -> {
                showConnection(connection);
                rememberConnection(connection);
            }), 2, 0, 0);

            label = new JBLabel("数据库用户:");
            DialogForm.addControl(panel_main, label, 0, 1, 1);

            user = new JBTextField();
            DialogForm.addInput(panel_main, user, 1, 1, 0);

            label = new JBLabel("数据库密码:");
            DialogForm.addControl(panel_main, label, 0, 2, 1);

            pass = new com.intellij.ui.components.JBPasswordField();
            DialogForm.addInput(panel_main, pass, 1, 2, 0);

            labelInfo = new JBLabel();
            DialogForm.addControl(panel_main, labelInfo, 0, 4, 0);

            textFieldSerach = new JBTextArea();
            textFieldSerach.setEditable(true);
            textFieldSerach.setLineWrap(true);
            JBScrollPane jbScrollPane = new JBScrollPane(textFieldSerach);
            DialogForm.addContent(panel_main, jbScrollPane, 5);

            buttonSearch = new JButton("搜索");
            DialogForm.addControl(panel_main, buttonSearch, 0, 3, 1);

            buttonTestDb = new JButton("测试数据库");
            DialogForm.addControl(panel_main, buttonTestDb, 1, 3, 1);
            buttonTestDb.addActionListener(this::testDbConnection);

            buttonClose = new JButton("关闭窗口");
            DialogForm.addControl(panel_main, buttonClose, 2, 3, 1);
            buttonClose.addActionListener(e -> close(0));

            buttonCacheClear = new JButton("清空缓存(不清空就会缓存到关闭idea为止)");
            DialogForm.addControl(panel_main, buttonCacheClear, 3, 3, 0);
            buttonCacheClear.addActionListener(e -> BIPLoadDataDictionaryAggVOUtil.cache.cleanUp());

            // 快速查询使用当前输入的连接。 Quick lookup uses the connection currently shown in this dialog.
            DictionaryLookupPanel lookup = new DictionaryLookupPanel(project, () -> getDataSource(false),
                    BipDictionaryLookup::new, "租户 ID");
            jtab.insertTab("快速查询", null, lookup, null, 0);
            jtab.setSelectedComponent(lookup);
            buttonSearch.addActionListener(event -> jtab.setSelectedComponent(lookup));
            DocumentAdapter sourceChanged = new DocumentAdapter() {
                @Override
                protected void textChanged(@NotNull DocumentEvent event) {
                    lookup.resetSource();
                }
            };
            url.getDocument().addDocumentListener(sourceChanged);
            user.getDocument().addDocumentListener(sourceChanged);
            pass.getDocument().addDocumentListener(sourceChanged);
        }

        //设置点默认值
        initDefualtValues();
    }

    /**
     * 导出
     */
    @Override
    protected void doOKAction() {
        try {
            NCDataSourceVO source = getDataSource();
            String componentSql = textFieldSerach.getText();
            ConnectionUtil.initDataSourceClass(source, project, contentPane);
            start = System.currentTimeMillis();
            Task.Backgroundable backgroundable = new Task.Backgroundable(project
                    , "正在生成...耗时会比较长(甚至一小时,数据库查询会自动缓存到内存,关闭idea前再导出会非常快)...完成后会自动打开...请耐心等待") {
                @Override
                public void run(@NotNull ProgressIndicator indicator) {
                    try {
                        getButtonSearch().setEnabled(false);
                        getOKAction().setEnabled(false);
                        getCancelAction().setEnabled(false);

                        export2Files0(
                                new File(System.getProperty("java.io.tmpdir"),
                                        "bip_data_dictionary_" + System.currentTimeMillis() + ".html")
                                , false
                                , indicator
                                , source
                                , componentSql
                        );
                    } catch (Throwable e) {
                        LogUtil.error(e.getMessage(), e);
                    } finally {
                        getButtonSearch().setEnabled(true);
                        getOKAction().setEnabled(true);
                        getCancelAction().setEnabled(true);
                    }
                }
            };
            backgroundable.setCancelText("停止任务");
            backgroundable.setCancelTooltipText("停止这个任务");
            ProgressManager.getInstance().run(backgroundable);
        } finally {
            close(1);
        }
    }

    public void export2Files() {
        NCDataSourceVO dataSource = getDataSource();
        String componentSql = textFieldSerach.getText();
        if (dataSource == null) {
            LogUtil.infoAndHide("没有配置数据库连接哦!");
            return;
        }

        ConnectionUtil.initDataSourceClass(dataSource, project, contentPane);
        //选择保存位置
        File outDir = new File(getProject().getBasePath(), "bip_data_dictionary_" + System.currentTimeMillis());
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogType(JFileChooser.SAVE_DIALOG);
        fileChooser.setCurrentDirectory(outDir);
        fileChooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fileChooser.setDialogTitle("选择保存路径:");
        int flag = fileChooser.showSaveDialog(null);
        if (flag == JFileChooser.APPROVE_OPTION
                && fileChooser.getSelectedFile() != null) {
            outDir = fileChooser.getSelectedFile();
        } else {
            outDir = null;
        }

        if (outDir == null) {
            this.close(1);
            return;
        }

        if (!outDir.exists()) {
            outDir.mkdirs();
        }

        try {
            File f = new File(outDir, "bip_data_dictionary");
            Task.Backgroundable backgroundable = new Task.Backgroundable(project
                    , "正在生成...耗时会比较长(甚至一小时,数据库查询会自动缓存到内存,关闭idea前再导出会非常快)...完成后会自动打开...请耐心等待") {
                @Override
                public void run(@NotNull ProgressIndicator indicator) {
                    try {
                        getButtonSearch().setEnabled(false);
                        getOKAction().setEnabled(false);
                        getCancelAction().setEnabled(false);

                        export2Files0(
                                f
                                , true
                                , indicator
                                , dataSource
                                , componentSql
                        );
                    } catch (Throwable e) {
                        LogUtil.error(e.getMessage(), e);
                    } finally {
                        getButtonSearch().setEnabled(true);
                        getOKAction().setEnabled(true);
                        getCancelAction().setEnabled(true);
                    }
                }
            };
            backgroundable.setCancelText("停止任务");
            backgroundable.setCancelTooltipText("停止这个任务");
            ProgressManager.getInstance().run(backgroundable);
        } finally {
            close(1);
        }
    }

    public void export2Files0(File f, boolean openDir, ProgressIndicator indicator) {
        export2Files0(f, openDir, indicator, getDataSource(false), textFieldSerach.getText());
    }

    // 启动导出前固定连接和 SQL，让自动保存及控件读取留在界面线程。
    // Capture the connection and SQL before exporting so preference saving and Swing reads stay on the UI thread.
    private void export2Files0(File f, boolean openDir, ProgressIndicator indicator, NCDataSourceVO source,
                               String componentSql) {
        if (f == null) {
            return;
        }

        try {
            BIPLoadDataDictionaryAggVOUtil util = new BIPLoadDataDictionaryAggVOUtil(getProject(), source);
            util.setIndicator(indicator);
            util.setCompomentSql(componentSql);
            DataDictionaryAggVO agg = util.read();

            agg.setClassId2EnumValuesMap(null);
            agg.setId2ModuleMap(null);
            agg.setAllModules(null);

            if (indicator.isCanceled()) {
                return;
            }

            // 导出前注入拼音检索串，供离线页面做中文/全拼/首字母搜索（含枚举名）。
            OfflineDictPinyinUtil.enrich(agg);
            String str = JSON.toJSONString(agg, SerializerFeature.DisableCircularReferenceDetect);

            /*try {
                FileUtil.writeUtf8String(str, new File("e:/temp/bip_data_dictionary.json"));// TODO FIXME 测试用，正式注释这行
            } catch (Throwable e) {
            }*/

            String html = ProjectUtil.getResourceTemplatesUtf8Txt("nc_data_dictionary/index.html");
            html = html.replace("{{version}}", agg.getNcVersion());
            html = html.replace("<title>NC 数据字典", "<title>" + agg.getNcVersion() + " 数据字典");
            html = html.replace("{{DataDictionaryAggVOJsonString}}", str.replace("<", "\\u003c"));

            String name = StringUtil.replaceAll(agg.getNcVersion(), ":", ".");
            name = StringUtil.replaceAll(name, "&", ".");
            name = StringUtil.replaceAll(name, "$", ".");
            name = StringUtil.replaceAll(name, "\\", ".");
            name = StringUtil.replaceAll(name, "/", ".");
            name = StringUtil.replaceAll(name, "*", ".");
            name = StringUtil.replaceAll(name, "?", ".");
            name = StringUtil.replaceAll(name, "\"", ".");
            name = StringUtil.replaceAll(name, "'", ".");
            name = StringUtil.replaceAll(name, "<", ".");
            name = StringUtil.replaceAll(name, ">", ".");
            name = StringUtil.replaceAll(name, "(", ".");
            name = StringUtil.replaceAll(name, ")", ".");
            name = StringUtil.replaceAll(name, "=", ".");
            name = StringUtil.replaceAll(name, "|", ".");
            File index = null;
            try {
                index = new File(f, name + "_离线数据字典.html");
            } catch (Throwable e) {
                index = new File(f, StrUtil.replaceChars(agg.getNcVersion(), new char[]{'/', '\\', ':'}, "") + "_" +
                        "离线数据字典.html");
            }
            FileUtil.writeUtf8String(html, index);

            HashSet<String> fs = CollUtil.newHashSet("index.js"
                    , "manifest.js"
                    , "vendor.js"

                    , "674f50d287a8c48dc19ba404d20fe713.eot"
                    , "912ec66d7572ff821749319396470bde.svg"
                    , "535877f50039c0cb49a6196a5b7517cd.woff"
                    , "732389ded34cb9c52dd88271f1345af9.ttf"
                    , "af7ae505a9eed503f8b8e6982036873e.woff2"
                    , "b06871f281fee6b241d60582ae9369b9.ttf"
                    , "fee66e712a8a08eef5805a46892932ad.woff"
            );
            for (String s : fs) {
                if (s.equals("index.js")) {
                    // 采购订单(po_order) (实体*) | 表: po_order | VO类: nc.vo.pu.m21.entity.OrderHeaderVO
                    // | Agg类: nc.vo.pu.m21.entity.OrderVO | 单据编码: 21 | 单据名称: 采购订单 | 节点编码: 40040400
                    // | 轻量端页码编码: 400400800_card | 轻量端页码地址: /nccloud/resources/pu/pu/poorder/main/index.html#/card
                    String ss = ProjectUtil.getResourceTemplatesUtf8Txt("nc_data_dictionary/" + s);
                    ss = StringUtil.replaceAll(ss, "轻量端页码编码", "页面编码cbillno");  // pagecode
                    ss = StringUtil.replaceAll(ss, "轻量端页码地址", "页面类型");  // pageurl
                    ss = StringUtil.replaceAll(ss, "节点编码", "页面名称");  // nodecode
                    ss = StringUtil.replaceAll(ss, "Agg类", "Schema"); // aggFullClassName
                    ss = StringUtil.replaceAll(ss, "VO类", "页面名称");  // fullClassName
                    ss = StringUtil.replaceAll(ss, "重量端XML配置", "其他信息");  // paramvalue
                    ss = StringUtil.replaceAll(ss, "重量端节点名", "完整URI");  // fun_name
                    FileUtil.writeUtf8String(ss, new File(f, s));
                    continue;
                }

                byte[] bts = ProjectUtil.getResourceByte("nc_data_dictionary/" + s);
                if (bts == null) {
                    File strf = ProjectUtil.getResourceTemplates("nc_data_dictionary/" + s);
                    if (strf != null && strf.isFile()) {
                        bts = FileUtil.readBytes(strf);
                    }
                }
                if (bts == null) {
                    continue;
                }
                FileUtil.writeBytes(bts, new File(f, s));
            }

            LogUtil.infoAndHide("耗时: " + ((System.currentTimeMillis() - start) / 1000) + "秒 ,生成数据字典文件成功: " + f.getPath());

            if (openDir) {//保存离线数据字典html文件
                Runtime.getRuntime().exec("explorer /select, " + index.getPath());
            } else {//直接浏览器打开临时文件即可
                try {
                    Desktop desktop = Desktop.getDesktop();
                    desktop.open(index);
                } catch (Throwable ioException) {
                }
            }
        } catch (Throwable e) {
            e.printStackTrace();
            LogUtil.error(e.getMessage(), e);
        } finally {
        }
    }

    public void testDbConnection(ActionEvent actionEvent) {
        NCDataSourceVO ds = getDataSource(false);
        ConnectionUtil.initDataSourceClass(ds, getProject(), getContentPane(), re -> {
            if (re instanceof Boolean) {
                if (((Boolean) re).booleanValue()) {
                    Messages.showInfoMessage("数据库连接成功!", "恭喜");
                } else {
                    String msg = "未知原因";
                    if (re instanceof Throwable) {
                        msg = ExceptionUtil.toString(ExceptionUtil.getTopCase((Throwable) re));
                    }
                    Messages.showErrorDialog("数据库连接失败:" + msg, "哦豁");
                }
            }
        });
    }

    public NCDataSourceVO getDataSource() {
        return getDataSource(true);
    }

    public NCDataSourceVO getDataSource(boolean save) {
        NCDataSourceVO ds = new NCDataSourceVO();
        String jdbcUrl = getUrl().getText().trim();
        if (jdbcUrl.isEmpty()) {
            // 手动留空时采用工程默认源。 Use the project's default source when the manual URL is blank.
            List<NCDataSourceVO> sources = NCPropXmlUtil.readDataSources(project);
            int selected = NCPropXmlUtil.getDefaultDataSourceIndex(project, sources);
            if (selected >= 0) return sources.get(selected);
        }
        ds.setDatabaseUrl(jdbcUrl);
        ds.setUser(getUser().getText());
        ds.setPassword(new String(getPass().getPassword()));
        if (rememberedConnection != null && jdbcUrl.equals(rememberedConnection.getDatabaseUrl())) {
            ds.setDriverClassName(rememberedConnection.getDriverClassName());
        }
        if (save && !jdbcUrl.isEmpty()) rememberConnection(ds);
        return ds;
    }

    public void loadValues() {
        File settings = connectionFile();
        if (!settings.isFile()) return;
        try {
            NCDataSourceVO source = JSON.parseObject(FileUtil.readUtf8String(settings), NCDataSourceVO.class);
            if (source == null || StrUtil.isBlank(source.getDatabaseUrl())) return;
            PasswordSafe safe = PasswordSafe.getInstance();
            Credentials credentials = safe.get(passwordKey(source));
            if (credentials != null) {
                source.setPassword(credentials.getPasswordAsString());
            } else if (source.getPassword() != null && !safe.isMemoryOnly()) {
                // 迁移旧版明文密码，保留原连接；Password Safe 保存后清除工程文件中的明文。
                // Migrate legacy plaintext credentials to Password Safe and keep the existing connection.
                rememberConnection(source);
            }
            showConnection(source);
        } catch (RuntimeException error) {
            LogUtil.error("读取 BIP 字典连接配置失败", error);
        }
    }

    private void showConnection(NCDataSourceVO source) {
        rememberedConnection = source;
        getUrl().setText(source.getDatabaseUrl());
        getUser().setText(source.getUser());
        getPass().setText(source.getPassword());
    }

    private void rememberConnection(NCDataSourceVO source) {
        // 临时连接确认后立即记住。工程文件保存地址、用户和驱动，密码使用 IDEA Password Safe。
        // Remember the connection on confirmation. Store URL, user and driver in project settings and the password
        // in IDEA Password Safe.
        try {
            PasswordSafe safe = PasswordSafe.getInstance();
            safe.set(passwordKey(source), new Credentials(source.getUser(), source.getPassword()));
            NCDataSourceVO metadata = new NCDataSourceVO();
            metadata.setDatabaseUrl(source.getDatabaseUrl());
            metadata.setUser(source.getUser());
            metadata.setDriverClassName(source.getDriverClassName());
            FileUtil.writeUtf8String(JSON.toJSONString(metadata), connectionFile());
            labelInfo.setText(safe.isMemoryOnly() ? "已保存连接配置，密码按 IDEA 设置仅保留在当前会话" : "已保存 BIP 字典连接");
        } catch (RuntimeException error) {
            labelInfo.setText("自动保存连接失败，当前窗口仍可使用该连接");
            LogUtil.error("保存 BIP 字典连接配置失败", error);
        }
    }

    private File connectionFile() {
        return new File(new File(project.getBasePath(), ".idea"), getClass().getSimpleName() + ".json");
    }

    private CredentialAttributes passwordKey(NCDataSourceVO source) {
        String connectionId = java.util.UUID.nameUUIDFromBytes(
                source.getDatabaseUrl().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        return new CredentialAttributes("NCDev/BIPDictionary/" + project.getLocationHash() + "/" + connectionId,
                source.getUser());
    }

    @NotNull
    @Override
    protected Action[] createActions() {
        // 保留单独的离线导出入口，所有页签均可直接关闭。
        // Keep offline export separate so users can dismiss the dialog from either tab.
        Action offline = new AbstractAction("导出离线文件") {
            @Override
            public void actionPerformed(ActionEvent event) {
                start = System.currentTimeMillis();
                export2Files();
            }
        };
        return new Action[]{getOKAction(), offline, getCancelAction()};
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

    public void initDefualtValues() {
        try {
            textFieldSerach.setText("select c.uri as id \n " +
                    "     ,c.legacy_id \n " +
                    "     ,c.domain as namespace \n " +
                    "     ,c.uri \n " +
                    "     ,c.display_name as displayName \n " +
                    "     ,c.own_module as ownModule \n " +
                    "     ,c.name \n " +
                    "     ,c.description \n " +
                    //   "     ,c.create_time as createTime \n " +
                    "     ,c.version \n " +
                    "     ,c.micro_service_code as filePath \n " +
                    "from iuap_metadata_base.md_meta_component c \n " +
                    "where c.ytenant_id='0' \n " +
                    "order by c.pubts desc \n ");
            labelInfo.setText("导出离线文件时可选择保存目录");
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
}
