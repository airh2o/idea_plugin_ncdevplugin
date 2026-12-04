package com.air.nc5dev.acion.base;

import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.idea.ProjectUtil;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import javax.swing.JFileChooser;
import java.io.File;
import java.util.Locale;

/**
 * 这是IDEA action顶级抽象类，请所有的action继承他        <br>
 * <br>
 * <br>
 * <br>
 *
 * @author air Email: 209308343@qq.com
 * @date 2020/3/18 0018 8:53
 * @Param
 * @return
 */
public abstract class AbstractIdeaAction extends AnAction {
    public AbstractIdeaAction() {
        super();
    }

    public AbstractIdeaAction(@Nullable String text, @Nullable String description, @Nullable Icon icon) {
        super(text, description, icon);
    }

    private static boolean isWindowsSystem = isIsWindowsSystem();

    @Override
    public void actionPerformed(AnActionEvent e) {
        //设置默认项目
        ProjectUtil.setProject(e.getProject());

        try {
            // 自动重新加载一次 插件配置文件
            ProjectNCConfigUtil.initConfigFile(e.getProject());

            if (showConform()) {
                int re = Messages.showYesNoDialog(getConformTxt(e)
                        , "询问", Messages.getQuestionIcon());
                if (re != Messages.OK) {
                    return;
                }
            }

            doHandler(e);
        } catch (Exception e1) {
            LogUtil.error("emmmmm 出现异常,淡定不要惊慌,如果影响使用请QQ209308343通知我: ", e1);
        }
    }

    public String getConformTxt(AnActionEvent e) {
        return "是否确认执行该操作?";
    }

    public boolean showConform() {
        return false;
    }

    /**
     * 当前是否是windows系统         <br>
     * <br>
     * <br>
     * <br>
     *
     * @return boolean
     * @author air Email: 209308343@qq.com
     * @date 2020/3/18 0018 8:55
     * @Param []
     */
    protected boolean isWindows() {
        return isWindowsSystem;
    }

    /**
     * 当前是否是windows系统         <br>
     * <br>
     * <br>
     * <br>
     *
     * @return boolean
     * @author air Email: 209308343@qq.com
     * @date 2020/3/18 0018 8:55
     * @Param []
     */
    protected static boolean isIsWindowsSystem() {
        return StringUtil.get(System.getProperty("os.name")).toLowerCase().contains("windows");
    }

    /**
     * 项目树右键选中的文件夹（选中文件时取它所在的文件夹）；没有选中节点时返回 null。 <br>
     * The folder selected in the Project tree, or the parent folder of the selected file; null when invoked elsewhere.
     */
    @Nullable
    protected File getInvokedDirectory(AnActionEvent e) {
        VirtualFile selected = e.getData(CommonDataKeys.VIRTUAL_FILE);
        if (selected == null) {
            VirtualFile[] array = e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
            if (array != null && array.length > 0) {
                selected = array[0];
            }
        }
        if (selected == null || !selected.isValid() || !selected.isInLocalFileSystem()) {
            return null;
        }
        if (!selected.isDirectory()) {
            selected = selected.getParent();
        }
        return selected == null ? null : new File(selected.getPath());
    }

    /**
     * 项目树右键点中的 .bmf 文件；从主菜单/工具栏触发、或右键点的不是 bmf 文件时返回 null。 <br>
     * The .bmf file this action was invoked on in the Project tree, or null for other entry points.
     */
    @Nullable
    protected File getInvokedBmfFile(AnActionEvent e) {
        VirtualFile selected = e.getData(CommonDataKeys.VIRTUAL_FILE);
        if (isBmfFile(selected)) {
            return new File(selected.getPath());
        }
        VirtualFile[] array = e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        if (array != null) {
            for (VirtualFile file : array) {
                if (isBmfFile(file)) {
                    return new File(file.getPath());
                }
            }
        }
        return null;
    }

    private static boolean isBmfFile(@Nullable VirtualFile file) {
        return file != null && file.isValid() && !file.isDirectory() && file.isInLocalFileSystem()
                && file.getName().toLowerCase(Locale.ROOT).endsWith(".bmf");
    }

    /**
     * 右键是对 bmf 文件点击时，让文件选择框默认定位到该目录并选中这个文件；否则保持原状。 <br>
     * Preselect the right-clicked bmf file in the chooser; no-op when the action was not invoked on one.
     */
    protected void preselectInvokedBmf(JFileChooser chooser, AnActionEvent e) {
        File bmf = getInvokedBmfFile(e);
        if (bmf == null || !bmf.isFile()) {
            return;
        }
        File parent = bmf.getParentFile();
        if (parent != null) {
            chooser.setCurrentDirectory(parent);
        }
        if (chooser.isMultiSelectionEnabled()) {
            chooser.setSelectedFiles(new File[]{bmf});
        } else {
            chooser.setSelectedFile(bmf);
        }
    }

    /**
     * 事件处理方法      <br>
     * <br>
     * <br>
     * <br>
     *
     * @return void
     * @author air Email: 209308343@qq.com
     * @date 2020/3/18 0018 8:55
     * @Param [e]
     */
    protected abstract void doHandler(AnActionEvent e) throws Exception;

//    public ActionUpdateThread getActionUpdateThread() {
//        return ActionUpdateThread.OLD_EDT;
//    }
}
