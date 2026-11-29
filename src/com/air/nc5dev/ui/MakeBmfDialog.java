package com.air.nc5dev.ui;

import com.air.nc5dev.enums.NcVersionEnum;
import com.air.nc5dev.util.BmfUtil;
import com.air.nc5dev.util.ExceptionUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.idea.ProjectUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBTextField;
import lombok.Data;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComboBox;
import javax.swing.JComponent;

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
public class MakeBmfDialog extends DialogWrapper {
    String path;
    int type;
    JComponent contentPane;
    int height = 400;
    int width = 580;
    JBPanel panel_info;
    Project project;
    String module;
    String template;
    JBTextField textField_module;
    JBTextField textField_billtype;
    JBTextField textField_billtypename;
    JBTextField textField_langCode;
    JBTextField textField_defnum;
    JBTextField textField_defnumPerfix;
    JBTextField textField_path;
    JComboBox comboBox_version;

    public MakeBmfDialog(Project project, int type, String module, String template, String path) {
        super(project);
        this.type = type;
        this.module = module;
        this.project = project;
        this.template = template;
        this.path = path;
        createCenterPanel();
        init();
        setTitle("生成元数据");
    }

    @Override
    protected void doOKAction() {
        int updateClassPath = Messages.showYesNoDialog(
                "是否继续?"
                , "询问", Messages.getQuestionIcon());
        if (updateClassPath != Messages.OK) {
            return;
        }

        Exception ex = null;

        try {
            String templateStr = null;
            NcVersionEnum ncVersionEnum = (NcVersionEnum) comboBox_version.getSelectedItem();
            if (NcVersionEnum.isNCCOrBIP(ncVersionEnum)) {
                templateStr = ProjectUtil.getResourceTemplatesUtf8Txt("meta/ncc/" + template);
            } else if (NcVersionEnum.NC6.equals(ncVersionEnum)) {
                templateStr = ProjectUtil.getResourceTemplatesUtf8Txt("meta/6/" + template);
            } else if (NcVersionEnum.NC5.equals(ncVersionEnum)) {
                templateStr = ProjectUtil.getResourceTemplatesUtf8Txt("meta/5/" + template);
            } else if (NcVersionEnum.U8Cloud.equals(ncVersionEnum)) {
                templateStr = ProjectUtil.getResourceTemplatesUtf8Txt("meta/5/" + template);
            }

            if (StringUtil.isBlank(templateStr)) {
                throw new RuntimeException("不支持的NC版本(也许你可以试试用NC6的元数据看看是否通用):" + ncVersionEnum);
            }

            // 目标 bmf 已存在时明确提示并保持弹框打开，绝不静默覆盖。
            // Refuse to silently overwrite an existing bmf; keep the dialog open.
            String targetBmf = textField_path.getText().trim() + java.io.File.separator
                    + textField_billtype.getText().trim() + ".bmf";
            if (new java.io.File(targetBmf).exists()) {
                Messages.showInfoMessage("元数据文件已存在，未覆盖写入：\n" + targetBmf
                        + "\n\n请修改单据编码或输出路径后重试。", "文件已存在");
                return;
            }

            BmfUtil.builder()
                    .billname(textField_billtypename.getText().trim())
                    .billtype(textField_billtype.getText().trim())
                    .defName(textField_defnumPerfix.getText().trim())
                    .defnum(Integer.parseInt(textField_defnum.getText().trim()))
                    .langcode(textField_langCode.getText().trim())
                    .modulecode(textField_module.getText().trim())
                    .outfilepath(textField_path.getText().trim())
                    .template(templateStr)
                    .type(type)
                    .versionEnum(ncVersionEnum)
                    .build().newbmf();
        } catch (Exception e) {
            ex = e;
            LogUtil.error(e.toString(), e);
            Messages.showInfoMessage(ExceptionUtil.toStringLines(e, 20), "出错啦:");
        }

        if (ex != null) {
            return;
        }

        // 生成过程走的是裸 FileOutputStream，IDEA 的 VFS 感知不到，Project 树不会自动刷新。
        // 写盘成功后主动刷新输出目录及父目录（树卡还会在父目录生成 .sql / ClassRefModel.java）。
        // Refresh via VFS so the Project tree shows new files without a manual refresh.
        refreshProjectView(textField_path.getText().trim());

        super.doOKAction();
    }

