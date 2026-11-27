package com.air.nc5dev.ui.actionurlsearch;

import cn.hutool.core.date.LocalDateTimeUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.nccrequstsearch.RequestMappingItemProvider;
import com.air.nc5dev.ui.SearchTableFieldDialog;
import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.IdeaProjectGenerateUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.idea.ProjectUtil;
import com.air.nc5dev.vo.NCCActionInfoVO;
import com.intellij.featureStatistics.FeatureUsageTracker;
import com.intellij.ide.DataManager;
import com.intellij.ide.IdeEventQueue;
import com.intellij.ide.actions.searcheverywhere.SearchEverywhereManager;
import com.intellij.ide.scratch.ScratchFileService;
import com.intellij.ide.scratch.ScratchRootType;
import com.intellij.lang.Language;
import com.intellij.lang.java.JavaDocumentationProvider;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vcs.changes.ignore.lang.IgnoreLanguage;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.ClassFileViewProvider;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiManager;
import com.intellij.psi.impl.compiled.ClsClassImpl;
import com.intellij.psi.impl.java.stubs.JavaStubElementTypes;
import com.intellij.psi.impl.java.stubs.PsiClassStub;
import com.intellij.psi.impl.java.stubs.PsiJavaFileStub;
import com.intellij.psi.impl.java.stubs.impl.PsiClassStubImpl;
import com.intellij.psi.impl.java.stubs.impl.PsiJavaFileStubImpl;
import com.intellij.psi.impl.source.PsiClassImpl;
import com.intellij.psi.impl.source.PsiJavaFileImpl;
import com.intellij.psi.search.GlobalSearchScope;
import com.air.nc5dev.ui.compoment.AutoFitJBTable;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.NotNull;
import org.tangsu.mstsc.ui.MainPanel;

import javax.annotation.Nullable;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableColumn;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.InputStream;
import java.util.*;

@Getter
@Setter
public class ActionResultListTable extends AutoFitJBTable {
    NCCActionURLSearchUI nccActionURLSearchUI;
    DefaultTableModel tableModel;
    List<ActionResultDTO> datas;

    public ActionResultListTable(DefaultTableModel tableModel, NCCActionURLSearchUI nccActionURLSearchUI) {
        super(tableModel);
        this.tableModel = tableModel;
        this.nccActionURLSearchUI = nccActionURLSearchUI;
        addMouseListener(new NccActionTableMouseListenerImpl(this));
        addMouseListener(new MySelectFileTableMouseAdpaterImpl(this));
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int row = rowAtPoint(event.getPoint());
        int column = columnAtPoint(event.getPoint());

        String txt = "";

        if (row > -1 && column > -1) {
            txt = StringUtil.getSafeString(getValueAt(row, column));
        }

        ActionResultDTO vo = getDataOfRow(row);
        if (column == -111115) {
            try {
                VirtualFile file = findClassFile(getNccActionURLSearchUI().project, vo);
                if (file == null) {
                    return txt;
                }

                JavaDocumentationProvider jdp = new JavaDocumentationProvider();
                String simpleName = txt.substring(txt.lastIndexOf('.') + 1);
                String packge = txt.substring(0, txt.lastIndexOf('.'));
                PsiJavaFileStubImpl parent = new PsiJavaFileStubImpl(new PsiJavaFileImpl(
                        new ClassFileViewProvider(PsiManager.getInstance(getNccActionURLSearchUI().getProject()), file))
                        , packge, null, true);
                PsiClassStubImpl pcs = new PsiClassStubImpl(JavaStubElementTypes.CLASS, parent, txt, simpleName
                        , null, (short) 0);
                return jdp.generateHoverDoc(new ClsClassImpl(pcs), null);
            } catch (Throwable e) {
                e.printStackTrace();
                return txt;
            }
        } else if (column == -1000000 && vo != null && vo.getType() == NCCActionInfoVO.TYPE_ACTION) {
            return "/nccloud/" + txt.replace('.', '/') + ".do";
        } else if (vo != null) {
            return vo.displayText().replace("\n", "<br>");
        }

        return txt;
    }

    @Override
    public boolean isCellEditable(int row, int column) {
        return column > 1;
    }

