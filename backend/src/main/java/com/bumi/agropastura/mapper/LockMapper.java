package com.bumi.agropastura.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** Transaction-scoped advisory lock: serialises runs of the same zone. */
public interface LockMapper {
    @Select("select pg_advisory_xact_lock(hashtext(#{key}))::text")
    String lock(@Param("key") String key);
}
