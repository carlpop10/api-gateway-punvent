package com.punvent.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

class BearerTokenValidationFilterTest {

    @Test
    void acceptsAValidBearerToken() {
        ReactiveJwtDecoder decoder = mock(ReactiveJwtDecoder.class);
        when(decoder.decode("valid-token")).thenReturn(Mono.just(jwt()));
        BearerTokenValidationFilter filter = new BearerTokenValidationFilter(decoder);
        MockServerWebExchange exchange = exchange("Bearer valid-token");
        AtomicBoolean invoked = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
            invoked.set(true);
            return Mono.empty();
        }).block();

        assertTrue(invoked.get());
    }

    @Test
    void reportsExpiredTokensWithTheExpectedCode() {
        ReactiveJwtDecoder decoder = mock(ReactiveJwtDecoder.class);
        OAuth2Error expired = new OAuth2Error(
                "invalid_token", "Jwt expired at 2026-01-01T00:00:00Z", null);
        when(decoder.decode("expired-token")).thenReturn(Mono.error(
                new JwtValidationException("expired", List.of(expired))));
        BearerTokenValidationFilter filter = new BearerTokenValidationFilter(decoder);
        MockServerWebExchange exchange = exchange("Bearer expired-token");

        filter.filter(exchange, ignored -> Mono.empty()).block();

        assertEquals(401, exchange.getResponse().getStatusCode().value());
        assertTrue(exchange.getResponse().getBodyAsString().block()
                .contains("AUTH-401-TOKEN-EXPIRED"));
    }

    @Test
    void rejectsMalformedTokensWithoutCallingTheService() {
        ReactiveJwtDecoder decoder = mock(ReactiveJwtDecoder.class);
        when(decoder.decode("invalid-token")).thenReturn(
                Mono.error(new JwtException("invalid")));
        BearerTokenValidationFilter filter = new BearerTokenValidationFilter(decoder);
        MockServerWebExchange exchange = exchange("Bearer invalid-token");
        AtomicBoolean invoked = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
            invoked.set(true);
            return Mono.empty();
        }).block();

        assertTrue(!invoked.get());
        assertTrue(exchange.getResponse().getBodyAsString().block()
                .contains("AUTH-401-INVALID-TOKEN"));
    }

    @Test
    void permitsTheLegacyTokenOnlyForTheCustomerSubscriptionRoute() {
        ReactiveJwtDecoder keycloakDecoder = mock(ReactiveJwtDecoder.class);
        ReactiveJwtDecoder legacyDecoder = mock(ReactiveJwtDecoder.class);
        when(keycloakDecoder.decode("legacy-token")).thenReturn(
                Mono.error(new JwtException("not a Keycloak token")));
        when(legacyDecoder.decode("legacy-token")).thenReturn(Mono.just(jwt()));
        BearerTokenValidationFilter filter = new BearerTokenValidationFilter(
                keycloakDecoder, legacyDecoder);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get(
                        "/api/v1/companies/company-1/subscription/payments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer legacy-token"));
        AtomicBoolean invoked = new AtomicBoolean();

        filter.filter(exchange, ignored -> {
            invoked.set(true);
            return Mono.empty();
        }).block();

        assertTrue(invoked.get());
    }

    private MockServerWebExchange exchange(String authorization) {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/test")
                .header(HttpHeaders.AUTHORIZATION, authorization));
    }

    private Jwt jwt() {
        Instant now = Instant.now();
        return Jwt.withTokenValue("valid-token")
                .header("alg", "RS256")
                .subject("user-1")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("aud", List.of("api-gateway-punvent", "punvent-service"))
                .build();
    }
}
