package com.air.nc5dev.ui.datadictionary;

import com.air.nc5dev.ui.TemporaryDatabaseDialog;
import com.air.nc5dev.ui.DialogForm;
import cn.hutool.core.io.FileUtil;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.OfflineDictPinyinUtil;
import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.idea.ProjectUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.vo.DataDictionaryAggVO;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.components.*;
import lombok.Data;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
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
public class NCDataDictionaryDialog extends DialogWrapper {
    JBTabbedPane contentPane;
    JPanel dialogContent;
    JBPanel panel_main;
    private NCDataSourceVO currentSource;
    private NCDataSourceVO temporarySource;
    JBTextArea textFieldSerach;
    JButton buttonSearch;
    JButton buttonClose;
    JBLabel labelInfo;
    int height = 200;
    int width = 300;
    Project project;
    long start;

    public NCDataDictionaryDialog(Project project) {
        super(project);
        this.project = project;
        createCenterPanel();
        init();
        setOKButtonText("在浏览器查看字典");
        setCancelButtonText("关闭窗口");
        setTitle("NC 数据字典");
    }

    private void createCenterPanel0() throws Exception {
        JBTabbedPane jtab = new JBTabbedPane();
        contentPane = jtab;
        {

            panel_main = new JBPanel();
            DialogForm.install(panel_main);
            jtab.addTab("导出选项", panel_main);

            final List<NCDataSourceVO> dataSourceVOS = NCPropXmlUtil.readDataSources(getProject());
            int defaultIndex = NCPropXmlUtil.getDefaultDataSourceIndex(getProject(), dataSourceVOS);
            currentSource = defaultIndex >= 0 ? dataSourceVOS.get(defaultIndex) : null;

            // 连接栏放在页签外，快速查询与原有导出都使用同一选择。
            // Keep the connection selector outside the tabs so quick lookup and export use the same selection.
            JPanel connectionBar = new JPanel();
            DialogForm.install(connectionBar);
            DialogForm.addControl(connectionBar, new JBLabel("数据源"), 0, 0, 1);
            DictionaryLookupPanel lookup = DictionaryLookupPanel.nc(project, this::selectedDataSource,
                    () -> ProjectNCConfigUtil.getNCVersion(project));
            JButton sourceSelector = new JButton(sourceCaption(currentSource));
            sourceSelector.setHorizontalAlignment(SwingConstants.LEFT);
            sourceSelector.getAccessibleContext().setAccessibleName("选择数据源");
            // 使用菜单式选择器，避开部分运行环境中 Swing ComboBox 弹窗滚动条初始化失败的问题。
            // Use a menu-backed selector to avoid ComboBox popup scrollbar failures in affected runtimes.
            sourceSelector.addActionListener(event -> {
                JPopupMenu sources = new JPopupMenu();
                for (NCDataSourceVO source : dataSourceVOS) addSourceItem(sources, sourceSelector, lookup, source);
                if (temporarySource != null) {
                    if (!dataSourceVOS.isEmpty()) sources.addSeparator();
                    addSourceItem(sources, sourceSelector, lookup, temporarySource);
                }
                if (sources.getComponentCount() == 0) {
                    JMenuItem empty = new JMenuItem("没有已配置的数据源");
                    empty.setEnabled(false);
                    sources.add(empty);
                }
                sources.show(sourceSelector, 0, sourceSelector.getHeight());
            });
            DialogForm.addInput(connectionBar, sourceSelector, 1, 0, 1);
            DialogForm.addControl(connectionBar, TemporaryDatabaseDialog.button(getProject(), source -> {
                temporarySource = source;
                selectSource(sourceSelector, lookup, source);
            }), 2, 0, 0);
            jtab.insertTab("快速查询", null, lookup, null, 0);
            jtab.setSelectedComponent(lookup);
            dialogContent = new JPanel(new BorderLayout());
            dialogContent.add(connectionBar, BorderLayout.NORTH);
            dialogContent.add(jtab, BorderLayout.CENTER);

            labelInfo = new JBLabel();
            DialogForm.addControl(panel_main, labelInfo, 0, 2, 0);

            textFieldSerach = new JBTextArea();
            textFieldSerach.setEditable(true);
            textFieldSerach.setLineWrap(true);
            JBScrollPane jbScrollPane = new JBScrollPane(textFieldSerach);
            DialogForm.addContent(panel_main, jbScrollPane, 3);

            buttonSearch = new JButton("搜索");
            buttonSearch.addActionListener(event -> jtab.setSelectedComponent(lookup));
            DialogForm.addControl(panel_main, buttonSearch, 0, 1, 1);

            buttonClose = new JButton("关闭窗口");
            DialogForm.addControl(panel_main, buttonClose, 1, 1, 0);
            buttonClose.addActionListener(e -> close(0));
        }

        //设置点默认值
        initDefualtValues();
    }

