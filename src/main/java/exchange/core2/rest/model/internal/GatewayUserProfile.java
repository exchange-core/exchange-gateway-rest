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
import exchange.core2.rest.commands.RestApiPlaceOrder;
import exchange.core2.rest.events.MatchingRole;
import exchange.core2.rest.model.api.GatewayOrderState;
import exchange.core2.rest.model.api.RestApiDeal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Thread-safe per-user order tracking.
 */
public class GatewayUserProfile {

    private static final Logger log = LoggerFactory.getLogger(GatewayUserProfile.class);

    // orders in NEW/ACTIVE/PARTIALLY_FILLED status
    private final Map<UUID, GatewayOrder> openOrders = new HashMap<>();

    // orders in terminal statuses
    private final Map<UUID, GatewayOrder> ordersHistory = new LinkedHashMap<>();

    public synchronized Map<UUID, Integer> findUserCookies(final Stream<Order> activeOrders) {
        return activeOrders
                .map(Order::getOrderId)
                .collect(Collectors.toMap(
                        orderId -> orderId,
                        orderId -> openOrders.containsKey(orderId) ? openOrders.get(orderId).getUserCookie() : 0));
    }

    public synchronized Map<UUID, List<RestApiDeal>> getDeals(final Stream<Order> activeOrders) {
        return activeOrders
                .map(Order::getOrderId)
                .collect(Collectors.toMap(
                        orderId -> orderId,
                        orderId -> {
                            if (openOrders.containsKey(orderId)){
                                return openOrders.get(orderId).getDeals().stream()
                                        .map(d -> new RestApiDeal(d.price(), d.size(), d.matchingRole()))
                                        .toList();
                            }
                            return Collections.emptyList();
                        }
                ));
    }

    /**
     * @return false if the user already has an open order with this id
     */
    public synchronized boolean addNewOrder(UUID orderId, String symbol, RestApiPlaceOrder restApiPlaceOrder) {
        GatewayOrder order = new GatewayOrder(
                orderId,
                restApiPlaceOrder.userCookie(),
                restApiPlaceOrder.size(),
                restApiPlaceOrder.action(),
                restApiPlaceOrder.orderType(),
                symbol,
                restApiPlaceOrder.price(),
                0,
                GatewayOrderState.NEW);

        return openOrders.putIfAbsent(orderId, order) == null;
    }

    /**
     * Forget an order that the core refused to accept.
     */
    public synchronized void discardOrder(UUID orderId) {
        openOrders.remove(orderId);
    }

    public synchronized void activateOrder(UUID orderId) {
        GatewayOrder gatewayOrder = openOrders.get(orderId);
        if (gatewayOrder != null) {
            gatewayOrder.setState(GatewayOrderState.ACTIVE);
        }
    }

    public synchronized void tradeOrder(
            UUID orderId,
            long size,
            BigDecimal price,
            MatchingRole matchingRole,
            long timestamp,
            UUID counterOrderId,
            UUID counterPartyUid,
            Consumer<GatewayOrder> notifier) {

        final GatewayOrder gatewayOrder = openOrders.get(orderId);

        if (gatewayOrder.getState() == GatewayOrderState.ACTIVE) {
            gatewayOrder.setState(GatewayOrderState.PARTIALLY_FILLED);
        }

        long filled = gatewayOrder.getFilled() + size;
        gatewayOrder.setFilled(filled);
        if (gatewayOrder.getSize() == filled) {
            openOrders.remove(orderId);
            ordersHistory.put(orderId, gatewayOrder);
            gatewayOrder.setState(GatewayOrderState.COMPLETED);
            log.debug("MOVED order {} into history section", orderId);
        }

        gatewayOrder.getDeals().add(new GatewayDeal(
                size,
                price,
                matchingRole,
                timestamp,
                counterOrderId,
                counterPartyUid));

        notifier.accept(gatewayOrder);
    }

    public synchronized void rejectOrder(RejectEvent evt, Consumer<GatewayOrder> notifier) {
        GatewayOrder gatewayOrder = openOrders.remove(evt.orderId);
        gatewayOrder.setState(GatewayOrderState.REJECTED);
        ordersHistory.put(evt.orderId, gatewayOrder);
        log.debug("MOVED order {} into history section", evt.orderId);
        notifier.accept(gatewayOrder);
    }

    public synchronized void cancelOrder(UUID orderId, Consumer<GatewayOrder> notifier) {
        GatewayOrder gatewayOrder = openOrders.remove(orderId);
        ordersHistory.put(orderId, gatewayOrder);
        gatewayOrder.setState(GatewayOrderState.CANCELLED);
        log.debug("MOVED order {} into history section", orderId);
        notifier.accept(gatewayOrder);
    }

    public synchronized void updateOrderPrice(UUID orderId, BigDecimal newPrice, Consumer<GatewayOrder> notifier) {
        GatewayOrder gatewayOrder = openOrders.get(orderId);
        ordersHistory.put(orderId, gatewayOrder);
        gatewayOrder.setPrice(newPrice);
        notifier.accept(gatewayOrder);
    }

    public synchronized <T> List<T> mapHistoryOrders(Function<GatewayOrder, T> mapper, String symbol, int offset, int limit) {
        return ordersHistory.values().stream()
                .filter(o -> symbol == null || o.getSymbol().equals(symbol))
                .skip(offset)
                .limit(limit)
                .map(mapper).toList();
    }
}
