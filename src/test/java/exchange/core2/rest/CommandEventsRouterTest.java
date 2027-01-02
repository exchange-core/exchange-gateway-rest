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

import exchange.core2.core.common.MatcherEventType;
import exchange.core2.core.common.MatcherTradeEvent;
import exchange.core2.core.common.OrderAction;
import exchange.core2.core.common.OrderType;
import exchange.core2.core.common.SymbolType;
import exchange.core2.core.common.cmd.CommandResultCode;
import exchange.core2.core.common.cmd.OrderCommand;
import exchange.core2.core.common.cmd.OrderCommandType;
import exchange.core2.rest.commands.RestApiPlaceOrder;
import exchange.core2.rest.model.api.GatewayOrderState;
import exchange.core2.rest.model.api.StompOrderUpdate;
import exchange.core2.rest.model.internal.GatewayAssetSpec;
import exchange.core2.rest.model.internal.GatewayOrder;
import exchange.core2.rest.model.internal.GatewaySymbolSpec;
import exchange.core2.rest.monitoring.CoreActivity;
import exchange.core2.rest.monitoring.GatewayMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class CommandEventsRouterTest {

    private static final int SYMBOL_ID = 1;
    private static final String SYMBOL_CODE = "BTCUSD";

    private GatewayState gatewayState;
    private CommandEventsRouter router;
    private final List<StompOrderUpdate> orderUpdates = new CopyOnWriteArrayList<>();

    private UUID uid;
    private UUID orderId;

    @BeforeEach
    void setUp() {
        gatewayState = new GatewayState();
        gatewayState.registerNewSymbol(symbolSpec());

        final SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        doAnswer(invocation -> {
            if (invocation.getArgument(0).equals(CommandEventsRouter.STOMP_TOPIC_ORDER_PREFIX + uid)) {
                orderUpdates.add(invocation.getArgument(1));
            }
            return null;
        }).when(messagingTemplate).convertAndSend(any(String.class), any(Object.class));

        router = new CommandEventsRouter(
                gatewayState,
                messagingTemplate,
                new GatewayMetrics(new SimpleMeterRegistry(), gatewayState),
                new CoreActivity());

        uid = UUID.randomUUID();
        orderId = UUID.randomUUID();
        gatewayState.getOrCreateUserProfile(uid).addNewOrder(orderId, SYMBOL_CODE, new PlaceOrder().value());
        router.accept(command(OrderCommandType.PLACE_ORDER), 1L);
    }

    @AfterEach
    void tearDown() {
        router.shutdown();
    }

    private static GatewaySymbolSpec symbolSpec() {
        return new GatewaySymbolSpec(
                SYMBOL_ID,
                SYMBOL_CODE,
                SymbolType.CURRENCY_EXCHANGE_PAIR,
                new GatewayAssetSpec("BTC", 1, 8, true),
                new GatewayAssetSpec("USD", 2, 2, true),
                BigDecimal.ONE,
                new BigDecimal("0.01"),
                new BigDecimal("0.001"),
                new BigDecimal("0.0005"),
                BigDecimal.ONE,
                BigDecimal.ONE,
                new BigDecimal("1000000"),
                new BigDecimal("0.01"),
                GatewaySymbolSpec.GatewaySymbolLifecycle.ACTIVE);
    }

    private record PlaceOrder() {
        RestApiPlaceOrder value() {
            return new RestApiPlaceOrder(new BigDecimal("100.00"), 10, 7, OrderAction.BID, OrderType.GTC);
        }
    }

    private OrderCommand command(OrderCommandType type) {
        final OrderCommand cmd = new OrderCommand();
        cmd.command = type;
        cmd.uidHi = uid.getMostSignificantBits();
        cmd.uidLo = uid.getLeastSignificantBits();
        cmd.orderIdHi = orderId.getMostSignificantBits();
        cmd.orderIdLo = orderId.getLeastSignificantBits();
        cmd.symbol = SYMBOL_ID;
        cmd.price = 100L;
        cmd.size = 10L;
        cmd.timestamp = 1L;
        cmd.action = OrderAction.BID;
        cmd.resultCode = CommandResultCode.SUCCESS;
        return cmd;
    }

    private static MatcherTradeEvent event(MatcherEventType type, long size, UUID matchedOrderId, UUID matchedOrderUid) {
        final MatcherTradeEvent evt = new MatcherTradeEvent();
        evt.eventType = type;
        evt.size = size;
        evt.price = 100L;
        evt.matchedOrderIdHi = matchedOrderId.getMostSignificantBits();
        evt.matchedOrderIdLo = matchedOrderId.getLeastSignificantBits();
        evt.matchedOrderUidHi = matchedOrderUid.getMostSignificantBits();
        evt.matchedOrderUidLo = matchedOrderUid.getLeastSignificantBits();
        evt.matchedOrderCompleted = true;
        return evt;
    }

    private List<GatewayOrder> history() {
        return gatewayState.getOrCreateUserProfile(uid).mapHistoryOrders(order -> order, null, 0, Integer.MAX_VALUE);
    }

    private void await(BooleanSupplier condition) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        }
        fail("condition was not met within 3 seconds");
    }

    @Test
    void completeFillMovesTheOrderToHistory() {
        final OrderCommand cmd = command(OrderCommandType.PLACE_ORDER);
        cmd.matcherEvent = event(MatcherEventType.TRADE, 10, UUID.randomUUID(), UUID.randomUUID());

        router.accept(cmd, 2L);

        await(() -> history().size() == 1);
        assertEquals(GatewayOrderState.COMPLETED, history().get(0).getState());
        await(() -> orderUpdates.stream().anyMatch(update -> update.state() == GatewayOrderState.COMPLETED));
    }

    @Test
    void partialFillNotifiesPartiallyFilledAndKeepsTheOrderOpen() {
        final OrderCommand cmd = command(OrderCommandType.PLACE_ORDER);
        cmd.matcherEvent = event(MatcherEventType.TRADE, 4, UUID.randomUUID(), UUID.randomUUID());

        router.accept(cmd, 2L);

        await(() -> orderUpdates.stream().anyMatch(update -> update.state() == GatewayOrderState.PARTIALLY_FILLED));
        assertTrue(history().isEmpty(), "a partially filled order is still open");
    }

    @Test
    void partialReduceShrinksTheOrderWithoutCancellingIt() {
        final OrderCommand cmd = command(OrderCommandType.REDUCE_ORDER);
        cmd.matcherEvent = event(MatcherEventType.REDUCE, 3, orderId, uid);
        cmd.matcherEvent.activeOrderCompleted = false;

        router.accept(cmd, 2L);

        await(() -> orderUpdates.stream().anyMatch(update -> update.size() == 7));
        assertTrue(history().isEmpty(), "a partially reduced order is still open");
    }

    @Test
    void chainedReduceEventsAreAllApplied() {
        final OrderCommand cmd = command(OrderCommandType.REDUCE_ORDER);
        final MatcherTradeEvent first = event(MatcherEventType.REDUCE, 3, orderId, uid);
        first.activeOrderCompleted = false;
        final MatcherTradeEvent second = event(MatcherEventType.REDUCE, 2, orderId, uid);
        second.activeOrderCompleted = false;
        first.nextEvent = second;
        cmd.matcherEvent = first;

        router.accept(cmd, 2L);

        await(() -> orderUpdates.stream().anyMatch(update -> update.size() == 5));
        assertTrue(history().isEmpty());
    }

    @Test
    void completedReduceCancelsTheOrder() {
        final OrderCommand cmd = command(OrderCommandType.CANCEL_ORDER);
        cmd.matcherEvent = event(MatcherEventType.REDUCE, 10, orderId, uid);
        cmd.matcherEvent.activeOrderCompleted = true;

        router.accept(cmd, 2L);

        await(() -> history().size() == 1);
        assertEquals(GatewayOrderState.CANCELLED, history().get(0).getState());
    }

    @Test
    void expireMovesTheOrderToHistory() {
        final OrderCommand cmd = command(OrderCommandType.PLACE_ORDER);
        cmd.matcherEvent = event(MatcherEventType.EXPIRE, 10, orderId, uid);

        router.accept(cmd, 2L);

        await(() -> history().size() == 1);
        assertEquals(GatewayOrderState.EXPIRED, history().get(0).getState());
        await(() -> orderUpdates.stream().anyMatch(update -> update.state() == GatewayOrderState.EXPIRED));
    }

    @Test
    void aMoveThatExpiresTheOrderMovesItToHistoryAsExpired() {
        final OrderCommand cmd = command(OrderCommandType.MOVE_ORDER);
        cmd.resultCode = CommandResultCode.MATCHING_ORDER_EXPIRED;
        cmd.matcherEvent = event(MatcherEventType.REDUCE, 10, orderId, uid);
        cmd.matcherEvent.activeOrderCompleted = true;

        router.accept(cmd, 2L);

        await(() -> history().size() == 1);
        assertEquals(GatewayOrderState.EXPIRED, history().get(0).getState());
    }

    @Test
    void rejectMovesTheOrderToHistory() {
        final OrderCommand cmd = command(OrderCommandType.PLACE_ORDER);
        cmd.matcherEvent = event(MatcherEventType.REJECT, 10, orderId, uid);

        router.accept(cmd, 2L);

        await(() -> history().size() == 1);
        assertEquals(GatewayOrderState.REJECTED, history().get(0).getState());
    }

    @Test
    void moveUpdatesThePriceWithoutTouchingHistory() {
        final OrderCommand cmd = command(OrderCommandType.MOVE_ORDER);
        cmd.price = 105L;

        router.accept(cmd, 2L);

        await(() -> orderUpdates.stream().anyMatch(update -> update.price().compareTo(new BigDecimal("1.05")) == 0));
        assertTrue(history().isEmpty(), "a moved order is still open");
    }

    @Test
    void eventsForAnUnknownOrderDoNotStopTheEventThread() {
        final OrderCommand unknown = command(OrderCommandType.PLACE_ORDER);
        final MatcherTradeEvent trade = event(MatcherEventType.TRADE, 1, UUID.randomUUID(), UUID.randomUUID());
        unknown.matcherEvent = trade;
        unknown.orderIdHi = UUID.randomUUID().getMostSignificantBits();
        unknown.orderIdLo = UUID.randomUUID().getLeastSignificantBits();

        router.accept(unknown, 2L);

        final OrderCommand cancel = command(OrderCommandType.CANCEL_ORDER);
        cancel.matcherEvent = event(MatcherEventType.REDUCE, 10, orderId, uid);
        cancel.matcherEvent.activeOrderCompleted = true;
        router.accept(cancel, 3L);

        await(() -> history().size() == 1);
        assertEquals(GatewayOrderState.CANCELLED, history().get(0).getState());
    }
}
