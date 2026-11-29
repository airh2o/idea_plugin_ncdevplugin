package com.air.nc5dev.acion;

import com.air.nc5dev.acion.base.AbstractIdeaAction;
import com.air.nc5dev.ui.rename.NcHomeClassRenameOptionsDialog;
import com.air.nc5dev.util.IdeaProjectGenerateUtil;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.NcHomeClassRenames;
import com.air.nc5dev.util.NcHomeClientDeployment;
import com.air.nc5dev.util.idea.LogUtil;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ContentEntry;
import com.intellij.openapi.roots.SourceFolder;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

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
public class RenameHomeClassIfInProjectSrcAction extends AbstractIdeaAction {
    @Override
    public String getConformTxt(AnActionEvent e) {
        File ncHome = ProjectNCConfigUtil.getNCHome(e.getProject());
        return "你确定对NCHOME目录进行 重命名工程源码在NCHOME中的class、java文件 操作? " + ncHome;
    }

    @Override
    protected void doHandler(AnActionEvent e) {
        NcHomeClassRenameOptionsDialog dialog = new NcHomeClassRenameOptionsDialog(e.getProject(), false);
        if (!dialog.showAndGet()) {
            return;
        }
        runRename(e.getProject(), false, dialog.selectedDirs(), dialog.includeClient(),
                dialog.includePublic(), dialog.includePrivate());
    }

    static void runRename(Project project, boolean restore) {
        runRename(project, restore, null, true, true, true);
    }

    static void runRename(Project project, boolean restore, List<Path> selectedDirs,
                          boolean includeClient, boolean includePublic, boolean includePrivate) {
        File home = ProjectNCConfigUtil.getNCHome(project);
        String operation = restore ? "回滚 HOME 文件重命名" : "重命名 HOME 文件";
        ProgressManager.getInstance().run(new Task.Backgroundable(project, operation, true) {
            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                if (home == null || !home.isDirectory()) {
                    LogUtil.error("找不到有效的 NC HOME：" + home);
                    return;
                }
                indicator.setText("暂停客户端部署并等待当前复制完成");
                try (NcHomeClientDeployment.Lease ignored = NcHomeClientDeployment.pause(home,
                        indicator::checkCanceled)) {
                    Map<Path, String> roots = restore ? Map.of() : ReadAction.compute(() -> sourceRoots(project));
                    indicator.setText("扫描并检查待处理文件（最多 100,000 个）");
                    List<Path> plan = NcHomeClassRenames.plan(home.getCanonicalFile().toPath(), roots,
                            restore, indicator::checkCanceled, selectedDirs,
                            includeClient, includePublic, includePrivate);
                    indicator.setText(operation + " · " + plan.size() + " 项");
                    int changed = NcHomeClassRenames.apply(plan, restore, indicator::checkCanceled,
                            file -> indicator.setText2(file.toString()), error -> LogUtil.error(error.getMessage(),
                                    error));
                    LogUtil.info(operation + "完成 · 成功 " + changed + " 项 · 失败 " + (plan.size() - changed) + " 项");
                } catch (IOException e) {
                    LogUtil.error(operation + "停止：" + e.getMessage(), e);
                }
            }
        });
    }

    private static Map<Path, String> sourceRoots(Project project) {
        Map<Path, String> roots = new LinkedHashMap<>();
        for (Module module : IdeaProjectGenerateUtil.getProjectModules(project)) {
            for (ContentEntry entry : ModuleRootManager.getInstance(module).getContentEntries()) {
                for (SourceFolder folder : entry.getSourceFolders()) {
                    VirtualFile file = folder.getFile();
                    if (file != null && file.isInLocalFileSystem()) {
                        roots.put(file.toNioPath(), folder.getPackagePrefix());
                    }
                }
            }
        }
        return roots;
    }

    public static List<File> getAll(File src, String s) {
        File[] fs = src.listFiles();
        ArrayList<File> ff = new ArrayList<>();
        if (fs == null) {
            return ff;
        }

        for (File f : fs) {
            if (f.isFile() && f.getName().toLowerCase().endsWith(s)) {
                ff.add(f);
                continue;
            }

            if (f.isDirectory()) {
                ff.addAll(getAll(f, s));
            }
        }
        return ff;
    }

    @Override
    public boolean showConform() {
        return false;
    }

}
