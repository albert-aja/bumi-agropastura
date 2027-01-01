package com.bumi.agropastura.livestock;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

/** The animal list reads mother state in one query, however many animals there are. */
class AnimalListQueryCountTest {

    @Test
    void queryCountDoesNotGrowWithTheNumberOfAnimals() {
        assertThat(queries(200)).isEqualTo(queries(1)).isEqualTo(3);
    }

    private static int queries(int animals) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID farm = UUID.randomUUID();
        List<LivestockDtos.AnimalDto> page = new ArrayList<>();
        for (int i = 0; i < animals; i++) {
            page.add(new LivestockDtos.AnimalDto(UUID.randomUUID(), UUID.randomUUID(), "C-" + i, null, "female",
                    null, null, null, "active", null));
        }
        when(jdbc.query(contains("order by tag, id limit"), any(RowMapper.class), any(Object[].class)))
                .thenReturn(new ArrayList<>(page));
        HerdLedger ledger = mock(HerdLedger.class);
        when(ledger.zone(farm)).thenReturn(java.time.ZoneId.of("Asia/Jakarta"));
        LivestockService service = new LivestockService(jdbc, null, null, null, null, ledger, null, null, null, null, null,
                new MotherCareReader(jdbc));

        assertThat(service.animalsPage(farm, null, 200, 0).items()).hasSize(animals);
        return mockingDetails(jdbc).getInvocations().size();
    }
}
