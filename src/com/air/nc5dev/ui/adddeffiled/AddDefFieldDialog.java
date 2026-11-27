package com.air.nc5dev.ui.adddeffiled;

import com.air.nc5dev.ui.DialogForm;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.vo.meta.PropertyDTO;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanel;
import com.intellij.ui.components.JBTextField;
import lombok.Data;
import org.jetbrains.annotations.Nullable;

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
public class AddDefFieldDialog extends DialogWrapper {
    PropertyDataTypeEnum type;
    AddDefField2BmfDialog addDefField2BmfDialog;
    int height = 100;
    int width = 400;
    JBPanel contentPane;
    JBTextField textFieldFieldCodePrefix;
    JBTextField textFieldFieldNamePrefix;
    JBIntSpinner textFieldNum;
    JBIntSpinner textFieldCount;
    PropertyDTO propertyDTO;

    public AddDefFieldDialog(Project project, AddDefField2BmfDialog addDefField2BmfDialog, PropertyDataTypeEnum type) {
        super(project);
        this.addDefField2BmfDialog = addDefField2BmfDialog;
        this.type = type;
        this.propertyDTO = addDefField2BmfDialog.getSelect();
        if (this.propertyDTO == null) {
            ClassComboxDTO entity = (ClassComboxDTO) addDefField2BmfDialog.getComboBoxClass().getSelectedItem();
            this.propertyDTO = new PropertyDTO().setClassID(entity.getId());
        }
        createCenterPanel();
        init();
        setTitle("新增字段");
    }

    private void createCenterPanel0() throws Exception {
        contentPane = new JBPanel();
        JBPanel panel_main = contentPane;
        // 按行组织字段编码、显示名和类型，字段编辑弹框可按内容调整大小。
        // Align the field code, label, and type in a form that can size to its contents.
        DialogForm.install(panel_main);
        {

            JBLabel label = new JBLabel("字段编码前缀:");
            DialogForm.addControl(panel_main, label, 0, 0, 1);
            textFieldFieldCodePrefix = new JBTextField();
            DialogForm.addInput(panel_main, textFieldFieldCodePrefix, 1, 0, 0);

            label = new JBLabel("字段名称前缀:");
            DialogForm.addControl(panel_main, label, 0, 1, 1);
            textFieldFieldNamePrefix = new JBTextField();
            DialogForm.addInput(panel_main, textFieldFieldNamePrefix, 1, 1, 0);

            label = new JBLabel("开始数字:");
            DialogForm.addControl(panel_main, label, 0, 2, 1);
            textFieldNum = new JBIntSpinner(1, 1, Integer.MAX_VALUE);
            DialogForm.addInput(panel_main, textFieldNum, 1, 2, 0);

            label = new JBLabel("增加字段数量:");
            DialogForm.addControl(panel_main, label, 0, 3, 1);
            textFieldCount = new JBIntSpinner(1, 1, Integer.MAX_VALUE);
            DialogForm.addInput(panel_main, textFieldCount, 1, 3, 0);

            initListeners();
        }

        //设置点默认值
        initDefualtValues();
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
            int i = 1;


            boolean free = type.is(PropertyDataTypeEnum.BS000010000100001059);
            boolean usingSameType = type.is(PropertyDataTypeEnum.ofType(propertyDTO.getDataType()));
            textFieldFieldCodePrefix.setText(usingSameType && propertyDTO.getFieldName() != null
                    ? removeNumEnd(propertyDTO.getFieldName()) : free ? "vfree" : "vdef");
            textFieldFieldNamePrefix.setText(usingSameType && propertyDTO.getDisplayName() != null
                    ? removeNumEnd(propertyDTO.getDisplayName()) : free ? "自由项" : "自定义项");

            for (PropertyDTO p : addDefField2BmfDialog.getResult()) {
                if (type.is(PropertyDataTypeEnum.ofTypeDefualt(p.getDataType()))) {
                    ++i;
                }
            }

            textFieldNum.setNumber(i);
            textFieldCount.setNumber(1);
        } catch (Throwable e) {
            e.printStackTrace();
            LogUtil.error(e.getMessage(), e);
        }
    }

    private String removeNumEnd(String n) {
        char[] cs = n.toCharArray();
        for (int i = cs.length - 1; i > -1; i--) {
            try {
                Integer.parseInt(cs[i] + "");
            } catch (NumberFormatException e) {
                break;
            }
            cs[i] = ' ';
        }

        return new String(cs).trim();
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

    }

}
