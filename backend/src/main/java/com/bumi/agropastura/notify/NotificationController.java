package com.bumi.agropastura.notify;

import com.bumi.agropastura.security.FarmAccessGuard;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/** User-scoped push token registration and notification preferences. */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class NotificationController {

    public record PushTokenRequest(
            @NotBlank @Size(max = 512) String token,
            @NotBlank @Pattern(regexp = "android|ios") String platform,
            @NotBlank @Pattern(regexp = "en|id") String locale) {
    }

    public record DeletePushTokenRequest(@NotBlank @Size(max = 512) String token) {
    }

    public record NotificationPrefsDto(boolean fire) {
    }

    private final JdbcTemplate jdbc;
    private final Clock clock;

    @PutMapping("/push-token")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void registerToken(Authentication auth, @Valid @RequestBody PushTokenRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        OffsetDateTime now = OffsetDateTime.now(clock);
        // Upsert moves the token to the caller if the phone was previously signed into another user.
        jdbc.update("""
                insert into push_tokens (token, user_id, platform, locale, last_seen_at)
                values (?, ?, ?, ?, ?)
                on conflict (token) do update set
                    user_id = excluded.user_id,
                    platform = excluded.platform,
                    locale = excluded.locale,
                    last_seen_at = excluded.last_seen_at""",
                req.token().strip(), user, req.platform(), req.locale(), now);
    }

    @DeleteMapping("/push-token")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteToken(Authentication auth, @Valid @RequestBody DeletePushTokenRequest req) {
        UUID user = FarmAccessGuard.userId(auth);
        jdbc.update("delete from push_tokens where token = ? and user_id = ?", req.token().strip(), user);
    }

    @GetMapping("/notification-prefs")
    public NotificationPrefsDto getPrefs(Authentication auth) {
        UUID user = FarmAccessGuard.userId(auth);
        Boolean fire = jdbc.query("select fire from notification_prefs where user_id = ?",
                        (rs, i) -> rs.getBoolean(1), user)
                .stream().findFirst().orElse(Boolean.TRUE);
        return new NotificationPrefsDto(fire);
    }

    @PutMapping("/notification-prefs")
    public NotificationPrefsDto setPrefs(Authentication auth, @RequestBody NotificationPrefsDto req) {
        UUID user = FarmAccessGuard.userId(auth);
        OffsetDateTime now = OffsetDateTime.now(clock);
        jdbc.update("""
                insert into notification_prefs (user_id, fire, updated_at)
                values (?, ?, ?)
                on conflict (user_id) do update set fire = excluded.fire, updated_at = excluded.updated_at""",
                user, req.fire(), now);
        return new NotificationPrefsDto(req.fire());
    }
}
