package com.air.nc5dev.listeners;

import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.intellij.ide.projectView.PresentationData;
import com.intellij.ide.projectView.ProjectView;
import com.intellij.ide.projectView.ProjectViewNode;
import com.intellij.ide.projectView.TreeStructureProvider;
import com.intellij.ide.projectView.ViewSettings;
import com.intellij.ide.projectView.impl.nodes.ProjectViewProjectNode;
import com.intellij.ide.projectView.impl.nodes.PsiDirectoryNode;
import com.intellij.ide.projectView.impl.nodes.PsiFileNode;
import com.intellij.ide.util.treeView.AbstractTreeNode;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.ui.tree.TreeVisitor;
import com.intellij.util.ui.tree.TreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.concurrency.Promise;

import javax.swing.JTree;
import javax.swing.tree.TreePath;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 将外部 NC HOME 作为 Project 树的浏览节点。 Attach NC HOME to Project view as a browsable directory.
 */
public final class NcHomeProjectTreeProvider implements TreeStructureProvider, DumbAware {
    private volatile String warmingPath;

    @Override
    public @NotNull
    Collection<AbstractTreeNode<?>> modify(@NotNull AbstractTreeNode<?> parent,
                                           @NotNull Collection<AbstractTreeNode<?>> children,
                                           @NotNull ViewSettings settings) {
        if (!(parent instanceof ProjectViewProjectNode)) return children;
        Project project = parent.getProject();
        if (project == null || project.isDisposed()) return children;
        String home = ProjectNCConfigUtil.getNCHomePath(project);
        if (home == null || home.isBlank()) return children;
        String path = home.replace('\\', '/');
        VirtualFile directory = LocalFileSystem.getInstance().findFileByPath(path);
        if (directory == null) {
            if (!path.equals(warmingPath)) {
                warmingPath = path;
                ApplicationManager.getApplication().executeOnPooledThread(() -> {
                    if (project.isDisposed()) return;
                    if (LocalFileSystem.getInstance().refreshAndFindFileByPath(path) != null) refresh(project);
                });
            }
            return children;
        }
        if (!directory.isDirectory() || children.stream().anyMatch(node -> node.canRepresent(directory)))
            return children;
        PsiDirectory psi = PsiManager.getInstance(project).findDirectory(directory);
        if (psi == null) return children;
        List<AbstractTreeNode<?>> result = new ArrayList<>(children);
        result.add(new HomeDirectoryNode(project, psi, settings, true));
        return result;
    }

    public static void refresh(Project project) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) ProjectView.getInstance(project).refresh();
        });
    }

    public static Promise<TreePath> revealPath(JTree tree, VirtualFile target) {
        return TreeUtil.promiseMakeVisible(tree, path -> {
            Object item = TreeUtil.getUserObject(path.getLastPathComponent());
            // IDEA 的工程根节点用项目索引判断归属。外部 HOME 挂载在该节点下，需要直接走可见树。
            // The indexed project root excludes external HOME files, so follow the attached tree branches directly.
            if (path.getPathCount() == 1 || item instanceof ProjectViewProjectNode) return TreeVisitor.Action.CONTINUE;
            if (!(item instanceof ProjectViewNode)) return TreeVisitor.Action.SKIP_CHILDREN;
            ProjectViewNode<?> node = (ProjectViewNode<?>) item;
            VirtualFile file = node.getVirtualFile();
            if (target.equals(file) || node.canRepresent(target)) return TreeVisitor.Action.INTERRUPT;
            if ((file != null && VfsUtilCore.isAncestor(file, target, true)) || node.contains(target)) {
                return TreeVisitor.Action.CONTINUE;
            }
            return TreeVisitor.Action.SKIP_CHILDREN;
        });
    }

    static final class HomeDirectoryNode extends PsiDirectoryNode {
        private final boolean home;

        HomeDirectoryNode(Project project, PsiDirectory directory, ViewSettings settings, boolean home) {
            super(project, directory, settings);
            this.home = home;
        }

        @Override
        protected void updateImpl(@NotNull PresentationData data) {
            super.updateImpl(data);
            PsiDirectory directory = getValue();
            if (home && directory != null) {
                data.clearText();
                data.setPresentableText("NC HOME · " + directory.getName());
                data.setLocationString(directory.getVirtualFile().getPath());
            }
        }

        @Override
        public Collection<AbstractTreeNode<?>> getChildrenImpl() {
            PsiDirectory directory = getValue();
            if (directory == null || !directory.isValid()) return List.of();
            // 每次只枚举展开的目录，外部 HOME 不需要预先遍历。 List each directory on demand rather than traversing the whole HOME.
            PsiManager manager = PsiManager.getInstance(getProject());
            List<AbstractTreeNode<?>> children = new ArrayList<>();
            for (VirtualFile child : directory.getVirtualFile().getChildren()) {
                if (child.isDirectory()) {
                    PsiDirectory subdirectory = manager.findDirectory(child);
                    if (subdirectory != null)
                        children.add(new HomeDirectoryNode(getProject(), subdirectory, getSettings(), false));
                } else {
                    PsiFile file = manager.findFile(child);
                    if (file != null) children.add(new PsiFileNode(getProject(), file, getSettings()));
                }
            }
            return children;
        }

        @Override
        public boolean contains(@NotNull VirtualFile file) {
            PsiDirectory directory = getValue();
            return directory != null && VfsUtilCore.isAncestor(directory.getVirtualFile(), file, false);
        }
    }
}
