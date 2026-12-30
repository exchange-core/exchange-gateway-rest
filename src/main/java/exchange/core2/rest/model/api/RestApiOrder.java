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
package exchange.core2.rest.model.api;

import exchange.core2.core.common.OrderAction;
import exchange.core2.core.common.OrderType;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record RestApiOrder(
        UUID orderId,
        BigDecimal price,
        long size,
        long filled,
        int userCookie,
        GatewayOrderState state,
        OrderAction action,
        OrderType orderType,
        String symbol,
        List<RestApiDeal> deals) {
}
