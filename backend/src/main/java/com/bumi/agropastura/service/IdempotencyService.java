package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.ApiIdempotencyKey;
import com.bumi.agropastura.mapper.ApiIdempotencyKeyMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Optional server-side idempotency store for mobile/retryable POST writes.
 * Null or blank keys execute directly (backward compatible with legacy web clients).
 * Matching (farm, endpoint, key) with same payload hash replays cached response;
 * different payload hash returns 409 Conflict.
 */
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final ApiIdempotencyKeyMapper mapper;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;

    public <T> T execute(UUID farmId, UUID userId, String endpoint, String idempotencyKey,
                         Object requestPayload, int responseStatus, Supplier<T> action, Class<T> responseType) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return action.get();
        }
        String trimmedKey = idempotencyKey.trim();
        if (trimmedKey.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be 1..128 chars");
        }
        String hash = hashPayload(requestPayload);

        ApiIdempotencyKey existing = find(farmId, endpoint, trimmedKey);
        if (existing != null) {
            return replayOrConflict(existing, hash, responseType);
        }

        T result = action.get();
        ApiIdempotencyKey row = new ApiIdempotencyKey();
        row.setFarmId(farmId);
        row.setUserId(userId);
        row.setEndpoint(endpoint);
        row.setIdempotencyKey(trimmedKey);
        row.setRequestHash(hash);
        row.setResponseStatus(responseStatus);
        row.setResponseBody(objectMapper.convertValue(result, MAP_TYPE));

        try {
            mapper.insert(row);
        } catch (DuplicateKeyException race) {
            ApiIdempotencyKey winner = find(farmId, endpoint, trimmedKey);
            if (winner != null) {
                return replayOrConflict(winner, hash, responseType);
            }
            throw race;
        }
        return result;
    }

    /**
     * Same contract as {@link #execute}, but the key and the action are one transaction and the key is claimed
     * first. A concurrent retry waits on the claim: it replays once the first call commits, or runs itself if the
     * first call rolled back. A failed action leaves no key behind. A key that is sent but blank is refused.
     */
    @Transactional
    public <T> T executeAtomic(UUID farmId, UUID userId, String endpoint, String idempotencyKey,
                               Object requestPayload, int responseStatus, Supplier<T> action, Class<T> responseType) {
        if (idempotencyKey == null) {
            return action.get();
        }
        String key = idempotencyKey.trim();
        if (key.isEmpty() || key.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be 1..128 chars");
        }
        String hash = hashPayload(requestPayload);

        // "do nothing" keeps the transaction usable on a duplicate; the empty body is only ever seen by this one
        int claimed = jdbc.update("insert into api_idempotency_keys (farm_id, user_id, endpoint, idempotency_key,"
                        + " request_hash, response_status, response_body) values (?,?,?,?,?,?,'{}'::jsonb)"
                        + " on conflict (farm_id, endpoint, idempotency_key) do nothing",
                farmId, userId, endpoint, key, hash, responseStatus);
        if (claimed == 0) {
            return replayStored(farmId, endpoint, key, hash, responseType);
        }

        T result = action.get();
        jdbc.update("update api_idempotency_keys set response_body = ?::jsonb"
                        + " where farm_id = ? and endpoint = ? and idempotency_key = ?",
                write(result), farmId, endpoint, key);
        return result;
    }

    /** Reads the body as text, so decimals come back exactly as they were sent the first time. */
    private <T> T replayStored(UUID farmId, String endpoint, String key, String hash, Class<T> responseType) {
        Map<String, Object> row = jdbc.queryForMap("select request_hash, response_body::text as body"
                + " from api_idempotency_keys where farm_id = ? and endpoint = ? and idempotency_key = ?",
                farmId, endpoint, key);
        requireSamePayload(hash, (String) row.get("request_hash"));
        try {
            return objectMapper.readValue((String) row.get("body"), responseType);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored idempotent response is unreadable", e);
        }
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("response cannot be stored", e);
        }
    }

    private ApiIdempotencyKey find(UUID farmId, String endpoint, String key) {
        return mapper.selectOne(new LambdaQueryWrapper<ApiIdempotencyKey>()
                .eq(ApiIdempotencyKey::getFarmId, farmId)
                .eq(ApiIdempotencyKey::getEndpoint, endpoint)
                .eq(ApiIdempotencyKey::getIdempotencyKey, key));
    }

    private <T> T replayOrConflict(ApiIdempotencyKey existing, String hash, Class<T> responseType) {
        requireSamePayload(hash, existing.getRequestHash());
        return objectMapper.convertValue(existing.getResponseBody(), responseType);
    }

    private static void requireSamePayload(String hash, String storedHash) {
        if (!hash.equals(storedHash)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "idempotency key reused with different payload");
        }
    }

    String hashPayload(Object payload) {
        try {
            ObjectMapper canonical = objectMapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
            byte[] json = canonical.writeValueAsBytes(payload == null ? Map.of() : payload);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(json));
        } catch (Exception e) {
            if (e instanceof NoSuchAlgorithmException) {
                throw new IllegalStateException("SHA-256 unavailable", e);
            }
            throw new IllegalArgumentException("failed to hash request payload", e);
        }
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }
}
