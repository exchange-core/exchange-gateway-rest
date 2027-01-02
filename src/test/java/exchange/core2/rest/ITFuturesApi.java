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
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.commands.admin.RestApiAddSymbol;
import exchange.core2.rest.model.api.GatewayOrderState;
import exchange.core2.rest.model.api.RestApiExchangeInfo;
import exchange.core2.rest.model.api.RestApiOrder;
import exchange.core2.rest.model.api.RestApiSymbol;
import exchange.core2.rest.support.ITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.core.Is.is;

/**
 * A futures contract symbol: it needs a margin on both sides and its trades settle against it.
 */
class ITFuturesApi extends ITSupport {

    private static final String SYMBOL_XBTC_USDT_FUT = "XBTC_USDT_FUT";

    private RestApiAddSymbol futures(BigDecimal marginBuy, BigDecimal marginSell) {
        return new RestApiAddSymbol(
                SYMBOL_XBTC_USDT_FUT,
                4200,
                SymbolType.FUTURES_CONTRACT,
                "XBTC",
                "USDT",
                new BigDecimal("0.1"),
                new BigDecimal("0.01"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                marginBuy,
                marginSell,
                new BigDecimal("50000"),
                new BigDecimal("1"));
    }

    private void prepareSymbol() throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 2);
        gatewayTestClient.addSymbol(futures(new BigDecimal("0.1"), new BigDecimal("0.1")));
    }

    @Test
    @DirtiesContext
    void shouldReportAFuturesContractWithItsMargin() throws Exception {
        prepareSymbol();

        final RestApiExchangeInfo exchangeInfo = gatewayTestClient.getExchangeInfo();
        assertThat(exchangeInfo.symbols().size(), is(1));
        final RestApiSymbol symbol = exchangeInfo.symbols().get(0);
        assertThat(symbol.symbolCode(), is(SYMBOL_XBTC_USDT_FUT));
        assertThat(symbol.symbolType(), is(SymbolType.FUTURES_CONTRACT));
        assertThat(symbol.marginBuy(), comparesEqualTo(new BigDecimal("0.1")));
        assertThat(symbol.marginSell(), comparesEqualTo(new BigDecimal("0.1")));
    }

    @Test
    @DirtiesContext
    void shouldRefuseAFuturesContractWithoutABuyMargin() throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 2);

        gatewayTestClient.addSymbolRefused(
                futures(BigDecimal.ZERO, new BigDecimal("0.1")),
                ApiErrorCodes.INVALID_CONFIGURATION.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldRefuseAFuturesContractWithoutASellMargin() throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 2);

        gatewayTestClient.addSymbolRefused(
                futures(new BigDecimal("0.1"), BigDecimal.ZERO),
                ApiErrorCodes.INVALID_CONFIGURATION.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldTradeAFuturesContract() throws Exception {
        prepareSymbol();

        final UUID buyer = UUID.randomUUID();
        final UUID seller = UUID.randomUUID();
        gatewayTestClient.createUser(buyer);
        gatewayTestClient.createUser(seller);
        gatewayTestClient.adjustUserBalance(buyer, "USDT", new BigDecimal("10000"), 1L);
        gatewayTestClient.adjustUserBalance(seller, "USDT", new BigDecimal("10000"), 2L);

        final UUID askId = gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT_FUT, seller, new BigDecimal("100"), 1, 1, OrderAction.ASK, OrderType.GTC);
        final UUID bidId = gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT_FUT, buyer, new BigDecimal("100"), 1, 2, OrderAction.BID, OrderType.GTC);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            final RestApiOrder bid = gatewayTestClient.getUserTradesHistory(buyer).orders().stream()
                    .filter(order -> order.orderId().equals(bidId)).findFirst().orElseThrow();
            assertThat(bid.filled(), is(1L));
            assertThat(bid.state(), is(GatewayOrderState.COMPLETED));
            assertThat(bid.deals().size(), is(1));
            assertThat(bid.deals().get(0).price(), comparesEqualTo(new BigDecimal("100")));

            final RestApiOrder ask = gatewayTestClient.getUserTradesHistory(seller).orders().stream()
                    .filter(order -> order.orderId().equals(askId)).findFirst().orElseThrow();
            assertThat(ask.filled(), is(1L));
            assertThat(ask.state(), is(GatewayOrderState.COMPLETED));
        });
    }
}
