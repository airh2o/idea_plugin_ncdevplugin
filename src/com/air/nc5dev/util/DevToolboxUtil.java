package com.air.nc5dev.util;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.parser.Feature;
import com.alibaba.fastjson.serializer.SerializerFeature;
import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.exception.BadHanyuPinyinOutputFormatCombination;

import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.xml.sax.InputSource;

/**
 * 开发者工具箱的纯逻辑：时间戳、日期计算、UUID、摘要、Base64、拼音、JSON/XML、Unicode、URL。
 */
public final class DevToolboxUtil {
    private DevToolboxUtil() {
    }

    private static final DateTimeFormatter FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final DateTimeFormatter DATE_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // ---------- 时间戳 ----------

    /** 把毫秒/秒/微秒/纳秒时间戳转成日期字符串，自动识别位数。 */
    public static String timestampToDate(String input) {
        return timestampToDate(input, "自动");
    }

    /**
     * 把时间戳转成日期字符串，可指定单位。
     *
     * @param input 纯数字时间戳
     * @param unit  单位：自动/秒/毫秒/微秒/纳秒，其它值按自动处理
     */
    public static String timestampToDate(String input, String unit) {
        long value = Long.parseLong(input.trim());
        if (value <= 0) throw new IllegalArgumentException("时间戳必须为正数");
        long millis;
        if ("秒".equals(unit)) {
            millis = value * 1000L;
        } else if ("毫秒".equals(unit)) {
            millis = value;
        } else if ("微秒".equals(unit)) {
            millis = value / 1000L;
        } else if ("纳秒".equals(unit)) {
            millis = value / 1000000L;
        } else {
            // 自动：按位数推断单位，秒(10位)、毫秒(13位)、微秒(16位)、纳秒(19位)
            int digits = Long.toString(value).length();
            if (digits <= 10) millis = value * 1000L;
            else if (digits <= 13) millis = value;
            else if (digits <= 16) millis = value / 1000L;
            else millis = value / 1000000L;
        }
        return FMT.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()));
    }

    /** 日期字符串(yyyy-MM-dd HH:mm:ss[.SSS]) 转毫秒时间戳。 */
    public static long dateToTimestamp(String text) {
        String t = text.trim().replace('T', ' ');
        DateTimeFormatter formatter = t.contains(".")
                ? DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
                : DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        return LocalDateTime.parse(t, formatter)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    /** 当前时间的各种时间戳。 */
    public static String nowTimestamps() {
        long ms = System.currentTimeMillis();
        return "毫秒: " + ms + "\n秒: " + ms / 1000L
                + "\n微秒: " + ms * 1000L + "\n纳秒: " + ms * 1000000L
                + "\n日期: " + FMT.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()));
    }

    // ---------- UUID ----------

    public static String uuid(int count, boolean withDashes) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append('\n');
            String u = UUID.randomUUID().toString();
            sb.append(withDashes ? u : u.replace("-", ""));
        }
        return sb.toString();
    }

    // ---------- 摘要 ----------

    public static String digest(String text, String algorithm) {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            byte[] bytes = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable e) {
            throw new IllegalArgumentException("不支持的摘要算法: " + algorithm, e);
        }
    }

    // ---------- Base64 ----------

    public static String base64Encode(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String base64Decode(String text) {
        return new String(Base64.getDecoder().decode(text.trim()), StandardCharsets.UTF_8);
    }

    // ---------- 拼音 ----------

    /** 中文转全拼（小写，无声调）。 */
    public static String toPinyin(String text, boolean initialsOnly, String separator) {
        HanyuPinyinOutputFormat format = new HanyuPinyinOutputFormat();
        format.setCaseType(HanyuPinyinCaseType.LOWERCASE);
        format.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) continue;
            String[] pys;
            try {
                pys = PinyinHelper.toHanyuPinyinStringArray(c, format);
            } catch (BadHanyuPinyinOutputFormatCombination e) {
                pys = null;
            }
            if (pys == null || pys.length == 0) {
                if (sb.length() > 0) sb.append(separator);
                sb.append(c);
                continue;
            }
            String py = pys[0];
            if (initialsOnly) py = py.substring(0, 1);
            if (sb.length() > 0) sb.append(separator);
            sb.append(py);
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** 判断是否是纯数字时间戳字符串。 */
    public static boolean isTimestamp(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty()) return false;
        for (int i = 0; i < t.length(); i++) if (!Character.isDigit(t.charAt(i))) return false;
        return true;
    }

    // ---------- JSON ----------

    /** JSON 美化输出，缩进为指定数量的空格。 */
    public static String formatJson(String text, int indent) {
        return new JsonFormatter(text, Math.max(1, indent), true).format();
    }

    /** JSON 压缩输出，去掉所有空白字符。 */
    public static String compressJson(String text) {
        return new JsonFormatter(text, 2, false).format();
    }

    // ---------- XML ----------

    /** XML 美化输出，缩进 2 空格并省略 XML 声明。 */
    public static String formatXml(String text) {
        return xmlTransform(text, true);
    }

    /** XML 压缩输出，去掉缩进与换行。 */
    public static String compressXml(String text) {
        return xmlTransform(text, false);
    }

    private static String xmlTransform(String text, boolean pretty) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            try {
                // 禁用外部实体，避免 XML 外部实体注入
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
                factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            } catch (Throwable ignore) {
                // 个别 JDK 实现不支持上述安全特性时忽略，不影响普通 XML 解析
            }
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            // 交给自己的异常处理，避免 JDK 向 stderr 打印英文 [Fatal Error] 日志
            builder.setErrorHandler(new org.xml.sax.ErrorHandler() {
                @Override
                public void warning(org.xml.sax.SAXParseException e) {
                    // 警告不影响解析，忽略
                }

                @Override
                public void error(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException {
                    throw e;
                }

                @Override
                public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException {
                    throw e;
                }
            });
            Document doc = builder.parse(new InputSource(new StringReader(text)));
            doc.getDocumentElement().normalize();

            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            transformer.setOutputProperty(OutputKeys.INDENT, pretty ? "yes" : "no");
            if (pretty) {
                try {
                    transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
                } catch (Throwable ignore) {
                    // 某些 Transformer 实现不支持自定义缩进宽度，使用默认缩进
                }
            }
            StringWriter writer = new StringWriter();
            transformer.transform(new DOMSource(doc), new StreamResult(writer));
            return writer.toString();
        } catch (Throwable e) {
            throw new IllegalArgumentException("XML 解析失败: " + e.getMessage(), e);
        }
    }

    // ---------- Unicode ----------

    /** 将非 ASCII 字符（如中文）转成 \\uXXXX 转义序列，ASCII 字符与混合文本原样保留。 */
    public static String toUnicodeEscape(String text) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 127) {
                String hex = Integer.toHexString(c);
                sb.append("\\u");
                for (int k = hex.length(); k < 4; k++) sb.append('0');
                sb.append(hex);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 将 \\uXXXX 转义序列还原成字符，支持混合文本与连续的 u（如 \\uuuu4e2d）。 */
    public static String fromUnicodeEscape(String text) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length() && text.charAt(i + 1) == 'u') {
                int j = i + 1;
                while (j < text.length() && text.charAt(j) == 'u') j++;
                if (j + 4 <= text.length() && isHex(text.substring(j, j + 4))) {
                    sb.append((char) Integer.parseInt(text.substring(j, j + 4), 16));
                    i = j + 4;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) {
                return false;
            }
        }
        return true;
    }

    // ---------- URL ----------

    /** URL 编码（UTF-8）。 */
    public static String urlEncode(String text) {
        try {
            return URLEncoder.encode(text, "UTF-8");
        } catch (Throwable e) {
            throw new IllegalArgumentException("URL 编码失败: " + e.getMessage(), e);
        }
    }

    /** URL 解码（UTF-8）。 */
    public static String urlDecode(String text) {
        try {
            return URLDecoder.decode(text, "UTF-8");
        } catch (Throwable e) {
            throw new IllegalArgumentException("URL 解码失败: " + e.getMessage(), e);
        }
    }

    // ---------- 日期加减 ----------

    /** 对日期时间做加减，unit 取值：秒/分钟/小时/天/周/月/年，amount 为负数表示减。 */
    public static String dateAdd(String dateText, long amount, String unit) {
        LocalDateTime dateTime = parseDateTime(dateText);
        if ("秒".equals(unit)) {
            dateTime = dateTime.plusSeconds(amount);
        } else if ("分钟".equals(unit)) {
            dateTime = dateTime.plusMinutes(amount);
        } else if ("小时".equals(unit)) {
            dateTime = dateTime.plusHours(amount);
        } else if ("天".equals(unit)) {
            dateTime = dateTime.plusDays(amount);
        } else if ("周".equals(unit)) {
            dateTime = dateTime.plusWeeks(amount);
        } else if ("月".equals(unit)) {
            dateTime = dateTime.plusMonths(amount);
        } else if ("年".equals(unit)) {
            dateTime = dateTime.plusYears(amount);
        } else {
            throw new IllegalArgumentException("未知的时间单位: " + unit);
        }
        return DATE_TIME_FMT.format(dateTime);
    }

    /** 计算两个日期的相差天数和秒数，两个日期用分号或换行分隔。 */
    public static String dateDiffDays(String text) {
        String[] parts = text.split("[;\\r\\n]+");
        if (parts.length < 2) throw new IllegalArgumentException("请用分号或换行分隔两个日期");
        LocalDateTime first = parseDateTime(parts[0]);
        LocalDateTime second = parseDateTime(parts[1]);
        long days = ChronoUnit.DAYS.between(first, second);
        long seconds = ChronoUnit.SECONDS.between(first, second);
        return "日期1: " + DATE_TIME_FMT.format(first)
                + "\n日期2: " + DATE_TIME_FMT.format(second)
                + "\n相差天数(取整): " + days
                + "\n相差秒数: " + seconds;
    }

    /** 解析日期时间，支持 yyyy-MM-dd、yyyy-MM-dd HH:mm:ss[.SSS] 以及 ISO 的 T 分隔形式。 */
    private static LocalDateTime parseDateTime(String text) {
        String t = text.trim().replace('T', ' ');
        if (t.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return LocalDate.parse(t, DateTimeFormatter.ofPattern("yyyy-MM-dd")).atStartOfDay();
        }
        DateTimeFormatter formatter = t.contains(".")
                ? DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
                : DATE_TIME_FMT;
        return LocalDateTime.parse(t, formatter);
    }

    // ---------- JSON / SQL 转 Java 类 ----------

    /** Java 关键字，用作字段名时需规避。 */
    private static final Set<String> JAVA_KEYWORDS = new LinkedHashSet<>(Arrays.asList(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
            "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native",
            "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
            "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
            "volatile", "while", "true", "false", "null"));

    /** 字段定义：字段名、Java 类型、原始名称（用于 @JSONField）。 */
    private static final class FieldDef {
        final String name;
        final String type;
        final String original;

        FieldDef(String name, String type, String original) {
            this.name = name;
            this.type = type;
            this.original = original;
        }
    }

    /** 把 JSON 对象推断成 Java 类源码；支持嵌套对象与数组，字段按 fastjson 规则映射。 */
    public static String jsonToJavaClass(String json, String className, String packageName, boolean lombok) {
        JSONObject root = parseJsonObjectOrdered(json, "JSON");
        String name = sanitizeClassName(className == null || className.trim().isEmpty()
                ? "Demo" : className.trim());
        StringBuilder sb = new StringBuilder();
        if (packageName != null && !packageName.trim().isEmpty()) {
            sb.append("package ").append(packageName.trim()).append(";\n\n");
        }
        if (lombok) sb.append("import lombok.Data;\n");
        sb.append("import java.util.List;\n");
        if (needsJsonField(root)) sb.append("import com.alibaba.fastjson.annotation.JSONField;\n");
        sb.append('\n').append(jsonObjectClass("", name, root, lombok, false));
        return sb.toString();
    }

    /** JSON 数组或对象转表格文本，首行为表头，列名取所有对象字段的首次出现顺序。 */
    public static String jsonToCsv(String json, String separator) {
        String sep = separator == null || separator.isEmpty() ? "," : separator;
        List<JSONObject> objects = parseJsonObjects(json, "JSON");
        List<String> columns = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JSONObject obj : objects) {
            for (String key : obj.keySet()) if (seen.add(key)) columns.add(key);
        }
        if (columns.isEmpty()) throw new IllegalArgumentException("JSON 中没有可导出的字段");
        StringBuilder sb = new StringBuilder();
        appendCsvRow(sb, columns, sep);
        for (JSONObject obj : objects) {
            List<String> row = new ArrayList<>();
            for (String col : columns) {
                Object value = obj.get(col);
                if (value == null) row.add("");
                else if (value instanceof JSONObject || value instanceof JSONArray) {
                    row.add(JSON.toJSONString(value));
                } else {
                    row.add(String.valueOf(value));
                }
            }
            appendCsvRow(sb, row, sep);
        }
        return sb.toString();
    }

    /** 解析 CREATE TABLE 列定义或 INSERT INTO 列名列表，生成 Java 类源码。 */
    public static String sqlToJavaClass(String sql, String className, String packageName, boolean lombok) {
        List<String[]> columns = parseSqlColumns(sql);
        String name = sanitizeClassName(className == null || className.trim().isEmpty()
                ? "Demo" : className.trim());
        List<FieldDef> fields = new ArrayList<>();
        for (String[] column : columns) {
            String original = column[0];
            String field = sqlColumnToField(original);
            fields.add(new FieldDef(field, column[1], original));
        }
        StringBuilder sb = new StringBuilder();
        if (packageName != null && !packageName.trim().isEmpty()) {
            sb.append("package ").append(packageName.trim()).append(";\n\n");
        }
        if (lombok) sb.append("import lombok.Data;\n");
        sb.append("import java.util.List;\n");
        for (FieldDef field : fields) {
            if (!field.name.equals(field.original)) {
                sb.append("import com.alibaba.fastjson.annotation.JSONField;\n");
                break;
            }
        }
        sb.append('\n').append(renderClass("", name, false, lombok, fields, ""));
        return sb.toString();
    }

    /** INSERT INTO 语句转 JSONArray 字符串（美化缩进）。 */
    public static String sqlToJson(String sql) {
        if (sql == null || sql.trim().isEmpty()) throw new IllegalArgumentException("SQL 解析失败: SQL 为空");
        try {
            String s = sql.trim();
            Matcher insert = Pattern.compile("^\\s*insert\\s+into\\s+[\\w.`\"]+\\s*\\(",
                    Pattern.CASE_INSENSITIVE).matcher(s);
            if (!insert.find()) throw new IllegalArgumentException("仅支持 INSERT INTO 语句");
            List<String> columns = splitSqlList(extractBalanced(s, insert.end() - 1));
            int valuesAt = findSqlKeyword(s, insert.end(), "VALUES");
            if (valuesAt < 0) throw new IllegalArgumentException("缺少 VALUES 子句");
            JSONArray rows = new JSONArray();
            int i = valuesAt + "VALUES".length();
            while (i < s.length()) {
                while (i < s.length() && (Character.isWhitespace(s.charAt(i))
                        || s.charAt(i) == ',' || s.charAt(i) == ';')) i++;
                if (i >= s.length()) break;
                if (s.charAt(i) != '(') throw new IllegalArgumentException("VALUES 后应为 (...)");
                int close = balancedEnd(s, i);
                List<String> values = splitSqlList(extractBalanced(s, i));
                JSONObject row = new JSONObject(true);
                for (int c = 0; c < columns.size(); c++) {
                    row.put(unquoteSqlIdentifier(columns.get(c)),
                            c < values.size() ? sqlValue(values.get(c)) : null);
                }
                rows.add(row);
                i = close + 1;
            }
            if (rows.isEmpty()) throw new IllegalArgumentException("VALUES 中没有数据行");
            return JSON.toJSONString(rows, SerializerFeature.PrettyFormat);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalArgumentException("SQL 解析失败: " + e.getMessage(), e);
        }
    }

    // ---------- 金额大写 ----------

    private static final char[] RMB_DIGITS = {'零', '壹', '贰', '叁', '肆', '伍', '陆', '柒', '捌', '玖'};
    private static final String[] RMB_UNITS = {"", "拾", "佰", "仟"};
    private static final String[] RMB_SECTIONS = {"", "万", "亿", "兆"};

    /** 金额转人民币大写，支持负数、小数与千分位逗号。 */
    public static String rmbUpper(String amount) {
        if (amount == null || amount.trim().isEmpty()) throw new IllegalArgumentException("金额不能为空");
        String text = amount.trim().replace(",", "");
        boolean negative = text.startsWith("-");
        if (negative || text.startsWith("+")) text = text.substring(1);
        if (!text.matches("\\d+(\\.\\d{1,2})?")) {
            throw new IllegalArgumentException("金额格式不正确: " + amount);
        }
        String[] parts = text.split("\\.", 2);
        String integer = parts[0].replaceFirst("^0+", "");
        if (integer.isEmpty()) integer = "0";
        StringBuilder sb = new StringBuilder();
        if (negative && !"0".equals(integer)) sb.append("负");
        sb.append(integerToRmb(integer)).append("元");
        int jiao = parts.length > 1 ? parts[1].charAt(0) - '0' : 0;
        int fen = parts.length > 1 && parts[1].length() > 1 ? parts[1].charAt(1) - '0' : 0;
        if (jiao == 0 && fen == 0) {
            sb.append("整");
        } else {
            if (jiao > 0) sb.append(RMB_DIGITS[jiao]).append("角");
            else if (fen > 0) sb.append("零");
            if (fen > 0) sb.append(RMB_DIGITS[fen]).append("分");
        }
        return sb.toString();
    }

    // ---------- 文本统计与处理 ----------

    /** 统计文本字符、中文、单词、数字、行数与 UTF-8 字节数。 */
    public static String countText(String text) {
        String t = text == null ? "" : text;
        int nonBlank = 0;
        int chinese = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!Character.isWhitespace(c)) nonBlank++;
            if (c >= '\u4e00' && c <= '\u9fa5') chinese++;
        }
        String[] lines = t.isEmpty() ? new String[0] : t.split("\\R", -1);
        int nonEmptyLines = 0;
        for (String line : lines) if (!line.trim().isEmpty()) nonEmptyLines++;
        return "总字符数: " + t.length()
                + "\n非空白字符数: " + nonBlank
                + "\n中文字符数: " + chinese
                + "\n英文单词数: " + countMatches(t, Pattern.compile("[A-Za-z]+"))
                + "\n数字串数: " + countMatches(t, Pattern.compile("\\d+"))
                + "\n行数: " + lines.length
                + "\n非空行数: " + nonEmptyLines
                + "\nUTF-8 字节数: " + t.getBytes(StandardCharsets.UTF_8).length;
    }

    /** 按行处理文本；op 不区分大小写，支持 dedup/sort/sortDesc/trim/removeBlankLines/removeSpaces/upper/lower/capitalize/reverse。 */
    public static String processText(String text, String op) {
        if (op == null) throw new IllegalArgumentException("不支持的操作: " + op);
        String t = text == null ? "" : text;
        String[] lines = t.isEmpty() ? new String[0] : t.split("\\R", -1);
        List<String> out = new ArrayList<>();
        switch (op.toLowerCase(Locale.ROOT)) {
            case "dedup":
                out.addAll(new LinkedHashSet<>(Arrays.asList(lines)));
                break;
            case "sort":
                List<String> ascending = new ArrayList<>(Arrays.asList(lines));
                ascending.sort(String.CASE_INSENSITIVE_ORDER);
                out.addAll(ascending);
                break;
            case "sortdesc":
                List<String> descending = new ArrayList<>(Arrays.asList(lines));
                descending.sort(String.CASE_INSENSITIVE_ORDER.reversed());
                out.addAll(descending);
                break;
            case "trim":
                for (String line : lines) out.add(line.trim());
                break;
            case "removeblanklines":
                for (String line : lines) if (!line.trim().isEmpty()) out.add(line);
                break;
            case "removespaces":
                for (String line : lines) out.add(line.replaceAll("\\s+", ""));
                break;
            case "upper":
                for (String line : lines) out.add(line.toUpperCase(Locale.ROOT));
                break;
            case "lower":
                for (String line : lines) out.add(line.toLowerCase(Locale.ROOT));
                break;
            case "capitalize":
                for (String line : lines) {
                    out.add(line.isEmpty() ? line
                            : Character.toUpperCase(line.charAt(0)) + line.substring(1));
                }
                break;
            case "reverse":
                for (String line : lines) out.add(new StringBuilder(line).reverse().toString());
                break;
            default:
                throw new IllegalArgumentException("不支持的操作: " + op);
        }
        return String.join("\n", out);
    }

    // ---------- 进制转换 ----------

    /** 2/8/10/16 进制互转，结果大写，支持正负号与 0x/0b/0o 前缀。 */
    public static String radixConvert(String value, int fromRadix, int toRadix) {
        if (!isSupportedRadix(fromRadix) || !isSupportedRadix(toRadix)) {
            throw new IllegalArgumentException("仅支持 2/8/10/16 进制");
        }
        if (value == null || value.trim().isEmpty()) throw new IllegalArgumentException("数值不能为空");
        String text = value.trim();
        boolean negative = text.startsWith("-");
        if (negative || text.startsWith("+")) text = text.substring(1);
        String lower = text.toLowerCase(Locale.ROOT);
        if (fromRadix == 16 && lower.startsWith("0x")) text = text.substring(2);
        else if (fromRadix == 8 && lower.startsWith("0o")) text = text.substring(2);
        else if (fromRadix == 2 && lower.startsWith("0b")) text = text.substring(2);
        if (text.isEmpty()) throw new IllegalArgumentException("数值不能为空");
        try {
            BigInteger number = new BigInteger(text, fromRadix);
            if (negative) number = number.negate();
            return number.toString(toRadix).toUpperCase(Locale.ROOT);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("非法数字: " + value, e);
        }
    }

    // ---------- 日期差值明细 ----------

    /** 计算两个时间点的差值并逐年/月/日/时/分/秒/毫秒分解。 */
    public static String dateDiffDetail(String text) {
        if (text == null || text.trim().isEmpty()) {
            throw new IllegalArgumentException("请输入两个时间点，用英文或中文分号分隔");
        }
        String[] parts = text.split("[;；]", -1);
        if (parts.length < 2 || parts[0].trim().isEmpty() || parts[1].trim().isEmpty()) {
            throw new IllegalArgumentException("请输入两个时间点，用英文或中文分号分隔");
        }
        LocalDateTime first = parseDiffTime(parts[0]);
        LocalDateTime second = parseDiffTime(parts[1]);
        boolean reversed = second.isBefore(first);
        LocalDateTime start = reversed ? second : first;
        LocalDateTime end = reversed ? first : second;
        long years = ChronoUnit.YEARS.between(start, end);
        LocalDateTime p1 = start.plusYears(years);
        long months = ChronoUnit.MONTHS.between(p1, end);
        LocalDateTime p2 = p1.plusMonths(months);
        long days = ChronoUnit.DAYS.between(p2, end);
        LocalDateTime p3 = p2.plusDays(days);
        long hours = ChronoUnit.HOURS.between(p3, end);
        LocalDateTime p4 = p3.plusHours(hours);
        long minutes = ChronoUnit.MINUTES.between(p4, end);
        LocalDateTime p5 = p4.plusMinutes(minutes);
        long seconds = ChronoUnit.SECONDS.between(p5, end);
        LocalDateTime p6 = p5.plusSeconds(seconds);
        long millis = ChronoUnit.MILLIS.between(p6, end);
        long total = ChronoUnit.MILLIS.between(start, end);
        StringBuilder sb = new StringBuilder();
        sb.append("起始: ").append(DATE_TIME_FMT.format(start)).append('\n');
        sb.append("结束: ").append(DATE_TIME_FMT.format(end)).append('\n');
        if (reversed) sb.append("结束早于开始（已按绝对值计算）\n");
        sb.append("总毫秒数: ").append(total).append('\n');
        sb.append("年: ").append(years).append('\n');
        sb.append("月: ").append(months).append('\n');
        sb.append("日: ").append(days).append('\n');
        sb.append("时: ").append(hours).append('\n');
        sb.append("分: ").append(minutes).append('\n');
        sb.append("秒: ").append(seconds).append('\n');
        sb.append("毫秒: ").append(millis);
        return sb.toString();
    }

    /** 解析日期差输入支持的格式。 */
    private static LocalDateTime parseDiffTime(String raw) {
        String t = raw == null ? "" : raw.trim().replace('T', ' ');
        if (t.isEmpty()) throw new IllegalArgumentException("时间不能为空");
        try {
            if (t.matches("\\d{13}")) {
                return LocalDateTime.ofInstant(Instant.ofEpochMilli(Long.parseLong(t)), ZoneId.systemDefault());
            }
            if (t.matches("\\d{14}")) {
                return LocalDateTime.parse(t, DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
            }
            if (t.matches("\\d{4}-\\d{2}-\\d{2}")) {
                return LocalDate.parse(t, DateTimeFormatter.ofPattern("yyyy-MM-dd")).atStartOfDay();
            }
            if (t.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")) {
                return LocalDateTime.parse(t, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            }
            if (t.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")) {
                return LocalDateTime.parse(t, DATE_TIME_FMT);
            }
        } catch (Throwable e) {
            throw new IllegalArgumentException("时间格式错误: " + raw, e);
        }
        throw new IllegalArgumentException("不支持的时间格式: " + raw);
    }

    // ---------- 转换辅助 ----------

    /** 优先按对象解析，失败再按数组取首元素，保持字段顺序。 */
    private static JSONObject parseJsonObjectOrdered(String json, String label) {
        if (json == null || json.trim().isEmpty()) throw new IllegalArgumentException(label + " 内容为空");
        String t = json.trim();
        try {
            return JSON.parseObject(t, Feature.OrderedField);
        } catch (Throwable ignored) {
            try {
                JSONArray array = JSON.parseArray(t);
                if (array == null || array.isEmpty()) throw new IllegalArgumentException(label + " 内容为空");
                Object first = array.get(0);
                if (!(first instanceof JSONObject)) {
                    throw new IllegalArgumentException(label + " 数组首元素不是对象");
                }
                return (JSONObject) first;
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Throwable e) {
                throw new IllegalArgumentException(label + " 解析失败: " + e.getMessage(), e);
            }
        }
    }

    /** 解析数组或多个连续对象，按出现顺序返回；保持字段顺序。 */
    private static List<JSONObject> parseJsonObjects(String json, String label) {
        if (json == null || json.trim().isEmpty()) throw new IllegalArgumentException(label + " 内容为空");
        String t = json.trim();
        List<JSONObject> objects = new ArrayList<>();
        if (t.startsWith("[")) {
            try {
                for (Object item : JSON.parseArray(t)) {
                    if (item instanceof JSONObject) objects.add((JSONObject) item);
                }
            } catch (Throwable e) {
                throw new IllegalArgumentException(label + " 解析失败: " + e.getMessage(), e);
            }
            if (objects.isEmpty()) throw new IllegalArgumentException(label + " 数组中没有对象元素");
            return objects;
        }
        try {
            objects.add(JSON.parseObject(t, Feature.OrderedField));
            return objects;
        } catch (Throwable ignored) {
        }
        int i = 0;
        while (i < t.length()) {
            while (i < t.length() && t.charAt(i) != '{') i++;
            if (i >= t.length()) break;
            int depth = 0;
            boolean inString = false;
            boolean escaped = false;
            int j = i;
            for (; j < t.length(); j++) {
                char c = t.charAt(j);
                if (inString) {
                    if (escaped) escaped = false;
                    else if (c == '\\') escaped = true;
                    else if (c == '"') inString = false;
                    continue;
                }
                if (c == '"') inString = true;
                else if (c == '{') depth++;
                else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        j++;
                        break;
                    }
                }
            }
            if (depth != 0) throw new IllegalArgumentException(label + " 大括号未闭合");
            try {
                objects.add(JSON.parseObject(t.substring(i, j), Feature.OrderedField));
            } catch (Throwable e) {
                throw new IllegalArgumentException(label + " 解析失败: " + e.getMessage(), e);
            }
            i = j;
        }
        if (objects.isEmpty()) throw new IllegalArgumentException(label + " 中没有对象元素");
        return objects;
    }

    /** 递归生成 Java 类源码，nested 为 true 时输出 static class。 */
    private static String jsonObjectClass(String indent, String className, JSONObject obj,
                                          boolean lombok, boolean nested) {
        List<FieldDef> fields = new ArrayList<>();
        StringBuilder nestedClasses = new StringBuilder();
        for (String key : obj.keySet()) {
            String field = sanitizeJavaIdentifier(key);
            String type = jsonValueType(obj.get(key), capitalize(field), indent + "    ", nestedClasses, lombok);
            fields.add(new FieldDef(field, type, key));
        }
        return renderClass(indent, className, nested, lombok, fields, nestedClasses.toString());
    }

    /** 推断 JSON 值的 Java 类型，对象/数组元素递归生成嵌套类。 */
    private static String jsonValueType(Object value, String hint, String nestedIndent,
                                        StringBuilder nestedClasses, boolean lombok) {
        if (value == null) return "String";
        if (value instanceof String) return "String";
        if (value instanceof Boolean) return "Boolean";
        if (value instanceof Short || value instanceof Integer) return "Integer";
        if (value instanceof Long || value instanceof BigInteger) return "Long";
        if (value instanceof Double || value instanceof Float || value instanceof BigDecimal) return "BigDecimal";
        if (value instanceof JSONObject) {
            String nestedName = sanitizeClassName(hint);
            nestedClasses.append(jsonObjectClass(nestedIndent, nestedName, (JSONObject) value,
                    lombok, true)).append('\n');
            return nestedName;
        }
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            if (array.isEmpty()) return "java.util.List<Object>";
            return "java.util.List<" + jsonValueType(array.get(0), hint + "Item",
                    nestedIndent, nestedClasses, lombok) + ">";
        }
        return "String";
    }

    /** 渲染类源码：lombok 输出 @Data，否则输出 getter/setter。 */
    private static String renderClass(String indent, String className, boolean nested, boolean lombok,
                                      List<FieldDef> fields, String nestedSource) {
        StringBuilder sb = new StringBuilder();
        if (lombok) sb.append(indent).append("@Data\n");
        sb.append(indent).append(nested ? "public static class " : "public class ")
                .append(className).append(" {\n");
        for (FieldDef field : fields) {
            if (!field.name.equals(field.original)) {
                sb.append(indent).append("    @JSONField(name=\"")
                        .append(escapeJava(field.original)).append("\")\n");
            }
            sb.append(indent).append("    private ").append(field.type)
                    .append(" ").append(field.name).append(";\n");
        }
        if (!lombok) {
            for (FieldDef field : fields) {
                String cap = capitalize(field.name);
                sb.append('\n')
                        .append(indent).append("    public ").append(field.type)
                        .append(" get").append(cap).append("() {\n")
                        .append(indent).append("        return ").append(field.name).append(";\n")
                        .append(indent).append("    }\n\n")
                        .append(indent).append("    public void set").append(cap)
                        .append("(").append(field.type).append(" ").append(field.name).append(") {\n")
                        .append(indent).append("        this.").append(field.name)
                        .append(" = ").append(field.name).append(";\n")
                        .append(indent).append("    }\n");
            }
        }
        if (nestedSource != null && !nestedSource.isEmpty()) {
            sb.append('\n').append(nestedSource);
        }
        sb.append(indent).append("}\n");
        return sb.toString();
    }

    /** 递归判断是否存在被清洗过的字段名，决定是否需要 @JSONField import。 */
    private static boolean needsJsonField(JSONObject obj) {
        for (String key : obj.keySet()) {
            if (!sanitizeJavaIdentifier(key).equals(key)) return true;
            Object value = obj.get(key);
            if (value instanceof JSONObject && needsJsonField((JSONObject) value)) return true;
            if (value instanceof JSONArray) {
                for (Object item : (JSONArray) value) {
                    if (item instanceof JSONObject && needsJsonField((JSONObject) item)) return true;
                }
            }
        }
        return false;
    }

    /** 清洗为合法 Java 标识符，关键字追加下划线。 */
    private static String sanitizeJavaIdentifier(String raw) {
        if (raw == null || raw.isEmpty()) return "_";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (i == 0 && !Character.isJavaIdentifierStart(c)) sb.append('_');
            else if (i > 0 && !Character.isJavaIdentifierPart(c)) sb.append('_');
            else sb.append(c);
        }
        String name = sb.toString();
        if (JAVA_KEYWORDS.contains(name)) name = name + "_";
        return name;
    }

    private static String sanitizeClassName(String raw) {
        String name = sanitizeJavaIdentifier(raw);
        if ("_".equals(name)) return "Demo";
        if (Character.isDigit(name.charAt(0))) name = "C" + name;
        return name;
    }

    private static String capitalize(String text) {
        if (text == null || text.isEmpty()) return text;
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String escapeJava(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private static void appendCsvRow(StringBuilder sb, List<String> values, String separator) {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(separator);
            sb.append(csvEscape(values.get(i), separator));
        }
        sb.append('\n');
    }

    private static String csvEscape(String value, String separator) {
        String text = value == null ? "" : value;
        if (text.contains(separator) || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    /** 解析 CREATE TABLE / INSERT INTO 的列名与 SQL 类型。 */
    private static List<String[]> parseSqlColumns(String sql) {
        String s = sql == null ? "" : sql.trim();
        Matcher create = Pattern.compile("\\bcreate\\s+table\\s+(?:if\\s+not\\s+exists\\s+)?[\\w.`\"]+\\s*\\(",
                Pattern.CASE_INSENSITIVE).matcher(s);
        if (create.find()) {
            List<String[]> columns = new ArrayList<>();
            for (String part : splitSqlList(extractBalanced(s, create.end() - 1))) {
                String line = part.trim();
                if (line.isEmpty()) continue;
                String upper = line.toUpperCase(Locale.ROOT);
                if (upper.startsWith("PRIMARY ") || upper.startsWith("UNIQUE ")
                        || upper.startsWith("KEY ") || upper.startsWith("INDEX ")
                        || upper.startsWith("CONSTRAINT ") || upper.startsWith("FOREIGN ")
                        || upper.startsWith("CHECK ")) continue;
                Matcher column = Pattern.compile(
                        "^\\s*[`\"]?([A-Za-z_][\\w$]*)[`\"]?\\s+([A-Za-z]+)\\s*(\\(\\s*(\\d+)\\s*(?:,\\s*\\d+\\s*)?\\))?",
                        Pattern.CASE_INSENSITIVE).matcher(line);
                if (column.find()) {
                    columns.add(new String[]{column.group(1),
                            sqlJavaType(column.group(2).toLowerCase(Locale.ROOT), column.group(4))});
                }
            }
            if (!columns.isEmpty()) return columns;
        }
        Matcher insert = Pattern.compile("\\binsert\\s+into\\s+[\\w.`\"]+\\s*\\(",
                Pattern.CASE_INSENSITIVE).matcher(s);
        if (insert.find()) {
            List<String[]> columns = new ArrayList<>();
            for (String part : splitSqlList(extractBalanced(s, insert.end() - 1))) {
                String name = unquoteSqlIdentifier(part);
                if (!name.isEmpty()) columns.add(new String[]{name, "String"});
            }
            if (!columns.isEmpty()) return columns;
        }
        throw new IllegalArgumentException("SQL 解析失败: 未找到 CREATE TABLE 列定义或 INSERT INTO 列名列表");
    }

    private static String sqlJavaType(String type, String length) {
        if ("tinyint".equals(type) && "1".equals(length)) return "Boolean";
        switch (type) {
            case "int":
            case "integer":
            case "smallint":
            case "tinyint":
            case "mediumint":
                return "Integer";
            case "bigint":
                return "Long";
            case "decimal":
            case "numeric":
            case "money":
                return "BigDecimal";
            case "float":
                return "Float";
            case "double":
                return "Double";
            case "bit":
            case "bool":
            case "boolean":
                return "Boolean";
            case "date":
            case "datetime":
            case "timestamp":
                return "java.util.Date";
            case "blob":
            case "binary":
            case "varbinary":
                return "byte[]";
            default:
                return "String";
        }
    }

    private static String sqlColumnToField(String column) {
        String[] parts = unquoteSqlIdentifier(column).split("[_\\-\\s]+");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty()) continue;
            String part = parts[i].toLowerCase(Locale.ROOT);
            if (i == 0) sb.append(part);
            else sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        String field = sanitizeJavaIdentifier(sb.toString());
        return "_".equals(field) ? "field" : field;
    }

    private static String unquoteSqlIdentifier(String raw) {
        String text = raw == null ? "" : raw.trim();
        while (text.startsWith("`") || text.startsWith("\"")) text = text.substring(1);
        while (text.endsWith("`") || text.endsWith("\"")) text = text.substring(0, text.length() - 1);
        int dot = text.lastIndexOf('.');
        if (dot >= 0) text = text.substring(dot + 1);
        return text;
    }

    /** 按顶层逗号切分 SQL 列表，忽略引号内与括号内的逗号。 */
    private static List<String> splitSqlList(String text) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuote = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'') {
                current.append(c);
                if (inQuote && i + 1 < text.length() && text.charAt(i + 1) == '\'') {
                    current.append(text.charAt(++i));
                } else {
                    inQuote = !inQuote;
                }
                continue;
            }
            if (!inQuote) {
                if (c == '(') depth++;
                else if (c == ')') depth--;
                else if (c == ',' && depth == 0) {
                    parts.add(current.toString().trim());
                    current.setLength(0);
                    continue;
                }
            }
            current.append(c);
        }
        if (current.length() > 0) parts.add(current.toString().trim());
        return parts;
    }

    /** 取配对括号内的内容，忽略引号内的括号。 */
    private static String extractBalanced(String text, int openIndex) {
        int close = balancedEnd(text, openIndex);
        return text.substring(openIndex + 1, close);
    }

    private static int balancedEnd(String text, int openIndex) {
        int depth = 0;
        boolean inQuote = false;
        for (int i = openIndex; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'') {
                if (inQuote && i + 1 < text.length() && text.charAt(i + 1) == '\'') {
                    i++;
                    continue;
                }
                inQuote = !inQuote;
                continue;
            }
            if (inQuote) continue;
            if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0) return i;
            }
        }
        throw new IllegalArgumentException("SQL 括号未闭合");
    }

    private static int findSqlKeyword(String text, int from, String keyword) {
        Matcher matcher = Pattern.compile("\\b" + keyword + "\\b", Pattern.CASE_INSENSITIVE).matcher(text);
        return matcher.find(from) ? matcher.start() : -1;
    }

    /** SQL 字面量转 JSON 值：字符串去引号、数字保持数字、NULL 为 null。 */
    private static Object sqlValue(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) return "";
        if (text.equalsIgnoreCase("NULL")) return null;
        if (text.length() >= 2 && text.charAt(0) == '\'' && text.charAt(text.length() - 1) == '\'') {
            return text.substring(1, text.length() - 1).replace("''", "'");
        }
        try {
            if (text.matches("[+-]?\\d+")) return Long.valueOf(text);
            if (text.matches("[+-]?(?:\\d+\\.\\d*|\\.\\d+|\\d+(?:\\.\\d*)?[eE][+-]?\\d+)")) {
                return new BigDecimal(text);
            }
        } catch (NumberFormatException ignored) {
            // 超出范围时按字符串保留
        }
        return text;
    }

    /** 整数部分转人民币大写，按四位一节处理连续零。 */
    private static String integerToRmb(String number) {
        if ("0".equals(number)) return "零";
        StringBuilder sb = new StringBuilder();
        boolean pendingZero = false;
        int n = number.length();
        for (int i = 0; i < n; i++) {
            int digit = number.charAt(i) - '0';
            int position = n - i - 1;
            if (digit == 0) {
                pendingZero = true;
                continue;
            }
            if (pendingZero) {
                sb.append("零");
                pendingZero = false;
            }
            sb.append(RMB_DIGITS[digit]).append(RMB_UNITS[position % 4]);
            int section = position / 4;
            if (section > 0 && section < RMB_SECTIONS.length) sb.append(RMB_SECTIONS[section]);
        }
        return sb.toString();
    }

    private static int countMatches(String text, Pattern pattern) {
        Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) count++;
        return count;
    }

    private static boolean isSupportedRadix(int radix) {
        return radix == 2 || radix == 8 || radix == 10 || radix == 16;
    }

    /**
     * 轻量 JSON 扫描器：一遍扫描完成合法性校验与格式化/压缩，保留原始数字字面量与键顺序。
     * 不依赖任何第三方 jar，解析失败时抛出带位置的中文异常。
     */
    private static final class JsonFormatter {
        private final String src;
        private final int indent;
        private final boolean pretty;
        private final StringBuilder out = new StringBuilder();
        private int pos;

        JsonFormatter(String src, int indent, boolean pretty) {
            this.src = src;
            this.indent = indent;
            this.pretty = pretty;
        }

        String format() {
            skipWs();
            if (pos >= src.length()) throw new IllegalArgumentException("JSON 内容为空");
            parseValue(0);
            skipWs();
            if (pos < src.length()) {
                throw new IllegalArgumentException("JSON 结尾存在多余字符(位置 " + pos + ")");
            }
            return out.toString();
        }

        private void skipWs() {
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++;
                else break;
            }
        }

        private void newline(int level) {
            if (!pretty) return;
            out.append('\n');
            for (int i = 0; i < level * indent; i++) out.append(' ');
        }

        private void parseValue(int level) {
            skipWs();
            if (pos >= src.length()) throw new IllegalArgumentException("JSON 意外结束，缺少值");
            char c = src.charAt(pos);
            if (c == '{') {
                parseObject(level);
            } else if (c == '[') {
                parseArray(level);
            } else if (c == '"') {
                parseString();
            } else if (c == 't') {
                parseLiteral("true");
            } else if (c == 'f') {
                parseLiteral("false");
            } else if (c == 'n') {
                parseLiteral("null");
            } else if (c == '-' || (c >= '0' && c <= '9')) {
                parseNumber();
            } else {
                throw new IllegalArgumentException("非法 JSON 字符 '" + c + "'(位置 " + pos + ")");
            }
        }

        private void parseObject(int level) {
            out.append('{');
            pos++;
            skipWs();
            if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                out.append('}');
                return;
            }
            boolean first = true;
            while (true) {
                skipWs();
                if (pos >= src.length() || src.charAt(pos) != '"') {
                    throw new IllegalArgumentException("对象的键必须是字符串(位置 " + pos + ")");
                }
                if (!first) out.append(',');
                newline(level + 1);
                parseString();
                skipWs();
                if (pos >= src.length() || src.charAt(pos) != ':') {
                    throw new IllegalArgumentException("键后缺少 ':'(位置 " + pos + ")");
                }
                out.append(':');
                if (pretty) out.append(' ');
                pos++;
                parseValue(level + 1);
                first = false;
                skipWs();
                if (pos >= src.length()) throw new IllegalArgumentException("对象未闭合，缺少 '}'");
                char d = src.charAt(pos);
                if (d == ',') {
                    pos++;
                    continue;
                }
                if (d == '}') {
                    pos++;
                    newline(level);
                    out.append('}');
                    return;
                }
                throw new IllegalArgumentException("对象中存在非法字符 '" + d + "'(位置 " + pos + ")");
            }
        }

        private void parseArray(int level) {
            out.append('[');
            pos++;
            skipWs();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                out.append(']');
                return;
            }
            boolean first = true;
            while (true) {
                skipWs();
                if (!first) out.append(',');
                newline(level + 1);
                parseValue(level + 1);
                first = false;
                skipWs();
                if (pos >= src.length()) throw new IllegalArgumentException("数组未闭合，缺少 ']'");
                char d = src.charAt(pos);
                if (d == ',') {
                    pos++;
                    continue;
                }
                if (d == ']') {
                    pos++;
                    newline(level);
                    out.append(']');
                    return;
                }
                throw new IllegalArgumentException("数组中存在非法字符 '" + d + "'(位置 " + pos + ")");
            }
        }

        private void parseString() {
            if (pos >= src.length() || src.charAt(pos) != '"') {
                throw new IllegalArgumentException("缺少字符串起始引号");
            }
            out.append('"');
            pos++;
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                out.append(c);
                if (c == '"') return;
                if (c == '\\') {
                    if (pos >= src.length()) throw new IllegalArgumentException("字符串转义未完成");
                    char e = src.charAt(pos++);
                    out.append(e);
                    if (e == 'u') {
                        for (int i = 0; i < 4; i++) {
                            if (pos >= src.length()) throw new IllegalArgumentException("\\u 转义不完整");
                            char h = src.charAt(pos++);
                            if (!isHex(String.valueOf(h))) {
                                throw new IllegalArgumentException("\\u 转义含非法十六进制字符");
                            }
                            out.append(h);
                        }
                    } else if ("\"\\/bfnrt".indexOf(e) < 0) {
                        throw new IllegalArgumentException("非法转义字符 '\\" + e + "'");
                    }
                } else if (c == '\n' || c == '\r') {
                    throw new IllegalArgumentException("字符串中不能包含未转义的换行");
                }
            }
            throw new IllegalArgumentException("字符串缺少结束引号");
        }

        private void parseLiteral(String lit) {
            if (!src.startsWith(lit, pos)) {
                throw new IllegalArgumentException("非法字面量(位置 " + pos + ")");
            }
            out.append(lit);
            pos += lit.length();
        }

        private void parseNumber() {
            int start = pos;
            if (src.charAt(pos) == '-') pos++;
            if (pos >= src.length()) throw new IllegalArgumentException("数字不完整");
            if (src.charAt(pos) == '0') {
                pos++;
            } else if (src.charAt(pos) >= '1' && src.charAt(pos) <= '9') {
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            } else {
                throw new IllegalArgumentException("非法数字(位置 " + pos + ")");
            }
            if (pos < src.length() && src.charAt(pos) == '.') {
                pos++;
                if (pos >= src.length() || !Character.isDigit(src.charAt(pos))) {
                    throw new IllegalArgumentException("小数点后缺少数字");
                }
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) pos++;
                if (pos >= src.length() || !Character.isDigit(src.charAt(pos))) {
                    throw new IllegalArgumentException("指数部分缺少数字");
                }
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) pos++;
            }
            out.append(src, start, pos);
        }
    }
}
