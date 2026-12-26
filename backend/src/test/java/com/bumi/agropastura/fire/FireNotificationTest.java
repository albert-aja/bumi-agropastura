package com.bumi.agropastura.fire;

import com.bumi.agropastura.entity.FarmMembership;
import com.bumi.agropastura.entity.OrganizationMembership;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.events.OutboxDispatcher;
import com.bumi.agropastura.fire.FireDtos.StartPatrolRequest;
import com.bumi.agropastura.fire.FireDtos.StopRequest;
import com.bumi.agropastura.notify.RecipientQuery;
import com.bumi.agropastura.notify.RecipientQuery.Recipient;
import com.bumi.agropastura.security.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class FireNotificationTest extends FireTestBase {

    @Autowired RecipientQuery recipients;
    @Autowired PatrolService patrols;
    @Autowired HotspotSyncService hotspots;
    @Autowired OutboxDispatcher dispatcher;

    /** A user in the organization with this role, plus a farm row on {@code farm} when farmRole is set. */
    private UUID member(String orgRole, String farmRole) {
        UUID user = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", user);
        OrganizationMembership om = new OrganizationMembership();
        om.setOrganizationId(org.getId()); om.setUserId(user); om.setRole(orgRole);
        orgMembers.insert(om);
        if (farmRole != null) {
            FarmMembership fm = new FarmMembership();
            fm.setFarmId(farm.getId()); fm.setUserId(user); fm.setRole(farmRole);
            farmMembers.insert(fm);
        }
        return user;
    }

    private void phone(UUID user, String token, String locale) {
        jdbc.update("insert into push_tokens (token, user_id, platform, locale, last_seen_at) values (?,?,'android',?,?)",
                token, user, locale, OffsetDateTime.now(clock));
    }

    private List<UUID> users(Role min, UUID except) {
        return recipients.forFarm(farm.getId(), min, except).stream().map(Recipient::userId).toList();
    }

    private int events(String type) {
        return jdbc.queryForObject("select count(*) from domain_events_outbox where farm_id = ? and event_type = ?",
                Integer.class, farm.getId(), type);
    }

    private List<Map<String, Object>> deliveries() {
        return jdbc.queryForList("select user_id, address, title, body, route, expires_at from notification_deliveries"
                + " where farm_id = ? order by address", farm.getId());
    }

    private void smoke(UUID patrol, UUID stop, Instant at, UUID user, String note) {
        patrols.addStop(farm.getId(), patrol, new StopRequest(stop, at.atOffset(ZoneOffset.UTC), 1.5, 102.1, 8.0,
                new java.util.HashMap<>(Map.of("smoke_or_fire", true)), note, 0, null), user, Role.FIELD_OPERATOR);
    }

    private UUID patrol(UUID user) {
        UUID id = UUID.randomUUID();
        patrols.start(farm.getId(), new StartPatrolRequest(id, NOW.atOffset(ZoneOffset.UTC)), user);
        return id;
    }

    // recipients

    @Test
    void organizationOwnerWithoutFarmRowIsIncluded() {
        UUID owner = member("owner", null);
        phone(owner, "t-owner", "en");
        assertEquals(List.of(owner), users(Role.SUPERVISOR, null));
    }

    @Test
    void organizationFieldOperatorWithoutFarmRowIsNot() {
        phone(member("field_operator", null), "t-op", "en");
        assertTrue(users(Role.FIELD_OPERATOR, null).isEmpty());
    }

    @Test
    void userRemovedFromTheOrganizationIsNot() {
        UUID gone = member("field_operator", "supervisor");
        phone(gone, "t-gone", "en");
        jdbc.update("delete from organization_memberships where user_id = ?", gone);
        assertTrue(users(Role.FIELD_OPERATOR, null).isEmpty());
    }

    @Test
    void reporterAndOptedOutAreExcludedAndTwoPhonesGiveTwoRows() {
        UUID reporter = member("field_operator", "field_operator");
        UUID quiet = member("field_operator", "supervisor");
        UUID boss = member("manager", null);
        phone(reporter, "t-rep", "en");
        phone(quiet, "t-quiet", "en");
        phone(boss, "t-boss-1", "en");
        phone(boss, "t-boss-2", "id");
        jdbc.update("insert into notification_prefs (user_id, fire, updated_at) values (?, false, ?)", quiet,
                OffsetDateTime.now(clock));
        assertEquals(List.of(boss, boss), users(Role.FIELD_OPERATOR, reporter));
    }

    @Test
    void hotSpotsSkipFieldOperators() {
        phone(member("field_operator", "field_operator"), "t-op", "en");
        UUID sup = member("field_operator", "supervisor");
        phone(sup, "t-sup", "en");
        assertEquals(List.of(sup), users(Role.SUPERVISOR, null));
    }

    // events

    @Test
    void smokeSentTwiceIsOneEvent() {
        UUID op = user("field_operator"), patrol = patrol(op), stop = UUID.randomUUID();
        smoke(patrol, stop, NOW.minusSeconds(60), op, "west fence");
        smoke(patrol, stop, NOW.minusSeconds(60), op, "west fence");
        assertEquals(1, events(DomainEventPublisher.FIRE_SMOKE_REPORTED));
    }

    @Test
    void smokeSeenMoreThanADayAgoRaisesAlertButNoEvent() {
        UUID op = user("field_operator"), patrol = UUID.randomUUID();
        patrols.start(farm.getId(), new StartPatrolRequest(patrol, NOW.minusSeconds(26 * 3600).atOffset(ZoneOffset.UTC)), op);
        smoke(patrol, UUID.randomUUID(), NOW.minusSeconds(25 * 3600), op, "old");
        assertEquals(1, alerts(farm, PatrolService.SMOKE_CODE).size());
        assertEquals(0, events(DomainEventPublisher.FIRE_SMOKE_REPORTED));
    }

    @Test
    void hotSpotEventsOnlyForTheFirstAndForMuchCloserOnes() {
        firms.bySource.put(SNPP, List.of(spot(SNPP, 9, "nominal", NOW.minusSeconds(600))));
        hotspots.sync(farm.getId());
        assertEquals(1, events(DomainEventPublisher.FIRE_HOTSPOT_FOUND));

        firms.bySource.put(SNPP, List.of(spot(SNPP, 8, "nominal", NOW.minusSeconds(300))));
        hotspots.sync(farm.getId());
        assertEquals(1, events(DomainEventPublisher.FIRE_HOTSPOT_FOUND));

        firms.bySource.put(SNPP, List.of(spot(SNPP, 6, "nominal", NOW.minusSeconds(120))));
        hotspots.sync(farm.getId());
        assertEquals(2, events(DomainEventPublisher.FIRE_HOTSPOT_FOUND));
    }

    @Test
    void hotSpotSeenMoreThanADayAgoRaisesAlertButNoEvent() {
        firms.bySource.put(SNPP, List.of(spot(SNPP, 5, "high", NOW.minusSeconds(25 * 3600))));
        hotspots.sync(farm.getId());
        assertEquals(1, alerts(farm, HotspotSyncService.CODE).size());
        assertEquals(0, events(DomainEventPublisher.FIRE_HOTSPOT_FOUND));
    }

    // handler

    @Test
    void dispatchingTwiceAddsNoSecondRowAndTextFollowsLocale() {
        UUID op = user("field_operator");
        UUID en = member("manager", null), id = member("field_operator", "supervisor");
        phone(en, "a-en", "en");
        phone(id, "b-id", "id");
        Instant seen = NOW.minusSeconds(60);
        smoke(patrol(op), UUID.randomUUID(), seen, op, "west fence");
        dispatcher.dispatchOnce(100);
        dispatcher.dispatchOnce(100);

        List<Map<String, Object>> rows = deliveries();
        assertEquals(2, rows.size());
        assertEquals(en, rows.get(0).get("user_id"));
        assertTrue(rows.get(0).get("title").toString().startsWith("Smoke or fire reported"));
        assertTrue(rows.get(0).get("body").toString().contains("west fence"));
        assertTrue(rows.get(1).get("title").toString().startsWith("Laporan asap atau api"));
        assertEquals("/fire?farmId=" + farm.getId(), rows.get(0).get("route"));
        assertEquals(seen.plusSeconds(24 * 3600),
                ((java.sql.Timestamp) rows.get(0).get("expires_at")).toInstant());
    }

    @Test
    void hotSpotTextSaysNotConfirmed() {
        UUID en = member("owner", null), id = member("manager", null);
        phone(en, "a-en", "en");
        phone(id, "b-id", "id");
        firms.bySource.put(SNPP, List.of(spot(SNPP, 4, "nominal", NOW.minusSeconds(600))));
        hotspots.sync(farm.getId());
        dispatcher.dispatchOnce(100);

        List<Map<String, Object>> rows = deliveries();
        assertEquals(2, rows.size());
        assertTrue(rows.get(0).get("body").toString().contains("Not a confirmed fire"));
        assertTrue(rows.get(0).get("body").toString().contains("4 km N"));
        assertTrue(rows.get(1).get("body").toString().contains("Belum tentu kebakaran"));
        assertTrue(rows.get(1).get("body").toString().contains("4 km U"));
    }

    @Test
    void tokenRegisteredByAnotherUserMovesToThem() throws Exception {
        UUID a = member("manager", null), b = member("owner", null);
        for (UUID u : List.of(a, b)) {
            mvc.perform(MockMvcRequestBuilders.put("/api/v1/me/push-token")
                            .with(jwt().jwt(j -> j.subject(u.toString())))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"shared\",\"platform\":\"android\",\"locale\":\"id\"}"))
                    .andExpect(status().isNoContent());
        }
        List<Recipient> got = recipients.forFarm(farm.getId(), Role.SUPERVISOR, null);
        assertEquals(1, got.size());
        assertEquals(b, got.get(0).userId());
    }

    @Test
    void prefsDefaultOnAndCanBeTurnedOff() throws Exception {
        UUID u = member("manager", null);
        var auth = jwt().jwt(j -> j.subject(u.toString()));
        mvc.perform(MockMvcRequestBuilders.get("/api/v1/me/notification-prefs").with(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fire").value(true));
        mvc.perform(MockMvcRequestBuilders.put("/api/v1/me/notification-prefs").with(auth)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fire\":false}"))
                .andExpect(status().isOk());
        mvc.perform(MockMvcRequestBuilders.get("/api/v1/me/notification-prefs").with(auth))
                .andExpect(jsonPath("$.fire").value(false));
    }
}
