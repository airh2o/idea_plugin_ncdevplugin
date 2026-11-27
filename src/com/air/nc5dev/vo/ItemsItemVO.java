package com.air.nc5dev.vo;

import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.util.ExceptionUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.V;
import com.air.nc5dev.util.XmlUtil;
import com.air.nc5dev.util.idea.LogUtil;
import com.google.common.collect.Maps;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import lombok.Builder;
import lombok.Data;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * items.xml 里的一个表
 * <br>
 * <br>
 * <br>
 *
 * @author 唐粟 Email:209308343@qq.com
 * @date 2021/11/16 0016 11:35
 * @project
 * @Version
 */
@Data
@Builder
public class ItemsItemVO {
    public String itemKey;
    public String itemName;
    public String itemRule;
    public String sysField;
    public String corpField;
    public String grpField;
    public String fixedWhere;
    public String sql;
    public String schema;

    public static List<ItemsItemVO> read(Connection connection, File xml, Project project, Module module) {
        List<ItemsItemVO> vs = read0(connection, xml, project, module);
        // vs.addAll(read0(new File(xml.getParentFile(), "items_idea.xml"), project, module));
        return vs;
    }

    // 预览原始声明，不连接数据库，也不运行 varBySql。 Preview declarations without a connection or variable queries.
    public static List<ItemsItemVO> readDeclared(File xml) throws IOException {
        Document document = readConfigDocument(xml);
        NodeList items = document.getElementsByTagName("item");
        List<ItemsItemVO> rows = new ArrayList<>(items.getLength());
        for (int index = 0; index < items.getLength(); index++) rows.add(declaredItem(items.item(index), null));
        return rows;
    }

    private static Document readConfigDocument(File xml) throws IOException {
        try {
            // 配置只需要本地声明，禁止解析外部实体。 These configs only need local declarations.
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            return builder.parse(xml);
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("无法读取脚本配置 " + xml.getName() + "：" + e.getMessage(), e);
        }
    }

    private static ItemsItemVO declaredItem(Node node, String schema) {
        return ItemsItemVO.builder()
                .itemKey(getValueIfull2EmtpyStr(node, "itemKey"))
                .itemName(getValueTwo(node, "itemName", "itemKey"))
                .itemRule(getValueTwo(node, "itemRule", "itemKey"))
                .sysField(getValueIfull2EmtpyStr(node, "sysField"))
                .corpField(getValueIfull2EmtpyStr(node, "corpField"))
                .grpField(getValueIfull2EmtpyStr(node, "grpField"))
                .fixedWhere(getValueIfull2EmtpyStr(node, "fixedWhere"))
                .sql(getValueIfull2EmtpyStr(node, "sql"))
                .schema(schema).build();
    }

