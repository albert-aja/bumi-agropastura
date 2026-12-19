package com.bumi.agropastura.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * validDuring is the raw tstzrange text, e.g. "[2026-03-01 00:00:00+07,)". Writes bind it as an untyped string
 * (jdbc stringtype=unspecified lets Postgres cast it); reads return Postgres' canonical text. Later tasks that need
 * range semantics (attribution at a timestamp) use explicit SQL ({@code valid_during @> ts}).
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "device_attachments", autoResultMap = true)
public class DeviceAttachment extends BaseEntity {
    private UUID farmId;
    private UUID deviceId;
    private String targetType;
    private UUID targetId;
    private String meterRole;
    private String validDuring;
    private OffsetDateTime createdAt;
}
