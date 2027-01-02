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

import exchange.core2.core.IEventsHandler.RejectEvent;
import exchange.core2.core.common.Order;
import exchange.core2.core.common.OrderAction;
import exchange.core2.core.common.OrderType;
import exchange.core2.rest.commands.RestApiPlaceOrder;
import exchange.core2.rest.events.MatchingRole;
import exchange.core2.rest.model.api.GatewayOrderState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GatewayUserProfileTest {

    private static final String SYMBOL = "BTCUSD";

    private GatewayUserProfile profile;
    private UUID orderId;

    @BeforeEach
    void setUp() {
        profile = new GatewayUserProfile();
        orderId = UUID.randomUUID();
        profile.addNewOrder(orderId, SYMBOL, new RestApiPlaceOrder(
                new BigDecimal("100.00"), 10, 7, OrderAction.BID, OrderType.GTC));
        profile.activateOrder(orderId);
    }

    private List<GatewayOrder> history() {
        return profile.mapHistoryOrders(order -> order, null, 0, Integer.MAX_VALUE);
    }

    @Test
    void movingAnOpenOrderKeepsItOutOfHistory() {
        profile.updateOrderPrice(orderId, new BigDecimal("101.00"), order -> {
        });

        assertTrue(history().isEmpty(), "a moved order is still open and must not appear in history");
    }

    @Test
    void movingAnOpenOrderUpdatesItsPrice() {
        AtomicReference<BigDecimal> notifiedPrice = new AtomicReference<>();
        profile.updateOrderPrice(orderId, new BigDecimal("101.00"), order -> notifiedPrice.set(order.getPrice()));

        assertEquals(new BigDecimal("101.00"), notifiedPrice.get());
    }

    @Test
    void fullFillMovesTheOrderToHistoryAsCompleted() {
        profile.tradeOrder(orderId, 10, new BigDecimal("100.00"), MatchingRole.TAKER, 1L,
                UUID.randomUUID(), UUID.randomUUID(), order -> {
                });

        assertEquals(1, history().size());
        assertEquals(GatewayOrderState.COMPLETED, history().get(0).getState());
    }

    @Test
    void partialFillKeepsTheOrderOpen() {
        AtomicReference<GatewayOrderState> notifiedState = new AtomicReference<>();
        profile.tradeOrder(orderId, 4, new BigDecimal("100.00"), MatchingRole.TAKER, 1L,
                UUID.randomUUID(), UUID.randomUUID(), order -> notifiedState.set(order.getState()));

        assertTrue(history().isEmpty(), "a partially filled order is still open");
        assertEquals(GatewayOrderState.PARTIALLY_FILLED, notifiedState.get());
    }

    @Test
    void cancellingAnOpenOrderMovesItToHistory() {
        profile.cancelOrder(orderId, order -> {
        });

        assertEquals(1, history().size());
        assertEquals(GatewayOrderState.CANCELLED, history().get(0).getState());
    }

    @Test
    void tradingAnUnknownOrderDoesNotThrow() {
        assertDoesNotThrow(() -> profile.tradeOrder(UUID.randomUUID(), 1, new BigDecimal("100.00"),
                MatchingRole.TAKER, 1L, UUID.randomUUID(), UUID.randomUUID(), order -> {
                }));
    }

    @Test
    void cancellingAnUnknownOrderDoesNotThrow() {
        assertDoesNotThrow(() -> profile.cancelOrder(UUID.randomUUID(), order -> {
        }));
        assertTrue(history().isEmpty());
    }

    @Test
    void rejectingAnUnknownOrderDoesNotThrow() {
        RejectEvent reject = new RejectEvent(1, 10, 100L, UUID.randomUUID(), UUID.randomUUID(), 1L);

        assertDoesNotThrow(() -> profile.rejectOrder(reject, order -> {
        }));
        assertTrue(history().isEmpty());
    }

    @Test
    void movingAnUnknownOrderDoesNotThrow() {
        assertDoesNotThrow(() -> profile.updateOrderPrice(UUID.randomUUID(), new BigDecimal("101.00"), order -> {
        }));
        assertTrue(history().isEmpty());
    }


    @Test
    void expiredOrderMovesToHistoryAsExpired() {
        AtomicReference<GatewayOrderState> notifiedState = new AtomicReference<>();
        profile.expireOrder(orderId, order -> notifiedState.set(order.getState()));

        assertEquals(1, history().size());
        assertEquals(GatewayOrderState.EXPIRED, history().get(0).getState());
        assertEquals(GatewayOrderState.EXPIRED, notifiedState.get());
    }

    @Test
    void partialReduceShrinksTheOrderWithoutCancellingIt() {
        AtomicReference<GatewayOrder> notified = new AtomicReference<>();
        profile.reduceOrder(orderId, 3, false, notified::set);

        assertTrue(history().isEmpty(), "a partially reduced order is still open");
        assertEquals(7, notified.get().getSize());
        assertNotEquals(GatewayOrderState.CANCELLED, notified.get().getState());
    }

    @Test
    void completedReduceCancelsTheOrder() {
        profile.reduceOrder(orderId, 10, true, order -> {
        });

        assertEquals(1, history().size());
        assertEquals(GatewayOrderState.CANCELLED, history().get(0).getState());
    }

    @Test
    void expiringAnUnknownOrderDoesNotThrow() {
        assertDoesNotThrow(() -> profile.expireOrder(UUID.randomUUID(), order -> {
        }));
        assertTrue(history().isEmpty());
    }

    @Test
    void reducingAnUnknownOrderDoesNotThrow() {
        assertDoesNotThrow(() -> profile.reduceOrder(UUID.randomUUID(), 1, false, order -> {
        }));
        assertTrue(history().isEmpty());
    }

    @Test
    void findUserCookiesSkipsOrdersThatAreNotOpen() {
        profile.cancelOrder(orderId, order -> {
        });

        Map<UUID, Integer> cookies = profile.findUserCookies(Stream.of(activeOrder(orderId)));

        assertTrue(cookies.isEmpty(), "an order that left openOrders must not break the lookup");
    }

    private static Order activeOrder(UUID orderId) {
        Order order = new Order();
        order.orderIdHi = orderId.getMostSignificantBits();
        order.orderIdLo = orderId.getLeastSignificantBits();
        return order;
    }
}