    private static List<ItemsItemVO> read0(Connection connection, File xml, Project project, Module module) {
        if (!xml.isFile()) {
            return new ArrayList<>();
        }

        HashMap<String, String> vars = Maps.newHashMap();
        vars.put("date", V.nowDate());
        vars.put("datetime", V.nowDateTime());
        vars.put("project", project.getName());
        vars.put("module", module.getName());

        Document doc;
        try {
            doc = readConfigDocument(xml);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }

        String schema = null;
        NodeList env = doc.getElementsByTagName("env");
        if (env != null && env.getLength() > 0) {
            Element e = (Element) env.item(0);
            NodeList schemaNode = e.getElementsByTagName("schema");
            if (schemaNode != null && schemaNode.getLength() > 0) {
                Element schemaItem = (Element) schemaNode.item(0);
                schema = schemaItem.getTextContent();
            }
        }

        //读取自定义变量
        Map<String, String> varNodeMap = new HashMap<>();
        Map<String, Element> varSqlNodeMap = new HashMap<>();

        NodeList varsList = doc.getElementsByTagName("vars");
        if (varsList != null && varsList.getLength() > 0) {
            for (int i = 0; i < varsList.getLength(); i++) {
                Node varsNode = varsList.item(i);
                NodeList varList = ((Element) varsNode).getElementsByTagName("var");
                if (varList != null && varList.getLength() > 0) {
                    for (int y = 0; y < varList.getLength(); y++) {
                        Element node = (Element) varList.item(y);
                        if (StringUtil.isBlank(node.getAttribute("name"))) {
                            continue;
                        }
                        varNodeMap.put(node.getAttribute("name"), node.getTextContent());
                    }
                }

                NodeList varSqlList = ((Element) varsNode).getElementsByTagName("varBySql");
                if (varSqlList != null && varSqlList.getLength() > 0) {
                    for (int y = 0; y < varSqlList.getLength(); y++) {
                        Element node = (Element) varSqlList.item(y);
                        if (StringUtil.isBlank(node.getAttribute("name"))) {
                            continue;
                        }
                        varSqlNodeMap.put(node.getAttribute("name"), node);
                    }
                }
            }
        }

        //读取自定义变量
        for (String key : varNodeMap.keySet()) {
            vars.put(key, varNodeMap.get(key));
        }

        //var可能本身也有变量
        Set<String> keys = vars.keySet();
        for (String key : keys) {
            String t = vars.get(key);
            for (String key2 : keys) {
                t = StrUtil.replace(t, "{" + key2 + "}", vars.get(key2));
            }
            vars.put(key, t);
        }

        HashMap<String, String> varsFinal = Maps.newHashMap();

        //执行varSql公式
        Statement st = null;
        ResultSet rs = null;
        try {
            st = connection.createStatement();

            for (String key : varSqlNodeMap.keySet()) {
                Element sqlele = varSqlNodeMap.get(key);
                String sql = sqlele.getTextContent();
                for (String key2 : keys) {
                    sql = StrUtil.replace(sql, "{" + key2 + "}", vars.get(key2));
                }

                try {
                    rs = st.executeQuery(sql);
                    ArrayList<String> vs = new ArrayList<>();
                    while (rs.next()) {
                        String v = StringUtil.of(rs.getObject(1));
                        vs.add(v);
                    }

                    StringBuilder fv = new StringBuilder(1000);
                    String join = sqlele.getAttribute("join");
                    String itemwarp = sqlele.getAttribute("itemwarp");
                    boolean first = true;
                    for (String v : vs) {
                        if (!first) {
                            fv.append(join);
                        }
                        fv.append(itemwarp).append(v).append(itemwarp);
                        first = false;
                    }

                    vars.put(key, fv.toString());
                    varsFinal.put(key, fv.toString());
                } finally {
                    IoUtil.close(rs);
                }
            }
        } catch (SQLException e) {
            LogUtil.error("解析varsql标签错误", e);
        } finally {
            IoUtil.close(st);
        }

        //再次执行var标签，防止他用到了 varsql
        for (String key : keys) {
            String t = vars.get(key);
            for (String key2 : keys) {
                t = StrUtil.replace(t, "{" + key2 + "}", vars.get(key2));
            }
            varsFinal.put(key, t);
        }

        vars = null;

        //
        NodeList is = doc.getElementsByTagName("item");
        if (is == null || is.getLength() < 1) {
            return new ArrayList<>();
        }

        List<ItemsItemVO> vs = new ArrayList<>(is.getLength() << 1);

        for (int i = 0; i < is.getLength(); i++) {
            ItemsItemVO e = declaredItem(is.item(i), schema);

            //处理变量填充
            for (String key : keys) {
                e.setItemKey(StrUtil.replace(e.getItemKey(), "{" + key + "}", varsFinal.get(key)));
                e.setItemName(StrUtil.replace(e.getItemName(), "{" + key + "}", varsFinal.get(key)));
                e.setItemRule(StrUtil.replace(e.getItemRule(), "{" + key + "}", varsFinal.get(key)));
                e.setSysField(StrUtil.replace(e.getSysField(), "{" + key + "}", varsFinal.get(key)));
                e.setCorpField(StrUtil.replace(e.getCorpField(), "{" + key + "}", varsFinal.get(key)));
                e.setGrpField(StrUtil.replace(e.getGrpField(), "{" + key + "}", varsFinal.get(key)));
                e.setFixedWhere(StrUtil.replace(e.getFixedWhere(), "{" + key + "}", varsFinal.get(key)));
                e.setSql(StrUtil.replace(e.getSql(), "{" + key + "}", varsFinal.get(key)));
                e.setSchema(StrUtil.replace(e.getSchema(), "{" + key + "}", varsFinal.get(key)));
            }

            vs.add(e);
        }

        return vs;
    }

    public static String getValueTwo(Node n, String nodeName, String ifblackKey) {
        String v = getValue(n, nodeName);
        if (StringUtil.isBlank(v)) {
            return getValueIfull2EmtpyStr(n, ifblackKey);
        }
        return v;
    }

    public static String getValue(Node n, String nodeName, String ifblack) {
        String v = getValue(n, nodeName);
        if (StringUtil.isBlank(v)) {
            return ifblack;
        }
        return v;
    }

    public static String getValueIfull2EmtpyStr(Node n, String nodeName) {
        String v = getValue(n, nodeName);
        if (v == null) {
            return "";
        }
        return v;
    }

    public static String getValue(Node n, String nodeName) {
        if (n == null) {
            return null;
        }

        NodeList ns = n.getChildNodes();
        if (ns == null || ns.getLength() < 1) {
            return null;
        }

        for (int i = 0; i < ns.getLength(); i++) {
            Node t = ns.item(i);
            if (t.getNodeName().equals(nodeName)) {
                return t.getTextContent();
            }
        }

        return null;
    }
}
