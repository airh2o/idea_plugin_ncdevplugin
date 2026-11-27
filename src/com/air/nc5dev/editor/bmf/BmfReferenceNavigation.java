package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.meta.BmfReferenceLookup;
import com.intellij.ide.actions.ShowFilePathAction;
import com.intellij.ide.projectView.ProjectView;
import com.intellij.ide.projectView.impl.ProjectViewPane;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import org.dom4j.Element;

import java.awt.datatransfer.StringSelection;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;

/** 画板和字段列表共用引用跳转逻辑。 Share reference navigation between the canvas and field table. */
final class BmfReferenceNavigation {
    private BmfReferenceNavigation() {}

    static boolean jump(Project project, String id, Element reference, List<BmfReferenceLookup.Match> sources,
                        Consumer<String> status) {
        Path path = sourceFile(sources, "NC HOME");
        if (path == null && reference != null) path = declaredHomeFile(project, reference);
        if (path == null) path = sourceFile(sources, "工程");
        if (path != null) {
            reveal(project, path);
            status.accept("定位引用文件 · " + path.getFileName());
            return true;
        }
        if (sources.stream().anyMatch(source -> "数据库".equals(source.source))) {
            CopyPasteManager.getInstance().setContents(new StringSelection(selectSql(id)));
            status.accept("已复制元数据 SELECT 到系统剪贴板");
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

    private static void reveal(Project project, Path path) {
        String name = path.toAbsolutePath().toString().replace('\\', '/');
        VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByPath(name);
        if (file == null) {
            ShowFilePathAction.openFile(path.toFile());
            return;
        }
        ProjectView view = ProjectView.getInstance(project);
        Runnable reveal = () -> view.selectCB(file, file, true)
                .doWhenRejected(() -> ShowFilePathAction.openFile(path.toFile()));
        if (ProjectViewPane.ID.equals(view.getCurrentViewId())) reveal.run();
        else view.changeViewCB(ProjectViewPane.ID, null).doWhenDone(reveal)
                .doWhenRejected(() -> ShowFilePathAction.openFile(path.toFile()));
    }
}
