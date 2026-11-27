package com.air.nc5dev.util.meta.database;

import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.jdbc.resulthandel.ArrayListMapResultSetExtractor;
import com.air.nc5dev.util.jdbc.resulthandel.VOArrayListResultSetExtractor;
import com.air.nc5dev.util.meta.consts.DataTypeStyleConverter;
import com.air.nc5dev.util.meta.consts.PropertyDataTypeEnum;
import com.air.nc5dev.util.meta.consts.VisibilityConverter;
import com.air.nc5dev.vo.meta.PropertyDTO;
import lombok.Data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * <br>
 * <br>
 * <br>
 *
 * @author 唐粟 Email:209308343@qq.com 微信yongyourj
 * @date 2023/10/19 0019 12:13
 * @project
 * @Version
 */
@Data
public class QueryPropertyVOListUtil {
    private static final Set<String> FLAG_COLUMNS = Set.of("isactive", "hided", "nullable", "readonly", "fixedlength",
            "calculation", "isauthen", "customattr", "notserialize", "dynamicattr", "accesspower", "industrychanged",
            "issource", "isauthorization", "forlocale", "isdefaultdimensionattribute", "isdefaultmeasureattribute",
            "isfeature", "isglobalization", "iskey", "isshare");

    Connection con = null;

    public QueryPropertyVOListUtil(Connection con) {
        this.con = con;
    }

    /**
     * @param componentid md_class 的 id
     * @return
     * @throws SQLException
     */
    public List<PropertyDTO> queryVOs(String classid) throws SQLException {
        PreparedStatement st = null;
        ResultSet rs = null;
        try {
            st = con.prepareStatement("select * from md_property where classid=?");

            st.setObject(1, classid);

            rs = st.executeQuery();

            // 旧 NC 列名不同。只补显示信息，保留数据库中的可空、只读、计算属性等标记。
            // Normalize legacy column aliases and fill display metadata without resetting stored flags.
            VOArrayListResultSetExtractor<PropertyDTO> extractor =
                    new VOArrayListResultSetExtractor<>(PropertyDTO.class);
            List<PropertyDTO> fields = new ArrayList<>();
            for (Map<String, Object> row : new ArrayListMapResultSetExtractor().extractData(rs)) {
                Map<String, Object> columns = new LinkedHashMap<>();
                row.forEach((key, value) -> columns.put(key.toLowerCase(Locale.ROOT), value));
                alias(columns, "attrlength", "length");
                alias(columns, "attrsequence", "sequence");
                alias(columns, "nullable", "isnullable");
                alias(columns, "readonly", "isreadonly");
                alias(columns, "fieldname", "columnname");
                alias(columns, "dynamicattr", "dynamic");
                // Oracle 和部分旧驱动用 0/1 返回布尔值，先转换再交给 VO 映射。
                // Normalize 0/1 flags from Oracle and legacy drivers before mapping them to Boolean properties.
                FLAG_COLUMNS.forEach(key -> columns.computeIfPresent(key, (name, value) -> jdbcFlag(value)));
                Object style = columns.get("datatypestyle");
                if (style instanceof String && !((String) style).trim().matches("\\d+")) {
                    columns.put("datatypestyle", new DataTypeStyleConverter().getConvertResult((String) style));
                }
                PropertyDTO field = extractor.extractOneRow(columns);
                PropertyDataTypeEnum type = PropertyDataTypeEnum.ofType(field.getDataType());
                if (type != null) {
                    if (blank(field.getDbtype())) field.setDbtype(type.getDbtype());
                    if (blank(field.getFieldType())) field.setFieldType(type.getFieldType());
                    if (blank(field.getTypeName())) field.setTypeName(type.getTypeName());
                    if (blank(field.getTypeDisplayName())) field.setTypeDisplayName(type.getTypeDisplayName());
                }
                if (blank(field.getFieldName())) field.setFieldName(field.getName());
                field.setDataTypeStyleName(new DataTypeStyleConverter().getConvertBefor(field.getDataTypeStyle()));
                field.setVisibilityName(new VisibilityConverter().getNameOfVisibility(field.getVisibility()));
                fields.add(field);
            }

            return fields;
        } finally {
            IoUtil.close(rs);
            IoUtil.close(st);
        }
    }

    private static void alias(Map<String, Object> columns, String current, String legacy) {
        if (columns.get(current) == null && columns.get(legacy) != null) columns.put(current, columns.get(legacy));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static Object jdbcFlag(Object value) {
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        if (value instanceof String) {
            String flag = ((String) value).trim().toLowerCase(Locale.ROOT);
            if (Set.of("y", "t", "1").contains(flag)) return true;
            if (Set.of("n", "f", "0").contains(flag)) return false;
        }
        return value;
    }
}
