package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.BmfUtil;
import com.air.nc5dev.util.meta.BmfValidationUtil;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.util.io.FileUtil;
import com.yonyou.uap.studio.connection.ConnectionService;
import org.dom4j.Element;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 使用用户安装的 2021.11 MDP 发布服务生成计划，不在预览时提交数据库。
 * Run the installed 2021.11 MDP publication service to plan writes without committing during preview.
 */
final class BmfOfficialOperations {
    enum Operation {
        PUBLISH("发布元数据"), FORCE("强制发布元数据"), DELETE("删除数据库组件");

        final String label;

        Operation(String label) {
            this.label = label;
        }
    }

    static final String VENDOR_HOME = "E:/softs/YonBuilder Premium_windows_2022.11.14/eclipse";
    private static final String PUBLISH_JAR = "com.yonyou.studio.mdp.service.publish_2021.11.0.jar";
    private static final String SERVICE = "com.yonyou.studio.mdp.service.publish.BasePublishService";
    private static final Set<String> EMBEDDED = Set.of(
            "lib/commons-beanutils-core.jar", "lib/commons-logging.jar", "lib/dom4j-1.6.1.jar",
            "lib/com.yonyou.mdp.middleware.jar");
    private static final Set<String> SQL_IDENTITIES = Set.of("id", "refid", "entityid", "name", "namespace",
            "ownmodule",
            "industry", "programcode", "fullclassname", "tablename", "fieldname", "datatype", "componentid");

    Prepared prepare(Connection connection, Path eclipse, String fileName, byte[] bytes, Operation operation,
                     ProgressIndicator progress) throws Exception {
        String xml = new String(bytes, StandardCharsets.UTF_8);
        var document = BmfValidationUtil.readXml(xml);
        Element root = document.getRootElement();
        // 官方发布服务会拆箱 isKey；历史遗留字段缺该属性时先补全，避免发布 NPE。
        patchIsKey(root);
        String id = BmfCanvasDocument.attr(root, "id");
        if (!id.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("BMF 组件 ID 无效");
        checkIdentityAttributes(root);
        if (operation != Operation.DELETE) {
            // 文件结构必须有效，类型和版本仍交给目标库里的官方发布逻辑校验。
            // Require a valid file structure and keep the vendor's target-database type and version checks.
            BmfValidationUtil.requireValidXml(xml, BmfValidationUtil.existingFieldTypes(document));
        }
        if (!connection.getMetaData().getDatabaseProductName().toLowerCase(java.util.Locale.ROOT).contains("oracle")) {
            throw new IllegalArgumentException("当前官方发布联调支持 Oracle 数据源");
        }
        Path temp = Files.createTempDirectory("nc-metadata-preview-");
        connection.setAutoCommit(false);
        try {
            // Oracle 数据库层也强制只读，预演不能修改元数据库。
            // The Oracle transaction itself is read only, independently of the JDBC recorder.
            try (var statement = connection.createStatement()) {
                statement.execute("SET TRANSACTION READ ONLY");
            }
            var snapshot = snapshot(connection, id, false);
            if (operation == Operation.DELETE && snapshot.isEmpty()) throw new IllegalArgumentException("目标数据库没有此组件");
            if (operation != Operation.DELETE) checkDependencies(connection, root, progress);
            if (!fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".bmf") || fileName.contains("/") || fileName.contains("\\")) {
                throw new IllegalArgumentException("BMF 文件名无效");
            }
            // 官方服务只读取临时文件，写入补全 isKey 后的 XML；校验仍基于用户原始文本。
            byte[] patched = document.asXML().getBytes(StandardCharsets.UTF_8);
            Path file = Files.write(temp.resolve(fileName), patched);
            try (URLClassLoader engine = engine(eclipse, temp)) {
                Thread thread = Thread.currentThread();
                ClassLoader previous = thread.getContextClassLoader();
                BmfPublishSqlPlan plan = new BmfPublishSqlPlan(progress);
                ConnectionService.bind(plan.previewConnection(connection));
                try {
                    thread.setContextClassLoader(engine);
                    Class<?> serviceClass = engine.loadClass(SERVICE);
                    Object service = serviceClass.getConstructor().newInstance();
                    if (operation == Operation.DELETE) {
                        serviceClass.getMethod("deleteMetaData", Map.class)
                                .invoke(service, Map.of("METADATA_FILES", file.toFile()));
                    } else {
                        serviceClass.getMethod("publishMetaData", List.class, boolean.class)
                                .invoke(service, List.of(file.toString()), operation == Operation.FORCE);
                    }
                    return new Prepared(id, BmfCanvasDocument.attr(root, "displayName"), BmfCanvasDocument.attr(root, "version"),
                            snapshot, plan, plan.script(), BmfCanvasDocument.attr(root, "name"));
                } catch (InvocationTargetException error) {
                    Throwable cause = error.getCause();
                    if (cause instanceof Exception) throw (Exception) cause;
                    throw (Error) cause;
                } finally {
                    thread.setContextClassLoader(previous);
                    ConnectionService.unbind();
                }
            }
        } finally {
            try {
                connection.rollback();
            } finally {
                FileUtil.delete(temp.toFile());
            }
        }
    }

    /**
     * 发布前补全字段的 isKey：官方 ColumnVO.pkey 由该属性映射，缺失会在拆箱时抛 NPE。
     * 只补缺值/空值，不覆盖已有 true/false；并按 keyAttributeId 保证主键列为 true。
     */
    private static void patchIsKey(Element root) {
        if (root == null) return;
        fillIsKey(root);
        Element cells = root.element("celllist");
        if (cells == null) return;
        for (Element entity : cells.elements()) {
            if (!"entity".equalsIgnoreCase(entity.getName())) continue;
            String key = BmfCanvasDocument.attr(entity, "keyAttributeId");
            if (key.isBlank()) continue;
            Element list = entity.element("attributelist");
            if (list == null) continue;
            for (Element field : list.elements("attribute")) {
                if (key.equals(BmfCanvasDocument.attr(field, "id"))) {
                    field.addAttribute("isKey", "true");
                    break;
                }
            }
        }
    }

