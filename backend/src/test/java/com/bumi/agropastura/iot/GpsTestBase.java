package com.bumi.agropastura.iot;

import com.bumi.agropastura.entity.Farm;

import java.util.UUID;

/** Animals, tractors and tracker rows shared by the GPS tests. */
abstract class GpsTestBase extends SensorViewApiBase {

    UUID group(Farm f) {
        UUID pen = jdbc.queryForObject("insert into livestock_pens(farm_id, code, name) values (?, ?, 'Barn') returning id",
                UUID.class, f.getId(), code());
        return jdbc.queryForObject("insert into animal_groups(farm_id, code, name, species, pen_id, initial_head) " +
                "values (?, ?, 'Herd', 'cattle', ?, 10) returning id", UUID.class, f.getId(), code(), pen);
    }

    UUID animal(Farm f, UUID group, String tag) {
        return jdbc.queryForObject("insert into lvs_animals(organization_id, farm_id, group_id, tag, sex, created_by) " +
                "values (?, ?, ?, ?, 'female', ?) returning id", UUID.class, f.getOrganizationId(), f.getId(), group, tag, operator);
    }

    UUID equipment(Farm f, String category, String name) {
        return jdbc.queryForObject("insert into equipment(farm_id, code, name, category) values (?, ?, ?, ?) returning id",
                UUID.class, f.getId(), code(), name, category);
    }

    /** A device with no attachment. */
    UUID device(Farm f, String type) {
        String serial = UUID.randomUUID().toString();
        return jdbc.queryForObject("insert into devices(farm_id, device_type_version_id, serial, name, is_simulated, key_hash) " +
                "select ?, v.id, ?, ?, true, 'x' from device_type_versions v join device_types t on t.id = v.device_type_id " +
                "where t.code = ? order by v.version desc limit 1 returning id", UUID.class, f.getId(), serial, serial, type);
    }

    static String code() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
