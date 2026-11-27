package com.air.nc5dev.ui;

import com.air.nc5dev.ui.actionurlsearch.NCCActionURLSearchView;
import com.air.nc5dev.util.idea.LogUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import lombok.Data;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.Action;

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
public class SearchNCRequestMappingDialog extends DialogWrapper {
    int height = 400;
    int width = 580;
    NCCActionURLSearchView contentPane;
    Project project;

    public SearchNCRequestMappingDialog(Project project) {
        super(project);
        this.project = project;
        createCenterPanel();
        init();
        setTitle("NC URL / Action 搜索");
        setCancelButtonText("关闭");
    }

    @Override
    protected Action[] createActions() {
        // 查询在窗口内完成，底部提供明确的关闭入口。
        // Keep searching inside the dialog and give the footer a single Close action.
        return new Action[]{getCancelAction()};
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return contentPane == null ? null : contentPane.getNCCActionURLSearchView().getTextField_key();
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
        contentPane = new NCCActionURLSearchView(getProject());
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return this.getClass().getName();
    }

    public JComponent getContentPane() {
        return createCenterPanel();
    }
}
