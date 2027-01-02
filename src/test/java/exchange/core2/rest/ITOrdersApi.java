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
import exchange.core2.core.common.cmd.CommandResultCode;
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.commands.RestApiPlaceOrder;
import exchange.core2.rest.commands.admin.RestApiAddSymbol;
import exchange.core2.rest.commands.admin.RestApiAdminAsset;
import exchange.core2.rest.model.api.GatewayOrderState;
import exchange.core2.rest.model.api.RestApiAccountState;
import exchange.core2.rest.model.api.RestApiDeal;
import exchange.core2.rest.model.api.RestApiOrder;
import exchange.core2.rest.model.api.RestApiOrderBook;
import exchange.core2.rest.model.api.RestApiUserState;
import exchange.core2.rest.model.api.RestApiUserTradesHistory;
import exchange.core2.rest.support.ITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Placing, moving and cancelling orders, and what the gateway does with a request it has to refuse.
 */
class ITOrdersApi extends ITSupport {

    private void createSymbolWithBigStep(UUID buyer, UUID seller) throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 4);
        gatewayTestClient.addSymbol(currencyPair(
                SYMBOL_XBTC_USDT, 3199, "XBTC", "USDT",
                new BigDecimal("0.1"), new BigDecimal("0.05"),
                BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("50000"), new BigDecimal("1")));
        gatewayTestClient.createUser(buyer);
        gatewayTestClient.createUser(seller);
        gatewayTestClient.adjustUserBalance(buyer, "USDT", new BigDecimal("1000"), 1L);
        gatewayTestClient.adjustUserBalance(seller, "XBTC", new BigDecimal("1"), 2L);
    }

    @Test
    @DirtiesContext
    void shouldPlaceMoveCancelLimitOrder() throws Exception {
        final UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);
        gatewayTestClient.addAsset(new RestApiAdminAsset("XBTC", 9123, 8));
        gatewayTestClient.addAsset(new RestApiAdminAsset("USDT", 3412, 2));

        final BigDecimal initialBalance = new BigDecimal("2692.44");
        gatewayTestClient.adjustUserBalance(uid, "USDT", initialBalance, 713223L);

        {
            final RestApiUserState userState = gatewayTestClient.getUserState(uid);
            assertThat(userState.accounts().size(), is(1));
            assertThat(userState.accounts().get(0).currency(), is("USDT"));
            assertThat(userState.accounts().get(0).balance(), is(initialBalance));
            assertTrue(userState.activeOrders().isEmpty());
        }

        final BigDecimal takerFee = new BigDecimal("0.08");
        final BigDecimal makerFee = new BigDecimal("0.03");

        gatewayTestClient.addSymbol(new RestApiAddSymbol(
                SYMBOL_XBTC_USDT,
                3199,
                SymbolType.CURRENCY_EXCHANGE_PAIR,
                "XBTC",
                "USDT",
                new BigDecimal("0.1"),
                new BigDecimal("0.01"),
                takerFee,
                makerFee,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("50000"),
                new BigDecimal("1000")));

        // place order
        final BigDecimal price = new BigDecimal("829.33");
        final long size = 3;
        final int userCookie = 4124;

        final UUID orderId = gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT, uid, price, size, userCookie, OrderAction.BID, OrderType.GTC);

        RestApiOrderBook expected = new RestApiOrderBook(
                SYMBOL_XBTC_USDT,
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.singletonList(price),
                Collections.singletonList(3L));

        assertThat(gatewayTestClient.getOrderBook(SYMBOL_XBTC_USDT), is(expected));

        {
            final RestApiUserState userState = gatewayTestClient.getUserState(uid);
            assertThat(userState.accounts().size(), is(1));
            final RestApiAccountState accountState = userState.accounts().get(0);
            assertThat(accountState.currency(), is("USDT"));
            assertThat(accountState.balance(), is(initialBalance.subtract(price.add(takerFee).multiply(BigDecimal.valueOf(size)))));

            assertThat(userState.activeOrders().size(), is(1));
            final RestApiOrder order = userState.activeOrders().get(0);
            assertThat(order.action(), is(OrderAction.BID));
            assertThat(order.filled(), is(0L));
            assertThat(order.orderId(), is(orderId));
            assertThat(order.orderType(), is(OrderType.GTC));
            assertThat(order.price(), is(price));
            assertThat(order.size(), is(size));
            assertThat(order.state(), is(GatewayOrderState.ACTIVE));
            assertThat(order.userCookie(), is(userCookie));
            assertThat(order.symbol(), is(SYMBOL_XBTC_USDT));
            assertTrue(order.deals().isEmpty());
        }

        // move order
        final BigDecimal newPrice = new BigDecimal("829.29");
        gatewayTestClient.moveOrder(orderId, SYMBOL_XBTC_USDT, uid, newPrice);

        assertThat(gatewayTestClient.getOrderBook(SYMBOL_XBTC_USDT), is(expected.withBidPrices(Collections.singletonList(newPrice))));
        assertThat(gatewayTestClient.getUserState(uid).activeOrders().get(0).price(), is(newPrice));

        // cancel order
        gatewayTestClient.cancelOrder(orderId, SYMBOL_XBTC_USDT, uid);

        assertThat(
                gatewayTestClient.getOrderBook(SYMBOL_XBTC_USDT),
                is(expected.withBidPrices(Collections.emptyList()).withBidVolumes(Collections.emptyList())));
        // the gateway state follows the core on the gateway-events thread, so wait for it
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(gatewayTestClient.getUserState(uid).activeOrders().size(), is(0));

            final RestApiUserTradesHistory history = gatewayTestClient.getUserTradesHistory(uid);
            assertThat(history.orders().size(), is(1));
            final RestApiOrder order = history.orders().get(0);
            assertThat(order.orderId(), is(orderId));
            assertThat(order.price(), is(newPrice));
            assertThat(order.size(), is(3L));
            assertThat(order.filled(), is(0L));
            assertThat(order.state(), is(GatewayOrderState.CANCELLED));
            assertThat(order.userCookie(), is(userCookie));
            assertThat(order.action(), is(OrderAction.BID));
            assertThat(order.orderType(), is(OrderType.GTC));
            assertThat(order.symbol(), is(SYMBOL_XBTC_USDT));
            assertThat(order.deals().size(), is(0));
        });
    }

    @Test
    @DirtiesContext
    void shouldChargeOrderPriceWhenStepIsBiggerThanCurrencyUnit() throws Exception {
        final UUID buyer = UUID.randomUUID();
        final UUID seller = UUID.randomUUID();
        createSymbolWithBigStep(buyer, seller);

        final BigDecimal price = new BigDecimal("498.35");
        gatewayTestClient.placeOrder(SYMBOL_XBTC_USDT, buyer, price, 2, 1, OrderAction.BID, OrderType.GTC);

        assertThat(gatewayTestClient.getOrderBook(SYMBOL_XBTC_USDT).bidPrices().get(0), comparesEqualTo(price));
        assertThat(gatewayTestClient.getUserState(buyer).activeOrders().get(0).price(), comparesEqualTo(price));
        assertThat(balance(buyer, "USDT"), comparesEqualTo(new BigDecimal("3.30")));

        gatewayTestClient.placeOrder(SYMBOL_XBTC_USDT, seller, price, 2, 1, OrderAction.ASK, OrderType.GTC);

        assertThat(balance(buyer, "USDT"), comparesEqualTo(new BigDecimal("3.30")));
        assertThat(balance(seller, "USDT"), comparesEqualTo(new BigDecimal("996.70")));
        final RestApiOrder order = gatewayTestClient.getUserTradesHistory(buyer).orders().get(0);
        assertThat(order.deals().get(0).price(), comparesEqualTo(price));

        // not a multiple of the step
        gatewayTestClient.placeOrderRefused(
                SYMBOL_XBTC_USDT, buyer,
                new RestApiPlaceOrder(new BigDecimal("1.01"), 1, 1, OrderAction.BID, OrderType.GTC),
                ApiErrorCodes.INVALID_PRICE.gatewayErrorCode, 0);
    }

    @Test
    @DirtiesContext
    void shouldRefuseDuplicateOrderIdAndKeepTrading() throws Exception {
        final UUID buyer = UUID.randomUUID();
        final UUID seller = UUID.randomUUID();
        createSymbolWithBigStep(buyer, seller);

        final UUID orderId = UUID.randomUUID();
        final RestApiPlaceOrder tooBig = new RestApiPlaceOrder(
                orderId, new BigDecimal("500"), 1000, 1, OrderAction.BID, OrderType.GTC);
        final RestApiPlaceOrder valid = new RestApiPlaceOrder(
                orderId, new BigDecimal("100"), 2, 1, OrderAction.BID, OrderType.GTC);

        // the id can be used again after the core refused the order
        // not enough funds is a command the core understood and refused, so the status tells it
        // apart from a request the gateway could not read
        gatewayTestClient.placeOrderRefused(
                SYMBOL_XBTC_USDT, buyer, tooBig, 0, CommandResultCode.RISK_NSF.getCode(),
                org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY);
        gatewayTestClient.placeOrder(SYMBOL_XBTC_USDT, buyer, valid);
        gatewayTestClient.placeOrderRefused(
                SYMBOL_XBTC_USDT, buyer, valid, ApiErrorCodes.ORDER_ALREADY_EXISTS.gatewayErrorCode, 0);

        assertThat(gatewayTestClient.getUserState(buyer).activeOrders().size(), is(1));

        gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT, seller, new BigDecimal("100"), 2, 1, OrderAction.ASK, OrderType.GTC);
        assertThat(balance(seller, "USDT"), comparesEqualTo(new BigDecimal("200")));
        assertThat(
                gatewayTestClient.getUserTradesHistory(buyer).orders().get(0).state(),
                is(GatewayOrderState.COMPLETED));
    }

    @Test
    @DirtiesContext
    void shouldRefuseIncompleteOrderAndKeepTrading() throws Exception {
        final UUID buyer = UUID.randomUUID();
        createSymbolWithBigStep(buyer, UUID.randomUUID());

        final BigDecimal price = new BigDecimal("100");
        for (RestApiPlaceOrder incomplete : List.of(
                new RestApiPlaceOrder(null, 1, 1, OrderAction.BID, OrderType.GTC),
                new RestApiPlaceOrder(price, 1, 1, null, OrderType.GTC),
                new RestApiPlaceOrder(price, 1, 1, OrderAction.BID, null))) {
            gatewayTestClient.placeOrderRefused(
                    SYMBOL_XBTC_USDT, buyer, incomplete, ApiErrorCodes.INCOMPLETE_ORDER.gatewayErrorCode, 0);
        }

        gatewayTestClient.placeOrder(SYMBOL_XBTC_USDT, buyer, price, 1, 1, OrderAction.BID, OrderType.GTC);
        assertThat(gatewayTestClient.getUserState(buyer).activeOrders().size(), is(1));
    }

    @Test
    @DirtiesContext
    void shouldRefuseANegativePrice() throws Exception {
        final UUID buyer = UUID.randomUUID();
        createSymbolWithBigStep(buyer, UUID.randomUUID());

        gatewayTestClient.placeOrderRefused(
                SYMBOL_XBTC_USDT, buyer,
                new RestApiPlaceOrder(new BigDecimal("-100"), 1, 1, OrderAction.BID, OrderType.GTC),
                ApiErrorCodes.INVALID_PRICE.gatewayErrorCode, 0);

        assertTrue(gatewayTestClient.getUserState(buyer).activeOrders().isEmpty());
    }

    @Test
    @DirtiesContext
    void shouldRefuseToCancelAnUnknownOrder() throws Exception {
        final UUID buyer = UUID.randomUUID();
        createSymbolWithBigStep(buyer, UUID.randomUUID());

        gatewayTestClient.cancelOrderRefused(
                UUID.randomUUID(), SYMBOL_XBTC_USDT, buyer,
                CommandResultCode.MATCHING_UNKNOWN_ORDER_ID.getCode());
    }

    @Test
    @DirtiesContext
    void shouldRefuseToMoveAnUnknownOrder() throws Exception {
        final UUID buyer = UUID.randomUUID();
        createSymbolWithBigStep(buyer, UUID.randomUUID());

        gatewayTestClient.moveOrderRefused(
                UUID.randomUUID(), SYMBOL_XBTC_USDT, buyer, new BigDecimal("100"),
                CommandResultCode.MATCHING_UNKNOWN_ORDER_ID.getCode());
    }

    @Test
    @DirtiesContext
    void shouldRefuseToCancelAFilledOrder() throws Exception {
        final UUID buyer = UUID.randomUUID();
        final UUID seller = UUID.randomUUID();
        createSymbolWithBigStep(buyer, seller);

        final UUID bidId = gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT, buyer, new BigDecimal("100"), 1, 1, OrderAction.BID, OrderType.GTC);
        gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT, seller, new BigDecimal("100"), 1, 1, OrderAction.ASK, OrderType.GTC);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(gatewayTestClient.getUserTradesHistory(buyer).orders().get(0).state(),
                        is(GatewayOrderState.COMPLETED)));

        gatewayTestClient.cancelOrderRefused(
                bidId, SYMBOL_XBTC_USDT, buyer,
                CommandResultCode.MATCHING_UNKNOWN_ORDER_ID.getCode());
    }

    @Test
    @DirtiesContext
    void shouldMatchAcrossPriceLevelsAndFillPartially() throws Exception {
        final UUID seller = UUID.randomUUID();
        final UUID buyer = UUID.randomUUID();
        createSymbolWithBigStep(buyer, seller);
        // four lots of the base asset, for the two asks below
        gatewayTestClient.adjustUserBalance(seller, "XBTC", new BigDecimal("3"), 3L);

        final UUID ask1 = gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT, seller, new BigDecimal("100"), 2, 1, OrderAction.ASK, OrderType.GTC);
        final UUID ask2 = gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT, seller, new BigDecimal("101"), 2, 2, OrderAction.ASK, OrderType.GTC);

        final RestApiOrderBook twoLevels = gatewayTestClient.getOrderBook(SYMBOL_XBTC_USDT);
        assertThat(twoLevels.askPrices().size(), is(2));
        assertThat(twoLevels.askPrices().get(0), comparesEqualTo(new BigDecimal("100")));
        assertThat(twoLevels.askPrices().get(1), comparesEqualTo(new BigDecimal("101")));

        final UUID bid = gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT, buyer, new BigDecimal("101"), 3, 3, OrderAction.BID, OrderType.GTC);

        final RestApiOrderBook oneLevelLeft = gatewayTestClient.getOrderBook(SYMBOL_XBTC_USDT);
        assertThat(oneLevelLeft.askPrices().size(), is(1));
        assertThat(oneLevelLeft.askPrices().get(0), comparesEqualTo(new BigDecimal("101")));

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            final RestApiUserState sellerState = gatewayTestClient.getUserState(seller);
            assertThat(sellerState.activeOrders().size(), is(1));
            final RestApiOrder remaining = sellerState.activeOrders().get(0);
            assertThat(remaining.orderId(), is(ask2));
            assertThat(remaining.price(), comparesEqualTo(new BigDecimal("101")));
            assertThat(remaining.filled(), is(1L));
        });

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            final RestApiOrder bidOrder = gatewayTestClient.getUserTradesHistory(buyer).orders().stream()
                    .filter(order -> order.orderId().equals(bid)).findFirst().orElseThrow();
            assertThat(bidOrder.filled(), is(3L));
            assertThat(bidOrder.state(), is(GatewayOrderState.COMPLETED));
            final List<RestApiDeal> deals = bidOrder.deals();
            assertThat(deals.size(), is(2));
            assertThat(deals.get(0).price(), comparesEqualTo(new BigDecimal("100")));
            assertThat(deals.get(0).size(), is(2L));
            assertThat(deals.get(1).price(), comparesEqualTo(new BigDecimal("101")));
            assertThat(deals.get(1).size(), is(1L));
        });
    }
}