    public void fitTableColumns() {
        JTable myTable = this;
        JTableHeader header = myTable.getTableHeader();
        int rowCount = myTable.getRowCount();
        Enumeration columns = myTable.getColumnModel().getColumns();
        while (columns.hasMoreElements()) {
            TableColumn column = (TableColumn) columns.nextElement();
            int col = header.getColumnModel().getColumnIndex(
                    column.getIdentifier());
            if (MainPanel.tableAttrs[col].equals("pk")) {
                column.setWidth(50);
                header.setResizingColumn(column);
                continue;
            } else if (MainPanel.tableAttrs[col].equals("title")) {
                column.setWidth(400);
                header.setResizingColumn(column);
                continue;
            } else if (MainPanel.tableAttrs[col].equals("ip")) {
                column.setWidth(200);
                header.setResizingColumn(column);
                continue;
            } else {
                column.setWidth(50);
                header.setResizingColumn(column);
                continue;
            }

            /*int width = (int) myTable.getTableHeader().getDefaultRenderer()
                    .getTableCellRendererComponent(myTable,
                            column.getIdentifier(), false, false, -1, col)
                    .getPreferredSize().getWidth();
            for (int row = 0; row < rowCount; row++) {
                int preferedWidth = (int) myTable.getCellRenderer(row, col)
                        .getTableCellRendererComponent(myTable,
                                myTable.getValueAt(row, col), false, false,
                                row, col).getPreferredSize().getWidth();
                width = Math.max(width, preferedWidth);
            }
            header.setResizingColumn(column);
            column.setWidth(width + myTable.getIntercellSpacing().width);*/
        }

        //行背景色
       /* DefaultTableCellRenderer dtcr = new MyDefaultTableCellRenderer();
        // 对每行的每一个单元格
        int columnCount = myTable.getColumnCount();
        for (int i = 0; i < columnCount; i++) {
            myTable.getColumn(myTable.getColumnName(i)).setCellRenderer(dtcr);
        }*/
    }

    public void openXml(ActionResultDTO vo) {
        ActionResultDTO re = vo;
        if (re == null) {
            return;
        }

        // 直接 打开 文件 编辑
        final FileEditorManager fileEditorManager = FileEditorManager.getInstance(
                getNccActionURLSearchUI().getProject());
        String xml = re.getXmlPath();

        VirtualFile virtualFile = null;

        String jar = "jar://" + StrUtil.replace(StrUtil.replace(xml, "\\", "/"), ".jar/", ".jar!/");
        if (jar.toLowerCase().contains(".jar!/")) {
            virtualFile = VirtualFileManager.getInstance().findFileByUrl(jar);
        } else {
            virtualFile = VirtualFileManager.getInstance().findFileByNioPath(new File(xml).toPath());
        }

        if (virtualFile == null) {
            IoUtil.tryOpenFileExpolor(new File(xml));
            return;
        }

        openFile(getNccActionURLSearchUI().getProject(), virtualFile, re.getRow(), re.getColumn());
    }

    private static void matchAutlRowColumn(List<String> lines, ActionResultDTO vo) {
        for (int x = 0; x < lines.size(); x++) {
            if (lines.get(x).contains(vo.getName())) {
                vo.setAuth_row(x);
                vo.setAuth_column(lines.get(x).indexOf(vo.getName()));
                return;
            }
        }
    }

    public void openAuthXml(ActionResultDTO vo) {
        ActionResultDTO re = vo;
        if (re == null || StringUtil.isBlank(re.getAuthPath())) {
            return;
        }

        // 直接 打开 文件 编辑
        final FileEditorManager fileEditorManager = FileEditorManager.getInstance(
                getNccActionURLSearchUI().getProject());
        String xml = re.getAuthPath();
        VirtualFile virtualFile = null;
        String jar = "jar://" + StrUtil.replace(StrUtil.replace(xml, "\\", "/"), ".jar/", ".jar!/");
        if (jar.toLowerCase().contains(".jar!/")) {
            virtualFile = VirtualFileManager.getInstance().findFileByUrl(jar);
        } else {
            virtualFile = VirtualFileManager.getInstance().findFileByNioPath(new File(xml).toPath());
        }

        if (virtualFile == null) {
            IoUtil.tryOpenFileExpolor(new File(xml));
            return;
        }

        if (re.getAuth_column() < 1) {
            try {
                InputStream in = virtualFile.getInputStream();
                List<String> lines = cn.hutool.core.io.IoUtil.readUtf8Lines(in,
                        new ArrayList<>());
                IoUtil.close(in);
                matchAutlRowColumn(lines, vo);
            } catch (Throwable e) {
                e.printStackTrace();
            }
        }

        openFile(getNccActionURLSearchUI().getProject(), virtualFile, re.getAuth_row(), re.getAuth_column());
    }

