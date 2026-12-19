package com.bumi.agropastura.config;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedJdbcTypes;
import org.apache.ibatis.type.MappedTypes;

import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Binds List&lt;UUID&gt; to Postgres uuid[]. Not auto-applied to fields; use via @TableField(typeHandler = ...). */
@MappedTypes(List.class)
@MappedJdbcTypes(value = JdbcType.ARRAY, includeNullJdbcType = true)
public class UuidArrayTypeHandler extends BaseTypeHandler<List<UUID>> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, List<UUID> parameter, JdbcType jdbcType) throws SQLException {
        Array arr = ps.getConnection().createArrayOf("uuid", parameter.toArray(new UUID[0]));
        ps.setArray(i, arr);
    }

    @Override
    public List<UUID> getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return convert(rs.getArray(columnName));
    }

    @Override
    public List<UUID> getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return convert(rs.getArray(columnIndex));
    }

    @Override
    public List<UUID> getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return convert(cs.getArray(columnIndex));
    }

    private static List<UUID> convert(Array a) throws SQLException {
        if (a == null) return null;
        Object[] raw = (Object[]) a.getArray();
        List<UUID> out = new ArrayList<>(raw.length);
        for (Object o : raw) out.add(o == null ? null : (o instanceof UUID u ? u : UUID.fromString(o.toString())));
        return out;
    }
}
