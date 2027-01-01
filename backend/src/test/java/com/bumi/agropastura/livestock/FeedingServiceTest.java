package com.bumi.agropastura.livestock;

import com.bumi.agropastura.inventory.InventoryDtos.BinRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ItemRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ReceiptRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ReservationRequest;
import com.bumi.agropastura.inventory.InventoryDtos.WarehouseRequest;
import com.bumi.agropastura.inventory.InventoryService;
import com.bumi.agropastura.livestock.FeedingService.FeedingCommand;
import com.bumi.agropastura.livestock.LivestockDtos.FeedingDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** PR 1 service-level tests for unified {@link FeedingService} and {@link InventoryService#issueAvailable}. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class FeedingServiceTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired FeedingService feeding;
    @Autowired InventoryService inventory;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    private record Env(UUID orgId, UUID farmId, UUID userId, UUID groupId, UUID binId, UUID itemId) {}

    private Env setupEnv(boolean inventoryEnabled) {
        UUID userId = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", userId);
        UUID orgId = jdbc.queryForObject("insert into organizations (name) values (?) returning id",
                UUID.class, "Org Feed " + UUID.randomUUID().toString().substring(0, 6));
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'inventory', ?) on conflict (organization_id, module_key) do update set enabled = excluded.enabled",
                orgId, inventoryEnabled);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')",
                orgId, userId);
        UUID farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Feed Farm', 'UTC') returning id",
                UUID.class, orgId, "FF-" + UUID.randomUUID().toString().substring(0, 6));
        jdbc.update("insert into farm_memberships (farm_id, user_id, role, scopes) values (?, ?, 'manager', array['all'])",
                farmId, userId);
        UUID penId = jdbc.queryForObject(
                "insert into livestock_pens (farm_id, code, name) values (?, 'P1', 'Pen 1') returning id",
                UUID.class, farmId);
        UUID groupId = jdbc.queryForObject(
                "insert into animal_groups (farm_id, pen_id, code, name, species, initial_head) values (?, ?, 'G1', 'Herd 1', 'cattle', 10) returning id",
                UUID.class, farmId, penId);
        UUID whId = inventory.createWarehouse(farmId, orgId, userId, new WarehouseRequest("WH1", "Main WH"));
        UUID binId = inventory.createBin(farmId, userId, new BinRequest(whId, "B1"));
        UUID itemId = inventory.createItem(orgId, userId, new ItemRequest(
                "FEED-" + UUID.randomUUID().toString().substring(0, 5), "Corn Feed", "feed", "kg"));
        return new Env(orgId, farmId, userId, groupId, binId, itemId);
    }

    private void receive(Env e, String lot, double qty, LocalDate expiresOn) {
        inventory.receive(e.farmId(), e.orgId(), e.userId(), new ReceiptRequest(
                e.itemId(), e.binId(), lot, expiresOn, BigDecimal.valueOf(qty),
                new BigDecimal("5000")));
    }

    /** A receipt entered in the past: the ledger is append-only, so its time is set when the row is written. */
    private void receivedEarlier(Env e, String lot, double qty, LocalDate expiresOn, OffsetDateTime at) {
        UUID lotId = jdbc.queryForObject("insert into inv_lots (organization_id, farm_id, item_id, lot_code, expires_on,"
                        + " created_by) values (?, ?, ?, ?, ?, ?) returning id", UUID.class,
                e.orgId(), e.farmId(), e.itemId(), lot, expiresOn, e.userId());
        jdbc.update("insert into inv_ledger (farm_id, item_id, lot_id, bin_id, movement_type, quantity, recorded_by,"
                        + " created_at) values (?, ?, ?, ?, 'receipt', ?, ?, ?)",
                e.farmId(), e.itemId(), lotId, e.binId(), BigDecimal.valueOf(qty), e.userId(), at);
    }

    private BigDecimal onHand(Env e) {
        return jdbc.queryForObject(
                "select coalesce(sum(quantity), 0) from inv_ledger where farm_id = ? and item_id = ?",
                BigDecimal.class, e.farmId(), e.itemId());
    }

    @Test
    @Transactional
    void fullStock_postsAndLinksEveryFefoLine() {
        Env e = setupEnv(true);
        receive(e, "L1", 6, LocalDate.now().plusDays(5));
        receive(e, "L2", 9, LocalDate.now().plusDays(10));

        FeedingDto dto = feeding.record(e.farmId(), e.orgId(), e.userId(), new FeedingCommand(
                null, e.groupId(), e.itemId(), null, new BigDecimal("10"), "kg",
                OffsetDateTime.now(ZoneOffset.UTC), null, null));

        assertThat(dto.stockStatus()).isEqualTo("posted");
        assertThat(dto.issuedKg()).isEqualByComparingTo("10");
        Integer links = jdbc.queryForObject(
                "select count(*) from lvs_feeding_ledger_links where event_id = ?", Integer.class, dto.id());
        assertThat(links).isEqualTo(2);
    }

    @Test
    @Transactional
    void shortStock_savesFeedingAndDrawsWhatIsThere() {
        Env e = setupEnv(true);
        receive(e, "L1", 4, LocalDate.now().plusDays(5));

        FeedingDto dto = feeding.record(e.farmId(), e.orgId(), e.userId(), new FeedingCommand(
                null, e.groupId(), e.itemId(), null, new BigDecimal("10"), "kg",
                OffsetDateTime.now(ZoneOffset.UTC), null, null));

        assertThat(dto.stockStatus()).isEqualTo("short");
        assertThat(dto.requestedKg()).isEqualByComparingTo("10");
        assertThat(dto.issuedKg()).isEqualByComparingTo("4");
        assertThat(onHand(e)).isEqualByComparingTo("0");
    }

    @Test
    @Transactional
    void noStock_savesFeeding() {
        Env e = setupEnv(true);
        FeedingDto dto = feeding.record(e.farmId(), e.orgId(), e.userId(), new FeedingCommand(
                null, e.groupId(), e.itemId(), null, new BigDecimal("10"), "kg",
                OffsetDateTime.now(ZoneOffset.UTC), null, null));

        assertThat(dto.stockStatus()).isEqualTo("short");
        assertThat(dto.issuedKg()).isEqualByComparingTo("0");
        Integer links = jdbc.queryForObject(
                "select count(*) from lvs_feeding_ledger_links where event_id = ?", Integer.class, dto.id());
        assertThat(links).isEqualTo(0);
    }

    @Test
    @Transactional
    void inventoryOff_savesFeeding() {
        Env e = setupEnv(false);
        FeedingDto dto = feeding.record(e.farmId(), e.orgId(), e.userId(), new FeedingCommand(
                null, e.groupId(), e.itemId(), null, new BigDecimal("10"), "kg",
                OffsetDateTime.now(ZoneOffset.UTC), null, null));

        assertThat(dto.stockStatus()).isEqualTo("inventory_off");
        assertThat(dto.requestedKg()).isEqualByComparingTo("10");
        assertThat(dto.issuedKg()).isEqualByComparingTo("0");
    }

    @Test
    @Transactional
    void lateSync_usesLotGoodOnFeedingDay() {
        Env e = setupEnv(true);
        // the lot was in the store before the feed day and has expired since
        receivedEarlier(e, "L-EXP", 10, LocalDate.now().minusDays(1), OffsetDateTime.now(ZoneOffset.UTC).minusDays(5));

        FeedingDto dto = feeding.record(e.farmId(), e.orgId(), e.userId(), new FeedingCommand(
                null, e.groupId(), e.itemId(), null, new BigDecimal("10"), "kg",
                OffsetDateTime.now(ZoneOffset.UTC).minusDays(3), null, null));

        assertThat(dto.stockStatus()).isEqualTo("posted");
        assertThat(dto.issuedKg()).isEqualByComparingTo("10");
    }

    @Test
    @Transactional
    void reservedStock_isNotTaken() {
        Env e = setupEnv(true);
        receive(e, "L1", 10, LocalDate.now().plusDays(10));
        inventory.reserve(e.farmId(), e.orgId(), e.userId(), new ReservationRequest(
                e.itemId(), new BigDecimal("8"), "herd", e.groupId(), LocalDate.now().plusDays(1)));

        FeedingDto dto = feeding.record(e.farmId(), e.orgId(), e.userId(), new FeedingCommand(
                null, e.groupId(), e.itemId(), null, new BigDecimal("10"), "kg",
                OffsetDateTime.now(ZoneOffset.UTC), null, null));

        assertThat(dto.stockStatus()).isEqualTo("short");
        assertThat(dto.issuedKg()).isEqualByComparingTo("2");
        assertThat(onHand(e)).isEqualByComparingTo("8");
    }

    @Test
    void twoAtOnceOnLastSack_neverNegative() throws Exception {
        Env e = tx.execute(s -> {
            Env env = setupEnv(true);
            receive(env, "L1", 10, LocalDate.now().plusDays(10));
            return env;
        });
        assertThat(e).isNotNull();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<FeedingDto> task = () -> {
                ready.countDown();
                go.await();
                return feeding.record(e.farmId(), e.orgId(), e.userId(), new FeedingCommand(
                        null, e.groupId(), e.itemId(), null, new BigDecimal("10"), "kg",
                        OffsetDateTime.now(ZoneOffset.UTC), null, null));
            };
            Future<FeedingDto> f1 = pool.submit(task);
            Future<FeedingDto> f2 = pool.submit(task);
            ready.await();
            go.countDown();

            FeedingDto r1 = f1.get();
            FeedingDto r2 = f2.get();
            List<String> statuses = List.of(r1.stockStatus(), r2.stockStatus());
            assertThat(statuses).containsExactlyInAnyOrder("posted", "short");
            assertThat(r1.issuedKg().add(r2.issuedKg())).isEqualByComparingTo("10");
            assertThat(onHand(e)).isEqualByComparingTo("0");
        } finally {
            pool.shutdownNow();
        }
    }
}
