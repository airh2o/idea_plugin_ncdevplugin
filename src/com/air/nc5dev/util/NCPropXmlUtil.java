package com.air.nc5dev.util;

import com.air.nc5dev.util.idea.ProjectUtil;
import com.air.nc5dev.vo.NCDataSourceVO;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import org.jetbrains.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/***
 *     NC 的prop.xml工具类，提供数据源读取 修改等     <br>
 *           <br>
 *           <br>
 *          <br>
 * @author air Email: 209308343@qq.com
 * @version NC505, JDK1.5+, V1.0
 * @date 2019/12/25 0025 9:34
 * @project
 */
public class NCPropXmlUtil {
    /***** prop.xml 默认的相对NC HOME位置 ***/
    public static final String DEFUAL_NC_PROP_PATH =
            File.separatorChar + "ierp" + File.separatorChar + "bin" + File.separatorChar + "prop.xml";
    /****  配置的 数据源列表 ****/
    private static List<NCDataSourceVO> dataSourceVOS;

    /***
     *    是否 数据源为空，true空！       <br>
     *     1.还没有读取数据源       <br>
     *     2.读取了 但是xml里是空的     <br>
     *           <br>
     * @author air Email: 209308343@qq.com
     * @date 2019/12/25 0025 9:36
     * @Param []
     * @return boolean
     */
    public static final boolean isDataSourceEmpty() {
        init(null);

        return null == dataSourceVOS || dataSourceVOS.isEmpty();
    }

    public static void init(Project project) {
        if (project != null) {
            ProjectUtil.setProject(project);
        }

        loadConfFromFile(ProjectNCConfigUtil.getNCHomePath());
    }

    /***
     *    获取第几个 数据源       <br>
     *           <br>
     *           <br>
     *           <br>
     * @author air Email: 209308343@qq.com
     * @date 2019/12/25 0025 9:38
     * @Param [index]
     * @return com.air.nc5dev.vo.NCDataSourceVO 获取不到返回null
     */
    public static final NCDataSourceVO get(final int index) {
        if (isDataSourceEmpty()) {
            return null;
        }

        if (index < 0 || index >= dataSourceVOS.size()) {
            return null;
        }

        return dataSourceVOS.get(index);
    }

    /***
     *    获取 指定数据源名字的 数据源       <br>
     *           <br>
     *           <br>
     *           <br>
     * @author air Email: 209308343@qq.com
     * @date 2019/12/25 0025 9:38
     * @Param [dataSourceName]
     * @return com.air.nc5dev.vo.NCDataSourceVO 获取不到返回null
     */
    public static final NCDataSourceVO get(final String dataSourceName) {
        if (isDataSourceEmpty()) {
            return null;
        }

        return stream().filter(e -> {
            return e.getDataSourceName().equals(dataSourceName);
        }).findFirst().orElse(null);
    }

    /***
     *    获得数据源操作流       <br>
     *           <br>
     *           <br>
     *           <br>
     * @author air Email: 209308343@qq.com
     * @date 2019/12/25 0025 9:40
     * @Param []
     * @return java.util.stream.DoubleStream
     */
    public static final Stream<NCDataSourceVO> stream() {
        init(null);

        return dataSourceVOS.stream();
    }

    /***
     *     增加一个数据源      <br>
     *           <br>
     *           <br>
     *           <br>
     * @author air Email: 209308343@qq.com
     * @date 2019/12/25 0025 9:41
     * @Param [ds]
     * @return void
     */
    public static void add(NCDataSourceVO ds) {
        init(null);

        if (null == dataSourceVOS) {
            dataSourceVOS = new ArrayList<>();
        }

        dataSourceVOS.add(ds);
    }

