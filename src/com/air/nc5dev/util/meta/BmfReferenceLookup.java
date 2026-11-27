package com.air.nc5dev.util.meta;

import com.air.nc5dev.util.NCPropXmlUtil;
import com.air.nc5dev.util.NcSearchQuery;
import com.air.nc5dev.util.ProjectNCConfigUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.util.jdbc.ConnectionUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class BmfReferenceLookup {
    private static final Logger LOG = Logger.getInstance(BmfReferenceLookup.class);
    private static final int QUERY_BATCH_SIZE = 500;

    private BmfReferenceLookup() {
    }

    public static Result load(Project project, VirtualFile current, Set<String> ids, ProgressIndicator indicator)
            throws Exception {
        return load(project, current, ids, indicator, files -> {
        });
    }

    public static Result load(Project project, VirtualFile current, Set<String> ids, ProgressIndicator indicator,
                              Consumer<Result> onFiles) throws Exception {
        Result result = new Result();
        SAXParserFactory parser = parser();
        BiPredicate<String, Attributes> filter = (id, attributes) -> ids.contains(id);
        scanProject(project, current, parser, filter, result, indicator, false);
        scanHome(project, parser, filter, result, indicator, null);
        // 先发布工程和 HOME 来源，数据库超时时也可以继续用现有引用。
        // Publish project and HOME matches before trying the database so timeouts do not block references.
        onFiles.accept(result.copy());
        indicator.setText("查询 NC 数据库中的 BMF 引用");
        readDatabases(project, ids, result, indicator);
        return result;
    }

    static Result loadForValidation(Project project, VirtualFile current, Set<String> ids, Set<String> interfaces,
                                    ProgressIndicator indicator)
            throws Exception {
        Result result = new Result();
        SAXParserFactory parser = parser();
        BiPredicate<String, Attributes> filter = (id, attributes) -> ids.contains(id);
        // 候选 XML 已在内存中检查，旧磁盘副本不能替已删除的本地对象通过校验。
        // Validate the in-memory candidate separately so its old disk copy cannot resolve a deleted object.
        scanProject(project, current, parser, filter, result, indicator, true);
        scanHome(project, parser, filter, result, indicator, current.toNioPath().toAbsolutePath().normalize());
        Set<String> missing = ids.stream().filter(id -> result.matches(id).stream()
                        .noneMatch(match -> !interfaces.contains(id) || "业务接口".equals(match.kind)))
                .collect(Collectors.toSet());
        // 工程和 HOME 都已找到的对象无需连接数据库。 Only query the database for references still unresolved.
        if (!missing.isEmpty()) {
            indicator.setText("核对 NC 数据库中的 BMF 引用");
            readDatabases(project, missing, result, indicator);
        }
        return result;
    }

    public static Result search(Project project, VirtualFile current, String keyword, ProgressIndicator indicator)
            throws Exception {
        return search(project, current, keyword, indicator, files -> {
        });
    }

    public static Result search(Project project, VirtualFile current, String keyword, ProgressIndicator indicator,
                                Consumer<Result> onFiles) throws Exception {
        return search(project, current, keyword, Set.of(), indicator, onFiles);
    }

    public static Result reload(Project project, VirtualFile current, Set<String> interfaceCandidates,
                                ProgressIndicator indicator, Consumer<Result> onFiles) throws Exception {
        return search(project, current, "", interfaceCandidates, indicator, onFiles);
    }

    private static Result search(Project project, VirtualFile current, String keyword, Set<String> interfaceCandidates,
                                 ProgressIndicator indicator, Consumer<Result> onFiles) throws Exception {
        // 名称、编码、类名和 ID 一起检索，来源优先级和悬浮解析保持一致。
        // Search display names, codes, class names, and IDs in the same priority order as hover resolution.
        Result result = new Result();
        SAXParserFactory parser = parser();
        NcSearchQuery query = new NcSearchQuery(keyword);
        BiPredicate<String, Attributes> filter = (id, values) -> query.score(id, values.getValue("name"),
                values.getValue("displayName"), values.getValue("fullClassName")) >= 0;
        scanProject(project, current, parser, filter, result, indicator, false);
        scanHome(project, parser, filter, result, indicator, null);
        onFiles.accept(result.copy());
        searchDatabase(project, query, interfaceCandidates, result, indicator);
        return result;
    }

    private static void scanProject(Project project, VirtualFile current, SAXParserFactory parser,
                                    BiPredicate<String, Attributes> include, Result result,
                                    ProgressIndicator indicator, boolean excludeCurrent) throws Exception {
        indicator.setText("查找工程中的 BMF 引用");
        List<VirtualFile> files = ReadAction.compute(() -> {
            List<VirtualFile> found = new ArrayList<>();
            ProjectFileIndex.getInstance(project).iterateContent(file -> {
                indicator.checkCanceled();
                if (!file.isDirectory() && "bmf".equalsIgnoreCase(file.getExtension())) {
                    found.add(file);
                }
                return true;
            });
            return found;
        });
        String projectPath = project.getBasePath();
        if (!excludeCurrent && !files.contains(current) && projectPath != null
                && Path.of(current.getPath()).normalize().startsWith(Path.of(projectPath).normalize())) {
            files.add(current);
        }
        files.sort(Comparator.comparing(VirtualFile::getPath));
        for (VirtualFile file : files) {
            indicator.checkCanceled();
            if (excludeCurrent && file.equals(current)) continue;
            try (InputStream input = file.getInputStream()) {
                readFile(parser, input, "工程", file.getPath(), include, result);
            } catch (IOException | org.xml.sax.SAXException e) {
                LOG.debug("Unable to read BMF " + file.getPath(), e);
            }
        }

    }

    private static void scanHome(Project project, SAXParserFactory parser, BiPredicate<String, Attributes> include,
                                 Result result, ProgressIndicator indicator, Path excluded) throws Exception {
        indicator.setText("查找 NC HOME 中的 BMF 引用");
        String home = ProjectNCConfigUtil.getNCHomePath(project);
        if (home != null && !home.trim().isEmpty()) {
            Path modules = Path.of(home, "modules");
            if (Files.isDirectory(modules)) {
                try (Stream<Path> paths = Files.walk(modules)) {
                    List<Path> metadata = paths.filter(path -> {
                        indicator.checkCanceled();
                        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bmf")
                                && Files.isRegularFile(path);
                    }).sorted().collect(Collectors.toList());
                    for (Path file : metadata) {
                        indicator.checkCanceled();
                        if (file.toAbsolutePath().normalize().equals(excluded)) continue;
                        try (InputStream input = Files.newInputStream(file)) {
                            readFile(parser, input, "NC HOME", file.toString(), include, result);
                        } catch (IOException | org.xml.sax.SAXException e) {
                            LOG.debug("Unable to read NC HOME BMF " + file, e);
                        }
                    }
                } catch (IOException | java.io.UncheckedIOException e) {
                    result.notes.add("部分 NC HOME 目录无法读取");
                    LOG.debug("Unable to read NC HOME metadata", e);
                }
            }
        }
    }

    // 数据库阶段查询工程默认源，失败时保留其它来源并记录到 NC 插件日志。
    // Use the project default database and log failures without disrupting the file sources.
    private static void readDatabases(Project project, Set<String> ids, Result result, ProgressIndicator indicator) {
        try {
            List<NCDataSourceVO> sources = NCPropXmlUtil.readDataSources(project);
            int index = NCPropXmlUtil.getDefaultDataSourceIndex(project, sources);
            if (index < 0) {
                String configuredName = NCPropXmlUtil.getDefaultDataSourceName(project);
                LogUtil.tryInfo(configuredName == null || configuredName.trim().isEmpty()
                        ? "BMF 引用 · 未配置 NC 数据源，使用工程和 NC HOME" : "BMF 引用 · 默认数据源 " + configuredName + " 不可用");
                return;
            }
            indicator.checkCanceled();
            NCDataSourceVO source = sources.get(index);
            String name = source.getDataSourceName();
            try (Connection connection = ConnectionUtil.getConn(source)) {
                readDatabase(connection, name, ids, result, indicator);
                result.databaseChecked = true;
            } catch (ProcessCanceledException e) {
                throw e;
            } catch (SQLException | ClassNotFoundException | RuntimeException e) {
                LogUtil.tryInfo("BMF 引用 · 默认数据库 " + name + " 暂不可用，继续使用工程和 NC HOME");
                LOG.debug("Unable to look up BMF references for data source " + name, e);
            }
        } catch (ProcessCanceledException e) {
            throw e;
        } catch (RuntimeException e) {
            LogUtil.tryInfo("BMF 引用 · NC 数据源配置无法读取，继续使用工程和 NC HOME");
            LOG.debug("Unable to read NC data source configuration", e);
        }
    }

    static void readDatabase(Connection connection, String name, Set<String> ids, Result result,
                             ProgressIndicator indicator) throws SQLException {
        List<String> values = new ArrayList<>(ids);
        for (int start = 0; start < values.size(); start += QUERY_BATCH_SIZE) {
            indicator.checkCanceled();
            List<String> batch = values.subList(start, Math.min(start + QUERY_BATCH_SIZE, values.size()));
            String placeholders = String.join(",", Collections.nCopies(batch.size(), "?"));
            String sql = "select c.id, c.name, c.displayname, c.classtype, p.name, p.version "
                    + "from md_class c left join md_component p on c.componentid = p.id "
                    + "where c.id in (" + placeholders + ") and c.classtype in (201,203,206)";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (int i = 0; i < batch.size(); i++) {
                    statement.setString(i + 1, batch.get(i));
                }
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        indicator.checkCanceled();
                        String component = rows.getString(5);
                        String location = component == null ? name : name + " / " + component;
                        int classType = rows.getInt(4);
                        String kind = classType == 201 ? "实体" : classType == 203 ? "枚举" : "业务接口";
                        result.add(rows.getString(1), new Match("数据库", rows.getString(6), location, kind,
                                displayName(rows.getString(3), rows.getString(2), rows.getString(1)),
                                rows.getString(2), null));
                    }
                }
            }
            // 接口映射表需要显示属性名。部分旧库元数据列不同，读取失败时仍保留接口和来源。
            // Resolve interface property labels for the mapping view, keeping the interface and origin on legacy
            // schema errors.
            List<String> interfaces = batch.stream().filter(id -> result.matches(id).stream()
                            .anyMatch(match -> "数据库".equals(match.source) && "业务接口".equals(match.kind)))
                    .collect(Collectors.toList());
            if (!interfaces.isEmpty()) readInterfaceProperties(connection, interfaces, result, indicator);
            List<String> enumerations = batch.stream().filter(id -> result.matches(id).stream()
                            .anyMatch(match -> "数据库".equals(match.source) && "枚举".equals(match.kind)))
                    .collect(Collectors.toList());
            if (!enumerations.isEmpty()) readEnumValues(connection, enumerations, result, indicator);
        }
    }

    private static void readEnumValues(Connection connection, List<String> ids, Result result,
                                       ProgressIndicator indicator) {
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        try (PreparedStatement statement = connection.prepareStatement(
                "select id,value,name from md_enumvalue where id in (" + placeholders + ") order by value")) {
            for (int i = 0; i < ids.size(); i++) statement.setString(i + 1, ids.get(i));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    indicator.checkCanceled();
                    String value = rows.getString(2);
                    if (value == null) continue;
                    for (Match match : result.matches(rows.getString(1))) {
                        if ("数据库".equals(match.source))
                            match.enumValues.put(value, displayName(rows.getString(3), value, value));
                    }
                }
            }
        } catch (SQLException error) {
            LOG.debug("Unable to read BMF default enum choices", error);
        }
    }

    private static void readInterfaceProperties(Connection connection, List<String> ids, Result result,
                                                ProgressIndicator indicator) {
        String where = String.join(",", Collections.nCopies(ids.size(), "?"));
        try (PreparedStatement statement = connection.prepareStatement(
                "select classid,id,name,displayname from md_property where classid in (" + where + ")")) {
            for (int i = 0; i < ids.size(); i++) statement.setString(i + 1, ids.get(i));
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    indicator.checkCanceled();
                    for (Match match : result.matches(rows.getString(1))) {
                        if ("数据库".equals(match.source)) {
                            match.properties.put(rows.getString(2), new InterfaceProperty(
                                    rows.getString(3), displayName(rows.getString(4), rows.getString(3),
                                    rows.getString(2))));
                        }
                    }
                }
            }
        } catch (SQLException error) {
            LOG.debug("Unable to read interface property labels", error);
        }
    }

    private static void searchDatabase(Project project, NcSearchQuery query, Set<String> interfaceCandidates,
                                       Result result, ProgressIndicator indicator) {
        indicator.setText("搜索默认数据库中的元数据类型");
        try {
            List<NCDataSourceVO> sources = NCPropXmlUtil.readDataSources(project);
            int index = NCPropXmlUtil.getDefaultDataSourceIndex(project, sources);
            if (index < 0) {
                LogUtil.tryInfo("BMF 类型选择 · 未配置可用的 NC 默认数据源，继续使用工程和 NC HOME");
                return;
            }
            NCDataSourceVO source = sources.get(index);
            String[] columns = {"c.id", "c.name", "c.displayname", "c.fullclassname"};
            // 空查询构建完整组件树；关键词查询保留旧的行数上限。
            // An empty query builds the complete component tree; keyword queries retain their existing row limit.
            String sql = "select c.id, c.name, c.displayname, c.classtype, p.name, p.version, c.fullclassname, c" +
                    ".returntype "
                    + "from md_class c left join md_component p on c.componentid=p.id where c.classtype in (201,203," +
                    "206)"
                    + (query.isEmpty() ? " order by c.name" : " and " + query.sqlFilter(columns)
                    + " order by " + query.sqlRank(columns) + "c.name");
            try (Connection connection = ConnectionUtil.getConn(source);
                 PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setQueryTimeout(30);
                if (!query.isEmpty()) {
                    statement.setMaxRows(500);
                    query.bindRank(statement, query.bindTerms(statement, 1, columns.length), columns.length);
                }
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) {
                        indicator.checkCanceled();
                        String id = rows.getString(1);
                        String module = rows.getString(5);
                        int kind = rows.getInt(4);
                        Match match = new Match("数据库", rows.getString(6),
                                module == null ? source.getDataSourceName() :
                                        source.getDataSourceName() + " / " + module,
                                kind == 201 ? "实体" : kind == 203 ? "枚举" : "业务接口",
                                displayName(rows.getString(3), rows.getString(2), id), rows.getString(2),
                                rows.getString(7));
                        if (kind == 203) match.enumReturnType = rows.getString(8);
                        result.add(id, match);
                    }
                }
                // 全量刷新仍要补齐当前组件实际引用的接口属性。 Full reload must retain the current model's interface property labels.
                List<String> interfaces = interfaceCandidates.stream().filter(id -> result.matches(id).stream()
                                .anyMatch(match -> "数据库".equals(match.source) && "业务接口".equals(match.kind)))
                        .collect(Collectors.toList());
                for (int start = 0; start < interfaces.size(); start += QUERY_BATCH_SIZE) {
                    indicator.checkCanceled();
                    readInterfaceProperties(connection, interfaces.subList(start, Math.min(start + QUERY_BATCH_SIZE,
                                    interfaces.size())),
                            result, indicator);
                }
                List<String> enums = interfaceCandidates.stream().filter(id -> result.matches(id).stream()
                                .anyMatch(match -> "数据库".equals(match.source) && "枚举".equals(match.kind)))
                        .collect(Collectors.toList());
                for (int start = 0; start < enums.size(); start += QUERY_BATCH_SIZE) {
                    indicator.checkCanceled();
                    readEnumValues(connection, enums.subList(start, Math.min(start + QUERY_BATCH_SIZE, enums.size()))
                            , result, indicator);
                }
            }
        } catch (ProcessCanceledException error) {
            throw error;
        } catch (SQLException | ClassNotFoundException | RuntimeException error) {
            LogUtil.tryInfo("BMF 类型选择 · 默认数据库暂不可读取，继续使用工程和 NC HOME");
            LOG.debug("Unable to search database metadata", error);
        }
    }

    static SAXParserFactory parser() throws Exception {
        SAXParserFactory parser = SAXParserFactory.newInstance();
        parser.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return parser;
    }

    static void readFile(SAXParserFactory parser, InputStream input, String source, String location,
                         Set<String> ids, Result result)
            throws IOException, org.xml.sax.SAXException, ParserConfigurationException {
        readFile(parser, input, source, location, (id, values) -> ids.contains(id), result);
    }

    private static void readFile(SAXParserFactory parser, InputStream input, String source, String location,
                                 BiPredicate<String, Attributes> include, Result result)
            throws IOException, org.xml.sax.SAXException, ParserConfigurationException {
        parser.newSAXParser().parse(input, new DefaultHandler() {
            private int depth;
            private int cellsAt = -1;
            private String version;
            private Match activeInterface;
            private Match activeEntity;
            private Match activeEnum;
            private int interfacePropertiesAt = -1;

            @Override
            public void startElement(String uri, String localName, String tag, Attributes values) {
                depth++;
                if (depth == 1) {
                    version = values.getValue("version");
                }
                if ("celllist".equals(tag)) {
                    cellsAt = depth;
                    return;
                }
                if (activeInterface != null && "busiItfAttrs".equalsIgnoreCase(tag)) interfacePropertiesAt = depth;
                if (activeInterface != null && interfacePropertiesAt >= 0 && depth == interfacePropertiesAt + 1) {
                    String attributeId = values.getValue("id");
                    if (attributeId != null) {
                        String name = values.getValue("name");
                        activeInterface.properties.put(attributeId, new InterfaceProperty(name,
                                displayName(values.getValue("displayName"), name, attributeId)));
                    }
                }
                if (activeEntity != null && "canzhao".equalsIgnoreCase(tag)) {
                    String name = values.getValue("name");
                    if (name != null && !name.isBlank()) activeEntity.referenceNames.add(name.trim());
                }
                if (activeEnum != null && "enumitem".equalsIgnoreCase(tag)) {
                    String value = values.getValue("enumValue");
                    if (value != null)
                        activeEnum.enumValues.put(value, displayName(values.getValue("enumDisplay"), value, value));
                }
                String id = values.getValue("id");
                if (cellsAt < 0 || depth != cellsAt + 1 || id == null || !include.test(id, values)) return;
                String kind;
                switch (tag.toLowerCase(Locale.ROOT)) {
                    case "entity":
                        kind = "实体";
                        break;
                    case "enumerate":
                        kind = "枚举";
                        break;
                    case "busiitf":
                    case "busiiterface":
                    case "busininterface":
                    case "businessinterface":
                        kind = "业务接口";
                        break;
                    default:
                        return;
                }
                Match match = new Match(source, version, location, kind,
                        displayName(values.getValue("displayName"), values.getValue("name"), id),
                        values.getValue("name"), values.getValue("fullClassName"));
                result.add(id, match);
                if ("业务接口".equals(kind)) activeInterface = match;
                if ("实体".equals(kind)) activeEntity = match;
                if ("枚举".equals(kind)) {
                    activeEnum = match;
                    match.enumReturnType = values.getValue("dataType");
                }
            }

            @Override
            public void endElement(String uri, String localName, String tag) {
                if (depth == interfacePropertiesAt) interfacePropertiesAt = -1;
                if (depth == cellsAt + 1) {
                    activeInterface = null;
                    activeEntity = null;
                    activeEnum = null;
                }
                if (depth == cellsAt) cellsAt = -1;
                depth--;
            }
        });
    }

    private static String displayName(String display, String name, String id) {
        return display != null && !display.trim().isEmpty() ? display : name != null ? name : id;
    }

    public static final class Result {
        private final Map<String, List<Match>> matches = new LinkedHashMap<>();
        public final List<String> notes = new ArrayList<>();

        private void add(String id, Match match) {
            List<Match> sources = matches.computeIfAbsent(id, key -> new ArrayList<>());
            int position = sources.size();
            if ("数据库".equals(match.source)) {
                while (position > 0 && "NC HOME".equals(sources.get(position - 1).source)) position--;
            }
            sources.add(position, match);
        }

        private boolean databaseChecked;

        boolean databaseChecked() {
            return databaseChecked;
        }

        private Result copy() {
            Result copy = new Result();
            matches.forEach((id, sources) -> copy.matches.put(id, new ArrayList<>(sources)));
            copy.notes.addAll(notes);
            return copy;
        }

        public Set<String> ids() {
            return Collections.unmodifiableSet(matches.keySet());
        }

        public List<Match> matches(String id) {
            return matches.getOrDefault(id, Collections.emptyList());
        }
    }

    public static final class Match {
        public final String source;
        public final String version;
        public final String location;
        public final String kind;
        public final String name;
        public final String code;
        public final String className;
        private final Map<String, InterfaceProperty> properties = new LinkedHashMap<>();
        private final Set<String> referenceNames = new java.util.LinkedHashSet<>();
        private final Map<String, String> enumValues = new LinkedHashMap<>();
        private String enumReturnType;

        private Match(String source, String version, String location, String kind, String name, String code,
                      String className) {
            this.source = source;
            this.version = version;
            this.location = location;
            this.kind = kind;
            this.name = name;
            this.code = code;
            this.className = className;
        }

        public Map<String, InterfaceProperty> properties() {
            return Collections.unmodifiableMap(properties);
        }

        public Set<String> referenceNames() {
            return Collections.unmodifiableSet(referenceNames);
        }

        public Map<String, String> enumValues() {
            return Collections.unmodifiableMap(enumValues);
        }

        public String enumReturnType() {
            return enumReturnType;
        }
    }

    public static final class InterfaceProperty {
        public final String code;
        public final String label;

        public InterfaceProperty(String code, String label) {
            this.code = code;
            this.label = label;
        }
    }
}
