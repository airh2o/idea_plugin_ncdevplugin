package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.listeners.NcHomeProjectTreeProvider;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.idea.ProjectUtil;
import com.air.nc5dev.util.meta.BmfReferenceLookup;
import com.intellij.ide.projectView.ProjectView;
import com.intellij.ide.projectView.impl.AbstractProjectViewPane;
import com.intellij.ide.projectView.impl.ProjectViewPane;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowId;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.util.ui.tree.TreeUtil;
import org.dom4j.Element;

import javax.swing.JTree;
import java.awt.datatransfer.StringSelection;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;

/**
 * 画板和字段列表共用引用跳转逻辑。 Share reference navigation between the canvas and field table.
 */
final class BmfReferenceNavigation {
    private BmfReferenceNavigation() {
    }

    static boolean jump(Project project, String id, Element reference, List<BmfReferenceLookup.Match> sources,
                        BooleanSupplier current, Consumer<String> status) {
        Path path = sourceFile(sources, "NC HOME");
        if (path == null && reference != null) path = declaredHomeFile(project, reference);
        if (path == null) path = sourceFile(sources, "工程");
        if (path != null) {
            status.accept("正在定位引用文件 · " + path.getFileName());
            reveal(project, path, current, status);
            return true;
        }
        if (sources.stream().anyMatch(source -> "数据库".equals(source.source))) {
            CopyPasteManager.getInstance().setContents(new StringSelection(selectSql(id)));
            String message = "已复制元数据 SELECT 到系统剪贴板";
            status.accept(message);
            ProjectUtil.infoNotification(message, project);
            return true;
        }
        return false;
    }

    static String selectSql(String id) {
        return "select * from md_class where id = '" + id.replace("'", "''") + "';";
    }

    private static Path declaredHomeFile(Project project, Element reference) {
        String home = ProjectNCConfigUtil.getNCHomePath(project);
        String module = attr(reference, "moduleName").trim();
        String relative = attr(reference, "mdFilePath").replace('\\', '/').replaceFirst("^/+", "");
        if (home == null || home.isBlank() || module.isBlank() || relative.isBlank()) return null;
        try {
            Path modules = Path.of(home, "modules").toAbsolutePath().normalize();
            Path root = modules.resolve(module).resolve("METADATA").normalize();
            Path file = root.resolve(relative).normalize();
            if (root.startsWith(modules) && file.startsWith(root) && Files.isRegularFile(file)) return file;
        } catch (InvalidPathException ignored) {
            // 旧模型路径不可用时仍可按查到的来源定位。 Continue using resolved sources when a legacy path is invalid.
        }
        return null;
    }

    private static Path sourceFile(List<BmfReferenceLookup.Match> sources, String sourceKind) {
        for (BmfReferenceLookup.Match source : sources) {
            if (!sourceKind.equals(source.source) || source.location == null || source.location.isBlank()) continue;
            try {
                Path file = Path.of(source.location);
                if (Files.isRegularFile(file)) return file;
            } catch (InvalidPathException ignored) {
                // 忽略无法打开的路径。 Ignore a path that cannot be opened.
            }
        }
        return null;
    }

    private static void reveal(Project project, Path path, BooleanSupplier current, Consumer<String> status) {
        String name = path.toAbsolutePath().toString().replace('\\', '/');
        VirtualFile file = LocalFileSystem.getInstance().findFileByPath(name);
        if (file == null) file = LocalFileSystem.getInstance().refreshAndFindFileByPath(name);
        ToolWindow window = ToolWindowManager.getInstance(project).getToolWindow(ToolWindowId.PROJECT_VIEW);
        Runnable unavailable = () -> status.accept("无法在 Project 面板定位 · " + path);
        if (file == null || window == null || !window.isAvailable()) {
            unavailable.run();
            return;
        }
        VirtualFile target = file;
        ProjectView view = ProjectView.getInstance(project);
        Runnable select = () -> {
            if (project.isDisposed() || !current.getAsBoolean()) return;
            AbstractProjectViewPane pane = view.getProjectViewPaneById(ProjectViewPane.ID);
            JTree tree = pane == null ? null : pane.getTree();
            if (tree == null) {
                unavailable.run();
                return;
            }
            // 等待异步树展开到真实节点，再选中并滚动到该节点。
            // Wait for the asynchronous tree to expose the actual node, then select and scroll to it.
            NcHomeProjectTreeProvider.revealPath(tree, target).onSuccess(found -> {
                if (project.isDisposed() || !current.getAsBoolean()) return;
                if (found == null) unavailable.run();
                else TreeUtil.selectPath(tree, found, true)
                        .doWhenDone(() -> status.accept("已在 Project 面板定位 · " + path.getFileName()))
                        .doWhenRejected(unavailable);
            }).onError(error -> unavailable.run());
        };
        window.activate(() -> {
            if (project.isDisposed() || !current.getAsBoolean()) return;
            if (ProjectViewPane.ID.equals(view.getCurrentViewId())) select.run();
            else view.changeViewCB(ProjectViewPane.ID, null).doWhenDone(select).doWhenRejected(unavailable);
        });
    }
}
