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
import exchange.core2.rest.events.MatchingRole;
import exchange.core2.rest.model.api.GatewayOrderState;
import exchange.core2.rest.model.api.RestApiAccountState;
import exchange.core2.rest.model.api.RestApiAsset;
import exchange.core2.rest.model.api.RestApiBar;
import exchange.core2.rest.model.api.RestApiDeal;
import exchange.core2.rest.model.api.RestApiExchangeInfo;
import exchange.core2.rest.model.api.RestApiOrder;
import exchange.core2.rest.model.api.RestApiSymbol;
import exchange.core2.rest.model.api.RestApiUserState;
import exchange.core2.rest.model.api.RestApiUserTradesHistory;
import exchange.core2.rest.model.api.StompApiTick;
import exchange.core2.rest.model.api.StompOrderUpdate;
import exchange.core2.rest.model.api.TimeFrame;
import exchange.core2.rest.support.ITSupport;
import exchange.core2.rest.support.StompTestClient;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.comparesEqualTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The STOMP feed of a trade: ticks and order updates arrive on the topics of the user and the symbol.
 */
class ITWebSocketStomp extends ITSupport {

    private static final Logger log = LoggerFactory.getLogger(ITWebSocketStomp.class);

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
