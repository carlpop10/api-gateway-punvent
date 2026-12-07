package com.punvent.gateway;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
public class BearerTokenValidationFilter implements GlobalFilter, Ordered {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String EXPIRED_CODE = "AUTH-401-TOKEN-EXPIRED";
    private static final String INVALID_CODE = "AUTH-401-INVALID-TOKEN";

    private final ReactiveJwtDecoder jwtDecoder;
    private final ReactiveJwtDecoder legacySubscriptionJwtDecoder;

    @Autowired
    public BearerTokenValidationFilter(
            @Value("${app.auth.issuer-uri}") String issuer,
            @Value("${app.auth.jwk-set-uri}") String jwkSetUri,
            @Value("${app.auth.audience}") String audience,
            @Value("${app.auth.legacy.jwt-secret}") String legacySecret,
            @Value("${app.auth.legacy.issuer}") String legacyIssuer,
            @Value("${app.auth.legacy.audience}") String legacyAudience) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
                .withJwkSetUri(jwkSetUri)
                .build();
        OAuth2TokenValidator<Jwt> issuerValidator = JwtValidators.createDefaultWithIssuer(issuer);
        OAuth2TokenValidator<Jwt> audienceValidator = new JwtClaimValidator<List<String>>(
                "aud", audiences -> audiences != null && audiences.contains(audience));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                issuerValidator, audienceValidator));
        this.jwtDecoder = decoder;

        javax.crypto.SecretKey key = new SecretKeySpec(
                legacySecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusReactiveJwtDecoder legacyDecoder = NimbusReactiveJwtDecoder
                .withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        OAuth2TokenValidator<Jwt> legacyIssuerValidator =
                JwtValidators.createDefaultWithIssuer(legacyIssuer);
        OAuth2TokenValidator<Jwt> legacyAudienceValidator =
                new JwtClaimValidator<List<String>>(
                        "aud", audiences -> audiences != null
                                && audiences.contains(legacyAudience));
        legacyDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                legacyIssuerValidator, legacyAudienceValidator));
        this.legacySubscriptionJwtDecoder = legacyDecoder;
    }

    BearerTokenValidationFilter(ReactiveJwtDecoder jwtDecoder) {
        this(jwtDecoder, jwtDecoder);
    }

    BearerTokenValidationFilter(
            ReactiveJwtDecoder jwtDecoder, ReactiveJwtDecoder legacySubscriptionJwtDecoder) {
        this.jwtDecoder = jwtDecoder;
        this.legacySubscriptionJwtDecoder = legacySubscriptionJwtDecoder;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String authorization = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            return chain.filter(exchange);
        }
        String token = authorization.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            return reject(exchange, INVALID_CODE, "El token de acceso no es valido");
        }
        return decode(token, exchange.getRequest().getPath().value())
                .flatMap(jwt -> chain.filter(exchange))
                .onErrorResume(error -> isExpired(error)
                        ? reject(exchange, EXPIRED_CODE, "El token de acceso ha expirado")
                        : reject(exchange, INVALID_CODE, "El token de acceso no es valido"));
    }

    private Mono<Jwt> decode(String token, String path) {
        return jwtDecoder.decode(token).onErrorResume(error -> {
            if (isLegacySubscriptionPath(path) && !isExpired(error)) {
                return legacySubscriptionJwtDecoder.decode(token);
            }
            return Mono.error(error);
        });
    }

    private boolean isLegacySubscriptionPath(String path) {
        return path != null && path.matches(
                "^/api/v1/companies/[^/]+/subscription(?:/.*)?$");
    }

    private boolean isExpired(Throwable error) {
        if (!(error instanceof JwtValidationException validationException)) {
            return false;
        }
        return validationException.getErrors().stream()
                .map(tokenError -> tokenError.getDescription().toLowerCase(Locale.ROOT))
                .anyMatch(description -> description.contains("expired")
                        || description.contains("expirado"));
    }

    private Mono<Void> reject(ServerWebExchange exchange, String code, String description) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] json = ("{\"codeError\":\"" + code + "\",\"typeError\":\"UNAUTHORIZED\","
                + "\"descriptionError\":\"" + description + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(json);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
