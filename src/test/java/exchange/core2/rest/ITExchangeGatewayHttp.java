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
import exchange.core2.core.common.PositionDirection;
import exchange.core2.core.common.SymbolType;
import exchange.core2.core.common.UserStatus;
import exchange.core2.core.common.cmd.CommandResultCode;
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.commands.RestApiPlaceOrder;
import exchange.core2.rest.commands.admin.RestApiAddSymbol;
import exchange.core2.rest.commands.admin.RestApiAdminAsset;
import exchange.core2.rest.events.MatchingRole;
import exchange.core2.rest.model.api.GatewayOrderState;
import exchange.core2.rest.model.api.RestApiAccountState;
import exchange.core2.rest.model.api.RestApiAsset;
import exchange.core2.rest.model.api.RestApiBar;
import exchange.core2.rest.model.api.RestApiDeal;
import exchange.core2.rest.model.api.RestApiExchangeInfo;
import exchange.core2.rest.model.api.RestApiOrder;
import exchange.core2.rest.model.api.RestApiOrderBook;
import exchange.core2.rest.model.api.RestApiPosition;
import exchange.core2.rest.model.api.RestApiSymbol;
import exchange.core2.rest.model.api.RestApiTime;
import exchange.core2.rest.model.api.RestApiUserState;
import exchange.core2.rest.model.api.RestApiUserTradesHistory;
import exchange.core2.rest.model.api.StompApiTick;
import exchange.core2.rest.model.api.StompOrderUpdate;
import exchange.core2.rest.model.api.TimeFrame;
import exchange.core2.rest.model.internal.GatewayUserProfile;
import exchange.core2.rest.support.StompTestClient;
import exchange.core2.rest.support.TestService;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.time.Duration;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ITExchangeGatewayHttp {

    private static final Logger log = LoggerFactory.getLogger(ITExchangeGatewayHttp.class);

    public static final String SYMBOL_XBTC_USDT = "XBTC_USDT";
    public static final String SYMBOL_XBTC_USDT_FUTURES = "XBTC_USDT_FUT";

    @LocalServerPort
    int randomServerPort;

    @Autowired
    private TestService gatewayTestClient;

    @Autowired
    private GatewayState gatewayState;

    @Test
    @DirtiesContext
    void contextStarts() throws Exception {
        gatewayTestClient.ping();
        RestApiTime time = gatewayTestClient.getTime();
        assertNotNull(time.isoTime());
        assertThat(time.epoch(), greaterThan(0L));
    }

    @Test
    @DirtiesContext
    void shouldAddNewAsset() throws Exception {
        gatewayTestClient.addAsset(new RestApiAdminAsset("XBTC", 123, 8));
    }

    @Test
    @DirtiesContext
    void shouldAddNewSymbol() throws Exception {
        gatewayTestClient.addAsset(new RestApiAdminAsset("XBTC", 9123, 8));
        gatewayTestClient.addAsset(new RestApiAdminAsset("USDT", 3412, 2));

        gatewayTestClient.addSymbol(new RestApiAddSymbol(
                SYMBOL_XBTC_USDT,
                3199,
                SymbolType.CURRENCY_EXCHANGE_PAIR,
                "XBTC",
                "USDT",
                new BigDecimal("1000"),
                new BigDecimal("1"),
                new BigDecimal("0.08"),
                new BigDecimal("0.03"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("50000"),
                new BigDecimal("1000")));
    }

    @Test
    @DirtiesContext
    void shouldCreateUser() throws Exception {
        gatewayTestClient.createUser(UUID.randomUUID());
    }

    @Test
    @DirtiesContext
    void shouldRefuseDuplicateUser() throws Exception {
        final UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);
        gatewayTestClient.createUserRefused(uid, CommandResultCode.USER_MGMT_USER_ALREADY_EXISTS.getCode());
    }

    @Test
    @DirtiesContext
    void shouldAdjustUserBalance() throws Exception {
        UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);
        gatewayTestClient.addAsset(new RestApiAdminAsset("USDT", 3412, 2));
        gatewayTestClient.adjustUserBalance(uid, "USDT", new BigDecimal("192.44"), 59282713223L);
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
    void shouldReportDealsOfPartiallyFilledOrder() throws Exception {
        final UUID buyer = UUID.randomUUID();
        final UUID seller = UUID.randomUUID();
        createSymbolWithBigStep(buyer, seller);

        final BigDecimal price = new BigDecimal("100");
        gatewayTestClient.placeOrder(SYMBOL_XBTC_USDT, buyer, price, 5, 77, OrderAction.BID, OrderType.GTC);
        gatewayTestClient.placeOrder(SYMBOL_XBTC_USDT, seller, price, 2, 1, OrderAction.ASK, OrderType.GTC);
        gatewayTestClient.placeOrder(SYMBOL_XBTC_USDT, seller, price, 1, 1, OrderAction.ASK, OrderType.GTC);

        // the deals follow the core on the gateway-events thread, so wait for them
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            final List<RestApiOrder> activeOrders = gatewayTestClient.getUserState(buyer).activeOrders();
            assertThat(activeOrders.size(), is(1));
            final RestApiOrder order = activeOrders.get(0);
            assertThat(order.size(), is(5L));
            assertThat(order.filled(), is(3L));
            assertThat(order.userCookie(), is(77));

            assertThat(order.deals().stream().map(RestApiDeal::size).toList(), is(List.of(2L, 1L)));
            for (RestApiDeal deal : order.deals()) {
                assertThat(deal.price(), comparesEqualTo(price));
                assertThat(deal.party(), is(MatchingRole.MAKER));
            }
        });
    }

    @Test
    @DirtiesContext
    void shouldReportActiveOrderUnknownToGateway() throws Exception {
        final UUID buyer = UUID.randomUUID();
        createSymbolWithBigStep(buyer, UUID.randomUUID());
        final UUID orderId = gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT, buyer, new BigDecimal("100"), 5, 77, OrderAction.BID, OrderType.GTC);

        // after a recovery the core has the order, but the gateway does not
        gatewayState.getOrCreateUserProfile(buyer).discardOrder(orderId);

        final List<RestApiOrder> activeOrders = gatewayTestClient.getUserState(buyer).activeOrders();
        assertThat(activeOrders.size(), is(1));
        final RestApiOrder order = activeOrders.get(0);
        assertThat(order.orderId(), is(orderId));
        assertThat(order.userCookie(), is(0));
        assertTrue(order.deals().isEmpty());
    }

    @Test
    @DirtiesContext
    void shouldReportFuturesPositions() throws Exception {
        final UUID trader = UUID.randomUUID();
        final UUID counterparty = UUID.randomUUID();
        createFuturesSymbol(trader, counterparty);
        final BigDecimal balanceBefore = balance(trader, "USDT");

        // an order that waits in the order book opens nothing yet
        final BigDecimal openPrice = new BigDecimal("800");
        gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT_FUTURES, trader, openPrice, 3, 1, OrderAction.BID, OrderType.GTC);
        assertPosition(singlePosition(trader), PositionDirection.EMPTY, 0, BigDecimal.ZERO, 0, 3);

        // the trade opens opposite positions
        gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT_FUTURES, counterparty, openPrice, 3, 1, OrderAction.ASK, OrderType.GTC);
        assertPosition(singlePosition(trader), PositionDirection.LONG, 3, new BigDecimal("2400"), 0, 0);
        assertPosition(singlePosition(counterparty), PositionDirection.SHORT, 3, new BigDecimal("2400"), 0, 0);

        // selling more than the position holds closes it with a profit and opens the opposite one
        final BigDecimal closePrice = new BigDecimal("810");
        gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT_FUTURES, trader, closePrice, 4, 1, OrderAction.ASK, OrderType.GTC);
        assertThat(singlePosition(trader).pendingSellSize(), is(4L));
        gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT_FUTURES, counterparty, closePrice, 4, 1, OrderAction.BID, OrderType.GTC);
        final RestApiPosition reversed = singlePosition(trader);
        assertPosition(reversed, PositionDirection.SHORT, 1, closePrice, 0, 0);
        assertThat(reversed.profit(), greaterThan(BigDecimal.ZERO));

        // closing at the same price adds exactly the reported profit to the balance
        gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT_FUTURES, trader, closePrice, 1, 1, OrderAction.BID, OrderType.GTC);
        gatewayTestClient.placeOrder(
                SYMBOL_XBTC_USDT_FUTURES, counterparty, closePrice, 1, 1, OrderAction.ASK, OrderType.GTC);
        assertTrue(gatewayTestClient.getUserState(trader).positions().isEmpty());
        assertThat(balance(trader, "USDT"), comparesEqualTo(balanceBefore.add(reversed.profit())));
    }

    @Test
    @DirtiesContext
    void shouldFilterAndPageTradesHistory() throws Exception {
        final UUID uid = UUID.randomUUID();
        createSymbolWithBigStep(uid, UUID.randomUUID());
        final String otherSymbol = "XBTC_USDT_2";
        gatewayTestClient.addSymbol(new RestApiAddSymbol(
                otherSymbol, 3200, SymbolType.CURRENCY_EXCHANGE_PAIR, "XBTC", "USDT",
                new BigDecimal("0.1"), new BigDecimal("0.05"),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("50000"), new BigDecimal("1")));

        final List<UUID> placed = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            placed.add(gatewayTestClient.placeOrder(
                    symbolOf(i, otherSymbol), uid, new BigDecimal("100"), 1, i, OrderAction.BID, OrderType.GTC));
        }
        // cancelled from the last to the first, so the history has the order of completion: 7, 6, ... 0
        for (int i = 7; i >= 0; i--) {
            gatewayTestClient.cancelOrder(placed.get(i), symbolOf(i, otherSymbol), uid);
        }

        // the history follows the core on the gateway-events thread, so wait for it
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(historyCookies(uid, ""), is(List.of(7, 6, 5, 4, 3, 2, 1, 0))));
        assertThat(historyCookies(uid, "?symbol=" + otherSymbol), is(List.of(7, 5, 3, 1)));
        assertThat(historyCookies(uid, "?symbol=UNKNOWN"), is(List.of()));

        // pages follow each other without gaps and repeats
        assertThat(historyCookies(uid, "?limit=3"), is(List.of(7, 6, 5)));
        assertThat(historyCookies(uid, "?offset=3&limit=3"), is(List.of(4, 3, 2)));
        assertThat(historyCookies(uid, "?offset=6&limit=3"), is(List.of(1, 0)));
        assertThat(historyCookies(uid, "?offset=8"), is(List.of()));

        // the page is cut from the orders of the symbol, not from the whole history
        assertThat(historyCookies(uid, "?symbol=" + otherSymbol + "&offset=1&limit=2"), is(List.of(5, 3)));
    }

    @Test
    @DirtiesContext
    void shouldLimitTradesHistory() throws Exception {
        final UUID uid = UUID.randomUUID();
        final GatewayUserProfile profile = gatewayState.getOrCreateUserProfile(uid);
        for (int i = 0; i < 101; i++) {
            final UUID orderId = UUID.randomUUID();
            profile.addNewOrder(orderId, SYMBOL_XBTC_USDT, new RestApiPlaceOrder(
                    BigDecimal.ONE, 1, i, OrderAction.BID, OrderType.GTC));
            profile.cancelOrder(orderId, order -> {
            });
        }

        assertThat(historyCookies(uid, "").size(), is(100));
        assertThat(historyCookies(uid, "?limit=1000").size(), is(101));

        gatewayTestClient.getUserTradesHistoryRefused(uid, "?limit=0", ApiErrorCodes.INVALID_LIMIT.gatewayErrorCode);
        gatewayTestClient.getUserTradesHistoryRefused(uid, "?limit=1001", ApiErrorCodes.INVALID_LIMIT.gatewayErrorCode);
        gatewayTestClient.getUserTradesHistoryRefused(uid, "?offset=-1", ApiErrorCodes.INVALID_REQUEST.gatewayErrorCode);
    }

    private static String symbolOf(int orderNumber, String otherSymbol) {
        return orderNumber % 2 == 0 ? SYMBOL_XBTC_USDT : otherSymbol;
    }

    private List<Integer> historyCookies(UUID uid, String query) throws Exception {
        return gatewayTestClient.getUserTradesHistory(uid, query).orders().stream()
                .map(RestApiOrder::userCookie)
                .toList();
    }

    private RestApiPosition singlePosition(UUID uid) throws Exception {
        final List<RestApiPosition> positions = gatewayTestClient.getUserState(uid).positions();
        assertThat(positions.size(), is(1));
        return positions.get(0);
    }

    private static void assertPosition(
            RestApiPosition position,
            PositionDirection direction,
            long openVolume,
            BigDecimal openPriceSum,
            long pendingSellSize,
            long pendingBuySize) {
        assertThat(position.symbolCode(), is(SYMBOL_XBTC_USDT_FUTURES));
        assertThat(position.direction(), is(direction));
        assertThat(position.openVolume(), is(openVolume));
        assertThat(position.openPriceSum(), comparesEqualTo(openPriceSum));
        assertThat(position.pendingSellSize(), is(pendingSellSize));
        assertThat(position.pendingBuySize(), is(pendingBuySize));
    }

    // the step is bigger than the currency unit, so prices and balances use different scales in the core
    private void createFuturesSymbol(UUID trader, UUID counterparty) throws Exception {
        gatewayTestClient.addAsset(new RestApiAdminAsset("XBTC", 9123, 8));
        gatewayTestClient.addAsset(new RestApiAdminAsset("USDT", 3412, 2));
        gatewayTestClient.addSymbol(new RestApiAddSymbol(
                SYMBOL_XBTC_USDT_FUTURES, 3199, SymbolType.FUTURES_CONTRACT, "XBTC", "USDT",
                new BigDecimal("0.1"), new BigDecimal("0.05"),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.TEN, BigDecimal.TEN,
                new BigDecimal("50000"), new BigDecimal("1")));
        gatewayTestClient.createUser(trader);
        gatewayTestClient.createUser(counterparty);
        gatewayTestClient.adjustUserBalance(trader, "USDT", new BigDecimal("10000"), 1L);
        gatewayTestClient.adjustUserBalance(counterparty, "USDT", new BigDecimal("10000"), 2L);
    }

    private void createSymbolWithBigStep(UUID buyer, UUID seller) throws Exception {
        gatewayTestClient.addAsset(new RestApiAdminAsset("XBTC", 9123, 8));
        gatewayTestClient.addAsset(new RestApiAdminAsset("USDT", 3412, 4));
        gatewayTestClient.addSymbol(new RestApiAddSymbol(
                SYMBOL_XBTC_USDT, 3199, SymbolType.CURRENCY_EXCHANGE_PAIR, "XBTC", "USDT",
                new BigDecimal("0.1"), new BigDecimal("0.05"),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("50000"), new BigDecimal("1")));
        gatewayTestClient.createUser(buyer);
        gatewayTestClient.createUser(seller);
        gatewayTestClient.adjustUserBalance(buyer, "USDT", new BigDecimal("1000"), 1L);
        gatewayTestClient.adjustUserBalance(seller, "XBTC", new BigDecimal("1"), 2L);
    }

    private BigDecimal balance(UUID uid, String currency) throws Exception {
        return gatewayTestClient.getUserState(uid).accounts().stream()
                .filter(account -> account.currency().equals(currency))
                .findFirst().orElseThrow().balance();
    }

    @Test
    @DirtiesContext
    void shouldTradeLimitOrder() throws Exception {
        final UUID uid1 = UUID.randomUUID();
        final UUID uid2 = UUID.randomUUID();

        try (StompTestClient stompTestClient = StompTestClient.create(
                SYMBOL_XBTC_USDT, List.of(uid1, uid2), randomServerPort)) {

            gatewayTestClient.createUser(uid1);
            gatewayTestClient.createUser(uid2);

            gatewayTestClient.addAsset(new RestApiAdminAsset("XBTC", 9123, 8));
            gatewayTestClient.addAsset(new RestApiAdminAsset("USDT", 3412, 2));

            final BigDecimal initialBalanceXbtc1 = new BigDecimal("5.31047729");
            gatewayTestClient.adjustUserBalance(uid1, "XBTC", initialBalanceXbtc1, 927910L);

            final BigDecimal initialBalanceUsdt2 = new BigDecimal("3627.29");
            gatewayTestClient.adjustUserBalance(uid2, "USDT", initialBalanceUsdt2, 713223L);

            final BigDecimal takerFee = new BigDecimal("0.08");
            final BigDecimal makerFee = new BigDecimal("0.03");
            final BigDecimal lotSize = new BigDecimal("0.1");

            gatewayTestClient.addSymbol(new RestApiAddSymbol(
                    SYMBOL_XBTC_USDT,
                    3199,
                    SymbolType.CURRENCY_EXCHANGE_PAIR,
                    "XBTC",
                    "USDT",
                    lotSize,
                    new BigDecimal("0.01"),
                    takerFee,
                    makerFee,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    new BigDecimal("50000"),
                    new BigDecimal("1000")));

            {
                RestApiExchangeInfo exchangeInfo = gatewayTestClient.getExchangeInfo();
                assertThat(exchangeInfo.assets().size(), is(2));
                final Map<String, RestApiAsset> assets = exchangeInfo.assets().stream()
                        .collect(Collectors.toMap(RestApiAsset::assetCode, a -> a));
                assertThat(assets.get("XBTC").scale(), is(8));
                assertThat(assets.get("USDT").scale(), is(2));

                assertThat(exchangeInfo.symbols().size(), is(1));
                RestApiSymbol symbol = exchangeInfo.symbols().get(0);

                assertThat(symbol.symbolCode(), is(SYMBOL_XBTC_USDT));
                assertThat(symbol.symbolType(), is(SymbolType.CURRENCY_EXCHANGE_PAIR));
                assertThat(symbol.baseAsset(), is("XBTC"));
                assertThat(symbol.quoteCurrency(), is("USDT"));
                assertThat(symbol.lotSize(), is(lotSize));
                assertThat(symbol.stepSize(), is(new BigDecimal("0.01")));
                assertThat(symbol.takerFee(), is(takerFee));
                assertThat(symbol.makerFee(), is(makerFee));
                assertThat(symbol.marginBuy(), is(BigDecimal.ZERO));
                assertThat(symbol.marginSell(), is(BigDecimal.ZERO));
                assertThat(symbol.priceHighLimit(), is(new BigDecimal("50000")));
                assertThat(symbol.priceLowLimit(), is(new BigDecimal("1000")));
            }

            // place GTC ASK order 1
            final BigDecimal price1 = new BigDecimal("829.33");
            final long size1 = 3;
            final int userCookie1 = 123;
            final UUID orderId1 = gatewayTestClient.placeOrder(
                    SYMBOL_XBTC_USDT, uid1, price1, size1, userCookie1, OrderAction.ASK, OrderType.GTC);

            final BigDecimal expectedBalanceXbtc1 = initialBalanceXbtc1.subtract(lotSize.multiply(BigDecimal.valueOf(size1)));

            {
                final RestApiUserState userState = gatewayTestClient.getUserState(uid1);
                assertThat(userState.accounts().size(), is(1));
                final RestApiAccountState accountState = userState.accounts().get(0);
                assertThat(accountState.currency(), is("XBTC"));
                assertThat(accountState.balance(), comparesEqualTo(expectedBalanceXbtc1));

                assertThat(userState.activeOrders().size(), is(1));
                final RestApiOrder order = userState.activeOrders().get(0);
                assertThat(order.action(), is(OrderAction.ASK));
                assertThat(order.filled(), is(0L));
                assertThat(order.orderId(), is(orderId1));
                assertThat(order.orderType(), is(OrderType.GTC));
                assertThat(order.price(), is(price1));
                assertThat(order.size(), is(size1));
                assertThat(order.state(), is(GatewayOrderState.ACTIVE));
                assertThat(order.userCookie(), is(userCookie1));
                assertThat(order.symbol(), is(SYMBOL_XBTC_USDT));
                assertTrue(order.deals().isEmpty());

                List<RestApiBar> bars = gatewayTestClient.getBars(SYMBOL_XBTC_USDT, TimeFrame.M1);
                assertTrue(bars.isEmpty());
            }

            // submit IOC BID order 2 (1 lot will be rejected)
            final BigDecimal price2 = new BigDecimal("829.41");
            final long size2 = 4;
            final int userCookie2 = 123;
            final UUID orderId2 = gatewayTestClient.placeOrder(
                    SYMBOL_XBTC_USDT, uid2, price2, size2, userCookie2, OrderAction.BID, OrderType.IOC);
            assertTrue(gatewayTestClient.getOrderBook(SYMBOL_XBTC_USDT).isEmpty());

            final StompApiTick tick = stompTestClient.pollTick();
            assertNotNull(tick);
            assertThat(tick.price(), is(price1));
            assertThat(tick.volume(), is(3L));
            assertFalse(stompTestClient.hasTicks());

            Map<UUID, List<StompOrderUpdate>> orderUpdates = stompTestClient.pollOrderUpdates(3);
            List<StompOrderUpdate> uid1Updates = orderUpdates.get(uid1);
            assertThat(uid1Updates.size(), is(1));

            StompOrderUpdate uid1Update1 = uid1Updates.get(0);
            assertThat(uid1Update1.uid(), is(uid1));
            assertThat(uid1Update1.orderId(), is(orderId1));
            assertThat(uid1Update1.price(), is(price1));
            assertThat(uid1Update1.size(), is(size1));
            assertThat(uid1Update1.filled(), is(size1));
            assertThat(uid1Update1.state(), is(GatewayOrderState.COMPLETED));
            assertThat(uid1Update1.userCookie(), is(userCookie1));
            assertThat(uid1Update1.action(), is(OrderAction.ASK));
            assertThat(uid1Update1.orderType(), is(OrderType.GTC));
            assertThat(uid1Update1.symbol(), is(SYMBOL_XBTC_USDT));

            List<StompOrderUpdate> uid2Updates = orderUpdates.get(uid2);
            assertThat(uid2Updates.size(), is(2));

            StompOrderUpdate uid2Update1 = uid2Updates.get(0);
            assertThat(uid2Update1.uid(), is(uid2));
            assertThat(uid2Update1.orderId(), is(orderId2));
            assertThat(uid2Update1.price(), is(price2));
            assertThat(uid2Update1.size(), is(size2));
            assertThat(uid2Update1.filled(), is(size1));
            assertThat(uid2Update1.state(), is(GatewayOrderState.PARTIALLY_FILLED));
            assertThat(uid2Update1.userCookie(), is(userCookie2));
            assertThat(uid2Update1.action(), is(OrderAction.BID));
            assertThat(uid2Update1.orderType(), is(OrderType.IOC));
            assertThat(uid2Update1.symbol(), is(SYMBOL_XBTC_USDT));

            StompOrderUpdate uid2Update2 = uid2Updates.get(1);
            assertThat(uid2Update2.uid(), is(uid2));
            assertThat(uid2Update2.orderId(), is(orderId2));
            assertThat(uid2Update2.price(), is(price2));
            assertThat(uid2Update2.size(), is(size2));
            assertThat(uid2Update2.filled(), is(size1));
            assertThat(uid2Update2.state(), is(GatewayOrderState.REJECTED));
            assertThat(uid2Update2.userCookie(), is(userCookie2));
            assertThat(uid2Update2.action(), is(OrderAction.BID));
            assertThat(uid2Update2.orderType(), is(OrderType.IOC));
            assertThat(uid2Update2.symbol(), is(SYMBOL_XBTC_USDT));

            {
                final RestApiUserState userState = gatewayTestClient.getUserState(uid1);
                assertThat(userState.accounts().size(), is(2));
                final Map<String, RestApiAccountState> accounts = userState.accounts().stream()
                        .collect(Collectors.toMap(RestApiAccountState::currency, a -> a));
                assertThat(accounts.get("XBTC").balance(), comparesEqualTo(expectedBalanceXbtc1));
                assertThat(
                        accounts.get("USDT").balance(),
                        comparesEqualTo(price1.subtract(makerFee).multiply(BigDecimal.valueOf(size1))));
                assertThat(userState.activeOrders().size(), is(0));
                // an exchange pair changes only the balances
                assertTrue(userState.positions().isEmpty());
                assertThat(userState.userStatus(), is(UserStatus.ACTIVE));

                final RestApiUserTradesHistory history = gatewayTestClient.getUserTradesHistory(uid1);
                assertThat(history.orders().size(), is(1));
                final RestApiOrder order = history.orders().get(0);
                assertThat(order.orderId(), is(orderId1));
                assertThat(order.price(), is(price1));
                assertThat(order.size(), is(3L));
                assertThat(order.filled(), is(3L));
                assertThat(order.state(), is(GatewayOrderState.COMPLETED));
                assertThat(order.userCookie(), is(userCookie1));
                assertThat(order.action(), is(OrderAction.ASK));
                assertThat(order.orderType(), is(OrderType.GTC));
                assertThat(order.symbol(), is(SYMBOL_XBTC_USDT));
                final List<RestApiDeal> deals = order.deals();
                assertThat(deals.size(), is(1));
                assertThat(deals.get(0).party(), is(MatchingRole.MAKER));
                assertThat(deals.get(0).price(), is(price1));
                assertThat(deals.get(0).size(), is(3L));
            }

            {
                final RestApiUserState userState = gatewayTestClient.getUserState(uid2);
                assertThat(userState.accounts().size(), is(2));
                final Map<String, RestApiAccountState> accounts = userState.accounts().stream()
                        .collect(Collectors.toMap(RestApiAccountState::currency, a -> a));
                assertThat(accounts.get("XBTC").balance(), comparesEqualTo(lotSize.multiply(BigDecimal.valueOf(size1))));
                assertThat(
                        accounts.get("USDT").balance(),
                        comparesEqualTo(initialBalanceUsdt2.subtract(price1.add(takerFee).multiply(BigDecimal.valueOf(size1)))));
                assertThat(userState.activeOrders().size(), is(0));

                final RestApiUserTradesHistory history = gatewayTestClient.getUserTradesHistory(uid2);
                assertThat(history.orders().size(), is(1));
                final RestApiOrder order = history.orders().get(0);
                assertThat(order.orderId(), is(orderId2));
                assertThat(order.price(), is(price2));
                assertThat(order.size(), is(4L));
                assertThat(order.filled(), is(3L));
                assertThat(order.state(), is(GatewayOrderState.REJECTED));
                assertThat(order.userCookie(), is(userCookie2));
                assertThat(order.action(), is(OrderAction.BID));
                assertThat(order.orderType(), is(OrderType.IOC));
                assertThat(order.symbol(), is(SYMBOL_XBTC_USDT));
                final List<RestApiDeal> deals = order.deals();
                assertThat(deals.size(), is(1));
                assertThat(deals.get(0).party(), is(MatchingRole.TAKER));
                assertThat(deals.get(0).price(), is(price1));
                assertThat(deals.get(0).size(), is(3L));
            }

            {
                List<RestApiBar> bars = gatewayTestClient.getBars(SYMBOL_XBTC_USDT, TimeFrame.M1);
                assertThat(bars.size(), is(1));
                RestApiBar bar = bars.get(0);
                log.debug("Bar: {}", bar);
                assertThat(bar.open(), is(price1));
                assertThat(bar.high(), is(price1));
                assertThat(bar.low(), is(price1));
                assertThat(bar.close(), is(price1));
                assertThat(bar.volume(), is(3L));
                assertThat(bar.timestamp(), greaterThan(0L));
            }
        }
    }
}
