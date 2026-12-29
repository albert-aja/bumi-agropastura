package com.bumi.agropastura.setup;

import com.bumi.agropastura.security.SecurityProperties;
import com.bumi.agropastura.setup.AdminBootstrapService.OrganizationBootstrapRequest;
import com.bumi.agropastura.setup.AdminBootstrapService.OrganizationBootstrapResponse;
import com.bumi.agropastura.setup.AdminBootstrapService.SetupCodeRequest;
import com.bumi.agropastura.setup.AdminBootstrapService.SetupCodeResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Fail-closed platform bootstrap endpoints gated by {@code X-Bumi-Bootstrap-Key}.
 * Refuses all requests with 503 when {@code bumi.security.bootstrap-key} is blank and 403 on key mismatch.
 */
@RestController
@RequestMapping("/api/v1/admin/bootstrap")
@RequiredArgsConstructor
public class AdminBootstrapController {

    public static final String BOOTSTRAP_HEADER = "X-Bumi-Bootstrap-Key";

    private final AdminBootstrapService bootstrap;
    private final SecurityProperties security;

    @PostMapping("/setup-codes")
    @ResponseStatus(HttpStatus.CREATED)
    public SetupCodeResponse createSetupCode(
            @RequestHeader(value = BOOTSTRAP_HEADER, required = false) String suppliedKey,
            @Valid @RequestBody(required = false) SetupCodeRequest req) {
        requireBootstrapKey(suppliedKey);
        return bootstrap.mintSetupCode(req);
    }

    @PostMapping("/organizations")
    @ResponseStatus(HttpStatus.CREATED)
    public OrganizationBootstrapResponse createOrganization(
            @RequestHeader(value = BOOTSTRAP_HEADER, required = false) String suppliedKey,
            @Valid @RequestBody OrganizationBootstrapRequest req) {
        requireBootstrapKey(suppliedKey);
        return bootstrap.bootstrapOrganization(req);
    }

    private void requireBootstrapKey(String suppliedKey) {
        String configured = security.bootstrapKey();
        if (configured == null || configured.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "bootstrap endpoint is disabled");
        }
        if (suppliedKey == null || suppliedKey.isBlank() || !constantTimeEquals(configured, suppliedKey)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "invalid bootstrap key");
        }
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] a = md.digest(expected.getBytes(StandardCharsets.UTF_8));
            byte[] b = md.digest(actual.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(a, b);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
