package com.bumi.agropastura.fertilizer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.fertilizer.entity.Reservation;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.UUID;

public interface ReservationMapper extends BaseMapper<Reservation> {

    @Select("select coalesce(sum(quantity - fulfilled_quantity), 0) from fertilizer_reservations"
            + " where batch_id = #{batchId} and status = 'active' and sku_id is null and type = 'internal_block'")
    BigDecimal internalBulkHeld(@Param("batchId") UUID batchId);

    @Select("select coalesce(sum(quantity - fulfilled_quantity), 0) from fertilizer_reservations"
            + " where batch_id = #{batchId} and status = 'active' and sku_id is null and type <> 'internal_block'")
    BigDecimal commercialBulkHeld(@Param("batchId") UUID batchId);

    @Select("select coalesce(sum(packs - fulfilled_quantity), 0) from fertilizer_reservations"
            + " where batch_id = #{batchId} and status = 'active' and sku_id = #{skuId}")
    int packsHeld(@Param("batchId") UUID batchId, @Param("skuId") UUID skuId);
}
