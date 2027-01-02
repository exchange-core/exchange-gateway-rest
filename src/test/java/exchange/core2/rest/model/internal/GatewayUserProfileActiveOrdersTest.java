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
package exchange.core2.rest.model.internal;

import exchange.core2.core.common.Order;
import exchange.core2.core.common.OrderAction;
import exchange.core2.core.common.OrderType;
import exchange.core2.rest.commands.RestApiPlaceOrder;
import exchange.core2.rest.events.MatchingRole;
import exchange.core2.rest.model.api.RestApiDeal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GatewayUserProfileActiveOrdersTest {

    private static final BigDecimal PRICE = new BigDecimal("100.00");

    private final UUID knownOrderId = UUID.randomUUID();
    private final UUID unknownOrderId = UUID.randomUUID();

    private GatewayUserProfile profile;

    @BeforeEach
    void setUp() {
        profile = new GatewayUserProfile();
        profile.addNewOrder(knownOrderId, "XBTC_USDT", new RestApiPlaceOrder(
                PRICE, 10, 7, OrderAction.BID, OrderType.GTC));
        profile.activateOrder(knownOrderId);
    }

    @Test
    void shouldUseZeroCookieForUnknownOrder() {
        assertEquals(
                Map.of(knownOrderId, 7, unknownOrderId, 0),
                profile.findUserCookies(coreOrders()));
    }

    @Test
    void shouldReturnNoDealsForUnknownOrder() {
        trade(4);

        assertEquals(
                Map.of(knownOrderId, List.of(deal(4)), unknownOrderId, List.of()),
                profile.getDeals(coreOrders()));
    }

    // the events of the core add deals while a request is still writing its response
    @Test
    void shouldNotChangeReturnedDealsAfterNextTrade() {
        trade(4);
        final List<RestApiDeal> deals = profile.getDeals(coreOrders()).get(knownOrderId);

        trade(1);

        assertEquals(List.of(deal(4)), deals);
        assertEquals(List.of(deal(4), deal(1)), profile.getDeals(coreOrders()).get(knownOrderId));
    }

    private void trade(long size) {
        profile.tradeOrder(
                knownOrderId, size, PRICE, MatchingRole.MAKER, 1L, UUID.randomUUID(), UUID.randomUUID(), order -> {
                });
    }

    private static RestApiDeal deal(long size) {
        return new RestApiDeal(PRICE, size, MatchingRole.MAKER);
    }

    private Stream<Order> coreOrders() {
        return Stream.of(coreOrder(knownOrderId), coreOrder(unknownOrderId));
    }

    private static Order coreOrder(UUID orderId) {
        final Order order = new Order();
        order.orderIdHi = orderId.getMostSignificantBits();
        order.orderIdLo = orderId.getLeastSignificantBits();
        return order;
    }
}