    private static void fillIsKey(Element node) {
        if ("attribute".equalsIgnoreCase(node.getName())) {
            if (BmfCanvasDocument.attr(node, "isKey").isBlank()) node.addAttribute("isKey", "false");
            BmfUtil.fillAttributeDefaults(node);
        }
        for (Element child : node.elements()) fillIsKey(child);
    }

    private static void checkIdentityAttributes(Element node) {
        // 官方服务把部分标识放进 SQL 文本，标识不得含引号或控制字符。
        // The vendor interpolates some identity attributes into SQL, so reject quotes and control characters in them.
        node.attributes().forEach(attribute -> {
            String name = attribute.getName().toLowerCase(java.util.Locale.ROOT);
            String value = attribute.getValue();
            if (SQL_IDENTITIES.contains(name) && (value.indexOf('\'') >= 0 || value.chars().anyMatch(Character::isISOControl))) {
                throw new IllegalArgumentException("元数据标识含不支持的字符：" + attribute.getName());
            }
        });
        node.elements().forEach(BmfOfficialOperations::checkIdentityAttributes);
    }

    private static void checkDependencies(Connection connection, Element root, ProgressIndicator progress) throws SQLException {
        Element dependencies = root.element("refdepends");
        if (dependencies == null) return;
        List<String> ids = dependencies.elements("dependfile").stream()
                .map(node -> BmfCanvasDocument.attr(node, "entityid")).filter(id -> !id.isBlank())
                .distinct().collect(Collectors.toList());
        List<String> missing = new ArrayList<>();
        try (var query = connection.prepareStatement("select 1 from md_class where id=?")) {
            query.setQueryTimeout(20);
            for (String id : ids) {
                progress.checkCanceled();
                query.setString(1, id);
                try (var result = query.executeQuery()) {
                    if (!result.next()) missing.add(id);
                }
            }
        }
        // 目标库需要已有依赖。当前单组件预览不模拟首次发布的依赖链。
        // The single-component preview requires existing dependencies and does not simulate multi-component first
        // publication.
        if (!missing.isEmpty()) throw new IllegalArgumentException("目标数据库缺少已发布的依赖元数据：\n" + String.join("\n", missing));
    }

    private static URLClassLoader engine(Path eclipse, Path temp) throws IOException {
        Path vendor = eclipse.resolve("dropins/Yonyou/plugins");
        if (!Files.isRegularFile(vendor.resolve(PUBLISH_JAR)))
            throw new IOException("请选择含 MDP 2021.11 的 YonBuilder eclipse 目录");
        List<URL> urls = new ArrayList<>();
        for (Path directory : List.of(vendor, eclipse.resolve("plugins"))) {
            try (Stream<Path> files = Files.list(directory)) {
                for (Path jar : files.filter(path -> path.getFileName().toString().endsWith(".jar"))
                        .sorted().collect(Collectors.toList())) {
                    urls.add(jar.toUri().toURL());
                    if (!jar.getFileName().toString().contains("mdp")) continue;
                    try (ZipFile zip = new ZipFile(jar.toFile())) {
                        for (String name : EMBEDDED) {
                            var entry = zip.getEntry(name);
                            if (entry == null) continue;
                            Path target = temp.resolve(Path.of(name).getFileName());
                            if (Files.exists(target)) continue;
                            try (var input = zip.getInputStream(entry)) {
                                Files.copy(input, target);
                            }
                            urls.add(target.toUri().toURL());
                        }
                    }
                }
            }
        }
        return new URLClassLoader(urls.toArray(new URL[0]), BmfOfficialOperations.class.getClassLoader());
    }

    private static List<List<String>> snapshot(Connection connection, String id, boolean lock) throws SQLException {
        String sql = "select version, versiontype, industry, ts from md_component where id=? order by versiontype, " +
                "industry"
                + (lock ? " for update" : "");
        try (var statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(20);
            statement.setString(1, id);
            try (var result = statement.executeQuery()) {
                List<List<String>> rows = new ArrayList<>();
                while (result.next())
                    rows.add(Arrays.asList(result.getString(1), result.getString(2), result.getString(3),
                            result.getString(4)));
                return rows;
            }
        }
    }

    static final class Prepared {
        final String id;
        final String displayName;
        final String code;
        final String version;
        final List<List<String>> snapshot;
        final BmfPublishSqlPlan plan;
        final String script;

        Prepared(String id, String displayName, String version, List<List<String>> snapshot, BmfPublishSqlPlan plan,
                 String script, String code) {
            this.id = id;
            this.displayName = displayName;
            this.code = code;
            this.version = version;
            this.snapshot = snapshot;
            this.plan = plan;
            this.script = script;
        }

        void execute(Connection connection, ProgressIndicator indicator) throws Exception {
            connection.setAutoCommit(false);
            try {
                // 确认期间若目标组件有变更，必须重新预览。 Recheck and lock the confirmed component before replay.
                if (!snapshot.equals(snapshot(connection, id, true))) throw new SQLException("目标组件已经变化，请重新预览后执行");
                plan.execute(connection, indicator);
                indicator.checkCanceled();
                connection.commit();
            } catch (Exception | Error error) {
                try {
                    connection.rollback();
                } catch (SQLException rollback) {
                    error.addSuppressed(rollback);
                }
                throw error;
            }
        }
    }
}
