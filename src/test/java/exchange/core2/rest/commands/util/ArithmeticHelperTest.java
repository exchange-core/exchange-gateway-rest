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

import exchange.core2.core.common.SymbolType;
import exchange.core2.rest.model.internal.GatewayAssetSpec;
import exchange.core2.rest.model.internal.GatewaySymbolSpec;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArithmeticHelperTest {

    // step 0.05 USDT is 500 quote currency units
    private final GatewaySymbolSpec symbol = new GatewaySymbolSpec(
            1, "XBTC_USDT", SymbolType.CURRENCY_EXCHANGE_PAIR,
            new GatewayAssetSpec("XBTC", 1, 8, true), new GatewayAssetSpec("USDT", 2, 4, true),
            BigDecimal.ONE, new BigDecimal("0.05"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
            null, null, GatewaySymbolSpec.GatewaySymbolLifecycle.ACTIVE);

    @Test
    void shouldConvertPriceToSteps() {
        assertEquals(OptionalLong.of(9967), toLong("498.35"));
        assertEquals(OptionalLong.of(200), toLong("1E+1"));
        assertEquals(OptionalLong.of(0), toLong("0"));
        assertEquals(new BigDecimal("498.3500"), ArithmeticHelper.fromLongPrice(9967, symbol));
    }

    @Test
    void shouldRefuseInvalidPrice() {
        assertEquals(OptionalLong.empty(), toLong("-0.05"));
        assertEquals(OptionalLong.empty(), toLong("498.36"));
        assertEquals(OptionalLong.empty(), toLong("0.00005"));
        assertEquals(OptionalLong.empty(), toLong("1E+1000000"));
        assertEquals(OptionalLong.empty(), toLong("1E-1000000"));
    }

    private OptionalLong toLong(String price) {
        return ArithmeticHelper.toLongPrice(new BigDecimal(price), symbol);
    }
}
