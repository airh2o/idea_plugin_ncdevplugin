package com.air.nc5dev.editor.bmf;

import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import org.dom4j.Element;

import javax.lang.model.SourceVersion;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.attr;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isEntity;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.isEnum;
import static com.air.nc5dev.editor.bmf.BmfCanvasDocument.label;

final class BmfCanvasCodeGeneration {
    private BmfCanvasCodeGeneration() {
    }

    // 按 NC 的 SuperVO、MDEnum 和聚合 VO 约定生成，保留模型的包名、类名和字段顺序。
    // Generate NC-style SuperVO, MDEnum and aggregate VO sources using the model's classes and field order.
    static Map<String, String> javaFiles(BmfCanvasDocument model) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Element node : model.nodes()) {
            if (!isEntity(node) && !isEnum(node)) continue;
            String fqn = qualifiedName(attr(node, "fullClassName"), "Java 类名 · " + label(node));
            addSource(result, fqn, isEntity(node) ? entityCode(model, node, fqn) : enumCode(model, node, fqn));
        }
        for (Element node : model.nodes()) {
            if (!isEntity(node)) continue;
            Element accessor = node.element("accessor");
            if (accessor == null || accessor.element("properties") == null) continue;
            String wrapper = accessor.element("properties").elements("property").stream()
                    .filter(property -> "wrapclsname".equalsIgnoreCase(attr(property, "name")))
                    .map(property -> attr(property, "value")).filter(value -> !value.isBlank()).findFirst().orElse("");
            if (!wrapper.isBlank()) {
                String fqn = qualifiedName(wrapper, "聚合 VO 类名");
                addSource(result, fqn, aggregateCode(model, node, fqn));
            }
        }
        if (result.isEmpty()) throw new IllegalArgumentException("当前组件没有可生成的 Java 类");
        return result;
    }

    private static String entityCode(BmfCanvasDocument model, Element node, String name) {
        String superclass = "nc.vo.pub.SuperVO";
        String id = attr(node, "id");
        for (Element link : model.relations()) {
            if ("ExtendConnection".equalsIgnoreCase(link.getName()) && id.equals(attr(link, "source"))) {
                Element base = nodeById(model, attr(link, "target"));
                if (base != null) superclass = qualifiedName(attr(base, "fullClassName"), "父实体 Java 类名");
            }
        }
        StringBuilder code = header(name, label(node)).append("public class ").append(simple(name)).append(" extends ")
                .append(superclass).append(" {\n    private static final long serialVersionUID = 1L;\n");
        Map<String, String> fields = new LinkedHashMap<>();
        Set<String> accessorNames = new HashSet<>();
        for (Element field : model.items(node)) {
            String property = qualifiedName(attr(field, "name"), "Java 字段名 · " + label(node));
            if (property.indexOf('.') >= 0 || !accessorNames.add(capital(property))) {
                throw new IllegalArgumentException("重复或无效的 Java 字段名：" + property);
            }
            if (Set.of("class", "primaryKey", "PKFieldName", "tableName", "entityName").contains(property)
                    || fields.putIfAbsent(property, javaType(model, field)) != null) {
                throw new IllegalArgumentException("字段名与 NC VO 方法冲突：" + property);
            }
            // 让字段显示名在声明正上方，便于 IDE 文档提示和代码浏览。
            // Place the field label immediately above its declaration for IDE documentation and source scanning.
            code.append("\n    /** ").append(comment(label(field))).append(" */\n    private ")
                    .append(fields.get(property)).append(' ').append(property).append(";\n");
        }
        for (Map.Entry<String, String> field : fields.entrySet()) {
            String property = field.getKey();
            String suffix = capital(property);
            String type = field.getValue();
            code.append("\n    public ").append(type).append(" get").append(suffix).append("() {\n        return ")
                    .append(property).append(";\n    }\n\n    public void set").append(suffix).append('(').append(type)
                    .append(" value) {\n        this.").append(property).append(" = value;\n    }\n");
        }
        String key = attr(node, "keyAttributeId");
        String keyName = model.items(node).stream().filter(field -> key.equals(attr(field, "id")))
                .map(field -> attr(field, "name")).findFirst().orElse("");
        return code.append("\n    @Override\n    public String getPKFieldName() {\n        return ")
                .append(keyName.isBlank() ? "null" : javaString(keyName)).append(";\n    }\n")
                .append("\n    @Override\n    public String getTableName() {\n        return ")
                .append(javaString(attr(node, "tableName"))).append(";\n    }\n")
                .append("}\n").toString();
    }

    private static String javaType(BmfCanvasDocument model, Element field) {
        String style = attr(field, "dataTypeStyle").toUpperCase(Locale.ROOT);
        String id = attr(field, "dataType");
        PropertyDataTypeEnum type = PropertyDataTypeEnum.ofType(id);
        if ("REF".equals(style)) return "String";
        Element target = nodeById(model, id);
        String typeName = type != null ? type.getTypeName() : "";
        if (typeName.isBlank() && target != null && isEnum(target)) {
            PropertyDataTypeEnum valueType = PropertyDataTypeEnum.ofType(attr(target, "dataType"));
            typeName = valueType == null ? "" : valueType.getTypeName();
        }
        String base;
        switch (typeName) {
            case "UFDate_begin":
            case "UFDate_end":
                base = "nc.vo.pub.lang.UFDate";
                break;
            case "UFDouble":
            case "UFBoolean":
            case "UFDate":
            case "UFDateTime":
            case "UFTime":
            case "UFLiteralDate":
                base = "nc.vo.pub.lang." + typeName;
                break;
            case "UFMoney":
                base = "nc.vo.pub.lang.UFDouble";
                break;
            case "Integer":
                base = "Integer";
                break;
            case "BigDecimal":
                base = "java.math.BigDecimal";
                break;
            case "IMAGE":
            case "BLOB":
                base = "byte[]";
                break;
            default:
                base = target != null && isEntity(target)
                        ? qualifiedName(attr(target, "fullClassName"), "关联实体 Java 类名") : "String";
        }
        if ("ARRAY".equals(style)) return base + "[]";
        if ("SET".equals(style)) return "java.util.Set<" + base + ">";
        if ("VECTOR".equals(style)) return "java.util.Vector<" + base + ">";
        if ("LIST".equals(style)) return "java.util.List<" + base + ">";
        return base;
    }

    private static String enumCode(BmfCanvasDocument model, Element node, String name) {
        StringBuilder code = header(name, label(node)).append("public class ").append(simple(name))
                .append(" extends nc.md.model.impl.MDEnum {\n    public ").append(simple(name))
                .append("(nc.md.model.IEnumValue value) {\n        super(value);\n    }\n");
        Set<String> constants = new HashSet<>();
        boolean numeric = PropertyDataTypeEnum.BS000010000100001004.getDataType().equals(attr(node, "dataType"));
        int index = 0;
        for (Element value : model.items(node)) {
            String wire = attr(value, "enumValue");
            String codeName = attr(value, "description").trim().toUpperCase(Locale.ROOT);
            if (!SourceVersion.isIdentifier(codeName) || SourceVersion.isKeyword(codeName) || !constants.add(codeName)) {
                do {
                    codeName = "VALUE_" + index++;
                } while (!constants.add(codeName));
            }
            code.append("\n    /** ").append(comment(attr(value, "enumDisplay"))).append(" */\n    public static " +
                            "final ")
                    .append(numeric ? "int " : "String ").append(codeName).append(" = ")
                    .append(numeric ? Integer.toString(Integer.parseInt(wire)) : javaString(wire)).append(";\n");
        }
        return code.append("}\n").toString();
    }

    private static String aggregateCode(BmfCanvasDocument model, Element node, String name) {
        String parent = qualifiedName(attr(node, "fullClassName"), "聚合主实体类名");
        StringBuilder code = header(name, label(node)).append("public class ").append(simple(name))
                .append(" extends nc.vo.trade.pub.HYBillVO {\n    private static final long serialVersionUID = 1L;\n")
                .append("\n    @Override\n    public ").append(parent)
                .append(" getParentVO() {\n        return (").append(parent).append(") super.getParentVO();\n    }\n");
        for (Element link : model.relations()) {
            if (!"AggregationRelation".equalsIgnoreCase(link.getName()) || !attr(node, "id").equals(attr(link,
                    "source")))
                continue;
            Element child = nodeById(model, attr(link, "target"));
            if (child == null || !isEntity(child)) continue;
            String childType = qualifiedName(attr(child, "fullClassName"), "聚合子实体类名");
            code.append("\n    /** ").append(comment(label(child))).append(" */\n    public java.util.List<").append(childType)
                    .append("> get").append(simple(childType)).append("List() {\n        java.util.List<")
                    .append(childType).append("> children = new java.util.ArrayList<>();\n")
                    .append("        nc.vo.pub.CircularlyAccessibleValueObject[] rows = getChildrenVO();\n")
                    .append("        if (rows != null) for (nc.vo.pub.CircularlyAccessibleValueObject row : rows) {\n")
                    .append("            if (row instanceof ").append(childType).append(") children.add((").append(childType)
                    .append(") row);\n        }\n        return children;\n    }\n");
        }
        return code.append("}\n").toString();
    }

    // 只生成物理列，跳过动态、计算和聚合属性，映射 Oracle 数据类型并保留主键及列说明。
    // Generate physical columns with Oracle types, keys and comments, omitting dynamic, computed and aggregate fields.
    static String oracleDdl(BmfCanvasDocument model) {
        return oracleDdlPlan(model).script();
    }

    static BmfOracleDdl oracleDdlPlan(BmfCanvasDocument model) {
        Map<String, List<String>> statements = new LinkedHashMap<>();
        Set<String> tables = new HashSet<>();
        for (Element node : model.nodes()) {
            if (!isEntity(node) || "false".equalsIgnoreCase(attr(node, "isCreateSQL"))) continue;
            String table = sqlName(attr(node, "tableName"), "表名");
            if (!tables.add(table.toUpperCase(Locale.ROOT))) throw new IllegalArgumentException("重复的物理表：" + table);
            Map<String, String> definitions = new LinkedHashMap<>();
            Map<String, String> comments = new LinkedHashMap<>();
            String primary = "";
            for (Element field : model.items(node)) {
                if (isLogical(field)) continue;
                String fieldName = attr(field, "fieldName");
                if (fieldName.isBlank()) continue;
                String name = sqlName(fieldName, "字段名 · " + table);
                String key = name.toUpperCase(Locale.ROOT);
                String type = oracleType(field, table + "." + name);
                boolean required =
                        "false".equalsIgnoreCase(attr(field, "isNullable")) || "false".equalsIgnoreCase(attr(field,
                                "nullable"));
                String definition = "    " + name + " " + type + oracleDefault(field, type) + (required ?
                        " NOT NULL" : "");
                if (definitions.putIfAbsent(key, definition) != null)
                    throw new IllegalArgumentException("重复的物理字段：" + table + "." + name);
                if (!label(field).isBlank()) comments.put(name, label(field));
                if (attr(node, "keyAttributeId").equals(attr(field, "id"))) primary = name;
            }
            if (definitions.isEmpty()) throw new IllegalArgumentException("实体没有可生成的物理字段：" + table);
            if (!attr(node, "keyAttributeId").isBlank() && primary.isBlank()) {
                throw new IllegalArgumentException("主键未对应物理字段：" + table);
            }
            // NC 表固定包含 dr、ts 两列；模型已声明时覆盖为固定定义，避免重复列。
            // Always include NC standard dr/ts columns, replacing same-named model definitions to avoid duplicates.
            definitions.put("DR", "    dr NUMBER(1) DEFAULT 0");
            definitions.put("TS", "    ts VARCHAR2(19)");
            StringBuilder create = new StringBuilder("CREATE TABLE ").append(table).append(" (\n")
                    .append(String.join(",\n", definitions.values()));
            if (!primary.isBlank()) create.append(",\n    PRIMARY KEY (").append(primary).append(')');
            List<String> ddl = new ArrayList<>();
            ddl.add(create.append("\n)").toString());
            if (!label(node).isBlank()) ddl.add("COMMENT ON TABLE " + table + " IS " + sqlString(label(node)));
            comments.forEach((field, text) -> ddl.add("COMMENT ON COLUMN " + table + "." + field + " IS " + sqlString(text)));
            statements.put(table, ddl);
        }
        if (statements.isEmpty()) throw new IllegalArgumentException("当前组件没有启用建表的实体");
        return new BmfOracleDdl(statements);
    }

    private static boolean isLogical(Element field) {
        // 一些正式 NC 文件的物理列也带 dynamic=true，需结合动态表、访问策略和类型样式识别虚拟列。
        // Some shipped NC models set dynamic=true on physical columns, so also inspect the table, accessor and type
        // style.
        return !attr(field, "dynamicTable").isBlank() || Boolean.parseBoolean(attr(field, "calculation"))
                || Set.of("array", "list", "set", "vector").contains(attr(field, "dataTypeStyle").toLowerCase(Locale.ROOT))
                || attr(field, "accessStrategy").endsWith("BodyOfAggVOAccessor");
    }

    private static String oracleType(Element field, String context) {
        String storage = attr(field, "fieldType");
        if (storage.isBlank()) storage = attr(field, "dbtype");
        if (storage.isBlank()) {
            PropertyDataTypeEnum type = PropertyDataTypeEnum.ofType(attr(field, "dataType"));
            storage = type == null ? "char" : type.getFieldType();
        }
        int length = BmfCanvasDocument.integer(field, "length", 0);
        int scale = BmfCanvasDocument.integer(field, "precise", 0);
        switch (storage.toLowerCase(Locale.ROOT)) {
            case "char":
            case "nchar":
                return storage.toUpperCase(Locale.ROOT) + "(" + (length > 0 ? length : 20) + ")";
            case "varchar":
            case "varchar2":
            case "nvarchar":
            case "nvarchar2":
                if (length > 4000) return "CLOB";
                return (storage.toLowerCase(Locale.ROOT).startsWith("n") ? "NVARCHAR2" : "VARCHAR2")
                        + "(" + (length > 0 ? length : 255) + ")";
            case "smallint":
            case "int":
            case "integer":
            case "bigint":
                return "NUMBER(" + (storage.equalsIgnoreCase("bigint") ? 19 : 10) + ")";
            case "number":
            case "numeric":
            case "decimal":
                if (length > 38 || scale < 0 || (length > 0 && scale > length)) {
                    throw new IllegalArgumentException("Oracle 数值精度无效：" + context);
                }
                return length > 0 ? "NUMBER(" + length + "," + scale + ")" : "NUMBER";
            case "float":
            case "real":
            case "double":
                return "BINARY_DOUBLE";
            case "boolean":
            case "bool":
            case "bit":
                return "CHAR(1)";
            case "date":
                return "DATE";
            case "datetime":
            case "timestamp":
                return "TIMESTAMP";
            case "blob":
            case "image":
            case "binary":
            case "varbinary":
                return "BLOB";
            case "text":
            case "clob":
            case "nclob":
                return "CLOB";
            default:
                throw new IllegalArgumentException("无法映射 Oracle 字段类型：" + context + " (" + storage + ")");
        }
    }

    private static String oracleDefault(Element field, String type) {
        String value = attr(field, "defaultValue").trim();
        if (value.isBlank() || "~".equals(value) || "null".equalsIgnoreCase(value)) return "";
        if (type.startsWith("NUMBER") || type.equals("BINARY_DOUBLE")) {
            try {
                return " DEFAULT " + new BigDecimal(value).toString();
            } catch (NumberFormatException error) {
                throw new IllegalArgumentException("无法生成字段的数值缺省值：" + attr(field, "name"));
            }
        }
        if (type.equals("DATE") && "SYSDATE".equalsIgnoreCase(value)) return " DEFAULT SYSDATE";
        if (type.equals("TIMESTAMP") && "SYSTIMESTAMP".equalsIgnoreCase(value)) return " DEFAULT SYSTIMESTAMP";
        if (type.equals("DATE") && value.matches("\\d{4}-\\d{2}-\\d{2}")) return " DEFAULT DATE " + sqlString(value);
        if (type.equals("TIMESTAMP") && value.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?")) {
            return " DEFAULT TIMESTAMP " + sqlString(value);
        }
        if (type.equals("DATE") || type.equals("TIMESTAMP") || type.endsWith("LOB")) {
            throw new IllegalArgumentException("无法生成字段的 Oracle 缺省值：" + attr(field, "name"));
        }
        if (value.length() >= 2 && value.startsWith("'") && value.endsWith("'"))
            value = value.substring(1, value.length() - 1).replace("''", "'");
        return " DEFAULT " + sqlString(value);
    }

    private static String qualifiedName(String name, String context) {
        if (!SourceVersion.isName(name)) throw new IllegalArgumentException(context + " 无效：" + name);
        return name;
    }

    private static String simple(String name) {
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private static String capital(String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private static String comment(String text) {
        return text.replace("*/", "* /").replace("\\", "／").replaceAll("[\\r\\n]", " ");
    }

    private static String javaString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }

    private static String sqlString(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private static String sqlName(String name, String context) {
        if (!name.matches("[A-Za-z][A-Za-z0-9_$#]{0,29}"))
            throw new IllegalArgumentException("Oracle " + context + "无效：" + name);
        return name;
    }

    private static Element nodeById(BmfCanvasDocument model, String id) {
        return model.nodes().stream().filter(node -> attr(node, "id").equals(id)).findFirst().orElse(null);
    }

    private static StringBuilder header(String name, String label) {
        StringBuilder source = new StringBuilder();
        if (name.contains(".")) source.append("package ").append(name, 0, name.lastIndexOf('.')).append(";\n\n");
        return source.append("/** ").append(comment(label)).append(" */\n");
    }

    private static void addSource(Map<String, String> files, String name, String content) {
        if (files.putIfAbsent(name.replace('.', '/') + ".java", content) != null)
            throw new IllegalArgumentException("重复的 Java 类：" + name);
    }
}
