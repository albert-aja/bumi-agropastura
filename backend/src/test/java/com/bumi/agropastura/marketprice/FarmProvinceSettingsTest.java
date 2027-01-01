package com.bumi.agropastura.marketprice;

import com.bumi.agropastura.dto.ApiDtos.FarmSettingsRequest;
import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.mapper.ZoneAttributeVersionMapper;
import com.bumi.agropastura.platform.WaterRecalcService;
import com.bumi.agropastura.platform.ZoneAttributeService;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

class FarmProvinceSettingsTest {

    @Test
    void provincesValidateKnownBpsCodesOnly() {
        assertTrue(Provinces.isValidBps("12"));
        assertEquals("Sumatera Utara", Provinces.byBps("12").name());
        assertTrue(Provinces.isValidBps("31"));
        assertTrue(Provinces.isValidBps("92"));
        assertFalse(Provinces.isValidBps("99"));
        assertFalse(Provinces.isValidBps("NATIONAL"));
        assertFalse(Provinces.isValidBps("1"));
        assertFalse(Provinces.isValidBps(""));
        assertFalse(Provinces.isValidBps(null));
    }

    @Test
    void updateSettingsAcceptsValidProvinceAndClearsBlankOrNull() {
        FarmMapper farms = mock(FarmMapper.class);
        ZoneAttributeService service = new ZoneAttributeService(
                mock(ZoneAttributeVersionMapper.class), farms, mock(WaterRecalcService.class));
        UUID farmId = UUID.randomUUID();
        Farm stored = new Farm();
        stored.setId(farmId);
        stored.setProvinceCode("12");
        when(farms.selectById(farmId)).thenReturn(stored);

        Farm updated = service.updateSettings(farmId, new FarmSettingsRequest(" 12 "));
        assertEquals("12", updated.getProvinceCode());
        verify(farms, times(1)).update(isNull(), any());

        stored.setProvinceCode(null);
        assertNull(service.updateSettings(farmId, new FarmSettingsRequest("   ")).getProvinceCode());
        assertNull(service.updateSettings(farmId, new FarmSettingsRequest(null)).getProvinceCode());
        verify(farms, times(3)).update(isNull(), any());
    }

    @Test
    void updateSettingsRejectsUnknownProvinceWithoutWriting() {
        FarmMapper farms = mock(FarmMapper.class);
        ZoneAttributeService service = new ZoneAttributeService(
                mock(ZoneAttributeVersionMapper.class), farms, mock(WaterRecalcService.class));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.updateSettings(UUID.randomUUID(), new FarmSettingsRequest("99")));
        assertTrue(ex.getMessage().contains("99"));
        verifyNoInteractions(farms);
    }
}
