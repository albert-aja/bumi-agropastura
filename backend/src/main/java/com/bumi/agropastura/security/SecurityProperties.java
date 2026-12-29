package com.bumi.agropastura.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.util.List;

/** bumi.security.* ; set exactly one of jwksUri or jwtSecret. Optional dbRlsRole enables SET LOCAL ROLE defense-in-depth. */
@ConfigurationProperties("bumi.security")
public record SecurityProperties(
        String jwksUri,
        String jwtSecret,
        List<String> allowedOrigins,
        String dbRlsRole,
        String supabaseUrl,
        String supabaseAnonKey,
        String bootstrapKey) {
    @ConstructorBinding
    public SecurityProperties {}

    public SecurityProperties(String jwksUri, String jwtSecret, List<String> allowedOrigins) {
        this(jwksUri, jwtSecret, allowedOrigins, null, null, null, null);
    }

    public SecurityProperties(String jwksUri, String jwtSecret, List<String> allowedOrigins, String dbRlsRole) {
        this(jwksUri, jwtSecret, allowedOrigins, dbRlsRole, null, null, null);
    }

    public SecurityProperties(String jwksUri, String jwtSecret, List<String> allowedOrigins,
                              String dbRlsRole, String supabaseUrl, String supabaseAnonKey) {
        this(jwksUri, jwtSecret, allowedOrigins, dbRlsRole, supabaseUrl, supabaseAnonKey, null);
    }
}
