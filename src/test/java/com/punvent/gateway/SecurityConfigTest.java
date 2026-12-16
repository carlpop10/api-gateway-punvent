package com.punvent.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.handler.DefaultWebFilterChain;

class SecurityConfigTest {

    @Test
    void disablesFrameworkAuthenticationBeforeGatewayAuthorization() {
        SecurityWebFilterChain security = new SecurityConfig()
                .securityWebFilterChain(ServerHttpSecurity.http());
        List<WebFilter> filters = security.getWebFilters().collectList().block();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/public/billing/plans"));
        AtomicBoolean reachedGateway = new AtomicBoolean();
        DefaultWebFilterChain chain = new DefaultWebFilterChain(currentExchange -> {
            reachedGateway.set(true);
            currentExchange.getResponse().setStatusCode(HttpStatus.OK);
            return currentExchange.getResponse().setComplete();
        }, filters);

        chain.filter(exchange).block();

        assertThat(reachedGateway).isTrue();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(exchange.getResponse().getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
                .isNull();
    }
}
