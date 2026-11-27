package com.air.nc5dev.util;

import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.exception.BadHanyuPinyinOutputFormatCombination;

import java.io.StringReader;
import java.io.StringWriter;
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
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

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
