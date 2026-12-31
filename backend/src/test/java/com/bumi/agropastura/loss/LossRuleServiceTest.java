package com.bumi.agropastura.loss;

import com.bumi.agropastura.loss.LossDtos.LossRuleDto;
import com.bumi.agropastura.loss.LossDtos.LossType;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LossRuleServiceTest {

    private static final UUID ORG = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID MANAGER = UUID.fromString("b0000000-0000-0000-0000-000000000002");
    private static final UUID SUPERVISOR = UUID.fromString("b0000000-0000-0000-0000-000000000003");

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final LossRuleService service = new LossRuleService(jdbc);

    private void managerIs(UUID userId) {
        when(jdbc.queryForList(contains("role in ('owner', 'manager')"), eq(ORG), eq(userId)))
                .thenReturn(List.of(Map.of("1", 1)));
    }

    @Test
    void rulesAreOffByDefault() {
        List<LossRuleDto> rules = service.rules(ORG);

        assertEquals(List.of(LossType.values()), rules.stream().map(LossRuleDto::lossType).toList());
        assertTrue(rules.stream().noneMatch(LossRuleDto::enabled));
        assertEquals(0, BigDecimal.ONE.compareTo(rules.get(0).minQuantity()));
        assertTrue(rules.stream().skip(1).allMatch(r -> r.minQuantity() == null));
        assertTrue(rules.stream().allMatch(r -> r.minKg() == null));
    }

    @Test
    void enablingWithoutALimitIsRefused() {
        managerIs(MANAGER);
        for (LossType type : LossType.values()) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.save(MANAGER, ORG, new LossRuleDto(type, true, null, null)), type.name());
        }
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void limitsMustFitTheLossType() {
        managerIs(MANAGER);
        BigDecimal two = new BigDecimal("2");
        List<LossRuleDto> bad = List.of(
                new LossRuleDto(LossType.CATTLE_DEATH, false, null, two),
                new LossRuleDto(LossType.HARVEST_WRITEOFF, false, null, two),
                new LossRuleDto(LossType.COLD_SPOILAGE, false, two, null),
                new LossRuleDto(LossType.POND_MORTALITY, true, BigDecimal.ZERO, null),
                new LossRuleDto(LossType.POND_MORTALITY, true, null, new BigDecimal("-1")),
                new LossRuleDto(LossType.CATTLE_DEATH, true, new BigDecimal("1.5"), null),
                new LossRuleDto(null, false, null, null));
        for (LossRuleDto rule : bad) {
            assertThrows(IllegalArgumentException.class, () -> service.save(MANAGER, ORG, rule), rule.toString());
        }
    }

    @Test
    void validRuleIsSaved() {
        managerIs(MANAGER);
        LossRuleDto rule = new LossRuleDto(LossType.POND_MORTALITY, true, null, new BigDecimal("12.5"));

        assertEquals(rule, service.save(MANAGER, ORG, rule));

        verify(jdbc).update(contains("insert into loss_rules"), eq(ORG), eq("pond_mortality"), eq(true),
                isNull(), eq(new BigDecimal("12.5")), eq(MANAGER));
    }

    @Test
    void onlyOwnerOrManagerMaySave() {
        managerIs(MANAGER);
        LossRuleDto rule = new LossRuleDto(LossType.CATTLE_DEATH, true, BigDecimal.ONE, null);

        assertThrows(AccessDeniedException.class, () -> service.save(SUPERVISOR, ORG, rule));
        assertThrows(AccessDeniedException.class, () -> service.organizationRules(SUPERVISOR, ORG));
        assertEquals(4, service.organizationRules(MANAGER, ORG).size());
    }
}
