package com.bumi.agropastura.iot;

import com.bumi.agropastura.dto.IotDtos.AttachRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;

import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GpsAttachTest extends GpsTestBase {

    @Autowired DeviceService devices;

    private AttachRequest to(String type, UUID target) {
        return new AttachRequest(type, target, null, NOW.atOffset(ZoneOffset.UTC));
    }

    @Test
    void collarAttachesToAnimalAndTrackerToTractor() {
        UUID cow = animal(farm, group(farm), "COW-9");
        UUID tractor = equipment(farm, "tractor", "Big red");
        assertEquals("COW-9", devices.attach(farm.getId(), device(farm, "ANIMAL_COLLAR"), to("animal", cow)).targetName());
        assertEquals("Big red", devices.attach(farm.getId(), device(farm, "TRACTOR_TRACKER"), to("equipment", tractor)).targetName());
    }

    @Test
    void foreignFarmAnimalIsRefused() {
        UUID theirs = animal(farm2, group(farm2), "X");
        UUID collar = device(farm, "ANIMAL_COLLAR");
        assertThrows(AccessDeniedException.class, () -> devices.attach(farm.getId(), collar, to("animal", theirs)));
    }

    @Test
    void wrongPairingIsRefused() {
        UUID cow = animal(farm, group(farm), "COW-1");
        UUID tractor = equipment(farm, "tractor", "T");
        UUID pump = equipment(farm, "pump", "P");
        String[][] bad = {{"SOIL_PROBE", "animal"}, {"ANIMAL_COLLAR", "equipment"}, {"TRACTOR_TRACKER", "animal"}};
        for (String[] b : bad) {
            UUID d = device(farm, b[0]);
            UUID target = b[1].equals("animal") ? cow : tractor;
            assertThrows(IllegalArgumentException.class, () -> devices.attach(farm.getId(), d, to(b[1], target)), b[0]);
        }
        UUID tracker = device(farm, "TRACTOR_TRACKER");
        assertThrows(IllegalArgumentException.class, () -> devices.attach(farm.getId(), tracker, to("equipment", pump)));
        UUID collar = device(farm, "ANIMAL_COLLAR");
        UUID room = place("cold_rooms", farm, "C");
        assertThrows(IllegalArgumentException.class, () -> devices.attach(farm.getId(), collar, to("cold_room", room)));
    }

    private void fix(UUID device, double lat) {
        jdbc.update("insert into device_positions(farm_id, device_id, ts, lat, lon, source) " +
                "values (?, ?, '2026-03-09T00:00:00Z', ?, 106.8, 'simulated')", farm.getId(), device, lat);
    }

    @Test
    void positionsCannotBeChanged() {
        UUID d = device(farm, "ANIMAL_COLLAR");
        fix(d, -6.2);
        assertThrows(DataAccessException.class, () -> jdbc.update("update device_positions set lat = 0 where device_id = ?", d));
    }

    @Test
    void latitudeIsChecked() {
        UUID d = device(farm, "ANIMAL_COLLAR");
        assertThrows(DataAccessException.class, () -> fix(d, 91));
    }

    @Test
    void oneFixPerDeviceAndMoment() {
        UUID d = device(farm, "ANIMAL_COLLAR");
        fix(d, -6.2);
        assertThrows(DataAccessException.class, () -> fix(d, -6.3));
    }

    @Test
    void trackerIsNotASensorPlace() throws Exception {
        sensor(farm, "ANIMAL_COLLAR", "animal", animal(farm, group(farm), "COW-1"));
        mvc.perform(get("/api/v1/farms/{f}/sensors", farm.getId()).with(jwt().jwt(j -> j.subject(operator.toString()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }
}
