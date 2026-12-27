package com.punvent.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

@SpringBootTest(properties = {
        "app.auth.legacy.jwt-secret=testing-only-012345678901234567890123456789",
        "PUNVENT_CATALOGS_URL=http://punvent-catalogs:3032",
        "PUNVENT_SERVICE_URL=http://punvent-service:3031"
})
class CatalogRoutingTest {
    @Autowired
    RouteLocator routes;

    @Test
    void routesAdministrationWithoutCapturingSalesReturnsOrShiftOperations() {
        List<Route> configured = routes.getRoutes().collectList().block();
        String company = "/api/v1/companies/company-1/";
        String branch = company + "branches/branch-1/";
        for (String path : List.of("products", "products/details", "products/p/stock", "imports/products",
                "imports/services", "users", "roles/permission-definitions", "catalogs", "catalog-options",
                "taxes", "suppliers", "fiscal-issuers", "printer-prints", "printer-print-details", "shifts", "profile/password",
                "profit-report-periods", "branches", "branches/branch-1", "branches/branch-1/default-catalogs",
                "branches/branch-1/shift-assignments", "branches/branch-1/shift-schedules/order",
                "branches/branch-1/expenses/export/excel", "branches/branch-1/inventory/sync-state")) {
            assertDestination(configured, company + path, "punvent-catalogs");
        }
        assertDestination(configured, "/api/v1/catalogs/fiscal-regimes", "punvent-catalogs");
        assertDestination(configured, "/api/v1/catalogs/mexican-states", "punvent-catalogs");
        for (String path : List.of("sales/complete", "sales/id/return-products", "returns/id/products",
                "returns/id/payments", "shift-runs/open", "shift-events", "profit-reports", "sequences")) {
            assertDestination(configured, branch + path, "punvent-service");
        }
        assertDestination(configured, company + "general-profit-reports", "punvent-service");
        assertDestination(configured, company + "subscription/reactivate", "punvent-service");
    }

    private void assertDestination(List<Route> configured, String path, String host) {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path));
        Route route = configured.stream()
                .filter(candidate -> Boolean.TRUE.equals(Mono.from(candidate.getPredicate().apply(exchange)).block()))
                .findFirst().orElseThrow();
        assertThat(route.getUri().getHost()).as(path).isEqualTo(host);
    }
}
