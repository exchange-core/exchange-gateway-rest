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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.ObjLongConsumer;

@Service
public class CommandEventsRouter implements ObjLongConsumer<OrderCommand> {

    private static final Logger log = LoggerFactory.getLogger(CommandEventsRouter.class);

    public static final String STOMP_TOPIC_TICKS_PREFIX = "/topic/ticks/";
    public static final String STOMP_TOPIC_ORDER_PREFIX = "/topic/orders/";

    private final GatewayState gatewayState;
    private final SimpMessagingTemplate simpMessagingTemplate;
    private final GatewayMetrics metrics;
    private final CoreActivity coreActivity;

    public CommandEventsRouter(
            GatewayState gatewayState,
            SimpMessagingTemplate simpMessagingTemplate,
            GatewayMetrics metrics,
            CoreActivity coreActivity) {
        this.gatewayState = gatewayState;
        this.simpMessagingTemplate = simpMessagingTemplate;
        this.metrics = metrics;
        this.coreActivity = coreActivity;
    }

    /**
     * TODO offload non-latency-critical event handling onto a dedicated queue/executor.
     */
    @Override
    public void accept(OrderCommand cmd, long seq) {
        try {
            coreActivity.eventReceived(seq);
            metrics.commandResult(cmd.command, cmd.resultCode);
            handle(cmd, seq);
        } catch (RuntimeException ex) {
            // an exception thrown to the core stops it for all users
            log.error("Failed to handle events of seq={} cmd={}", seq, cmd, ex);
        }
    }

    private void handle(OrderCommand cmd, long seq) {
        log.debug("seq={} EVENT CMD: {}", seq, cmd);

        if (cmd.command == OrderCommandType.BINARY_DATA_COMMAND || cmd.command == OrderCommandType.BINARY_DATA_QUERY) {
            return;
        }

        final GatewaySymbolSpec symbolSpec = gatewayState.getSymbolSpec(cmd.symbol);

        if (cmd.command == OrderCommandType.PLACE_ORDER && cmd.resultCode == CommandResultCode.SUCCESS) {
            final UUID uid = cmd.getUid();
            final UUID orderId = cmd.getOrderId();
            final GatewayUserProfile userProfile = gatewayState.getOrCreateUserProfile(uid);
            userProfile.activateOrder(orderId);
        }

        if (cmd.command == OrderCommandType.MOVE_ORDER && cmd.resultCode == CommandResultCode.SUCCESS) {
            final UUID uid = cmd.getUid();
            final UUID orderId = cmd.getOrderId();
            final GatewayUserProfile userProfile = gatewayState.getOrCreateUserProfile(uid);
            userProfile.updateOrderPrice(
                    orderId,
                    ArithmeticHelper.fromLongPrice(cmd.price, symbolSpec),
                    order -> sendOrderUpdate(uid, order));
        }

        MatcherTradeEvent firstEvent = cmd.matcherEvent;
        if (firstEvent == null) {
            return;
        }

        final UUID cmdUid = cmd.getUid();
        final UUID cmdOrderId = cmd.getOrderId();

        if (firstEvent.eventType == MatcherEventType.REDUCE) {
            if (firstEvent.nextEvent != null) {
                throw new IllegalStateException("Only single REDUCE event is expected");
            }
            final GatewayUserProfile profile = gatewayState.getOrCreateUserProfile(cmdUid);
            profile.cancelOrder(cmdOrderId, order -> sendOrderUpdate(cmdUid, order));
            return;
        }

        final RejectEvent[] rejectEventHolder = new RejectEvent[1];
        List<TickRecord> ticks = new ArrayList<>();
        cmd.processMatcherEvents(evt -> {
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
                        cmd.timestamp,
                        matchedOrderId,
                        matchedOrderUid,
                        order -> sendOrderUpdate(cmdUid, order));

                final GatewayUserProfile makerProfile = gatewayState.getOrCreateUserProfile(matchedOrderUid);
                makerProfile.tradeOrder(
                        matchedOrderId,
                        evt.size,
                        tradePrice,
                        MatchingRole.MAKER,
                        cmd.timestamp,
                        cmdOrderId,
                        cmdUid,
                        order -> sendOrderUpdate(matchedOrderUid, order));

                ticks.add(new TickRecord(tradePrice, evt.size, cmd.timestamp, cmd.action));

            } else if (evt.eventType == MatcherEventType.REJECT) {
                rejectEventHolder[0] = new RejectEvent(
                        cmd.symbol,
                        evt.size,
                        evt.price,
                        cmdOrderId,
                        cmdUid,
                        cmd.timestamp);
            }
        });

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
}
