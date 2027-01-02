package com.bumi.agropastura.notify;

import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OperationalAlertNotificationHandlerTest {

    private static final Instant NOW = Instant.parse("2027-01-02T04:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void negativeMarginRequiresManagerAndAgBusinessModule() {
        RecipientQuery recipients = mock(RecipientQuery.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID farmId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        when(jdbc.queryForMap(anyString(), eq(farmId)))
                .thenReturn(Map.of("name", "Estate A", "organization_id", orgId));
        when(modules.isEnabled(orgId, "ag_business")).thenReturn(false);

        OperationalAlertNotificationHandler h = new OperationalAlertNotificationHandler(recipients, modules, jdbc, CLOCK);
        DomainEvent ev = new DomainEvent(eventId, orgId, farmId, DomainEventPublisher.OPERATIONAL_ALERT_RAISED,
                "anomaly_alert", UUID.randomUUID(),
                Map.of("code", "NEGATIVE_MARGIN", "severity", "WARNING", "message", "Margin below 0"));
        h.handle(ev);
        verifyNoInteractions(recipients);

        when(modules.isEnabled(orgId, "ag_business")).thenReturn(true);
        when(recipients.forFarm(farmId, Role.MANAGER, null))
                .thenReturn(List.of(new RecipientQuery.Recipient(UUID.randomUUID(), "tok-1", "en")));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any(), any(), any(), any())).thenReturn(0);

        h.handle(ev);
        verify(recipients).forFarm(farmId, Role.MANAGER, null);
        verify(jdbc).update(contains("insert into notification_deliveries"),
                eq(eventId), eq(farmId), any(), eq("tok-1"),
                contains("Negative margin warning"), contains("Margin below 0"),
                eq("/finance?farmId=" + farmId), any(), any(), any());
    }

    @Test
    void skipsInfoUnknownAlertsAndSuppressesRecentDuplicate() {
        RecipientQuery recipients = mock(RecipientQuery.class);
        ModuleConfigService modules = mock(ModuleConfigService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        UUID farmId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();

        OperationalAlertNotificationHandler h = new OperationalAlertNotificationHandler(recipients, modules, jdbc, CLOCK);
        h.handle(new DomainEvent(UUID.randomUUID(), orgId, farmId, DomainEventPublisher.OPERATIONAL_ALERT_RAISED,
                "anomaly_alert", UUID.randomUUID(),
                Map.of("code", "SOMETHING_INFO", "severity", "INFO", "message", "FYI")));
        verifyNoInteractions(jdbc, recipients);

        when(jdbc.queryForMap(anyString(), eq(farmId)))
                .thenReturn(Map.of("name", "Estate A", "organization_id", orgId));
        when(modules.isEnabled(orgId, "aquaculture")).thenReturn(true);
        when(recipients.forFarm(farmId, Role.FIELD_OPERATOR, null))
                .thenReturn(List.of(new RecipientQuery.Recipient(UUID.randomUUID(), "tok-2", "id")));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any(), any(), any(), any())).thenReturn(1);

        h.handle(new DomainEvent(UUID.randomUUID(), orgId, farmId, DomainEventPublisher.OPERATIONAL_ALERT_RAISED,
                "anomaly_alert", UUID.randomUUID(),
                Map.of("code", "TOXIC_AMMONIA_ALERT", "severity", "CRITICAL", "message", "NH3 high")));
        verify(jdbc, never()).update(contains("insert into notification_deliveries"),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void shouldNotifyMatchesAllowlistAndCriticalSeverity() {
        assertTrue(OperationalAlertNotificationHandler.shouldNotify("TOXIC_AMMONIA_ALERT", "WARNING"));
        assertTrue(OperationalAlertNotificationHandler.shouldNotify("AERATOR_REQUIRED", "WARNING"));
        assertTrue(OperationalAlertNotificationHandler.shouldNotify("NEGATIVE_MARGIN", "WARNING"));
        assertTrue(OperationalAlertNotificationHandler.shouldNotify("PHI_HOLD_ACTIVE", "WARNING"));
        assertTrue(OperationalAlertNotificationHandler.shouldNotify("DEVICE_STALE", "WARNING"));
        assertTrue(OperationalAlertNotificationHandler.shouldNotify("CUSTOM_ALERT", "CRITICAL"));
        assertFalse(OperationalAlertNotificationHandler.shouldNotify("CUSTOM_ALERT", "INFO"));
    }
}
