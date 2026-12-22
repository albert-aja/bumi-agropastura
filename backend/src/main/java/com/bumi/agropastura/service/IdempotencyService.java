package com.bumi.agropastura.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.bumi.agropastura.entity.ApiIdempotencyKey;
import com.bumi.agropastura.mapper.ApiIdempotencyKeyMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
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

    private ApiIdempotencyKey find(UUID farmId, String endpoint, String key) {
        return mapper.selectOne(new LambdaQueryWrapper<ApiIdempotencyKey>()
                .eq(ApiIdempotencyKey::getFarmId, farmId)
                .eq(ApiIdempotencyKey::getEndpoint, endpoint)
                .eq(ApiIdempotencyKey::getIdempotencyKey, key));
    }

    private <T> T replayOrConflict(ApiIdempotencyKey existing, String hash, Class<T> responseType) {
        if (!hash.equals(existing.getRequestHash())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "idempotency key reused with different payload");
        }
        return objectMapper.convertValue(existing.getResponseBody(), responseType);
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
