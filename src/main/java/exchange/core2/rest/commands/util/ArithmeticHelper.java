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
package exchange.core2.rest.commands.util;

import exchange.core2.rest.model.internal.GatewayAssetSpec;
import exchange.core2.rest.model.internal.GatewaySymbolSpec;

import java.math.BigDecimal;

public final class ArithmeticHelper {

    private ArithmeticHelper() {
    }

    /**
     * Convert price for one lot (order book price) from core long to BigDecimal.
     */
    public static BigDecimal fromLongPrice(long price, GatewaySymbolSpec symbolSpec) {
        return BigDecimal.valueOf(price).scaleByPowerOfTen(-symbolSpec.quoteCurrency().scale());
    }

    public static BigDecimal fromLongPrice(long price, GatewayAssetSpec assetSpec) {
        return BigDecimal.valueOf(price).scaleByPowerOfTen(-assetSpec.scale());
    }

    public static BigDecimal toBaseUnits(BigDecimal price, GatewayAssetSpec assetSpec) {
        return price.scaleByPowerOfTen(assetSpec.scale());
    }

    /**
     * Check if BigDecimal is an integer value and >= 0.
     */
    public static boolean isIntegerNotNegativeValue(BigDecimal value) {
        return value.compareTo(BigDecimal.ZERO) >= 0 && value.stripTrailingZeros().scale() <= 0;
    }

    /**
     * Check if BigDecimal is an integer value and > 0.
     */
    public static boolean isIntegerPositiveNotZeroValue(BigDecimal value) {
        return value.compareTo(BigDecimal.ZERO) > 0 && value.stripTrailingZeros().scale() <= 0;
    }

    public static boolean isZero(BigDecimal value) {
        return value.compareTo(BigDecimal.ZERO) == 0;
    }
}