    public static void searchClass(ActionResultListTable table, Project project, ActionResultDTO vo) {
        if (vo == null) {
            return;
        }

        SearchEverywhereManager seManager = SearchEverywhereManager.getInstance(project);
        FeatureUsageTracker.getInstance().triggerFeatureUsed("SearchEverywhere");
        IdeEventQueue.getInstance().getPopupManager().closeAllPopups(false);
        Component c = null;
        if (table != null) {
            c = table.getNccActionURLSearchUI().createUI();
        }
        DataContext dataContext = DataManager.getInstance().getDataContext(c);
        AnActionEvent anActionEvent = new AnActionEvent(null, dataContext
                , ActionResultListTable.class.getSimpleName(), new Presentation()
                , ActionManager.getInstance(), 0);
        seManager.show("ClassSearchEverywhereContributor", vo.getClazz(), anActionEvent);
    }

    public void setRows(List<ActionResultDTO> results) {
        this.datas = results;
        removeAll();
        for (ActionResultDTO e : results) {
            Vector row = new Vector();
            for (String arr : NCCActionURLSearchUI.tableAttrs) {
                row.add(ReflectUtil.getFieldValue(e, arr));
            }
            tableModel.addRow(row);
        }

        if (nccActionURLSearchUI.getCheckBox_AutoColumnSize().isSelected()) {
            fitTableColumns();
        }
    }


    public void removeAll() {
        while (tableModel.getRowCount() > 0) {
            tableModel.removeRow(0);
        }
    }

    @Data
    @AllArgsConstructor
    public static class MySelectFileTableMouseAdpaterImpl extends MouseAdapter {
        ActionResultListTable table;

        @Override
        public void mouseClicked(MouseEvent e) {
            final int row = table.rowAtPoint(e.getPoint());
            if (row == -1) {
                return;
            }
            final ActionResultDTO vo = table.getDataOfRow(row);
            table.getNccActionURLSearchUI().getTextArea_detail().setText(vo == null ? "" : vo.displayText());
        }

        @Override
        public void mousePressed(MouseEvent me) {
            if (SwingUtilities.isRightMouseButton(me)) {
                final int row = table.rowAtPoint(me.getPoint());
                if (row == -1) {
                    return;
                }

                final ActionResultDTO vo = table.getDataOfRow(row);
                final int column = table.columnAtPoint(me.getPoint());
                final JPopupMenu popup = new JPopupMenu();

                JMenuItem item = new JMenuItem("查找");
                popup.add(item);
                item.addActionListener(event -> {
                    new SearchTableFieldDialog(getTable().getNccActionURLSearchUI().getProject(), getTable()).show();
                });

                JMenuItem openClass = new JMenuItem("打开Class");
                popup.add(openClass);
                openClass.setEnabled(vo != null && StringUtil.isNotBlank(vo.getClazz()));
                openClass.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        table.openClass(table, table.getNccActionURLSearchUI().project, vo);
                    }
                });

