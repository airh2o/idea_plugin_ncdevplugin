package com.air.nc5dev.acion;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.rename.NcHomeClassRenameOptionsDialog;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.intellij.openapi.actionSystem.AnActionEvent;

import java.io.File;

/**
 * 根据工程里的src java源码， 重命名掉 home中的class文件 <br>
 * <br>
 * <br>
 *
 * @author 唐粟 Email:209308343@qq.com
 * @date 2023/11/10 0010 16:17
 * @project
 * @Version
 */
public class UnRenameHomeClassIfInProjectSrcAction extends AbstractIdeaAction {
    @Override
    public String getConformTxt(AnActionEvent e) {
        File ncHome = ProjectNCConfigUtil.getNCHome(e.getProject());
        return "你确定回滚对NCHOME目录进行 重命名工程源码在NCHOME中的class、java文件 操作? " + ncHome;
    }

    @Override
    protected void doHandler(AnActionEvent e) {
        // 共用同一套范围选项、限额、文件检查和部署暂停逻辑。
        NcHomeClassRenameOptionsDialog dialog = new NcHomeClassRenameOptionsDialog(e.getProject(), true);
        if (!dialog.showAndGet()) {
            return;
        }
        RenameHomeClassIfInProjectSrcAction.runRename(e.getProject(), true, dialog.selectedDirs(),
                dialog.includeClient(), dialog.includePublic(), dialog.includePrivate());
    }

    @Override
    public boolean showConform() {
        return false;
    }
}
