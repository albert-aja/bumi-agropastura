package com.bumi.agropastura.livestock.parasite;

import com.bumi.agropastura.cropprotection.ResistanceRotationService;
import com.bumi.agropastura.health.VetFollowUpService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ParasiteControlServiceQueryTest {

    @Test
    void rotationHistoryIsReadOnceForTheWholeFarmNotOncePerHerd() {
        UUID farmId = UUID.randomUUID();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), org.mockito.ArgumentMatchers.eq(String.class), any(Object[].class)))
                .thenReturn("Asia/Jakarta");
        when(jdbc.query(startsWith("select id, code, name from animal_groups"), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(call -> {
                    RowMapper<?> mapper = call.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getObject("id", UUID.class)).thenReturn(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
                    return List.of(mapper.mapRow(rs, 0), mapper.mapRow(rs, 1), mapper.mapRow(rs, 2));
                });
        ResistanceRotationService rotation = mock(ResistanceRotationService.class);
        when(rotation.previewForHerds(farmId)).thenReturn(Map.of());

        var service = new ParasiteControlService(jdbc,
                Clock.fixed(Instant.parse("2027-01-02T03:00:00Z"), ZoneOffset.UTC),
                mock(VetFollowUpService.class), rotation);

        assertThat(service.evaluate(farmId).cues()).hasSize(3);
        verify(rotation).previewForHerds(farmId);
        verify(rotation, never()).previewForHerd(any(), any(), any());
    }
}
