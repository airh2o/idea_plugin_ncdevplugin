package com.air.nc5dev.util.meta.database;

import com.air.nc5dev.util.CollUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.jdbc.resulthandel.VOArrayListResultSetExtractor;
import com.air.nc5dev.vo.meta.ClassDTO;
import lombok.Data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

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
public class QueryClassVOListUtil {
    Connection con = null;

    public QueryClassVOListUtil(Connection con) {
        this.con = con;
    }

    /**
     * @param componentid md_component的id
     * @return
     * @throws SQLException
     */
    public List<ClassDTO> queryVOs(String componentid) throws SQLException {
        PreparedStatement st = null;
        ResultSet rs = null;
        try {
            st = con.prepareStatement("select * from md_class where componentid=?");

            st.setObject(1, componentid);

            rs = st.executeQuery();

            boolean hasTableColumn = false;
            java.sql.ResultSetMetaData metadata = rs.getMetaData();
            for (int column = 1; column <= metadata.getColumnCount(); column++) {
                if ("defaulttablename".equalsIgnoreCase(metadata.getColumnLabel(column))) {
                    hasTableColumn = true;
                    break;
                }
            }
            ArrayList<ClassDTO> vs = new VOArrayListResultSetExtractor<ClassDTO>(ClassDTO.class).extractData(rs);

            if (vs == null) {
                vs = new ArrayList<>();
            }

            // 早期 NC 把实体物理表名放在 md_table。按实际列结构选择与原字典一致的读取方式。
            // Older NC versions store physical names in md_table; use the same schema distinction as the dictionary.
            if (!hasTableColumn && vs.stream().anyMatch(v -> ClassDTO.CLASSTYPE_ENTITY.equals(v.getClassType()))) {
                try (PreparedStatement lookup = con.prepareStatement("select name from md_table where id=?")) {
                    for (ClassDTO v : vs) {
                        if (!ClassDTO.CLASSTYPE_ENTITY.equals(v.getClassType())) continue;
                        lookup.setString(1, v.getId());
                        try (ResultSet table = lookup.executeQuery()) {
                            if (table.next()) v.setDefaultTableName(table.getString(1));
                        }
                    }
                }
            }

            for (ClassDTO v : vs) {
                if (ClassDTO.CLASSTYPE_ENTITY.equals(v.getClassType())) {
                    v.setDataType(v.getReturnType());
                    if (v.getIsPrimary() == null) {
                        v.setIsPrimary(Boolean.FALSE);
                    }

                    if (v.getIsSource() == null) {
                        v.setIsSource(false);
                    }

                    v.setDbtype(CollUtil.asMap("BS000010000100001004", "int").get(v.getDataType()));

                    if (StringUtil.isBlank(v.getDbtype())) {
                        v.setDbtype("varchar");
                        v.setTypeDisplayName("String");
                    } else {
                        v.setTypeDisplayName("Integer");
                    }

                    if (v.getTypeName() == null) {
                        v.setTypeName(v.getTypeDisplayName());
                    }

                    if (v.getIsCreateSQL() == null) {
                        v.setIsCreateSQL(null);
                    }
                }
            }

            return vs;
        } finally {
            IoUtil.close(rs);
            IoUtil.close(st);
        }
    }

    public String getCompomentIDByClassId(String classId) throws SQLException {
        PreparedStatement st = null;
        ResultSet rs = null;
        try {
            st = con.prepareStatement("select componentid from md_class where id=?");

            st.setObject(1, classId);

            rs = st.executeQuery();

            if (rs.next()) {
                return rs.getString(1);
            }
        } finally {
            IoUtil.close(rs);
            IoUtil.close(st);
        }
        return null;
    }
}
