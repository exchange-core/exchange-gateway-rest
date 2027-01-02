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

import exchange.core2.core.common.OrderAction;
import exchange.core2.core.common.OrderType;
import exchange.core2.rest.model.api.GatewayOrderState;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class GatewayOrder {

    private final UUID orderId;
    private final int userCookie;
    private long size;
    private final OrderAction action;
    private final OrderType orderType;
    private final String symbol;
    private final List<GatewayDeal> deals = new ArrayList<>();

    private BigDecimal price;
    private long filled;
    private GatewayOrderState state;

    public GatewayOrder(
            UUID orderId,
            int userCookie,
            long size,
            OrderAction action,
            OrderType orderType,
            String symbol,
            BigDecimal price,
            long filled,
            GatewayOrderState state) {
        this.orderId = orderId;
        this.userCookie = userCookie;
        this.size = size;
        this.action = action;
        this.orderType = orderType;
        this.symbol = symbol;
        this.price = price;
        this.filled = filled;
        this.state = state;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public int getUserCookie() {
        return userCookie;
    }

    public long getSize() {
        return size;
    }

    /**
     * Update the remaining size, used when the core reduces an order partially.
     */
    public void setSize(long size) {
        this.size = size;
    }

    public OrderAction getAction() {
        return action;
    }

    public OrderType getOrderType() {
        return orderType;
    }

    public String getSymbol() {
        return symbol;
    }

    public List<GatewayDeal> getDeals() {
        return deals;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public long getFilled() {
        return filled;
    }

    public void setFilled(long filled) {
        this.filled = filled;
    }

    public GatewayOrderState getState() {
        return state;
    }

    public void setState(GatewayOrderState state) {
        this.state = state;
    }

    @Override
    public String toString() {
        return "GatewayOrder{" +
                "orderId=" + orderId +
                ", userCookie=" + userCookie +
                ", size=" + size +
                ", action=" + action +
                ", orderType=" + orderType +
                ", symbol='" + symbol + '\'' +
                ", price=" + price +
                ", filled=" + filled +
                ", state=" + state +
                '}';
    }
}
