package com.bumi.agropastura.plantation;

import com.bumi.agropastura.plantation.PlantationService.AgeBandRules;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlantationAgeBandTest {

    private static final UUID FARM = UUID.fromString("c0000000-0000-0000-0000-000000000001");

    @Test
    void defaultRules_matchLegacyBoundariesExactly() {
        assertThat(PlantationService.ageGroup(0)).isEqualTo("immature");
        assertThat(PlantationService.ageGroup(3)).isEqualTo("immature");
        assertThat(PlantationService.ageGroup(4)).isEqualTo("young_mature");
        assertThat(PlantationService.ageGroup(7)).isEqualTo("young_mature");
        assertThat(PlantationService.ageGroup(8)).isEqualTo("prime");
        assertThat(PlantationService.ageGroup(18)).isEqualTo("prime");
        assertThat(PlantationService.ageGroup(19)).isEqualTo("old");
        assertThat(PlantationService.ageGroup(24)).isEqualTo("old");
        assertThat(PlantationService.ageGroup(25)).isEqualTo("replant_due");
    }

    @Test
    void customOrgRules_shiftAgeGroupBoundariesCleanly() {
        AgeBandRules custom = new AgeBandRules(2, 6, 15, 22);
        assertThat(PlantationService.classifyAgeGroup(2, custom)).isEqualTo("immature");
        assertThat(PlantationService.classifyAgeGroup(3, custom)).isEqualTo("young_mature");
        assertThat(PlantationService.classifyAgeGroup(6, custom)).isEqualTo("young_mature");
        assertThat(PlantationService.classifyAgeGroup(7, custom)).isEqualTo("prime");
        assertThat(PlantationService.classifyAgeGroup(15, custom)).isEqualTo("prime");
        assertThat(PlantationService.classifyAgeGroup(16, custom)).isEqualTo("old");
        assertThat(PlantationService.classifyAgeGroup(22, custom)).isEqualTo("old");
        assertThat(PlantationService.classifyAgeGroup(23, custom)).isEqualTo("replant_due");
    }

    @Test
    void resolveOilPalmAgeBands_parsesJsonbOrFallsBackToDefault() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("crop_profile_versions"), eq(String.class), eq("OIL_PALM"), eq(FARM)))
                .thenReturn(List.of("{\"immature_max_years\":2,\"young_mature_max_years\":6,\"prime_max_years\":16,\"old_max_years\":22}"))
                .thenReturn(List.of());

        PlantationService service = new PlantationService(jdbc);
        assertThat(service.resolveOilPalmAgeBands(FARM)).isEqualTo(new AgeBandRules(2, 6, 16, 22));
        assertThat(service.resolveOilPalmAgeBands(FARM)).isEqualTo(AgeBandRules.DEFAULT);
    }

    @Test
    void resolveAgeBands_hasNoDefaultForAnotherCrop() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class), eq("COCOA"), eq(FARM))).thenReturn(List.of());

        assertThat(new PlantationService(jdbc).resolveAgeBands(FARM, "COCOA")).isEmpty();
    }
}