    /**
     * 获得 NC HOME中 prop.xml 文件路径
     *
     * @return 没设置NCHOME或者文件不存在返回null
     */
    public static final File getPropFile(@Nullable String ncHome) {
        if (StringUtil.isEmpty(ProjectNCConfigUtil.getNCHomePath())) {
            return null;
        }
        File ncHomeFile = null;

        if (StringUtil.notEmpty(ncHome)) {
            ncHomeFile = new File(ncHome);
        } else {
            ncHomeFile = ProjectNCConfigUtil.getNCHome();
        }

        if (!ncHomeFile.exists() || !ncHomeFile.isDirectory()) {
            Messages.showErrorDialog(ProjectUtil.getDefaultProject(), ncHomeFile.getPath() + " NC Home不存在！", "读取NC" +
                    "数据配置错误");
            return null;
        }

        final String propPath =
                StringUtil.isEmpty(ProjectNCConfigUtil.getConfigValue(ProjectNCConfigUtil.KEY_PROJECT_NC_CONFIG_PROP_PATH))
                        ? DEFUAL_NC_PROP_PATH :
                        ProjectNCConfigUtil.getConfigValue(ProjectNCConfigUtil.KEY_PROJECT_NC_CONFIG_PROP_PATH);

        File prop = new File(ncHomeFile, propPath);
        if (!prop.exists() && !prop.isFile()) {
            Messages.showErrorDialog(ProjectUtil.getDefaultProject(), prop.getPath() + " 配置文件不存在！", "读取NC数据配置错误");
            return null;
        }

        return prop;
    }

    /**
     * 从prop文件中 重新读取数据源信息
     */
    public static final void loadConfFromFile(@Nullable String ncHome) {
        NCPropXmlUtil.dataSourceVOS = readDataSources(ncHome, getPropFile(ncHome), ProjectUtil.getProject());
    }

    // 按传入工程读取 NC HOME 和 prop.xml，允许后台查询使用正确的工程配置。
    // Read NC HOME and prop.xml from the supplied project so background lookups use the right configuration.
    public static List<NCDataSourceVO> readDataSources(Project project) {
        String home = ProjectNCConfigUtil.getNCHomePath(project);
        if (StringUtil.isBlank(home)) return Collections.emptyList();
        String propPath = ProjectNCConfigUtil.getConfigValue(project,
                ProjectNCConfigUtil.KEY_PROJECT_NC_CONFIG_PROP_PATH, DEFUAL_NC_PROP_PATH);
        return readDataSources(home, new File(home, propPath), project);
    }

    private static List<NCDataSourceVO> readDataSources(String ncHome, File propFile, Project project) {
        List<NCDataSourceVO> sources = new ArrayList<>();
        if (propFile == null || !propFile.isFile()) return sources;
        Document document = XmlUtil.xmlFile2Document2(propFile);
        Element root = document.getDocumentElement();
        NodeList dataSources = root.getElementsByTagName("dataSource");
        for (int i = 0; i < dataSources.getLength(); i++) {
            Element element = (Element) dataSources.item(i);
            sources.add(new NCDataSourceVO(ncHome, element, root, project));
        }
        return sources;
    }

    public static String getDefaultDataSourceName(Project project) {
        return ProjectNCConfigUtil.getConfigValue(project, ProjectNCConfigUtil.KEY_DEFAULT_DATA_SOURCE);
    }

    public static int getDefaultDataSourceIndex(Project project, List<NCDataSourceVO> sources) {
        if (sources == null || sources.isEmpty()) return -1;
        // 名称可跨 prop.xml 排序变化恢复，旧配置仍可按索引读取。 Restore by name after reordering, with legacy index fallback.
        String name = getDefaultDataSourceName(project);
        if (StringUtil.isNotBlank(name)) {
            for (int i = 0; i < sources.size(); i++) {
                if (Objects.equals(name, sources.get(i).getDataSourceName())) return i;
            }
            return -1;
        }
        int index = ConvertUtil.toInt(ProjectNCConfigUtil.getConfigValue(project, "data_source_index"), 0);
        return index >= 0 && index < sources.size() ? index : 0;
    }

    public static NCDataSourceVO getDataSource(Project project, int index) {
        if (index < 0) return null;
        List<NCDataSourceVO> sources = readDataSources(project);
        return index < sources.size() ? sources.get(index) : null;
    }

