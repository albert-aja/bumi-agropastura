package com.bumi.agropastura.inventory;

import com.bumi.agropastura.inventory.InventoryDtos.BinRequest;
import com.bumi.agropastura.inventory.InventoryDtos.IssueRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ItemRequest;
import com.bumi.agropastura.inventory.InventoryDtos.LotDto;
import com.bumi.agropastura.inventory.InventoryDtos.ReceiptRequest;
import com.bumi.agropastura.inventory.InventoryDtos.ReservationRequest;
import com.bumi.agropastura.inventory.InventoryDtos.WarehouseRequest;
import com.bumi.agropastura.livestock.FeedingService;
import com.bumi.agropastura.livestock.FeedingService.FeedingCommand;
import com.bumi.agropastura.livestock.LivestockDtos.FeedingDto;
import com.bumi.agropastura.livestock.LivestockDtos.UnsettledFeedingDto;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PR 3 tests for manual and trace-lot inventory holds, FEFO skipping, ration runway, and feeding flags. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
class LotHoldTest {

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired InventoryService inventory;
    @Autowired FeedingService feeding;
    @Autowired JdbcTemplate jdbc;

    private record Env(UUID orgId, UUID farmId, UUID userId, UUID groupId, UUID binId, UUID itemId) {}

    private Env setupEnv() {
        UUID userId = UUID.randomUUID();
        jdbc.update("insert into auth.users(id) values (?)", userId);
        UUID orgId = jdbc.queryForObject("insert into organizations (name) values (?) returning id",
                UUID.class, "Org Hold " + UUID.randomUUID().toString().substring(0, 6));
        jdbc.update("insert into org_module_configs (organization_id, module_key, enabled) values (?, 'inventory', true) "
                        + "on conflict (organization_id, module_key) do update set enabled = true",
                orgId);
        jdbc.update("insert into organization_memberships (organization_id, user_id, role) values (?, ?, 'owner')",
                orgId, userId);
        UUID farmId = jdbc.queryForObject(
                "insert into farms (organization_id, code, name, timezone) values (?, ?, 'Hold Farm', 'UTC') returning id",
                UUID.class, orgId, "HF-" + UUID.randomUUID().toString().substring(0, 6));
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
                "CORN-" + UUID.randomUUID().toString().substring(0, 5), "Corn Feed", "feed", "kg"));
        return new Env(orgId, farmId, userId, groupId, binId, itemId);
    }

    private UUID receive(Env e, String lot, double qty, LocalDate expiresOn) {
        return inventory.receive(e.farmId(), e.orgId(), e.userId(), new ReceiptRequest(
                e.itemId(), e.binId(), lot, expiresOn, BigDecimal.valueOf(qty),
                new BigDecimal("5000")));
    }

    private UUID createTraceLot(Env e, String code, String status) {
        return jdbc.queryForObject("""
                insert into trace_lots (organization_id, farm_id, lot_code, lot_kind, origin_domain,
                                        quantity, uom_code, status, created_by)
                values (?, ?, ?, 'crop_harvest', 'crop', 100, 'kg', ?, ?)
                returning id
                """, UUID.class, e.orgId(), e.farmId(), code + "-" + UUID.randomUUID().toString().substring(0, 5),
                status, e.userId());
    }

    @Test
    @Transactional
    void heldLot_isSkippedByFefo() {
        Env e = setupEnv();
        UUID heldLot = receive(e, "L1", 10, LocalDate.now().plusDays(2));
        UUID freeLot = receive(e, "L2", 5, LocalDate.now().plusDays(10));
        inventory.holdLot(e.farmId(), e.orgId(), e.userId(), heldLot, "moisture check");

        var res = inventory.issue(e.farmId(), e.orgId(), e.userId(),
                new IssueRequest(e.itemId(), new BigDecimal("5"), "herd", e.groupId(), null));

        assertThat(res.allocations()).hasSize(1);
        assertThat(res.allocations().get(0).lotId()).isEqualTo(freeLot);
        assertThat(res.allocations().get(0).quantity()).isEqualByComparingTo("5");
    }

    @Test
    @Transactional
    void heldLot_cannotBeReserved() {
        Env e = setupEnv();
        UUID lot = receive(e, "L1", 10, LocalDate.now().plusDays(10));
        inventory.holdLot(e.farmId(), e.orgId(), e.userId(), lot, "suspected mold");

        assertThatThrownBy(() -> inventory.reserve(e.farmId(), e.orgId(), e.userId(),
                new ReservationRequest(e.itemId(), new BigDecimal("5"), "herd", e.groupId(), null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @Transactional
    void releasedLot_isUsableAgain() {
        Env e = setupEnv();
        UUID lot = receive(e, "L1", 10, LocalDate.now().plusDays(10));
        LotDto held = inventory.holdLot(e.farmId(), e.orgId(), e.userId(), lot, "lab check");
        assertThat(held.blocked()).isTrue();
        assertThat(held.blockReason()).isEqualTo("manual");

        LotDto released = inventory.releaseLot(e.farmId(), e.orgId(), e.userId(), lot, "lab clear");
        assertThat(released.blocked()).isFalse();
        assertThat(released.blockReason()).isNull();

        var res = inventory.issue(e.farmId(), e.orgId(), e.userId(),
                new IssueRequest(e.itemId(), new BigDecimal("4"), "herd", e.groupId(), null));
        assertThat(res.allocations().get(0).lotId()).isEqualTo(lot);
    }

    @Test
    @Transactional
    void lateCropHold_blocksCornAlreadyInStock() {
        Env e = setupEnv();
        UUID invLot = receive(e, "CORN-1", 20, LocalDate.now().plusDays(30));
        UUID traceLot = createTraceLot(e, "TL-CORN", "active");
        inventory.linkTraceLot(e.farmId(), invLot, traceLot);

        jdbc.update("update trace_lots set status = 'quarantined' where id = ?", traceLot);

        assertThatThrownBy(() -> inventory.issue(e.farmId(), e.orgId(), e.userId(),
                new IssueRequest(e.itemId(), new BigDecimal("5"), "herd", e.groupId(), null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @Transactional
    void holdReachesStockThroughProcessing() {
        Env e = setupEnv();
        UUID corn = createTraceLot(e, "TL-CORN", "active");
        UUID dried = createTraceLot(e, "TL-DRIED", "active");
        jdbc.update("""
                insert into trace_lot_edges (organization_id, farm_id, parent_lot_id, child_lot_id,
                                             relation_type, source_domain, quantity, uom_code)
                values (?, ?, ?, ?, 'processed_into', 'post_production', 80, 'kg')
                """, e.orgId(), e.farmId(), corn, dried);

        UUID invLot = receive(e, "STOCK-DRIED", 20, LocalDate.now().plusDays(30));
        inventory.linkTraceLot(e.farmId(), invLot, dried);

        jdbc.update("update trace_lots set status = 'quarantined' where id = ?", corn);

        Boolean blocked = jdbc.queryForObject("select inv_lot_blocked(?)", Boolean.class, invLot);
        String reason = jdbc.queryForObject("select inv_lot_block_reason(?)", String.class, invLot);
        assertThat(blocked).isTrue();
        assertThat(reason).isEqualTo("trace_lot");
    }

    @Test
    @Transactional
    void releasingManualHold_keepsTraceHold() {
        Env e = setupEnv();
        UUID invLot = receive(e, "L1", 10, LocalDate.now().plusDays(30));
        UUID traceLot = createTraceLot(e, "TL-Q", "quarantined");
        inventory.linkTraceLot(e.farmId(), invLot, traceLot);

        inventory.holdLot(e.farmId(), e.orgId(), e.userId(), invLot, "manual hold");
        LotDto afterRelease = inventory.releaseLot(e.farmId(), e.orgId(), e.userId(), invLot, "release manual");

        assertThat(afterRelease.blocked()).isTrue();
        assertThat(afterRelease.blockReason()).isEqualTo("trace_lot");
    }

    @Test
    @Transactional
    void rationRunway_leavesOutHeldStock() {
        Env e = setupEnv();
        UUID held = receive(e, "L1", 20, LocalDate.now().plusDays(30));
        receive(e, "L2", 20, LocalDate.now().plusDays(30));
        inventory.holdLot(e.farmId(), e.orgId(), e.userId(), held, "hold half");

        var stock = inventory.stock(e.farmId(), e.orgId()).stream()
                .filter(s -> s.itemId().equals(e.itemId()))
                .findFirst().orElseThrow();
        assertThat(stock.onHand()).isEqualByComparingTo("40");
        assertThat(stock.available()).isEqualByComparingTo("20");
    }

    @Test
    @Transactional
    void feedingWithOnlyHeldStock_isSavedAndMarked() {
        Env e = setupEnv();
        UUID held = receive(e, "L1", 10, LocalDate.now().plusDays(30));
        inventory.holdLot(e.farmId(), e.orgId(), e.userId(), held, "pending lab");

        FeedingDto dto = feeding.record(e.farmId(), e.orgId(), e.userId(), new FeedingCommand(
                null, e.groupId(), e.itemId(), null, new BigDecimal("5"), "kg",
                OffsetDateTime.now(ZoneOffset.UTC), null, null));

        assertThat(dto.stockStatus()).isEqualTo("short");
        assertThat(dto.issuedKg()).isEqualByComparingTo("0");
        assertThat(dto.heldStockPresent()).isTrue();

        List<UnsettledFeedingDto> unsettled = feeding.unsettled(e.farmId()).feedings();
        assertThat(unsettled).isNotEmpty();
        assertThat(unsettled.get(0).eventId()).isEqualTo(dto.id());
        assertThat(unsettled.get(0).heldStockPresent()).isTrue();
    }

    @Test
    @Transactional
    void holdOnLotOfOtherFarm_isRefused() {
        Env a = setupEnv();
        Env b = setupEnv();
        UUID lotA = receive(a, "L1", 10, LocalDate.now().plusDays(30));

        assertThatThrownBy(() -> inventory.holdLot(b.farmId(), b.orgId(), b.userId(), lotA, "cross-farm"))
                .isInstanceOf(AccessDeniedException.class);
    }
}
