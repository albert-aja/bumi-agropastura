package com.bumi.agropastura.notify;

import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventHandler;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.ModuleConfigService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Turns high-priority operational/safety alerts into deduplicated {@code notification_deliveries} push rows
 * inside the dispatcher's transaction. Never performs network calls.
 *
 * <p>Role & module rules:
 * <ul>
 *   <li>{@code NEGATIVE_MARGIN}: strictly {@code MANAGER+} and only when {@code ag_business} is enabled.</li>
 *   <li>{@code TOXIC_AMMONIA_ALERT}, {@code AERATOR_REQUIRED}: {@code FIELD_OPERATOR+}.</li>
 *   <li>{@code PHI_HOLD_ACTIVE}, {@code DEVICE_STALE}: {@code SUPERVISOR+}.</li>
 *   <li>Any other {@code CRITICAL} alert: {@code SUPERVISOR+}.</li>
 * </ul>
 */
@Component
public class OperationalAlertNotificationHandler implements DomainEventHandler {

    private record Rule(Role minRole, String routePrefix, String requiredModule, String titleKey, String bodyKey) {}

    public static final Set<String> ALLOWLISTED_CODES = Set.of(
            "TOXIC_AMMONIA_ALERT",
            "AERATOR_REQUIRED",
            "NEGATIVE_MARGIN",
            "PHI_HOLD_ACTIVE",
            "DEVICE_STALE"
    );

    private static final Map<String, Rule> RULES = Map.of(
            "TOXIC_AMMONIA_ALERT", new Rule(Role.FIELD_OPERATOR, "/aquaculture?farmId=", "aquaculture",
                    "alert.TOXIC_AMMONIA_ALERT.title", "alert.TOXIC_AMMONIA_ALERT.body"),
            "AERATOR_REQUIRED", new Rule(Role.FIELD_OPERATOR, "/aquaculture?farmId=", "aquaculture",
                    "alert.AERATOR_REQUIRED.title", "alert.AERATOR_REQUIRED.body"),
            "NEGATIVE_MARGIN", new Rule(Role.MANAGER, "/finance?farmId=", "ag_business",
                    "alert.NEGATIVE_MARGIN.title", "alert.NEGATIVE_MARGIN.body"),
            "PHI_HOLD_ACTIVE", new Rule(Role.SUPERVISOR, "/inventory?farmId=", null,
                    "alert.PHI_HOLD_ACTIVE.title", "alert.PHI_HOLD_ACTIVE.body"),
            "DEVICE_STALE", new Rule(Role.SUPERVISOR, "/devices?farmId=", null,
                    "alert.DEVICE_STALE.title", "alert.DEVICE_STALE.body")
    );

    private static final Rule GENERIC_CRITICAL = new Rule(
            Role.SUPERVISOR, "/alerts?farmId=", null, "alert.generic.title", "alert.generic.body");

    private final RecipientQuery recipients;
    private final ModuleConfigService modules;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Map<String, Properties> bundles;

    public OperationalAlertNotificationHandler(
            RecipientQuery recipients, ModuleConfigService modules, JdbcTemplate jdbc, Clock clock) {
        this.recipients = recipients;
        this.modules = modules;
        this.jdbc = jdbc;
        this.clock = clock;
        this.bundles = Map.of(
                "en", load("notifications_en.properties"),
                "id", load("notifications_id.properties"));
    }

    @Override
    public String consumerKey() {
        return "operational-alert-notifications";
    }

    @Override
    public boolean handles(String eventType) {
        return DomainEventPublisher.OPERATIONAL_ALERT_RAISED.equals(eventType);
    }

    @Override
    public void handle(DomainEvent event) {
        if (event.farmId() == null) return;
        Map<String, Object> p = event.payload();
        String code = p.get("code") == null ? "" : String.valueOf(p.get("code")).trim().toUpperCase(Locale.ROOT);
        String severity = p.get("severity") == null ? "" : String.valueOf(p.get("severity")).trim().toUpperCase(Locale.ROOT);
        String message = p.get("message") == null ? code : String.valueOf(p.get("message")).strip();

        Rule rule = RULES.get(code);
        if (rule == null) {
            if (!"CRITICAL".equals(severity)) return;
            rule = GENERIC_CRITICAL;
        }

        Map<String, Object> farmInfo = jdbc.queryForMap(
                "select name, organization_id from farms where id = ?", event.farmId());
        String farmName = String.valueOf(farmInfo.get("name"));
        UUID orgId = (UUID) farmInfo.get("organization_id");

        if (rule.requiredModule() != null && !modules.isEnabled(orgId, rule.requiredModule())) {
            return;
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime expiresAt = now.plusHours(24);
        OffsetDateTime dedupSince = now.minusHours(6);
        String route = rule.routePrefix() + event.farmId();

        for (RecipientQuery.Recipient r : recipients.forFarm(event.farmId(), rule.minRole(), null)) {
            Properties msgs = bundles.getOrDefault(r.locale(), bundles.get("en"));
            String title = fmt(msgs, rule.titleKey(), farmName);
            String body = fmt(msgs, rule.bodyKey(), farmName, message);

            Integer recent = jdbc.queryForObject("""
                    select count(*) from notification_deliveries
                     where farm_id = ? and user_id = ? and channel = 'push'
                       and title = ? and route = ? and created_at >= ?
                       and status in ('pending', 'sent')""",
                    Integer.class, event.farmId(), r.userId(), title, route, dedupSince);
            if (recent != null && recent > 0) continue;

            jdbc.update("""
                    insert into notification_deliveries
                        (event_id, farm_id, user_id, channel, address, title, body, route,
                         status, attempts, next_attempt_at, expires_at, created_at)
                    values (?, ?, ?, 'push', ?, ?, ?, ?, 'pending', 0, ?, ?, ?)
                    on conflict (event_id, channel, address) do nothing""",
                    event.id(), event.farmId(), r.userId(), r.token(), title, body, route, now, expiresAt, now);
        }
    }

    public static boolean shouldNotify(String code, String severity) {
        if (code != null && ALLOWLISTED_CODES.contains(code.trim().toUpperCase(Locale.ROOT))) {
            return true;
        }
        return severity != null && "CRITICAL".equalsIgnoreCase(severity.trim());
    }

    private static String fmt(Properties props, String key, Object... args) {
        return MessageFormat.format(props.getProperty(key, key), args);
    }

    private static Properties load(String file) {
        Properties props = new Properties();
        try (InputStream in = OperationalAlertNotificationHandler.class.getClassLoader().getResourceAsStream(file)) {
            if (in == null) throw new IllegalStateException("missing resource: " + file);
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("failed to load " + file, e);
        }
        return props;
    }
}
