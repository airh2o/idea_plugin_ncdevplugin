package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import org.dom4j.Document;
import org.dom4j.Element;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 粘贴对象时的外部唯一性校验：读取工程 BMF、NC HOME BMF 与默认 NC 数据源元数据的编码 / 表名 / 类名。
 * 尽力而为：任一来源不可用时只记录到 unavailable，不影响粘贴主流程。
 * Best-effort uniqueness scan across project files, NC HOME metadata and the default NC data source.
 */
final class BmfPasteUniqueness {
    private BmfPasteUniqueness() {
    }

    /** 已占用的编码、表名、类名（统一小写）以及成功/失败的来源清单。 */
    static final class Keys {
        final Set<String> names = new HashSet<>();
        final Set<String> tables = new HashSet<>();
        final Set<String> classNames = new HashSet<>();
        final List<String> checked = new ArrayList<>();
        final List<String> unavailable = new ArrayList<>();

        String summary() {
            String text = checked.isEmpty() ? "外部来源均不可用" : "已核对 " + String.join("、", checked);
            if (!unavailable.isEmpty()) text += "（" + String.join("、", unavailable) + " 未核对）";
            return text;
        }
    }

    static Keys collect(Project project, VirtualFile current, ProgressIndicator indicator) {
        return collect(project, current, indicator, java.util.Collections.emptySet());
    }

    /** prefixes 为待粘贴对象的编码 / 类名原值，数据库只按这些前缀做 LIKE 查重，不做全库扫描。 */
    static Keys collect(Project project, VirtualFile current, ProgressIndicator indicator, Set<String> prefixes) {
        Keys keys = new Keys();
        // 三个来源独立 try：任一来源异常 / Error 都不连坐其它来源；取消(PCE)仍向上抛终止整个校验。
        try {
            scanProject(project, current, keys, indicator);
        } catch (ProcessCanceledException canceled) {
            throw canceled;
        } catch (Throwable error) {
            if (!keys.checked.contains("工程")) keys.unavailable.add("工程");
            LogUtil.tryInfo("粘贴对象 · 工程 BMF 扫描异常：" + error);
        }
        try {
            scanHome(project, keys, indicator);
        } catch (ProcessCanceledException canceled) {
            throw canceled;
        } catch (Throwable error) {
            if (!keys.checked.contains("NC HOME")) keys.unavailable.add("NC HOME");
            LogUtil.tryInfo("粘贴对象 · NC HOME 扫描异常：" + error);
        }
        try {
            scanDatabase(project, keys, indicator, prefixes);
        } catch (ProcessCanceledException canceled) {
            throw canceled;
        } catch (Throwable error) {
            if (!keys.checked.contains("数据库")) keys.unavailable.add("数据库");
            LogUtil.tryInfo("粘贴对象 · 数据库扫描异常：" + error);
        }
        return keys;
    }

    /** 当前工程内除本文件外的全部 .bmf 文件。 */
    private static void scanProject(Project project, VirtualFile current, Keys keys, ProgressIndicator indicator) {
        try {
            List<VirtualFile> files = ReadAction.compute(() -> {
                List<VirtualFile> found = new ArrayList<>();
                ProjectFileIndex.getInstance(project).iterateContent(file -> {
                    indicator.checkCanceled();
                    if (!file.isDirectory() && "bmf".equalsIgnoreCase(file.getExtension()) && !file.equals(current)) {
                        found.add(file);
                    }
                    return true;
                });
                return found;
            });
            for (VirtualFile file : files) {
                indicator.checkCanceled();
                collectFromXml(new String(file.contentsToByteArray(), StandardCharsets.UTF_8), keys);
            }
            keys.checked.add("工程");
        } catch (ProcessCanceledException canceled) {
            throw canceled;
        } catch (Throwable error) {
            keys.unavailable.add("工程");
            LogUtil.tryInfo("粘贴对象 · 工程 BMF 扫描失败：" + error.getMessage());
        }
    }