                JMenuItem testHttp = new JMenuItem("测试HTTP请求");
                popup.add(testHttp);
                testHttp.setToolTipText("立即测试HTTP调用(利用IDEA HTTP文件测试)");
                testHttp.setEnabled(vo != null && StringUtil.isNotBlank(vo.getClazz()));
                testHttp.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        table.testHttp(vo);
                    }
                });

                JMenuItem searchClass = new JMenuItem("搜索Class");
                popup.add(searchClass);
                searchClass.setEnabled(vo != null && StringUtil.isNotBlank(vo.getClazz()));
                searchClass.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        table.searchClass(table, table.getNccActionURLSearchUI().project, vo);
                    }
                });

                JMenuItem openXml = new JMenuItem("打开XML");
                popup.add(openXml);
                openXml.setEnabled(vo != null && StringUtil.isNotBlank(vo.getXmlPath()));
                openXml.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        table.openXml(vo);
                    }
                });

                JMenuItem openAuthXml = new JMenuItem("打开鉴权XML");
                popup.add(openAuthXml);
                openAuthXml.setEnabled(vo != null && StringUtil.isNotBlank(vo.getAuthPath()));
                openAuthXml.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        table.openAuthXml(vo);
                    }
                });

                popup.add(new JSeparator());

                openClass = new JMenuItem("复制类名称");
                popup.add(openClass);
                openClass.setEnabled(vo != null && StringUtil.isNotBlank(vo.getClazz()));
                openClass.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        ActionResultDTO v = vo;
                        if (v != null) {
                            StringUtil.setIntoClipboard(v.getClazz());
                        }
                    }
                });

                openClass = new JMenuItem("复制XML路径");
                popup.add(openClass);
                openClass.setEnabled(vo != null && StringUtil.isNotBlank(vo.getXmlPath()));
                openClass.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        ActionResultDTO v = vo;
                        if (v != null) {
                            StringUtil.setIntoClipboard(v.getXmlPath());
                        }
                    }
                });

                openClass = new JMenuItem("复制鉴权XML路径");
                popup.add(openClass);
                openClass.setEnabled(vo != null && StringUtil.isNotBlank(vo.getAuthPath()));
                openClass.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        ActionResultDTO v = vo;
                        if (v != null) {
                            StringUtil.setIntoClipboard(v.getAuthPath());
                        }
                    }
                });

                openClass = new JMenuItem("复制完整信息");
                popup.add(openClass);
                openClass.addActionListener(new ActionListener() {
                    public void actionPerformed(ActionEvent e) {
                        ActionResultDTO v = vo;
                        if (v != null) {
                            StringUtil.setIntoClipboard(v.displayText());
                        }
                    }
                });

                popup.show(me.getComponent(), me.getX(), me.getY());
            }
        }


    }

    public void testHttp(ActionResultDTO vo) {
        if (vo == null) {
            return;
        }

        if (StringUtil.isBlank(vo.getName())) {
            return;
        }

        final Project project = getNccActionURLSearchUI().getProject();
        ProgressManager.getInstance().run((Task) new Task.Modal(project
                , "生成临时HTTP调用文件中...如果是Action 且开启了请求加密的可以使用NC常用工具页签里的解密加密工具", true) {
            @Override
            public void run(@NotNull ProgressIndicator progressIndicator) {
                StringBuilder txt = new StringBuilder(1000);
                txt.append('#').append(vo.getLabel()).append('\n');
                txt.append('#').append(vo.displayText("\n#")).append('\n');
                txt.append('#').append(LocalDateTimeUtil.formatNormal(LocalDateTimeUtil.now())).append('\n');

                txt.append("POST ").append(vo.getName()).append('\n');

                txt.append("Content-Type: application/json\n");
                txt.append("Cookie: name=value; nccloudsessionid=; JSESSIONID=; PPA_CI=\n");
                txt.append("cookiets: 1686882160047\n");
                txt.append("crux: 1686882161188\n\n");


                if (NCCActionInfoVO.TYPE_ACTION == vo.getType()) {
                    txt.append("{\n" +
                            "  \"busiParamJson\": \"{\\\"relateid\\\":\\\"\\\",\\\"isuser\\\":\\\"1\\\"}\",\n" +
                            "  \"sysParamJson\": {\n" +
                            "    \"appcode\": \"10228888\",\n" +
                            "    \"pagecs\": \"1686882160047\"\n" +
                            "  }\n" +
                            "}\n\n");
                } else {
                    txt.append("{\n" +
                            "}\n\n");
                }

                txt.append("###############\n");
//                File http = new File(project.getBasePath(), ".idea" + File.separatorChar
//                        + "nc_itf_test" + File.separatorChar
//                        + "nc_test_tif_" + System.currentTimeMillis() + ".http");
//                while (http.exists()) {
//                    http = new File(project.getBasePath(), ".idea" + File.separatorChar
//                            + "nc_itf_test" + File.separatorChar
//                            + "nc_test_tif_" + System.currentTimeMillis() + ".http");
//                }
//
//                if (!http.getParentFile().isDirectory()) {
//                    http.getParentFile().mkdirs();
//                }
//
//                FileUtil.writeUtf8String(txt.toString(), http);
//
//                VirtualFile vf = VirtualFileManager.getInstance().findFileByNioPath(http.toPath());
                Language language = IgnoreLanguage.INSTANCE;
                try {
                    Class hlc = Class.forName("com.intellij.httpClient.http.request.HttpRequestLanguage");
                    language = (Language) ReflectUtil.getStaticFieldValue(ReflectUtil.getField(hlc, "INSTANCE"));
                } catch (Throwable e) {
                }

                VirtualFile vf = ScratchRootType.getInstance().createScratchFile(project
                        , "scratch_nc_test_tif_" + System.currentTimeMillis() + ".http"
                        , language
                        , txt.toString()
                        , ScratchFileService.Option.create_new_always);

                openFile(project, vf, 0, 0);
            }
        });
    }

    public static VirtualFile findClassFile(Project project, ActionResultDTO vo) {
        List<VirtualFile> fs = findClassFile(project, vo.getClazz(), true, true, true, vo);
        if (fs.isEmpty()) {
            return null;
        }

        return fs.get(0);
    }

    public static List<VirtualFile> findClassFile(Project project
            , String classFullName
            , boolean homeSearch
            , boolean projectSearch
            , boolean tryHard
            , @Nullable NCCActionInfoVO vo) {
        String path = null;
        classFullName = StrUtil.trim(classFullName);
        //搜索 工程里的Java文件!
        String clz = classFullName.substring(classFullName.lastIndexOf('.') + 1);
        String classPt = StrUtil.replace(classFullName, ".", File.separator);
        String classPtDir = classPt.substring(0, classPt.lastIndexOf(File.separator));
        ArrayList<VirtualFile> result = new ArrayList<>();
        VirtualFile virtualFile = null;
        if (projectSearch) {
            Module[] modules = IdeaProjectGenerateUtil.getProjectModules(project);
            for (Module module : modules) {
                VirtualFile[] sourceRoots = ModuleRootManager.getInstance(module).getSourceRoots();
                for (VirtualFile sourceRoot : sourceRoots) {
                    File f = new File(sourceRoot.getPath(), classPtDir);
                    File[] fs = f.listFiles();
                    if (fs == null) {
                        continue;
                    }
                    for (File file : fs) {
                        if (!file.isFile()) {
                            continue;
                        }

                        if (file.getName().equalsIgnoreCase(clz + ".java")
                                || file.getName().toLowerCase().endsWith("$" + clz.toLowerCase() + ".java")) {
                            path = file.getPath();
                            if (path.startsWith("jar://")) {
                                virtualFile = VirtualFileManager.getInstance().findFileByUrl(path);
                            } else {
                                virtualFile =
                                        VirtualFileManager.getInstance().findFileByNioPath(new File(path).toPath());
                            }
                            if (virtualFile != null) {
                                result.add(virtualFile);
                            }
                        }
                    }
                }
            }
        }

        //搜索HOME里的class文件
        if (homeSearch) {
            File hotwebs = new File(ProjectNCConfigUtil.getNCHome(), "hotwebs");
            File nccloud = new File(hotwebs, "nccloud");
            File webinf = new File(nccloud, "WEB-INF");
            File classes = new File(webinf, "classes");
            File cz = new File(classes, classPt);
            if (cz.isDirectory()) {
                File[] fs = cz.listFiles();
                for (File file : fs) {
                    if (!file.isFile()) {
                        continue;
                    }

                    if (file.getName().equalsIgnoreCase(clz + ".class")
                            || file.getName().toLowerCase().endsWith("$" + clz.toLowerCase() + ".class")) {
                        path = file.getPath();
                        if (path.startsWith("jar://")) {
                            virtualFile = VirtualFileManager.getInstance().findFileByUrl(path);
                        } else {
                            virtualFile = VirtualFileManager.getInstance().findFileByNioPath(new File(path).toPath());
                        }
                        if (virtualFile != null) {
                            result.add(virtualFile);
                        }
                    }
                }
            }
        }

        if (tryHard) {
            if (path == null && vo != null) {
                path = findClzPath(vo, classFullName);
                if (StrUtil.isNotBlank(path)) {
                    if (path.startsWith("jar://")) {
                        virtualFile = VirtualFileManager.getInstance().findFileByUrl(path);
                    } else {
                        virtualFile = VirtualFileManager.getInstance().findFileByNioPath(new File(path).toPath());
                    }
                    if (virtualFile != null) {
                        result.add(virtualFile);
                    }
                }
            }

            if (path == null) {
                //我要是用大招了， 全局拉一边jar
                Map<String, NCCActionInfoVO> map =
                        RequestMappingItemProvider.ALL_ACTIONS.get(RequestMappingItemProvider.getKey(project));
                if (CollUtil.isNotEmpty(map)) {
                    Collection<NCCActionInfoVO> vs = map.values();
                    for (NCCActionInfoVO v : vs) {
                        path = findClzPath(v, classFullName);
                        if (StrUtil.isNotBlank(path)) {
                            if (path.startsWith("jar://")) {
                                virtualFile = VirtualFileManager.getInstance().findFileByUrl(path);
                            } else {
                                virtualFile =
                                        VirtualFileManager.getInstance().findFileByNioPath(new File(path).toPath());
                            }
                            if (virtualFile != null) {
                                result.add(virtualFile);
                            }
                        }
                    }
                }
            }
        }

        return result;
    }

    public static VirtualFile getPsiClassFile(PsiClass pc) {
        if (pc == null) {
            return null;
        }

        if (pc instanceof ClsClassImpl) {
            ClsClassImpl cc = (ClsClassImpl) pc;
            PsiClassStub pst = (PsiClassStub) cc.getStub();
            if (pst.getParentStub() instanceof PsiJavaFileStub) {
                PsiJavaFileStub pjava = (PsiJavaFileStub) pst.getParentStub();
                return pjava.getPsi().getVirtualFile();
            }
        } else if (pc instanceof PsiClassImpl) {
            PsiClassImpl cc = (PsiClassImpl) pc;
            return cc.getContainingFile().getVirtualFile();
        }

        return null;
    }

    public static void openClassDirc(ActionResultListTable table, Project project, ActionResultDTO vo) {
        if (vo == null) {
            return;
        }

        GlobalSearchScope scope = ProjectUtil.getGlobalSearchScope(project);
        try {
            Collection<PsiClass> pcs = ProjectUtil.findClassByFullName(vo.getClazz(), project, scope);

            for (int i = 0; i < 3; i++) {
                if (CollUtil.isEmpty(pcs)) {
                    pcs = ProjectUtil.findClassByFullName(vo.getClazz(), project, scope);
                }
            }

            if (CollUtil.isNotEmpty(pcs)) {
                ClsClassImpl notJar = null;
                ClsClassImpl jar = null;
                for (PsiClass pc : pcs) {
                    VirtualFile f = getPsiClassFile(pc);
                    if (f != null) {
                        if (f.getPath().contains(".jar!")) {
                            jar = (ClsClassImpl) pc;
                        } else {
                            notJar = (ClsClassImpl) pc;
                            break;
                        }
                    }
                }

                if (notJar != null) {
                    notJar.navigate(true);
                    // vo.getNavigatables().add(notJar);
                    return;
                } else if (jar != null) {
                    jar.navigate(true);
                    return;
                }
            }
        } catch (Throwable exception) {
        }

        VirtualFile virtualFile = findClassFile(project, vo);

        if (virtualFile != null) {
            openFile(project, virtualFile, 0, 0);
        }
    }

    public static void openClass(ActionResultListTable table, Project project, ActionResultDTO vo) {
        if (vo == null) {
            return;
        }

//        if (CollUtil.isNotEmpty(vo.getNavigatables())) {
//            vo.getNavigatables().get(0).navigate(true);
//            return;
//        }

        GlobalSearchScope scope = ProjectUtil.getGlobalSearchScope(project);
        try {
            Collection<PsiClass> pcs = ProjectUtil.findClassByFullName(vo.getClazz(), project, scope);

            for (int i = 0; i < 3; i++) {
                if (CollUtil.isEmpty(pcs)) {
                    pcs = ProjectUtil.findClassByFullName(vo.getClazz(), project, scope);
                }
            }

            if (CollUtil.isNotEmpty(pcs)) {
                ClsClassImpl notJar = null;
                ClsClassImpl jar = null;
                for (PsiClass pc : pcs) {
                    VirtualFile f = getPsiClassFile(pc);
                    if (f != null) {
                        if (f.getPath().contains(".jar!")) {
                            jar = (ClsClassImpl) pc;
                        } else {
                            notJar = (ClsClassImpl) pc;
                            break;
                        }
                    }
                }

                if (notJar != null) {
                    notJar.navigate(true);
                    // vo.getNavigatables().add(notJar);
                    return;
                } else if (jar != null) {
                    jar.navigate(true);
                    return;
                }
            }
        } catch (Throwable exception) {
        }

        VirtualFile virtualFile = findClassFile(project, vo);

        if (virtualFile == null) {
            searchClass(table, project, vo);
            return;
        }

        openFile(project, virtualFile, 0, 0);
    }

    public static Collection<VirtualFile> findClass(Project project
            , String classFullName
            , boolean homeSearch
            , boolean projectSearch
            , boolean tryHard) {
        HashSet<VirtualFile> fs = new HashSet<>();
        if (classFullName == null) {
            return fs;
        }

//        if (CollUtil.isNotEmpty(vo.getNavigatables())) {
//            vo.getNavigatables().get(0).navigate(true);
//            return;
//        }

        GlobalSearchScope scope = ProjectUtil.getGlobalSearchScope(project);
        try {
            Collection<PsiClass> pcs = ProjectUtil.findClassByFullName(classFullName, project, scope);

            for (int i = 0; i < 3; i++) {
                if (CollUtil.isEmpty(pcs)) {
                    pcs = ProjectUtil.findClassByFullName(classFullName, project, scope);
                }
            }

            if (CollUtil.isNotEmpty(pcs)) {
                ClsClassImpl notJar = null;
                ClsClassImpl jar = null;
                for (PsiClass pc : pcs) {
                    VirtualFile f = getPsiClassFile(pc);
                    if (f != null) {
                        fs.add(f);
                    }
                }
            }
        } catch (Throwable exception) {
        }

        List<VirtualFile> fs2 = findClassFile(project
                , classFullName
                , homeSearch
                , projectSearch
                , tryHard
                , null);

        if (fs2 != null) {
            for (VirtualFile virtualFile : fs2) {
                fs.add(virtualFile);
            }
        }

        return fs;
    }

    public static void openFile(Project project, VirtualFile vf, int row, int column) {
        ProjectUtil.openFile(project, vf, row, column);
    }

    public ActionResultDTO getDataOfRow(int row) {
        if (row < 0) return null;

        if (CollUtil.isEmpty(getDatas()) || getDatas().size() < row) {
            return null;
        }

        return getDatas().get(row);
    }

    public static String findClzPath(NCCActionInfoVO vo, String classz) {
        String path = null;
        //可能是jar
        String jar = null;
        if (vo.getXmlPath() != null && vo.getXmlPath().toLowerCase().contains(".jar" + File.separatorChar)) {
            jar =
                    vo.getXmlPath().substring(0,
                            vo.getXmlPath().toLowerCase().lastIndexOf(".jar" + File.separatorChar) + 4);
        } else if (vo.getAuthPath() != null && vo.getAuthPath().toLowerCase().contains(".jar" + File.separatorChar)) {
            jar =
                    vo.getAuthPath().substring(0,
                            vo.getAuthPath().toLowerCase().lastIndexOf(".jar" + File.separatorChar) + 4);
        }

        if (jar != null) {
            path = "jar://" + jar + "!/" + StrUtil.replace(classz, ".", "/") + ".class";

            if (VirtualFileManager.getInstance().findFileByUrl(path) != null) {
                return path;
            }
        }

        return null;
    }
}
