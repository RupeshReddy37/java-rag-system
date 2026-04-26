package com.rupesh.rag.security;

import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, EnterpriseRagProperties properties) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable);
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));

        if (properties.getSecurity().isEnabled()) {
            http.authorizeHttpRequests(auth -> auth
                            .requestMatchers(
                                    "/actuator/health/**",
                                    "/actuator/info")
                            .permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/documents/*/reindex", "/api/v1/documents/*/reindex")
                            .hasAuthority("SCOPE_rag.reindex")
                            .requestMatchers(HttpMethod.POST, "/api/documents", "/api/v1/documents")
                            .hasAuthority("SCOPE_rag.ingest")
                            .requestMatchers(HttpMethod.DELETE, "/api/documents/*", "/api/v1/documents/*")
                            .hasAuthority("SCOPE_rag.delete")
                            .requestMatchers(HttpMethod.GET, "/api/ingestion-jobs/**", "/api/v1/ingestion-jobs/**")
                            .hasAuthority("SCOPE_rag.ingest")
                            .requestMatchers(HttpMethod.POST, "/api/query", "/api/v1/queries", "/api/v1/queries:stream")
                            .hasAuthority("SCOPE_rag.read")
                            .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**")
                            .hasAuthority("SCOPE_rag.admin")
                            .anyRequest()
                            .denyAll())
                    .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()));
        } else {
            http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        }

        return http.build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "enterprise.rag.security", name = "enabled", havingValue = "true", matchIfMissing = true)
    JwtDecoder jwtDecoder(EnterpriseRagProperties properties) {
        String issuer = required(properties.getSecurity().getIssuerUri(), "enterprise.rag.security.issuer-uri");
        String audience = required(properties.getSecurity().getAudience(), "enterprise.rag.security.audience");
        JwtDecoder decoder = JwtDecoders.fromIssuerLocation(issuer);
        if (decoder instanceof org.springframework.security.oauth2.jwt.NimbusJwtDecoder nimbusDecoder) {
            OAuth2TokenValidator<Jwt> audienceValidator = token -> token.getAudience().contains(audience)
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error(
                            "invalid_token",
                            "JWT audience does not contain the configured audience",
                            null));
            nimbusDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    JwtValidators.createDefaultWithIssuer(issuer),
                    audienceValidator));
        }
        return decoder;
    }

    private static String required(String value, String propertyName) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName + " must be configured when security is enabled");
        }
        return value.trim();
    }
}