    /** NC HOME modules 下的全部 .bmf 文件。 */
    private static void scanHome(Project project, Keys keys, ProgressIndicator indicator) {
        try {
            String home = ProjectNCConfigUtil.getNCHomePath(project);
            if (home == null || home.isBlank()) {
                keys.unavailable.add("NC HOME");
                return;
            }
            Path modules = Path.of(home, "modules");
            if (!Files.isDirectory(modules)) {
                keys.unavailable.add("NC HOME");
                return;
            }
            try (Stream<Path> paths = Files.walk(modules)) {
                List<Path> metadata = paths.filter(path -> Files.isRegularFile(path)
                                && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bmf"))
                        .sorted().collect(Collectors.toList());
                for (Path path : metadata) {
                    indicator.checkCanceled();
                    collectFromXml(Files.readString(path, StandardCharsets.UTF_8), keys);
                }
            }
            keys.checked.add("NC HOME");
        } catch (ProcessCanceledException canceled) {
            throw canceled;
        } catch (Throwable error) {
            keys.unavailable.add("NC HOME");
            LogUtil.tryInfo("粘贴对象 · NC HOME 元数据扫描失败：" + error.getMessage());
        }
    }

    /** 默认 NC 数据源的 md_class：只按待粘贴对象的编码 / 类名前缀做 LIKE 查重。 */
    private static void scanDatabase(Project project, Keys keys, ProgressIndicator indicator,
                                     Set<String> prefixes) {
        try {
            // 调用方已去重去空，这里再做一次防御；没有前缀绝不退回全库扫描。
            Set<String> clean = new java.util.LinkedHashSet<>();
            if (prefixes != null) {
                for (String prefix : prefixes) {
                    if (prefix != null && !prefix.isBlank()) clean.add(prefix);
                }
            }
            if (clean.isEmpty()) {
                keys.unavailable.add("数据库");
                return;
            }
            NCDataSourceVO source = BmfDatabaseMetadata.defaultSource(project);
            if (source == null) {
                keys.unavailable.add("数据库");
                return;
            }
            // 标准 LIKE 前缀匹配：pattern = 原值 + '%'，不转义、不用 ESCAPE 子句，兼容所有主流数据库。
            // 值全部走 setString 参数化，绝不拼进 SQL。
            List<String> patterns = new ArrayList<>();
            for (String prefix : clean) patterns.add(prefix + "%");
            // name 与 fullclassname 两组各用全部前缀 like，两组之间 OR，避免短类名/带包名类名互相漏掉。
            // 前缀中的 '_' 在 LIKE 里是单字符通配符，只会放宽匹配（多抓几行进 external 集合），
            // 对「判断生成的新名是否已占用」无害（顶多多掷一次随机后缀），故为跨库兼容放弃转义。
            StringBuilder nameLikes = new StringBuilder();
            StringBuilder classLikes = new StringBuilder();
            for (int i = 0; i < patterns.size(); i++) {
                if (i > 0) {
                    nameLikes.append(" or ");
                    classLikes.append(" or ");
                }
                nameLikes.append("name like ?");
                classLikes.append("fullclassname like ?");
            }
            String sql = "select name, fullclassname from md_class where classtype in (201,203,206) and (("
                    + nameLikes + ") or (" + classLikes + "))";
            // 尽力而为校验：全局登录超时 10 秒，避免不可达地址长时间卡住粘贴流程。
            java.sql.DriverManager.setLoginTimeout(10);
            try (Connection connection = ConnectionUtil.getConn(source);
                 PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setQueryTimeout(30);
                int parameter = 1;
                for (String pattern : patterns) statement.setString(parameter++, pattern);
                for (String pattern : patterns) statement.setString(parameter++, pattern);
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        indicator.checkCanceled();
                        String name = rows.getString(1);
                        if (name != null && !name.isBlank()) keys.names.add(name.toLowerCase(Locale.ROOT));
                        String className = rows.getString(2);
                        if (className != null && !className.isBlank()) {
                            keys.classNames.add(className.toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
            // 独立的第二条查询：部分库版本 md_class 没有 aggfullclassname 列，
            // 失败只记录日志，不能让上面已收集的编码 / fullClassName 失效。
            // Separate query: some schemas lack aggfullclassname; never discard the results of the first query.
            // 同上：标准 LIKE ?，'_' 放宽匹配无害，不为跨库兼容引入 ESCAPE 子句。
            StringBuilder aggLikes = new StringBuilder();
            for (int i = 0; i < patterns.size(); i++) {
                if (i > 0) aggLikes.append(" or ");
                aggLikes.append("aggfullclassname like ?");
            }
            String aggSql = "select aggfullclassname from md_class where classtype in (201,203,206) and ("
                    + aggLikes + ")";
            try (Connection connection = ConnectionUtil.getConn(source);
                 PreparedStatement statement = connection.prepareStatement(aggSql)) {
                statement.setQueryTimeout(30);
                int parameter = 1;
                for (String pattern : patterns) statement.setString(parameter++, pattern);
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        String className = rows.getString(1);
                        if (className != null && !className.isBlank()) {
                            keys.classNames.add(className.toLowerCase(Locale.ROOT));
                        }
                    }
                }
            } catch (Throwable error) {
                LogUtil.tryInfo("粘贴对象 · 数据库 aggfullclassname 查询跳过：" + error.getMessage());
            }
            keys.checked.add("数据库");
        } catch (ProcessCanceledException canceled) {
            throw canceled;
        } catch (Throwable error) {
            keys.unavailable.add("数据库");
            LogUtil.tryInfo("粘贴对象 · 数据库元数据查询失败：" + error.getMessage());
        }
    }

    /** 解析一份 BMF XML，把 celllist 下所有节点的编码、表名、类名收进结果。 */
    private static void collectFromXml(String xml, Keys keys) {
        try {
            Document document = BmfValidationUtil.readXml(xml);
            Element cells = document.getRootElement().element("celllist");
            if (cells == null) return;
            for (Element node : cells.elements()) {
                String name = BmfCanvasDocument.attr(node, "name");
                if (!name.isBlank()) keys.names.add(name.toLowerCase(Locale.ROOT));
                String table = BmfCanvasDocument.attr(node, "tableName");
                if (!table.isBlank()) keys.tables.add(table.toLowerCase(Locale.ROOT));
                for (String key : new String[]{"fullClassName", "aggFullClassName"}) {
                    String className = BmfCanvasDocument.attr(node, key);
                    if (!className.isBlank()) keys.classNames.add(className.toLowerCase(Locale.ROOT));
                }
                // 主实体 accessor 里的包装类名（property[name=wrapclsname]）同样是业务类名，纳入外部查重。
                String wrapClass = BmfCanvasDocument.wrapClassName(node);
                if (!wrapClass.isBlank()) keys.classNames.add(wrapClass.toLowerCase(Locale.ROOT));
            }
        } catch (Exception error) {
            LogUtil.tryInfo("粘贴对象 · BMF 元数据解析跳过：" + error.getMessage());
        }
    }
}
