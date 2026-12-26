package com.bumi.agropastura.fire;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class PatrolPointTest extends FireTestBase {

    @Autowired PatrolPointService pointService;
    @Autowired PatrolService patrolService;
    @Autowired FireQueryService queryService;

    // 1 deg latitude is ~111.195 km -> 1 m is ~0.0000089932 deg
    private static double latOffsetMeters(double meters) {
        return 1.5 + meters / 111_195.0;
    }

    private String pointsUrl() {
        return "/api/v1/farms/" + farm.getId() + "/fire/points";
    }

    private String patrolsUrl() {
        return "/api/v1/farms/" + farm.getId() + "/fire/patrols";
    }

    private ResultActions postJson(String url, String body, UUID user) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post(url)
                .with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions putJson(String url, String body, UUID user) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.put(url)
                .with(jwt().jwt(j -> j.subject(user.toString())))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions get(String url, UUID user) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get(url)
                .with(jwt().jwt(j -> j.subject(user.toString()))));
    }

    private UUID createPoint(UUID sup, String name, int radiusM, Instant at) {
        clock.now = at;
        return pointService.create(farm.getId(), sup,
                new FireDtos.PatrolPointRequest(name, 1.5, 102.1, radiusM, "gate check")).id();
    }

    private UUID startPatrol(UUID user, Instant at) {
        UUID id = UUID.randomUUID();
        patrolService.start(farm.getId(), new FireDtos.StartPatrolRequest(id, at.atOffset(ZoneOffset.UTC)), user);
        return id;
    }

    private void addStop(UUID user, UUID patrolId, Instant at, Double lat, Double lon, Double accM, UUID pointId) {
        patrolService.addStop(farm.getId(), patrolId,
                new FireDtos.StopRequest(UUID.randomUUID(), at.atOffset(ZoneOffset.UTC),
                        lat, lon, accM, Map.of("dry_fuel", false), null, 0, pointId),
                user, com.bumi.agropastura.security.Role.FIELD_OPERATOR);
    }

    @Test
    void unvisitedPointShowsNullVisitedAtAndNotProven() {
        UUID sup = user("supervisor");
        UUID p = createPoint(sup, "North Tower", 50, Instant.parse("2026-09-10T01:00:00Z"));
        List<FireDtos.PatrolPointVisitDto> visits = pointService.visits(farm.getId(), TODAY);
        assertEquals(1, visits.size());
        assertEquals(p, visits.get(0).pointId());
        assertNull(visits.get(0).visitedAt());
        assertFalse(visits.get(0).proven());
        assertNull(visits.get(0).lastVisitedAt());
    }

    @Test
    void stopWithinRadiusIsProvenAndFarOrNoGpsIsNotProven() {
        UUID sup = user("supervisor");
        UUID op = user("field_operator");
        Instant t0 = Instant.parse("2026-09-10T01:00:00Z");
        UUID near = createPoint(sup, "Near Gate", 50, t0);
        UUID far = createPoint(sup, "Far Gate", 50, t0);
        UUID noGps = createPoint(sup, "No GPS Gate", 50, t0);

        UUID patrol = startPatrol(op, t0);
        addStop(op, patrol, t0.plusSeconds(60), latOffsetMeters(30), 102.1, 5.0, near);
        addStop(op, patrol, t0.plusSeconds(120), latOffsetMeters(400), 102.1, 5.0, far);
        addStop(op, patrol, t0.plusSeconds(180), null, null, null, noGps);

        List<FireDtos.PatrolPointVisitDto> visits = pointService.visits(farm.getId(), TODAY);
        Map<UUID, FireDtos.PatrolPointVisitDto> byId = visits.stream()
                .collect(java.util.stream.Collectors.toMap(FireDtos.PatrolPointVisitDto::pointId, v -> v));

        assertNotNull(byId.get(near).visitedAt());
        assertTrue(byId.get(near).proven());

        assertNotNull(byId.get(far).visitedAt());
        assertFalse(byId.get(far).proven());

        assertNotNull(byId.get(noGps).visitedAt());
        assertFalse(byId.get(noGps).proven());
    }

    @Test
    void twoStopsWhereOneIsProvenCountsAsProven() {
        UUID sup = user("supervisor");
        UUID op = user("field_operator");
        Instant t0 = Instant.parse("2026-09-10T01:00:00Z");
        UUID p = createPoint(sup, "Canal Bend", 50, t0);

        UUID patrol = startPatrol(op, t0);
        addStop(op, patrol, t0.plusSeconds(60), latOffsetMeters(400), 102.1, 5.0, p);
        addStop(op, patrol, t0.plusSeconds(120), latOffsetMeters(20), 102.1, 5.0, p);

        FireDtos.PatrolPointVisitDto v = pointService.visits(farm.getId(), TODAY).get(0);
        assertNotNull(v.visitedAt());
        assertTrue(v.proven());
    }

    @Test
    void unvisitedPointsSortFirstThenByName() {
        UUID sup = user("supervisor");
        UUID op = user("field_operator");
        Instant t0 = Instant.parse("2026-09-10T01:00:00Z");
        UUID alpha = createPoint(sup, "Alpha", 50, t0);
        createPoint(sup, "Zulu", 50, t0);
        createPoint(sup, "Beta", 50, t0);

        UUID patrol = startPatrol(op, t0);
        addStop(op, patrol, t0.plusSeconds(60), latOffsetMeters(10), 102.1, 5.0, alpha);

        List<String> names = pointService.visits(farm.getId(), TODAY).stream()
                .map(FireDtos.PatrolPointVisitDto::name).toList();
        assertEquals(List.of("Beta", "Zulu", "Alpha"), names);
    }

    @Test
    void lateNightStopSyncedNextDayCountsForEarlierFarmDate() {
        UUID sup = user("supervisor");
        UUID op = user("field_operator");
        // Created on 2026-09-09 Jakarta time
        UUID p = createPoint(sup, "West Tank", 50, Instant.parse("2026-09-09T01:00:00Z"));

        // Walked at 23:50 on 2026-09-09 Asia/Jakarta (= 16:50 UTC on 2026-09-09), synced on 2026-09-10
        Instant walked = Instant.parse("2026-09-09T16:50:00Z");
        clock.now = Instant.parse("2026-09-10T02:00:00Z");
        UUID patrol = startPatrol(op, walked);
        addStop(op, patrol, walked, latOffsetMeters(10), 102.1, 5.0, p);

        FireDtos.PatrolPointVisitDto sep9 = pointService.visits(farm.getId(), LocalDate.of(2026, 9, 9)).get(0);
        FireDtos.PatrolPointVisitDto sep10 = pointService.visits(farm.getId(), LocalDate.of(2026, 9, 10)).get(0);
        assertNotNull(sep9.visitedAt());
        assertTrue(sep9.proven());
        assertNull(sep10.visitedAt());
        assertNotNull(sep10.lastVisitedAt());
    }

    @Test
    void createdAndRetiredDatesBoundVisibilityAndOfflineStopToRetiredPointSucceeds() {
        UUID sup = user("supervisor");
        UUID op = user("field_operator");
        // Created on 2026-09-10 Jakarta time (01:00 UTC = 08:00 WIB)
        UUID p = createPoint(sup, "Old Post", 50, Instant.parse("2026-09-10T01:00:00Z"));

        // Absent on 2026-09-09
        assertTrue(pointService.visits(farm.getId(), LocalDate.of(2026, 9, 9)).isEmpty());
        // Present on 2026-09-10
        assertEquals(1, pointService.visits(farm.getId(), LocalDate.of(2026, 9, 10)).size());

        // Retired on 2026-09-10
        clock.now = Instant.parse("2026-09-10T05:00:00Z");
        pointService.retire(farm.getId(), p);

        // Still present on 2026-09-10 (day it retired), absent from 2026-09-11 onward, absent from active list
        assertTrue(pointService.list(farm.getId()).isEmpty());
        assertEquals(1, pointService.visits(farm.getId(), LocalDate.of(2026, 9, 10)).size());
        assertTrue(pointService.visits(farm.getId(), LocalDate.of(2026, 9, 11)).isEmpty());

        // Offline stop walked earlier naming the retired point is still accepted and keeps the point's name
        Instant walked = Instant.parse("2026-09-10T02:00:00Z");
        UUID patrol = startPatrol(op, walked);
        addStop(op, patrol, walked, latOffsetMeters(25), 102.1, 5.0, p);

        FireDtos.StopDto stop = queryService.patrol(farm.getId(), patrol).stops().get(0);
        assertEquals(p, stop.pointId());
        assertEquals("Old Post", stop.pointName());
        assertTrue(Boolean.TRUE.equals(stop.pointProven()));
    }

    @Test
    void foreignPointAndOperatorWritesAreForbiddenAndStopWithoutPointStillWorks() throws Exception {
        UUID sup = user("supervisor");
        UUID op = user("field_operator");
        UUID foreignPoint = pointService.create(foreign.getId(), sup,
                new FireDtos.PatrolPointRequest("Foreign Gate", 1.5, 102.1, 50, null)).id();

        String body = "{\"name\":\"East\",\"lat\":1.5,\"lon\":102.1,\"radiusM\":50}";
        postJson(pointsUrl(), body, op).andExpect(status().isForbidden());
        postJson(pointsUrl(), body, sup).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("East"))
                .andExpect(jsonPath("$.radiusM").value(50));

        // Foreign point cannot be edited, retired, or referenced on a stop on farm
        putJson(pointsUrl() + "/" + foreignPoint, body, sup).andExpect(status().isForbidden());
        postJson(pointsUrl() + "/" + foreignPoint + "/retire", "{}", sup).andExpect(status().isForbidden());

        UUID patrol = startPatrol(op, NOW);
        postJson(patrolsUrl() + "/" + patrol + "/stops",
                "{\"id\":\"" + UUID.randomUUID() + "\",\"at\":\"" + NOW + "\",\"lat\":1.5,\"lon\":102.1,"
                        + "\"answers\":{\"dry_fuel\":false},\"photoCount\":0,\"pointId\":\"" + foreignPoint + "\"}",
                op).andExpect(status().isForbidden());

        // Stop without pointId still works
        postJson(patrolsUrl() + "/" + patrol + "/stops",
                "{\"id\":\"" + UUID.randomUUID() + "\",\"at\":\"" + NOW + "\",\"answers\":{\"dry_fuel\":true},"
                        + "\"photoCount\":0}",
                op).andExpect(status().isNoContent());

        get(pointsUrl() + "/visits?date=2026-09-10", op).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value("East"));
    }

    @Test
    void accuracyAllowanceCapsAtFiftyMeters() {
        assertTrue(PatrolPointService.isProven(100.0, 50, 80.0)); // 50 + min(80, 50) = 100
        assertFalse(PatrolPointService.isProven(100.1, 50, 200.0)); // capped at 50 allowance
        assertFalse(PatrolPointService.isProven(null, 50, 5.0));
    }
}

