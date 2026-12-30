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
import java.util.OptionalLong;

public final class ArithmeticHelper {

    private ArithmeticHelper() {
    }

    /**
     * Convert price for one lot (order book price) from core price steps to quote currency.
     */
    public static BigDecimal fromLongPrice(long price, GatewaySymbolSpec symbolSpec) {
        return symbolSpec.stepSize().multiply(BigDecimal.valueOf(price)).setScale(symbolSpec.quoteCurrency().scale());
    }

    /**
     * Convert price for one lot from quote currency to core price steps (core multiplies it by the step size).
     *
     * @return empty if the price is negative, too big, or not a multiple of the symbol step size
     */
    public static OptionalLong toLongPrice(BigDecimal price, GatewaySymbolSpec symbolSpec) {
        final BigDecimal stepSize = symbolSpec.stepSize();
        if (price.signum() < 0
                || price.stripTrailingZeros().scale() > symbolSpec.quoteCurrency().scale()
                || price.compareTo(stepSize.multiply(BigDecimal.valueOf(Long.MAX_VALUE))) > 0) {
            return OptionalLong.empty();
        }
        final BigDecimal[] steps = price.divideAndRemainder(stepSize);
        return steps[1].signum() == 0 ? OptionalLong.of(steps[0].longValueExact()) : OptionalLong.empty();
    }

    public static BigDecimal fromLongPrice(long price, GatewayAssetSpec assetSpec) {
        return BigDecimal.valueOf(price).scaleByPowerOfTen(-assetSpec.scale());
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
