package com.bumi.agropastura.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.entity.FieldReading;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface FieldReadingMapper extends BaseMapper<FieldReading> {

    /** Held to the end of the transaction, so two writers of one zone day cannot both work from the same revision. */
    @Select("select 1 from pg_advisory_xact_lock(hashtextextended(#{key}, 0))")
    Integer lock(@Param("key") String key);
}
