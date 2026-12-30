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

import exchange.core2.core.common.SymbolType;

import java.math.BigDecimal;

public record GatewaySymbolSpec(
        int symbolId,
        String symbolCode,
        SymbolType symbolType,
        GatewayAssetSpec baseAsset,
        GatewayAssetSpec quoteCurrency,
        BigDecimal lotSize,
        BigDecimal stepSize,
        BigDecimal takerFee,
        BigDecimal makerFee,
        BigDecimal marginBuy,
        BigDecimal marginSell,
        BigDecimal priceHighLimit,
        BigDecimal priceLowLimit,
        GatewaySymbolLifecycle status) {

    public GatewaySymbolSpec withStatus(GatewaySymbolLifecycle newStatus) {
        return new GatewaySymbolSpec(
                symbolId,
                symbolCode,
                symbolType,
                baseAsset,
                quoteCurrency,
                lotSize,
                stepSize,
                takerFee,
                makerFee,
                marginBuy,
                marginSell,
                priceHighLimit,
                priceLowLimit,
                newStatus);
    }

    public enum GatewaySymbolLifecycle {
        NEW,
        ACTIVE,
        INACTIVE
    }
}
