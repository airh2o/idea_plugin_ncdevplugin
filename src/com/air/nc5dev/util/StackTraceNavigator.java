package com.air.nc5dev.util;

import com.air.nc5dev.util.idea.ProjectUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.util.OpenSourceUtil;

import java.io.File;
import java.util.Collection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 日志异常堆栈一键跳源码。
 *
 * <p>支持两种堆栈格式：
 * <pre>
 *   at com.air.nc5dev.service.impl.FooServiceImpl.bar(FooServiceImpl.java:123)
 *   at com.air.nc5dev.service.impl.FooServiceImpl.bar(Unknown Source)
 * </pre>
 * 解析出全限定类名和行号后，优先用 PSI 索引定位类，其次按相对路径在工程里找 .java，
 * 最后在 NCHOME 源码目录里找。找不到时返回 false，由调用方给出提示。</p>
 */
public final class StackTraceNavigator {
    private StackTraceNavigator() {
    }

    /**
     * 超链接描述前缀，避免和普通 URL 混淆。
     */
    public static final String LINK_PREFIX = "ncstack:";

    /**
     * 匹配 Java 堆栈帧：at 包名.类名.方法(文件名.java:行号)
     * 兼容前面的 "at "、后面的 "~[..]" 等框架附加信息。
     */
    private static final Pattern FRAME = Pattern.compile(
            "(?:at\\s+)?([\\w$]+\\.[\\w$]+(?:\\.[\\w$]+)*)\\.([\\w$<>]+)\\s*\\(([\\w$.]+?)(?:\\.java)?[:：](\\d+)\\)");

    /**
     * 只带类名不带行号的帧（Unknown Source / Native Method）。
     */
    private static final Pattern FRAME_NO_LINE = Pattern.compile(
            "(?:at\\s+)?([\\w$]+\\.[\\w$]+(?:\\.[\\w$]+)*)\\.([\\w$<>]+)\\s*\\((?:Unknown Source|Native Method)\\)");

    /**
     * 解析结果。
     */
    public static final class Frame {
        public final String className;
        public final String method;
        public final String sourceFile;
        public final int line;

        Frame(String className, String method, String sourceFile, int line) {
            this.className = className;
            this.method = method;
            this.sourceFile = sourceFile;
            this.line = line;
        }

        public String display() {
            return className + "." + method + "(" + sourceFile + ":" + line + ")";
        }
    }

    /**
     * 从任意一行日志里解析出堆栈帧；不是堆栈行返回 null。
     */
    public static Frame parse(String line) {
        if (line == null) return null;
        String text = line.trim();
        Matcher m = FRAME.matcher(text);
        if (m.find()) {
            String fqcn = m.group(1);
            String file = m.group(3);
            int ln;
            try {
                ln = Integer.parseInt(m.group(4));
            } catch (Throwable e) {
                ln = 1;
            }
            return new Frame(fqcn, m.group(2), file.endsWith(".java") ? file : file + ".java", ln);
        }
        Matcher n = FRAME_NO_LINE.matcher(text);
        if (n.find()) {
            String fqcn = n.group(1);
            String simple = fqcn.substring(fqcn.lastIndexOf('.') + 1);
            return new Frame(fqcn, n.group(2), simple + ".java", 1);
        }
        return null;
    }

    /**
     * 生成一个可点击的超链接描述，供 JTextPane 使用。
     */
    public static String linkOf(Frame frame) {
        return LINK_PREFIX + frame.className + "|" + frame.sourceFile + "|" + frame.line;
    }

    /**
     * 解析超链接描述，失败返回 null。
     */
    public static Frame parseLink(String desc) {
        if (desc == null || !desc.startsWith(LINK_PREFIX)) return null;
        String body = desc.substring(LINK_PREFIX.length());
        String[] parts = body.split("\\|", -1);
        if (parts.length < 2) return null;
        int line = 1;
        if (parts.length >= 3) {
            try {
                line = Integer.parseInt(parts[2]);
            } catch (Throwable ignored) {
            }
        }
        return new Frame(parts[0], "", parts[1], line);
    }

    /**
     * 从堆栈行直接跳转，成功返回 true。
     */
    public static boolean navigateLine(Project project, String logLine) {
        return navigate(project, parse(logLine));
    }

    /**
     * 跳转到堆栈帧对应源码行，成功返回 true。
     */
    public static boolean navigate(Project project, Frame frame) {
        if (project == null || frame == null || frame.className == null) return false;
        VirtualFile target = findSource(project, frame);
        if (target == null) return false;
        // LogicalPosition 是 0 基，堆栈行号是 1 基。
        final int row = Math.max(0, frame.line - 1);
        ApplicationManager.getApplication().invokeLater(() ->
                OpenSourceUtil.navigate(true, new com.intellij.openapi.fileEditor.OpenFileDescriptor(
                        project, target, row, 0)));
        return true;
    }

    /**
     * 查找源码：PSI 索引 → 工程内同名文件 → NCHOME 目录。
     */
    private static VirtualFile findSource(Project project, Frame frame) {
        try {
            Collection<PsiClass> classes = ProjectUtil.findClassByFullName(frame.className, project, null);
            if (classes != null) {
                for (PsiClass pc : classes) {
                    if (pc == null || pc.getContainingFile() == null) continue;
                    VirtualFile vf = pc.getContainingFile().getVirtualFile();
                    if (vf != null) return vf;
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            Collection<VirtualFile> byName = FilenameIndex.getVirtualFilesByName(
                    frame.sourceFile, GlobalSearchScope.allScope(project));
            if (byName != null && !byName.isEmpty()) {
                String pkgPath = frame.className.substring(0,
                        Math.max(0, frame.className.lastIndexOf('.'))).replace('.', '/');
                // 优先包名路径匹配的那个文件。
                for (VirtualFile vf : byName) {
                    if (vf.getPath().replace('\\', '/').endsWith(pkgPath + "/" + frame.sourceFile)) return vf;
                }
                return byName.iterator().next();
            }
        } catch (Throwable ignored) {
        }

        try {
            String home = ProjectNCConfigUtil.getNCHomePath(project);
            if (home != null && !home.trim().isEmpty()) {
                String pkgPath = frame.className.substring(0,
                        Math.max(0, frame.className.lastIndexOf('.'))).replace('.', File.separatorChar);
                File candidate = new File(home, "src" + File.separator + pkgPath + File.separator + frame.sourceFile);
                if (candidate.isFile()) {
                    VirtualFile vf = com.intellij.openapi.vfs.LocalFileSystem.getInstance()
                            .findFileByIoFile(candidate);
                    if (vf != null) return vf;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
