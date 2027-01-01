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

import exchange.core2.core.IEventsHandler.RejectEvent;
import exchange.core2.core.common.MatcherEventType;
import exchange.core2.core.common.MatcherTradeEvent;
import exchange.core2.core.common.OrderAction;
import exchange.core2.core.common.cmd.CommandResultCode;
import exchange.core2.core.common.cmd.OrderCommand;
import exchange.core2.core.common.cmd.OrderCommandType;
import exchange.core2.rest.commands.util.ArithmeticHelper;
import exchange.core2.rest.events.MatchingRole;
import exchange.core2.rest.model.api.StompApiTick;
import exchange.core2.rest.model.api.StompOrderUpdate;
import exchange.core2.rest.model.internal.GatewayOrder;
import exchange.core2.rest.model.internal.GatewaySymbolSpec;
import exchange.core2.rest.model.internal.GatewayUserProfile;
import exchange.core2.rest.model.internal.TickRecord;
import exchange.core2.rest.monitoring.CoreActivity;
import exchange.core2.rest.monitoring.GatewayMetrics;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.ObjLongConsumer;

@Service
public class CommandEventsRouter implements ObjLongConsumer<OrderCommand> {

    private static final Logger log = LoggerFactory.getLogger(CommandEventsRouter.class);

    public static final String STOMP_TOPIC_TICKS_PREFIX = "/topic/ticks/";
    public static final String STOMP_TOPIC_ORDER_PREFIX = "/topic/orders/";

    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5;

    private final GatewayState gatewayState;
    private final SimpMessagingTemplate simpMessagingTemplate;
    private final GatewayMetrics metrics;
    private final CoreActivity coreActivity;

    /**
     * Gateway state updates and STOMP broadcasts run here, so that a slow WebSocket client cannot
     * stall the exchange-core results consumer thread. A single thread keeps the event order.
     */
    private final ExecutorService eventExecutor;

    public CommandEventsRouter(
            GatewayState gatewayState,
            SimpMessagingTemplate simpMessagingTemplate,
            GatewayMetrics metrics,
            CoreActivity coreActivity) {
        this.gatewayState = gatewayState;
        this.simpMessagingTemplate = simpMessagingTemplate;
        this.metrics = metrics;
        this.coreActivity = coreActivity;
        this.eventExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "gateway-events");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public void accept(OrderCommand cmd, long seq) {
        try {
            coreActivity.eventReceived(seq);
            metrics.commandResult(cmd.command, cmd.resultCode);
            // the ring buffer slot is reused after this call returns, so copy everything we need
            final RoutedEvent event = RoutedEvent.copyOf(cmd, seq);
            eventExecutor.execute(() -> handleSafely(event));
        } catch (RuntimeException ex) {
            // an exception thrown to the core stops it for all users
            log.error("Failed to handle events of seq={} cmd={}", seq, cmd, ex);
        }
    }

