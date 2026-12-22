package com.bumi.agropastura.entity.handler;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.Array;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Explicit Postgres text[] TypeHandler (placed outside global type-handlers-package scan).
 * Used via @TableField(typeHandler = StringArrayTypeHandler.class) on FarmMembership.scopes.
 */
public class StringArrayTypeHandler extends BaseTypeHandler<String[]> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String[] parameter, JdbcType jdbcType)
            throws SQLException {
        Array sqlArray = ps.getConnection().createArrayOf("text", parameter);
        ps.setArray(i, sqlArray);
    }

    @Override
    public String[] getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return toStringArray(rs.getArray(columnName));
    }

    @Override
    public String[] getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return toStringArray(rs.getArray(columnIndex));
    }

    @Override
    public String[] getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return toStringArray(cs.getArray(columnIndex));
    }

    private static String[] toStringArray(Array sqlArray) throws SQLException {
        if (sqlArray == null) return null;
        Object raw = sqlArray.getArray();
        if (raw instanceof String[] strings) return strings;
        if (raw instanceof Object[] objs) {
            String[] out = new String[objs.length];
            for (int i = 0; i < objs.length; i++) {
                out[i] = objs[i] == null ? null : objs[i].toString();
            }
            return out;
        }
        return null;
    }
}
