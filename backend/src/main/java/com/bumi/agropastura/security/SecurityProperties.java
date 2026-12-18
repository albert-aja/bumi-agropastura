package com.bumi.agropastura.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/** bumi.security.* ; set exactly one of jwksUri or jwtSecret. */
@ConfigurationProperties("bumi.security")
public record SecurityProperties(String jwksUri, String jwtSecret, List<String> allowedOrigins) {
}
