package com.bumi.agropastura.livestock;

import com.bumi.agropastura.livestock.LivestockService.BreedingTraits;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProfileTraitsServiceTest {

    private static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");
    private static final UUID GROUP = UUID.fromString("e0000000-0000-0000-0000-000000000001");
    private static final LocalDate DAY = LocalDate.of(2026, 6, 1);

    private static LivestockService serviceWith(JdbcTemplate jdbc) {
        return new LivestockService(jdbc, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void resolveBreedingTraits_prefersPinnedHerdProfile_evenWhenNull() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(contains("from herd_profile_assignments"), any(RowMapper.class), eq(FARM), eq(GROUP), eq(DAY)))
                .thenReturn(List.of(new BreedingTraits(290, 22)));

        BreedingTraits custom = serviceWith(jdbc).resolveBreedingTraits(FARM, GROUP, "cattle", DAY);
        assertThat(custom.gestationDays()).isEqualTo(290);
        assertThat(custom.oestrousCycleDays()).isEqualTo(22);
        assertThat(LivestockMath.expectedDueDate(DAY, custom.gestationDays())).isEqualTo(DAY.plusDays(290));
        assertThat(LivestockMath.heatCheckDate(DAY, custom.oestrousCycleDays())).isEqualTo(DAY.plusDays(22));
        verify(jdbc, never()).query(contains("from species_profiles"), any(RowMapper.class), anyString());

        // Null traits on pinned profile MUST stay null (never silently replaced with defaults)
        when(jdbc.query(contains("from herd_profile_assignments"), any(RowMapper.class), eq(FARM), eq(GROUP), eq(DAY)))
                .thenReturn(List.of(new BreedingTraits(null, null)));
        BreedingTraits empty = serviceWith(jdbc).resolveBreedingTraits(FARM, GROUP, "cattle", DAY);
        assertThat(empty.gestationDays()).isNull();
        assertThat(empty.oestrousCycleDays()).isNull();
    }

    @Test
    void resolveBreedingTraits_fallsBackToGlobalProfileThenMathDefaults() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(contains("from herd_profile_assignments"), any(RowMapper.class), eq(FARM), eq(GROUP), eq(DAY)))
                .thenReturn(List.of());
        when(jdbc.query(contains("from species_profiles"), any(RowMapper.class), eq("cattle")))
                .thenReturn(List.of(new BreedingTraits(283, 21)));

        BreedingTraits global = serviceWith(jdbc).resolveBreedingTraits(FARM, GROUP, "cattle", DAY);
        assertThat(global.gestationDays()).isEqualTo(283);
        assertThat(global.oestrousCycleDays()).isEqualTo(21);

        // Species without seeded profile (buffalo, sheep, pig) fall back to LivestockMath map
        when(jdbc.query(contains("from species_profiles"), any(RowMapper.class), eq("buffalo")))
                .thenReturn(List.of());
        BreedingTraits buffalo = serviceWith(jdbc).resolveBreedingTraits(FARM, GROUP, "buffalo", DAY);
        assertThat(buffalo.gestationDays()).isEqualTo(310);
        assertThat(buffalo.oestrousCycleDays()).isEqualTo(21);
    }
}