    /**
     * 把数据源信息最新的情况 写入到 prop.xml
     */
    public static final void saveDataSources() {
        final File propFile = getPropFile(ProjectNCConfigUtil.getNCHomePath());
        final Document document = XmlUtil.xmlFile2Document2(propFile);
        final Element root = document.getDocumentElement();
        NodeList dataSources = root.getElementsByTagName("dataSource");
        ArrayList<Node> dataSourceNodes = new ArrayList<>();
        for (int i = 0; i < dataSources.getLength(); i++) {
            dataSourceNodes.add(dataSources.item(i));
        }
        dataSourceNodes.forEach(node -> root.removeChild(node));
        dataSourceVOS.forEach(ds -> {
            Element dataSource = document.createElement("dataSource");
            Element dataSourceName = document.createElement("dataSourceName");
            dataSourceName.setTextContent(ds.getDataSourceName());
            dataSource.appendChild(dataSourceName);

            Element oidMark = document.createElement("oidMark");
            oidMark.setTextContent(ds.getOidMark());
            dataSource.appendChild(oidMark);

            Element databaseUrl = document.createElement("databaseUrl");
            databaseUrl.setTextContent(ds.getDatabaseUrl());
            dataSource.appendChild(databaseUrl);

            Element user = document.createElement("user");
            user.setTextContent(ds.getUser());
            dataSource.appendChild(user);

            Element password = document.createElement("password");
            password.setTextContent(ds.getPassword());
            dataSource.appendChild(password);

            Element driverClassName = document.createElement("driverClassName");
            driverClassName.setTextContent(ds.getDriverClassName());
            dataSource.appendChild(driverClassName);

            Element databaseType = document.createElement("databaseType");
            databaseType.setTextContent(ds.getDatabaseType());
            dataSource.appendChild(databaseType);

            Element maxCon = document.createElement("maxCon");
            maxCon.setTextContent(ds.getMaxCon());
            dataSource.appendChild(maxCon);

            Element minCon = document.createElement("minCon");
            minCon.setTextContent(ds.getMinCon());
            dataSource.appendChild(minCon);

            Element dataSourceClassName = document.createElement("dataSourceClassName");
            dataSourceClassName.setTextContent(ds.getDataSourceClassName());
            dataSource.appendChild(dataSourceClassName);

            Element xaDataSourceClassName = document.createElement("xaDataSourceClassName");
            xaDataSourceClassName.setTextContent(ds.getXaDataSourceClassName());
            dataSource.appendChild(xaDataSourceClassName);

            Element conIncrement = document.createElement("conIncrement");
            conIncrement.setTextContent(ds.getConIncrement());
            dataSource.appendChild(conIncrement);

            Element conInUse = document.createElement("conInUse");
            conInUse.setTextContent(ds.getConInUse());
            dataSource.appendChild(conInUse);

            Element conIdle = document.createElement("conIdle");
            conIdle.setTextContent(ds.getConIdle());
            dataSource.appendChild(conIdle);

            Element isBase = document.createElement("isBase");
            isBase.setTextContent(ds.getIsBase());
            dataSource.appendChild(isBase);

            root.appendChild(dataSource);
        });

        try {
            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            // 换行
            transformer.setOutputProperty(OutputKeys.INDENT, "YES");
            // 文档字符编码
            transformer.setOutputProperty(OutputKeys.ENCODING, "utf-8");
            // 可随意指定文件的后缀,效果一样,但xml比较好解析,比如: E:\\person.txt等
            transformer.transform(new DOMSource(document), new StreamResult(propFile));
        } catch (TransformerException e) {
            e.printStackTrace();
            Messages.showErrorDialog(ProjectUtil.getDefaultProject(), e.toString(), "更新NC 数据源配置文件错误");
        }
    }

    @Deprecated
    public static List<NCDataSourceVO> getDataSourceVOS() {
        init(null);

        return dataSourceVOS;
    }

    public static List<NCDataSourceVO> getDataSourceVOS(Project project) {
        init(project);

        return dataSourceVOS;
    }

    private NCPropXmlUtil() {
        throw new RuntimeException("cannot instance Util Class!");
    }

}
