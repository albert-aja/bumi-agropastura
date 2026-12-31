package com.bumi.agropastura.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import java.util.Arrays;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;

/**
 * Every /api request needs a valid Supabase JWT (signature, expiry, aud=authenticated), except POST /api/v1/ingest and /api/v1/ingest/positions,
 * which authenticates devices by key (iot.ingest.DeviceAuthService).
 * Per-farm authorization is NOT done here: controllers call FarmAccessGuard, so access never depends on frontend menus.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(
            HttpSecurity http,
            @Value("${bumi.api-docs:false}") boolean apiDocs,
            @Value("${bumi.limits.user-per-minute:600}") int userPerMinute,
            @Value("${bumi.limits.device-per-minute:120}") int devicePerMinute)
            throws Exception {
        String[] docs = apiDocs
                ? new String[]{"/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"} : new String[0];
        RateLimitFilter rateLimitFilter = new RateLimitFilter(
                new RateLimiter(userPerMinute, Clock.systemUTC()),
                new RateLimiter(devicePerMinute, Clock.systemUTC()));
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // device ingest: authenticated by DeviceAuthService from X-Device-* headers, not by a user JWT
                        .requestMatchers(HttpMethod.POST, "/api/v1/ingest", "/api/v1/ingest/positions").permitAll()
                        // auth proxy: web and mobile sign in, refresh, and log out through the backend
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout",
                                "/api/v1/auth/otp/request", "/api/v1/auth/otp/verify").permitAll()
                        // platform bootstrap: fail-closed constant-time X-Bumi-Bootstrap-Key check in controller
                        .requestMatchers("/api/v1/admin/bootstrap/**").permitAll()
                        .requestMatchers(request -> Arrays.stream(docs)
                                .anyMatch(d -> new AntPathRequestMatcher(d).matches(request))).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))
                .addFilterAfter(new TenantContextFilter(), BearerTokenAuthenticationFilter.class)
                .addFilterAfter(rateLimitFilter, TenantContextFilter.class);
        return http.build();
    }

    @Bean
    JwtDecoder jwtDecoder(SecurityProperties p) {
        NimbusJwtDecoder decoder;
        if (p.jwksUri() != null && !p.jwksUri().isBlank()) {
            decoder = NimbusJwtDecoder.withJwkSetUri(p.jwksUri())
                    .jwsAlgorithms(a -> { a.add(SignatureAlgorithm.ES256); a.add(SignatureAlgorithm.RS256); })
                    .build();
        } else if (p.jwtSecret() != null && !p.jwtSecret().isBlank()) {
            decoder = NimbusJwtDecoder
                    .withSecretKey(new SecretKeySpec(p.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                    .macAlgorithm(MacAlgorithm.HS256).build();
        } else {
            throw new IllegalStateException(
                    "Set SUPABASE_JWKS_URI or SUPABASE_JWT_SECRET: the API refuses to start without JWT verification.");
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), audience("authenticated")));
        return decoder;
    }

    static OAuth2TokenValidator<Jwt> audience(String expected) {
        return jwt -> jwt.getAudience() != null && jwt.getAudience().contains(expected)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "wrong audience", null));
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(SecurityProperties p) {
        CorsConfiguration c = new CorsConfiguration();
        c.setAllowedOrigins(p.allowedOrigins() == null ? List.of() : p.allowedOrigins());
        c.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        c.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Client-Platform"));
        c.setExposedHeaders(List.of("Retry-After", com.bumi.agropastura.ops.RequestIdFilter.HEADER));
        UrlBasedCorsConfigurationSource s = new UrlBasedCorsConfigurationSource();
        s.registerCorsConfiguration("/api/**", c);
        return s;
    }
}
