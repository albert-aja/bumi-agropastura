package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import lombok.Data;

import java.util.UUID;

/** All v1 tables use uuid keys. The id is generated in Java so it is known before insert. */
@Data
public abstract class BaseEntity {
    @TableId(type = IdType.INPUT)
    private UUID id = UUID.randomUUID();
}
