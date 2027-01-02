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
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.model.api.RestApiAsset;
import exchange.core2.rest.model.api.RestApiExchangeInfo;
import exchange.core2.rest.model.api.RestApiSymbol;
import exchange.core2.rest.model.api.RestApiTime;
import exchange.core2.rest.support.ITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.util.Map;
import java.util.stream.Collectors;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The public read only part of the API: time, exchange info, order book and bars.
 */
class ITMarketDataApi extends ITSupport {

    @Test
    @DirtiesContext
    void contextStarts() throws Exception {
        gatewayTestClient.ping();
        RestApiTime time = gatewayTestClient.getTime();
        assertNotNull(time.isoTime());
        assertThat(time.epoch(), greaterThan(0L));
    }

    @Test
    @DirtiesContext
    void shouldReportAssetsAndSymbols() throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 2);

        final BigDecimal lotSize = new BigDecimal("0.1");
        final BigDecimal stepSize = new BigDecimal("0.01");
        final BigDecimal takerFee = new BigDecimal("0.08");
        final BigDecimal makerFee = new BigDecimal("0.03");
        gatewayTestClient.addSymbol(currencyPair(
                SYMBOL_XBTC_USDT, 3199, "XBTC", "USDT",
                lotSize, stepSize, takerFee, makerFee,
                new BigDecimal("50000"), new BigDecimal("1000")));

        RestApiExchangeInfo exchangeInfo = gatewayTestClient.getExchangeInfo();

        assertThat(exchangeInfo.assets().size(), is(2));
        final Map<String, RestApiAsset> assets = exchangeInfo.assets().stream()
                .collect(Collectors.toMap(RestApiAsset::assetCode, a -> a));
        assertThat(assets.get("XBTC").scale(), is(8));
        assertThat(assets.get("USDT").scale(), is(2));

        assertThat(exchangeInfo.symbols().size(), is(1));
        RestApiSymbol symbol = exchangeInfo.symbols().get(0);

        assertThat(symbol.symbolCode(), is(SYMBOL_XBTC_USDT));
        assertThat(symbol.symbolType(), is(SymbolType.CURRENCY_EXCHANGE_PAIR));
        assertThat(symbol.baseAsset(), is("XBTC"));
        assertThat(symbol.quoteCurrency(), is("USDT"));
        assertThat(symbol.lotSize(), is(lotSize));
        assertThat(symbol.stepSize(), is(stepSize));
        assertThat(symbol.takerFee(), is(takerFee));
        assertThat(symbol.makerFee(), is(makerFee));
        assertThat(symbol.marginBuy(), is(BigDecimal.ZERO));
        assertThat(symbol.marginSell(), is(BigDecimal.ZERO));
        assertThat(symbol.priceHighLimit(), is(new BigDecimal("50000")));
        assertThat(symbol.priceLowLimit(), is(new BigDecimal("1000")));
    }

    @Test
    @DirtiesContext
    void shouldReportAnEmptyOrderBookAndNoBarsBeforeAnyTrade() throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 2);
        gatewayTestClient.addSymbol(currencyPair(
                SYMBOL_XBTC_USDT, 3199, "XBTC", "USDT",
                new BigDecimal("0.1"), new BigDecimal("0.01"),
                new BigDecimal("0.08"), new BigDecimal("0.03"),
                new BigDecimal("50000"), new BigDecimal("1000")));

        assertTrue(gatewayTestClient.getOrderBook(SYMBOL_XBTC_USDT).isEmpty());
        assertTrue(gatewayTestClient.getBars(SYMBOL_XBTC_USDT, exchange.core2.rest.model.api.TimeFrame.M1).isEmpty());
    }

    @Test
    @DirtiesContext
    void shouldAnswerAnUnknownSymbolWithNotFound() throws Exception {
        gatewayTestClient.getOrderBookRefused("NOPE_USDT", ApiErrorCodes.UNKNOWN_SYMBOL_404.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldRefuseABarLimitOutsideTheAllowedRange() throws Exception {
        addAsset("XBTC", 9123, 8);
        addAsset("USDT", 3412, 2);
        gatewayTestClient.addSymbol(currencyPair(
                SYMBOL_XBTC_USDT, 3199, "XBTC", "USDT",
                new BigDecimal("0.1"), new BigDecimal("0.01"),
                new BigDecimal("0.08"), new BigDecimal("0.03"),
                new BigDecimal("50000"), new BigDecimal("1000")));

        gatewayTestClient.getBarsRefused(SYMBOL_XBTC_USDT, 0, ApiErrorCodes.INVALID_LIMIT.gatewayErrorCode);
    }
}
