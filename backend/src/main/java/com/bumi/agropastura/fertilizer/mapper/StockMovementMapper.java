package com.bumi.agropastura.fertilizer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.bumi.agropastura.fertilizer.entity.StockMovement;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.UUID;

/** On-hand stock is always the sum of the append-only movements. */
public interface StockMovementMapper extends BaseMapper<StockMovement> {

    @Select("select coalesce(sum(quantity), 0) from fertilizer_stock_movements where batch_id = #{batchId}")
    BigDecimal bulkOnHand(@Param("batchId") UUID batchId);

    @Select("select coalesce(sum(packs), 0) from fertilizer_stock_movements"
            + " where batch_id = #{batchId} and sku_id = #{skuId}")
    int packsOnHand(@Param("batchId") UUID batchId, @Param("skuId") UUID skuId);
}
