package com.air.nc5dev.ui.compoment;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBScrollPane;
import lombok.Data;
import org.jetbrains.annotations.Nullable;

import javax.swing.Action;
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
public class SimpleDialog extends DialogWrapper {
    Project project;
    JComponent component;
    JBScrollPane jbScrollPane;

    public SimpleDialog(Project project, String title, JComponent component) {
        super(project);
        this.project = project;
        this.component = component;
        this.jbScrollPane = new JBScrollPane(component);
        createCenterPanel();
        init();
        setTitle(title);
        setCancelButtonText("关闭");
    }

    @Override
    protected Action[] createActions() {
        // 数据源和进程列表只负责浏览，关闭按钮不会让用户误以为会提交设置。
        // Read-only source and process lists use a Close action so the footer does not imply a save.
        return new Action[]{getCancelAction()};
    }

    public JComponent getContentPane() {
        return createCenterPanel();
    }

    @Override
    protected JComponent createCenterPanel() {
        return jbScrollPane;
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return this.getClass().getName();
    }

}
