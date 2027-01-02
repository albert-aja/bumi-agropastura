package com.bumi.agropastura.inventory;

import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceLayerRequest;
import com.bumi.agropastura.finance.SharedSpaceCostDtos.SharedSpaceRuleRequest;
import com.bumi.agropastura.finance.SharedSpaceCostService;
import com.bumi.agropastura.inventory.StockCountDtos.CountSheetLineDto;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountDto;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountLineDto;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountLineInput;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The batched stock count and shared space reads give the same values as the ledger and the subject tables. */
@SpringBootTest(properties = {
        "bumi.security.jwt-secret=test-secret-test-secret-test-secret-123456",
        "bumi.gis.terrain-worker-enabled=false",
        "bumi.gis.satellite-worker-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BUMI_IT_DB_URL", matches = ".+")
@Transactional
class BatchedReadApiTest {
    static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    static final UUID USER = UUID.fromString("b0000000-0000-0000-0000-000000000003");
    static final UUID HERD = UUID.fromString("00000000-0000-0000-0012-000000000101");

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", () -> System.getenv("BUMI_IT_DB_URL"));
        r.add("spring.datasource.username", () -> System.getenv("BUMI_IT_DB_USER"));
        r.add("spring.datasource.password", () -> System.getenv("BUMI_IT_DB_PASSWORD"));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired StockCountService counts;
    @Autowired InventoryService inventory;
    @Autowired SharedSpaceCostService spaces;

    @Test
    void stockCountListAndDetailMatchTheLedger() {
        CountSheetLineDto sheet = counts.countSheet(FARM).get(0);
        UUID id = UUID.randomUUID();
        counts.submit(FARM, ORG, USER, new StockCountRequest(id, sheet.binId(), Instant.now(), null, List.of(
                new StockCountLineInput(sheet.lotId(), sheet.itemId(), null, BigDecimal.ONE),
                new StockCountLineInput(null, sheet.itemId(), "SHELF-X", BigDecimal.TEN))), true);

        StockCountDto detail = counts.get(FARM, id, true);
        assertThat(counts.list(FARM, "submitted", true)).contains(detail);

        StockCountLineDto line = detail.lines().stream()
                .filter(l -> sheet.lotId().equals(l.lotId())).findFirst().orElseThrow();
        BigDecimal book = jdbc.queryForObject("select sum(quantity) from inv_ledger where farm_id = ?"
                + " and bin_id = ? and lot_id = ?", BigDecimal.class, FARM, sheet.binId(), sheet.lotId());
        assertThat(line.bookAtCount()).isEqualByComparingTo(book);
        assertThat(line.bookNow()).isEqualByComparingTo(book);
        assertThat(line.unitCostIdr()).isEqualTo(inventory.lotUnitCost(FARM, sheet.lotId()));

        Integer stocked = jdbc.queryForObject("select count(*) from (select lot_id from inv_ledger"
                        + " where farm_id = ? and bin_id = ? and lot_id is not null group by lot_id"
                        + " having sum(quantity) > 0) x", Integer.class, FARM, sheet.binId());
        assertThat(detail.lines().stream().filter(l -> l.flags().contains("NOT_COUNTED")))
                .hasSize(stocked - 1);

        assertThat(counts.list(FARM, "submitted", false)).contains(counts.get(FARM, id, false));
    }

    @Test
    void sharedSpaceLayersKeepTheirLabels() {
        UUID block = jdbc.queryForObject("select id from blocks where farm_id = ? limit 1", UUID.class, FARM);
        UUID unknown = UUID.randomUUID();
        var rule = spaces.createRule(FARM, new SharedSpaceRuleRequest("polyculture_pond", "block", block, "label check",
                "weight_pct", LocalDate.now(), null, null, List.of(
                new SharedSpaceLayerRequest("a", "herd", HERD, new BigDecimal("100")),
                new SharedSpaceLayerRequest("b", "aqua_cohort", unknown, BigDecimal.ZERO))), USER);

        String herd = jdbc.queryForObject("select code || ' · ' || name from animal_groups where id = ?",
                String.class, HERD);
        assertThat(rule.layers()).extracting(l -> l.subjectLabel())
                .containsExactly(herd, "aqua_cohort:" + unknown.toString().substring(0, 8));
        assertThat(spaces.splitBreakdown(FARM, rule.id(), LocalDate.now(), LocalDate.now()).layers())
                .extracting(l -> l.subjectLabel())
                .containsExactly(herd, "aqua_cohort:" + unknown.toString().substring(0, 8));
    }
}