    @PreDestroy
    public void shutdown() {
        eventExecutor.shutdown();
        try {
            if (!eventExecutor.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                eventExecutor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            eventExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private void handleSafely(RoutedEvent event) {
        try {
            handle(event);
        } catch (RuntimeException ex) {
            log.error("Failed to handle event seq={} cmd={}", event.seq(), event.command(), ex);
        }
    }

    private void handle(RoutedEvent event) {
        log.debug("seq={} EVENT CMD: {}", event.seq(), event);

        if (event.command() == OrderCommandType.BINARY_DATA_COMMAND || event.command() == OrderCommandType.BINARY_DATA_QUERY) {
            return;
        }

        final GatewaySymbolSpec symbolSpec = gatewayState.getSymbolSpec(event.symbol());
        final UUID cmdUid = event.uid();
        final UUID cmdOrderId = event.orderId();

        if (event.command() == OrderCommandType.PLACE_ORDER && event.resultCode() == CommandResultCode.SUCCESS) {
            final GatewayUserProfile userProfile = gatewayState.getOrCreateUserProfile(cmdUid);
            userProfile.activateOrder(cmdOrderId);
        }

        if (event.command() == OrderCommandType.MOVE_ORDER && event.resultCode() == CommandResultCode.SUCCESS) {
            final GatewayUserProfile userProfile = gatewayState.getOrCreateUserProfile(cmdUid);
            userProfile.updateOrderPrice(
                    cmdOrderId,
                    ArithmeticHelper.fromLongPrice(event.price(), symbolSpec),
                    order -> sendOrderUpdate(cmdUid, order));
        }

        if (event.matcherEvent() == null) {
            return;
        }

        final RejectEvent[] rejectEventHolder = new RejectEvent[1];
        final List<TickRecord> ticks = new ArrayList<>();

        for (MatcherTradeEvent evt = event.matcherEvent(); evt != null; evt = evt.nextEvent) {
            log.debug("INTERNAL EVENT: {}", evt);
            if (evt.eventType == MatcherEventType.TRADE) {
                metrics.tradeRouted();
                final BigDecimal tradePrice = ArithmeticHelper.fromLongPrice(evt.price, symbolSpec);
                final UUID matchedOrderId = evt.getMatchedOrderId();
                final UUID matchedOrderUid = evt.getMatchedOrderUid();

                final GatewayUserProfile takerProfile = gatewayState.getOrCreateUserProfile(cmdUid);
                takerProfile.tradeOrder(
                        cmdOrderId,
                        evt.size,
                        tradePrice,
                        MatchingRole.TAKER,
                        event.timestamp(),
                        matchedOrderId,
                        matchedOrderUid,
                        order -> sendOrderUpdate(cmdUid, order));

                final GatewayUserProfile makerProfile = gatewayState.getOrCreateUserProfile(matchedOrderUid);
                makerProfile.tradeOrder(
                        matchedOrderId,
                        evt.size,
                        tradePrice,
                        MatchingRole.MAKER,
                        event.timestamp(),
                        cmdOrderId,
                        cmdUid,
                        order -> sendOrderUpdate(matchedOrderUid, order));

                ticks.add(new TickRecord(tradePrice, evt.size, event.timestamp(), event.action()));

            } else if (evt.eventType == MatcherEventType.REJECT) {
                rejectEventHolder[0] = new RejectEvent(
                        event.symbol(),
                        evt.size,
                        evt.price,
                        cmdOrderId,
                        cmdUid,
                        event.timestamp());

            } else if (evt.eventType == MatcherEventType.REDUCE) {
                // the reduced order is the order of this command, a completed reduce cancels it
                final GatewayUserProfile profile = gatewayState.getOrCreateUserProfile(cmdUid);
                if (event.resultCode() == CommandResultCode.MATCHING_ORDER_EXPIRED) {
                    // a move of an already expired GTT order cancels it in the core with this result code
                    profile.expireOrder(cmdOrderId, order -> sendOrderUpdate(cmdUid, order));
                } else {
                    profile.reduceOrder(cmdOrderId, evt.size, evt.activeOrderCompleted, order -> sendOrderUpdate(cmdUid, order));
                }

            } else if (evt.eventType == MatcherEventType.EXPIRE) {
                // the expired order is the matched one, it leaves openOrders for good
                final UUID expiredOrderId = evt.getMatchedOrderId();
                final UUID expiredOrderUid = evt.getMatchedOrderUid();
                final GatewayUserProfile profile = gatewayState.getOrCreateUserProfile(expiredOrderUid);
                profile.expireOrder(expiredOrderId, order -> sendOrderUpdate(expiredOrderUid, order));
            }
        }

        if (rejectEventHolder[0] != null) {
            final GatewayUserProfile profile = gatewayState.getOrCreateUserProfile(cmdUid);
            profile.rejectOrder(rejectEventHolder[0], order -> sendOrderUpdate(cmdUid, order));
        }

        if (!ticks.isEmpty()) {
            gatewayState.addTicks(symbolSpec.symbolCode(), ticks);

            ticks.forEach(tick -> {
                final StompApiTick apiTick = new StompApiTick(tick.price(), tick.size(), tick.timestamp());
                simpMessagingTemplate.convertAndSend(STOMP_TOPIC_TICKS_PREFIX + symbolSpec.symbolCode(), apiTick);
                log.debug("Sent tick {} {}", STOMP_TOPIC_TICKS_PREFIX + symbolSpec.symbolCode(), apiTick);
            });
        }
    }

    private void sendOrderUpdate(UUID uid, GatewayOrder gatewayOrder) {
        final StompOrderUpdate orderUpdate = new StompOrderUpdate(
                uid,
                gatewayOrder.getOrderId(),
                gatewayOrder.getPrice(),
                gatewayOrder.getSize(),
                gatewayOrder.getFilled(),
                gatewayOrder.getState(),
                gatewayOrder.getUserCookie(),
                gatewayOrder.getAction(),
                gatewayOrder.getOrderType(),
                gatewayOrder.getSymbol());

        simpMessagingTemplate.convertAndSend(STOMP_TOPIC_ORDER_PREFIX + uid, orderUpdate);
    }

    /**
     * Immutable copy of the fields of an {@link OrderCommand} that the gateway needs, so that the
     * core can reuse the ring buffer slot as soon as {@link #accept} returns.
     */
    record RoutedEvent(
            long seq,
            OrderCommandType command,
            CommandResultCode resultCode,
            int symbol,
            long price,
            long timestamp,
            OrderAction action,
            UUID uid,
            UUID orderId,
            MatcherTradeEvent matcherEvent) {

        static RoutedEvent copyOf(OrderCommand cmd, long seq) {
            return new RoutedEvent(
                    seq,
                    cmd.command,
                    cmd.resultCode,
                    cmd.symbol,
                    cmd.price,
                    cmd.timestamp,
                    cmd.action,
                    cmd.getUid(),
                    cmd.getOrderId(),
                    copyEvents(cmd.matcherEvent));
        }

        private static MatcherTradeEvent copyEvents(MatcherTradeEvent first) {
            if (first == null) {
                return null;
            }

            MatcherTradeEvent head = null;
            MatcherTradeEvent tail = null;
            for (MatcherTradeEvent evt = first; evt != null; evt = evt.nextEvent) {
                final MatcherTradeEvent copy = evt.copy();
                copy.nextEvent = null;
                if (head == null) {
                    head = copy;
                } else {
                    tail.nextEvent = copy;
                }
                tail = copy;
            }
            return head;
        }
    }
}