    /**
     * 导出
     */
    @Override
    protected void doOKAction() {
        NCDataSourceVO source = selectedDataSource();
        if (source == null) {
            Messages.showWarningDialog(project, "请选择数据源或输入临时数据库连接", "NC 数据字典");
            return;
        }
        try {
            ConnectionUtil.initDataSourceClass(source, project, contentPane);
            String componentSql = textFieldSerach.getText();
            start = System.currentTimeMillis();
            Task.Backgroundable backgroundable = new Task.Backgroundable(project, "正在生成...耗时会比较长...完成后会自动打开...请耐心等待") {
                @Override
                public void run(@NotNull ProgressIndicator indicator) {
                    try {
                        getButtonSearch().setEnabled(false);
                        getOKAction().setEnabled(false);
                        getCancelAction().setEnabled(false);

                        export2Files0(
                                new File(System.getProperty("java.io.tmpdir"),
                                        "nc_data_dictionary_" + System.currentTimeMillis() + ".html")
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
        NCDataSourceVO source = selectedDataSource();
        if (source == null) {
            Messages.showWarningDialog(project, "请选择数据源或输入临时数据库连接", "NC 数据字典");
            return;
        }
        ConnectionUtil.initDataSourceClass(source, project, contentPane);
        String componentSql = textFieldSerach.getText();
        //选择保存位置
        File outDir = new File(getProject().getBasePath(), "nc_data_dictionary_" + System.currentTimeMillis());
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
            File f = new File(outDir, "nc_data_dictionary");
            Task.Backgroundable backgroundable = new Task.Backgroundable(project, "正在生成...耗时会比较长...完成后会自动打开...请耐心等待") {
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

    public void export2Files0(File f, boolean openDir, ProgressIndicator indicator) {
        export2Files0(f, openDir, indicator, selectedDataSource(), textFieldSerach.getText());
    }

    private void export2Files0(File f, boolean openDir, ProgressIndicator indicator, NCDataSourceVO source,
                               String componentSql) {
        if (f == null) {
            return;
        }

        try {
            // 使用任务开始时的数据源和 SQL。 Export uses the data source and SQL captured when the job starts.
            LoadDataDictionaryAggVOUtil util = new LoadDataDictionaryAggVOUtil(getProject(), source);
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
                FileUtil.writeUtf8String(str, new File("e:/temp/nc_data_dictionary.json"));// TODO FIXME 测试用，正式注释这行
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
                index = new File(f, (ProjectNCConfigUtil.getNCVersion(getProject()) == null ? "index" :
                        ProjectNCConfigUtil.getNCVersion(getProject()).name())
                        + "_离线数据字典.html");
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

    @Override
    protected Action[] createActions() {
        // 将导出保留为独立操作，让关闭按钮和 Esc 只关闭窗口。
        // Keep export as its own action so Close and Escape only dismiss the dialog.
        Action offline = new AbstractAction("导出离线文件") {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent event) {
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

        return dialogContent;
    }

    private NCDataSourceVO selectedDataSource() {
        return currentSource;
    }

    private void addSourceItem(JPopupMenu menu, JButton selector, DictionaryLookupPanel lookup, NCDataSourceVO source) {
        JRadioButtonMenuItem item = new JRadioButtonMenuItem(sourceCaption(source), currentSource == source);
        item.addActionListener(event -> selectSource(selector, lookup, source));
        menu.add(item);
    }

    private void selectSource(JButton selector, DictionaryLookupPanel lookup, NCDataSourceVO source) {
        currentSource = source;
        selector.setText(sourceCaption(source));
        lookup.resetSource();
    }

    private static String sourceCaption(NCDataSourceVO source) {
        return source == null ? "选择数据源…" : source.getDataSourceName() + " / " + source.getUser();
    }

    public void initDefualtValues() {
        try {
            textFieldSerach.setText("select id,name,namespace,displayName,ownModule,version " +
                    "\nfrom md_component where 1=1 " +
                    "\norder by ts desc ");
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
