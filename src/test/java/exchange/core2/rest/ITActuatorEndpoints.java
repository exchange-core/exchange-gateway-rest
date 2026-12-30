/*
 * Copyright 2019-2026 Maksim Zheravin
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package exchange.core2.rest;

import exchange.core2.core.common.OrderAction;
import exchange.core2.core.common.OrderType;
import exchange.core2.core.common.SymbolType;
import exchange.core2.rest.commands.admin.RestApiAddSymbol;
import exchange.core2.rest.commands.admin.RestApiAdminAsset;
import exchange.core2.rest.support.TestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reads the operational endpoints over real HTTP, so the test covers the servlet stack and the
 * exposure settings of application.properties, not only the beans.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ITActuatorEndpoints {

    private static final String SYMBOL_XBTC_USDT = "XBTC_USDT";

    @LocalServerPort
    int randomServerPort;

    @Autowired
    private TestService gatewayTestClient;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + randomServerPort + path))
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static double measurement(JsonNode metric, String statistic) {
        for (JsonNode measurement : metric.get("measurements")) {
            if (statistic.equals(measurement.get("statistic").asString())) {
                return measurement.get("value").asDouble();
            }
        }
        throw new AssertionError("no " + statistic + " measurement in " + metric);
    }

    private static String tag(JsonNode metric, String name) {
        for (JsonNode tag : metric.get("availableTags")) {
            if (name.equals(tag.get("tag").asString())) {
                return tag.get("values").get(0).asString();
            }
        }
        return null;
    }

    @Test
    @DirtiesContext
    void healthIsUpAndReportsTheCore() throws Exception {
        final HttpResponse<String> response = get("/actuator/health");

        assertEquals(200, response.statusCode());
        final JsonNode health = objectMapper.readTree(response.body());
        assertThat(health.get("status").asString(), is("UP"));

        final JsonNode core = health.get("components").get("exchangeCore");
        assertThat(core.get("status").asString(), is("UP"));

        final JsonNode details = core.get("details");
        assertThat(details.get("commandsInFlight").asInt(), is(0));
        assertThat(details.get("eventsProcessed").asLong(), greaterThanOrEqualTo(0L));
        assertThat(details.get("activeSymbols").asInt(), is(0));
        assertThat(details.get("activeAssets").asInt(), is(0));
    }

    @Test
    @DirtiesContext
    void readinessIsUpAndTheCoreIndicatorIsPartOfIt() throws Exception {
        final HttpResponse<String> response = get("/actuator/health/readiness");

        assertEquals(200, response.statusCode());
        final JsonNode readiness = objectMapper.readTree(response.body());
        assertThat(readiness.get("status").asString(), is("UP"));
        assertThat(readiness.get("components").get("exchangeCore").get("status").asString(), is("UP"));
    }

    @Test
    @DirtiesContext
    void metricsAreExposedAndFollowTheGatewayActivity() throws Exception {
        final UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);
        gatewayTestClient.addAsset(new RestApiAdminAsset("XBTC", 9123, 8));
        gatewayTestClient.addAsset(new RestApiAdminAsset("USDT", 3412, 2));
        gatewayTestClient.adjustUserBalance(uid, "USDT", new BigDecimal("2692.44"), 713223L);
        gatewayTestClient.addSymbol(new RestApiAddSymbol(
                SYMBOL_XBTC_USDT,
                3199,
                SymbolType.CURRENCY_EXCHANGE_PAIR,
                "XBTC",
                "USDT",
                new BigDecimal("0.1"),
                new BigDecimal("0.01"),
                new BigDecimal("0.08"),
                new BigDecimal("0.03"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("50000"),
                new BigDecimal("1000")));

        final UUID orderId = gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT, uid, new BigDecimal("829.33"), 3, 4124, OrderAction.BID, OrderType.GTC);

        final HttpResponse<String> placed = get("/actuator/metrics/exchange.gateway.orders.placed");
        assertEquals(200, placed.statusCode());
        final JsonNode placedMetric = objectMapper.readTree(placed.body());
        assertThat(measurement(placedMetric, "COUNT"), is(1.0));
        assertThat(tag(placedMetric, "result"), is("SUCCESS"));

        final HttpResponse<String> latency = get("/actuator/metrics/exchange.gateway.core.latency");
        assertEquals(200, latency.statusCode());
        final JsonNode latencyMetric = objectMapper.readTree(latency.body());
        assertThat(measurement(latencyMetric, "COUNT"), is(1.0));
        assertThat(tag(latencyMetric, "command"), is("place"));

        final HttpResponse<String> symbols = get("/actuator/metrics/exchange.gateway.symbols.active");
        assertEquals(200, symbols.statusCode());
        assertThat(measurement(objectMapper.readTree(symbols.body()), "VALUE"), is(1.0));

        final HttpResponse<String> assets = get("/actuator/metrics/exchange.gateway.assets.active");
        assertEquals(200, assets.statusCode());
        assertThat(measurement(objectMapper.readTree(assets.body()), "VALUE"), is(2.0));

        gatewayTestClient.cancelOrder(orderId, SYMBOL_XBTC_USDT, uid);

        final HttpResponse<String> cancelled = get("/actuator/metrics/exchange.gateway.orders.cancelled");
        assertEquals(200, cancelled.statusCode());
        assertThat(measurement(objectMapper.readTree(cancelled.body()), "COUNT"), is(1.0));

        final HttpResponse<String> health = get("/actuator/health");
        final JsonNode details = objectMapper.readTree(health.body())
                .get("components")
                .get("exchangeCore")
                .get("details");
        assertTrue(details.get("eventsProcessed").asLong() > 0L);
        assertThat(details.get("activeSymbols").asInt(), is(1));
        assertThat(details.get("activeAssets").asInt(), is(2));
    }

    @Test
    @DirtiesContext
    void infoIsExposed() throws Exception {
        final HttpResponse<String> response = get("/actuator/info");

        assertEquals(200, response.statusCode());
        final JsonNode info = objectMapper.readTree(response.body());
        assertThat(info.get("app").get("name").asString(), is("exchange-gateway-rest"));
    }
}
