package com.air.nc5dev.acion.meta;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.MakeBmfDialog;
import com.air.nc5dev.util.IdeaProjectGenerateUtil;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.LangDataKeys;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

import java.io.File;

/**
 * NC主子表单据
 */
public abstract class AbstractMakeBmfAction extends AbstractIdeaAction {

    @Override
    protected void doHandler(AnActionEvent e) {
        Project project = e.getProject();
        Module module = LangDataKeys.MODULE.getData(e.getDataContext());

        String moduleName = "";
        String template = getBmfTemplateName();
        File path = null;

        // 优先使用 Project 视图里右键选中的节点作为默认输出目录：
        // 选中的是文件夹就用它本身，选中的是文件就用它所在的父文件夹。
        // Use the node selected in the Project view as the default output dir: the folder itself,
        // or the parent folder when a file is selected.
        VirtualFile selected = e.getData(CommonDataKeys.VIRTUAL_FILE);
        if (selected != null && !selected.isDirectory()) {
            selected = selected.getParent();
        }
        if (selected != null && selected.isDirectory()) {
            path = new File(selected.getPath());
            moduleName = module != null ? module.getName() : project.getName();
        }

        // 没有选中节点（例如从主菜单/工具栏触发）时，回退到原来的 module/project METADATA 目录。
        // Fall back to the module/project METADATA dir when nothing is selected (e.g. main menu).
        if (path == null) {
            if (module != null) {
                moduleName = module.getName();
                path = new File(IdeaProjectGenerateUtil.getModuleBaseDir(module), "METADATA");
            } else {
                moduleName = project.getName();
                path = new File(project.getBasePath(), "METADATA");
            }
        }

        if (!path.isDirectory()) {
            path.mkdirs();
        }

        MakeBmfDialog dialog = new MakeBmfDialog(
                e.getProject()
                , getType()
                , moduleName
                , template
                , path.toString()
        );
        dialog.setModal(false);
        dialog.show();
    }

    public abstract String getBmfTemplateName();

    public abstract int getType();
}
