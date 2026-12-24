package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.PlaceDtos.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/** Tanks, cold rooms and pumps of one farm. Rows are never deleted (the database forbids it). */
@Service
@RequiredArgsConstructor
public class PlaceService {

    private final JdbcTemplate jdbc;

    public List<TankDto> tanks(UUID farmId) {
        return jdbc.query("select id, code, name, contents, capacity_l from tanks where farm_id = ? order by code",
                (rs, i) -> new TankDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getBigDecimal(5)), farmId);
    }

    public List<ColdRoomDto> coldRooms(UUID farmId) {
        return jdbc.query("select id, code, name from cold_rooms where farm_id = ? order by code",
                (rs, i) -> new ColdRoomDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)), farmId);
    }

    public List<PumpDto> pumps(UUID farmId) {
        return jdbc.query("select id, code, name from pumps where farm_id = ? order by code",
                (rs, i) -> new PumpDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)), farmId);
    }

    public UUID createTank(UUID farmId, TankCreateRequest r) {
        return jdbc.queryForObject("insert into tanks(farm_id, code, name, contents, capacity_l) " +
                "values (?, ?, ?, ?, ?) returning id", UUID.class, farmId, r.code(), r.name(), r.contents(), r.capacityL());
    }

    public UUID createColdRoom(UUID farmId, ColdRoomCreateRequest r) {
        return jdbc.queryForObject("insert into cold_rooms(farm_id, code, name) values (?, ?, ?) returning id",
                UUID.class, farmId, r.code(), r.name());
    }

    public void updateTank(UUID farmId, UUID id, TankUpdateRequest r) {
        found(jdbc.update("update tanks set name = ?, capacity_l = ? where id = ? and farm_id = ?",
                r.name(), r.capacityL(), id, farmId));
    }

    public void updateColdRoom(UUID farmId, UUID id, ColdRoomUpdateRequest r) {
        found(jdbc.update("update cold_rooms set name = ? where id = ? and farm_id = ?", r.name(), id, farmId));
    }

    /** Another farm's row answers like an unknown one. */
    private static void found(int updated) {
        if (updated == 0) throw new AccessDeniedException("access denied");
    }
}