    /**
     * 刷新生成文件所在目录，让 Project 视图立即显示新增的 bmf / sql / java 文件。
     */
    private void refreshProjectView(String outPath) {
        if (StringUtil.isBlank(outPath)) {
            return;
        }
        LocalFileSystem fs = LocalFileSystem.getInstance();
        java.io.File dir = new java.io.File(outPath);
        VirtualFile vf = fs.refreshAndFindFileByIoFile(dir);
        if (vf != null) {
            vf.refresh(false, true);
        }
        java.io.File parent = dir.getParentFile();
        if (parent != null) {
            VirtualFile parentVf = fs.refreshAndFindFileByIoFile(parent);
            if (parentVf != null) {
                parentVf.refresh(false, true);
            }
        }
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

    private void createCenterPanel0() throws Exception {
        JBPanel jtab = new JBPanel();
        contentPane = jtab;
        JBLabel label;

        {

            panel_info = jtab;
            // 用共享表单对齐版本、模块和模板参数，窗口缩放时输入框随宽度伸缩。
            // Use the shared form for version, module, and template inputs so they resize with the dialog.
            DialogForm.install(panel_info);

            label = new JBLabel("NC版本:");
            DialogForm.addControl(panel_info, label, 0, 0, 1);
            comboBox_version = new JComboBox<NcVersionEnum>(NcVersionEnum.values());
            comboBox_version.setSelectedItem(ProjectNCConfigUtil.getNCVersion());
            DialogForm.addInput(panel_info, comboBox_version, 1, 0, 0);

            label = new JBLabel("模块:");
            DialogForm.addControl(panel_info, label, 0, 1, 1);
            textField_module = new JBTextField();
            DialogForm.addInput(panel_info, textField_module, 1, 1, 0);

            label = new JBLabel("多语模块编码:");
            DialogForm.addControl(panel_info, label, 0, 2, 1);
            textField_langCode = new JBTextField();
            DialogForm.addInput(panel_info, textField_langCode, 1, 2, 0);

            label = new JBLabel("单据编码:");
            DialogForm.addControl(panel_info, label, 0, 3, 1);
            textField_billtype = new JBTextField();
            DialogForm.addInput(panel_info, textField_billtype, 1, 3, 0);

            label = new JBLabel("单据名称:");
            DialogForm.addControl(panel_info, label, 0, 4, 1);
            textField_billtypename = new JBTextField();
            DialogForm.addInput(panel_info, textField_billtypename, 1, 4, 0);

            label = new JBLabel("自定义项数量:");
            DialogForm.addControl(panel_info, label, 0, 5, 1);
            textField_defnum = new JBTextField();
            DialogForm.addInput(panel_info, textField_defnum, 1, 5, 0);

            label = new JBLabel("自定义项前缀(多个用,隔开.比如 vdef,vbdef 意思是主实体用vdef,其他实体用vbddef. 比如 vdef 就是都用vdef):");
            DialogForm.addControl(panel_info, label, 0, 6, 1);
            textField_defnumPerfix = new JBTextField();
            DialogForm.addInput(panel_info, textField_defnumPerfix, 1, 6, 0);

            label = new JBLabel("文件输出路径:");
            DialogForm.addControl(panel_info, label, 0, 7, 1);
            textField_path = new JBTextField();
            DialogForm.addInput(panel_info, textField_path, 1, 7, 0);
        }

        //设置点默认值
        initDefualtValues();
    }

    public void initDefualtValues() {
        textField_module.setText(module);
        textField_langCode.setText(module);
        textField_defnum.setText("50");
        textField_defnumPerfix.setText("vdef,vbdef");
        textField_path.setText(path);
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return this.getClass().getName();
    }

    private void onCancel() {
        dispose();
    }

    @Override
    public void doCancelAction() {
        super.doCancelAction();
    }

    public JComponent getContentPane() {
        return createCenterPanel();
    }
}
