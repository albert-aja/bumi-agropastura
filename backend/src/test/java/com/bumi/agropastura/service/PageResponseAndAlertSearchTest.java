package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import com.bumi.agropastura.config.UuidTypeHandler;
import com.bumi.agropastura.dto.ApiDtos.AnomalyAlertDto;
import com.bumi.agropastura.dto.PageResponse;
import com.bumi.agropastura.entity.AnomalyAlert;
import com.bumi.agropastura.mapper.AlertTransitionMapper;
import com.bumi.agropastura.mapper.AnomalyAlertMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PageResponseAndAlertSearchTest {

    @Test
    void clampLimitAndOffset_enforceBounds() {
        assertEquals(PageResponse.DEFAULT_LIMIT, PageResponse.clampLimit(null));
        assertEquals(1, PageResponse.clampLimit(0));
        assertEquals(1, PageResponse.clampLimit(-20));
        assertEquals(25, PageResponse.clampLimit(25));
        assertEquals(PageResponse.MAX_LIMIT, PageResponse.clampLimit(999));

        assertEquals(0, PageResponse.clampOffset(null));
        assertEquals(0, PageResponse.clampOffset(-5));
        assertEquals(0, PageResponse.clampOffset(0));
        assertEquals(40, PageResponse.clampOffset(40));
    }

    @Test
    void pageResponseOf_computesHasMoreAccurately() {
        PageResponse<String> first = PageResponse.of(List.of("a", "b"), 2, 0, 5);
        assertEquals(5, first.totalCount());
        assertTrue(first.hasMore());

        PageResponse<String> last = PageResponse.of(List.of("e"), 2, 4, 5);
        assertFalse(last.hasMore());

        PageResponse<String> exact = PageResponse.of(List.of("a", "b"), 2, 0, 2);
        assertFalse(exact.hasMore());

        PageResponse<String> empty = PageResponse.of(List.of(), 25, 0, 0);
        assertEquals(0, empty.totalCount());
        assertFalse(empty.hasMore());
    }

    @Test
    void escapeLike_escapesWildcardsAndBackslashes() {
        assertEquals("", PageResponse.escapeLike(null));
        assertEquals("100\\%\\_done\\\\now", PageResponse.escapeLike("100%_done\\now"));
    }

    @Test
    void respond_preservesLegacyArrayAndSetsHeaders() {
        PageResponse<String> page = PageResponse.of(List.of("x"), 10, 0, 3);

        ResponseEntity<?> paged = PageResponse.respond(page, true);
        assertInstanceOf(PageResponse.class, paged.getBody());
        assertEquals("3", paged.getHeaders().getFirst("X-Total-Count"));
        assertEquals("10", paged.getHeaders().getFirst("X-Limit"));
        assertEquals("0", paged.getHeaders().getFirst("X-Offset"));
        assertEquals("true", paged.getHeaders().getFirst("X-Has-More"));

        ResponseEntity<?> raw = PageResponse.respond(page, false);
        assertInstanceOf(List.class, raw.getBody());
        assertEquals(List.of("x"), raw.getBody());
        assertEquals("3", raw.getHeaders().getFirst("X-Total-Count"));
        assertEquals("true", raw.getHeaders().getFirst("X-Has-More"));
    }

    @Test
    void alertSearch_usesParameterizedBindingsAndPreservesCount() {
        AnomalyAlertMapper alertMapper = mock(AnomalyAlertMapper.class);
        AlertTransitionMapper transitionMapper = mock(AlertTransitionMapper.class);
        AlertService service = new AlertService(alertMapper, transitionMapper);

        UUID farmId = UUID.randomUUID();
        AnomalyAlert a = new AnomalyAlert();
        a.setId(UUID.randomUUID());
        a.setFarmId(farmId);
        a.setZoneId(UUID.randomUUID());
        a.setCode("SENSOR_DRIFT");
        a.setSeverity("WARNING");
        a.setStatus("OPEN");
        a.setMessage("100% drift_check");
        a.setDetails(Map.of());
        a.setFirstSeenDate(LocalDate.of(2026, 12, 1));
        a.setLastSeenDate(LocalDate.of(2026, 12, 2));
        a.setOccurrenceCount(2);
        a.setCreatedAt(OffsetDateTime.now());

        when(alertMapper.selectCount(any())).thenReturn(7L);
        when(alertMapper.selectList(any())).thenReturn(List.of(a));

        String rawSearch = "100%_'; DROP TABLE anomaly_alerts; --";
        PageResponse<AnomalyAlertDto> page = service.listPage(List.of(farmId),
                new AlertService.AlertFilter(null, false, null, false, null, null, null, null, 999, -10, rawSearch));

        assertEquals(PageResponse.MAX_LIMIT, page.limit());
        assertEquals(0, page.offset());
        assertEquals(7L, page.totalCount());
        assertTrue(page.hasMore());
        assertEquals(1, page.items().size());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<AnomalyAlert>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(alertMapper).selectList(captor.capture());
        LambdaQueryWrapper<AnomalyAlert> wrapper = (LambdaQueryWrapper<AnomalyAlert>) captor.getValue();
        MybatisConfiguration cfg = new MybatisConfiguration();
        cfg.getTypeHandlerRegistry().register(UUID.class, new UuidTypeHandler());
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(cfg, ""), AnomalyAlert.class);
        String sql = wrapper.getSqlSegment();

        // User input must never be interpolated directly into the SQL segment.
        assertFalse(sql.contains("DROP TABLE"));
        assertTrue(sql.contains("ilike"), "Expected ilike in SQL: " + sql);
        assertTrue(sql.contains("HARVEST\\_"), "Expected harvest filter in SQL: " + sql);
        String expectedPattern = "%" + PageResponse.escapeLike(rawSearch) + "%";
        assertTrue(wrapper.getParamNameValuePairs().containsValue(expectedPattern));
    }

    @Test
    void alertSearch_emptyFarmsAndInvalidFilters() {
        AnomalyAlertMapper alertMapper = mock(AnomalyAlertMapper.class);
        AlertTransitionMapper transitionMapper = mock(AlertTransitionMapper.class);
        AlertService service = new AlertService(alertMapper, transitionMapper);

        PageResponse<AnomalyAlertDto> empty = service.listPage(List.of(),
                new AlertService.AlertFilter(null, false, null, true, null, null, null, null, 0, -3, "abc"));
        assertEquals(1, empty.limit());
        assertEquals(0, empty.offset());
        assertEquals(0L, empty.totalCount());
        assertFalse(empty.hasMore());

        UUID farmId = UUID.randomUUID();
        assertThrows(ResponseStatusException.class, () -> service.listPage(List.of(farmId),
                new AlertService.AlertFilter(null, false, null, true, "BOGUS", null, null, null, 25, 0, null)));
        assertThrows(ResponseStatusException.class, () -> service.listPage(List.of(farmId),
                new AlertService.AlertFilter(null, false, null, true, null, "EXTREME", null, null, 25, 0, null)));
    }
}
