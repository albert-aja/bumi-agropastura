package com.bumi.agropastura.notify;

import com.bumi.agropastura.events.DomainEvent;
import com.bumi.agropastura.events.DomainEventHandler;
import com.bumi.agropastura.events.DomainEventPublisher;
import com.bumi.agropastura.security.Role;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Turns fire watch domain events into {@code notification_deliveries} rows inside the dispatcher's transaction.
 * Never performs network calls.
 */
@Component
public class FireNotificationHandler implements DomainEventHandler {

    private static final DateTimeFormatter SEEN_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final RecipientQuery recipients;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Map<String, Properties> bundles;

    public FireNotificationHandler(RecipientQuery recipients, JdbcTemplate jdbc, Clock clock) {
        this.recipients = recipients;
        this.jdbc = jdbc;
        this.clock = clock;
        this.bundles = Map.of(
                "en", load("notifications_en.properties"),
                "id", load("notifications_id.properties"));
    }

    @Override
    public String consumerKey() {
        return "fire-notifications";
    }

    @Override
    public boolean handles(String eventType) {
        return DomainEventPublisher.FIRE_SMOKE_REPORTED.equals(eventType)
                || DomainEventPublisher.FIRE_HOTSPOT_FOUND.equals(eventType);
    }

    @Override
    public void handle(DomainEvent event) {
        if (event.farmId() == null) return;
        Map<String, Object> farmInfo = jdbc.queryForMap("select name, timezone from farms where id = ?", event.farmId());
        String farmName = String.valueOf(farmInfo.get("name"));
        ZoneId zone = ZoneId.of(String.valueOf(farmInfo.get("timezone")));

        Map<String, Object> p = event.payload();
        OffsetDateTime seenAt = OffsetDateTime.parse(String.valueOf(p.get("seenAt")));
        String seenLocal = seenAt.atZoneSameInstant(zone).format(SEEN_FMT);
        OffsetDateTime expiresAt = seenAt.plusHours(24);
        OffsetDateTime now = OffsetDateTime.now(clock);
        String route = "/fire?farmId=" + event.farmId();

        boolean isSmoke = DomainEventPublisher.FIRE_SMOKE_REPORTED.equals(event.eventType());
        Role minRole = isSmoke ? Role.FIELD_OPERATOR : Role.SUPERVISOR;
        UUID except = isSmoke && p.get("reportedBy") != null ? UUID.fromString(String.valueOf(p.get("reportedBy"))) : null;

        for (RecipientQuery.Recipient r : recipients.forFarm(event.farmId(), minRole, except)) {
            Properties msgs = bundles.getOrDefault(r.locale(), bundles.get("en"));
            String title;
            String body;
            if (isSmoke) {
                String note = p.get("note") == null ? "" : String.valueOf(p.get("note")).strip();
                title = fmt(msgs, "fire.smoke.title", farmName);
                body = note.isEmpty()
                        ? fmt(msgs, "fire.smoke.body.nonote", farmName, seenLocal)
                        : fmt(msgs, "fire.smoke.body", farmName, seenLocal, note);
            } else {
                long km = Math.round(((Number) p.get("km")).doubleValue());
                String bearingKey = String.valueOf(p.get("bearing"));
                String bearing = msgs.getProperty("fire.dir." + bearingKey, bearingKey);
                int count = ((Number) p.get("count")).intValue();
                title = fmt(msgs, "fire.hotspot.title", farmName);
                body = fmt(msgs, "fire.hotspot.body", farmName, km, bearing, count, seenLocal);
            }

            jdbc.update("""
                    insert into notification_deliveries
                        (event_id, farm_id, user_id, channel, address, title, body, route,
                         status, attempts, next_attempt_at, expires_at, created_at)
                    values (?, ?, ?, 'push', ?, ?, ?, ?, 'pending', 0, ?, ?, ?)
                    on conflict (event_id, channel, address) do nothing""",
                    event.id(), event.farmId(), r.userId(), r.token(), title, body, route, now, expiresAt, now);
        }
    }

    private static String fmt(Properties props, String key, Object... args) {
        return MessageFormat.format(props.getProperty(key, key), args);
    }

    private static Properties load(String file) {
        Properties props = new Properties();
        try (InputStream in = FireNotificationHandler.class.getClassLoader().getResourceAsStream(file)) {
            if (in == null) throw new IllegalStateException("missing resource: " + file);
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("failed to load " + file, e);
        }
        return props;
    }
}
