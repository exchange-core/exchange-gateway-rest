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

import exchange.core2.core.common.SymbolType;
import exchange.core2.core.common.cmd.CommandResultCode;
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.commands.admin.RestApiAddSymbol;
import exchange.core2.rest.commands.admin.RestApiAdminAsset;
import exchange.core2.rest.support.ITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The admin API: assets, symbols and user accounts.
 */
class ITAdminApi extends ITSupport {

    private static final BigDecimal LOT_SIZE = new BigDecimal("1000");
    private static final BigDecimal STEP_SIZE = new BigDecimal("1");
    private static final BigDecimal TAKER_FEE = new BigDecimal("0.08");
    private static final BigDecimal MAKER_FEE = new BigDecimal("0.03");
    private static final BigDecimal PRICE_HIGH_LIMIT = new BigDecimal("50000");
    private static final BigDecimal PRICE_LOW_LIMIT = new BigDecimal("1000");

    private RestApiAddSymbol xbtcUsdt() {
        return currencyPair(SYMBOL_XBTC_USDT, 3199, "XBTC", "USDT",
                LOT_SIZE, STEP_SIZE, TAKER_FEE, MAKER_FEE, PRICE_HIGH_LIMIT, PRICE_LOW_LIMIT);
    }

    @Test
    @DirtiesContext
    void shouldAddNewAsset() throws Exception {
        addAsset("XBTC", 123, 8);
    }

    @Test
    @DirtiesContext
    void shouldAddNewSymbol() throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 2);

        gatewayTestClient.addSymbol(xbtcUsdt());
    }

    @Test
    @DirtiesContext
    void shouldRefuseADuplicateAsset() throws Exception {
        addAsset("XBTC", 9123, 8);

        gatewayTestClient.addAssetRefused(
                new RestApiAdminAsset("XBTC", 9124, 8),
                ApiErrorCodes.ASSET_ALREADY_EXISTS.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldRefuseADuplicateSymbolId() throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 2);
        gatewayTestClient.addSymbol(xbtcUsdt());

        gatewayTestClient.addSymbolRefused(
                currencyPair(SYMBOL_XBTC_USDT, 3199, "XBTC", "USDT",
                        LOT_SIZE, STEP_SIZE, TAKER_FEE, MAKER_FEE, PRICE_HIGH_LIMIT, PRICE_LOW_LIMIT),
                ApiErrorCodes.SYMBOL_ALREADY_EXISTS.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldRefuseASymbolWithAnUnknownBaseAsset() throws Exception {
        addAsset("USDT", 3412, 2);

        gatewayTestClient.addSymbolRefused(
                currencyPair(SYMBOL_XBTC_USDT, 3199, "NOPE", "USDT",
                        LOT_SIZE, STEP_SIZE, TAKER_FEE, MAKER_FEE, PRICE_HIGH_LIMIT, PRICE_LOW_LIMIT),
                ApiErrorCodes.UNKNOWN_BASE_ASSET.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldRefuseASymbolWithAnUnknownQuoteCurrency() throws Exception {
        addAsset("XBTC", 9123, 8);

        gatewayTestClient.addSymbolRefused(
                currencyPair(SYMBOL_XBTC_USDT, 3199, "XBTC", "NOPE",
                        LOT_SIZE, STEP_SIZE, TAKER_FEE, MAKER_FEE, PRICE_HIGH_LIMIT, PRICE_LOW_LIMIT),
                ApiErrorCodes.UNKNOWN_QUOTE_CURRENCY.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldRefuseMarginOnAnExchangePair() throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 2);

        gatewayTestClient.addSymbolRefused(
                new RestApiAddSymbol(
                        SYMBOL_XBTC_USDT,
                        3199,
                        SymbolType.CURRENCY_EXCHANGE_PAIR,
                        "XBTC",
                        "USDT",
                        LOT_SIZE,
                        STEP_SIZE,
                        TAKER_FEE,
                        MAKER_FEE,
                        new BigDecimal("0.1"),
                        BigDecimal.ZERO,
                        PRICE_HIGH_LIMIT,
                        PRICE_LOW_LIMIT),
                ApiErrorCodes.INVALID_CONFIGURATION.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldCreateUser() throws Exception {
        gatewayTestClient.createUser(UUID.randomUUID());
    }

    @Test
    @DirtiesContext
    void shouldRefuseDuplicateUser() throws Exception {
        final UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);
        gatewayTestClient.createUserRefused(uid, CommandResultCode.USER_MGMT_USER_ALREADY_EXISTS.getCode());
    }

    @Test
    @DirtiesContext
    void shouldAdjustUserBalance() throws Exception {
        UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);
        addAsset("USDT", 3412, 2);
        gatewayTestClient.adjustUserBalance(uid, "USDT", new BigDecimal("192.44"), 59282713223L);
    }

    @Test
    @DirtiesContext
    void shouldRefuseABalanceWithMorePrecisionThanTheAsset() throws Exception {
        final UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);
        addAsset("USDT", 3412, 2);

        gatewayTestClient.adjustUserBalanceRefused(
                uid, "USDT", new BigDecimal("10.001"), 1L,
                ApiErrorCodes.PRECISION_IS_TOO_HIGH.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldRefuseABalanceInAnUnknownCurrency() throws Exception {
        final UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);

        gatewayTestClient.adjustUserBalanceRefused(
                uid, "NOPE", new BigDecimal("10.00"), 1L,
                ApiErrorCodes.UNKNOWN_CURRENCY.gatewayErrorCode);
    }
}
