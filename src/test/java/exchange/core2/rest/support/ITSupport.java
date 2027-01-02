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
package exchange.core2.rest.support;

import exchange.core2.core.common.SymbolType;
import exchange.core2.rest.commands.admin.RestApiAddSymbol;
import exchange.core2.rest.commands.admin.RestApiAdminAsset;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The application and its test client, shared by the integration tests. The exchange keeps the
 * assets and symbols of a test after it ends, so a test that adds them starts from a fresh context
 * with {@code @DirtiesContext}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class ITSupport {

    public static final String SYMBOL_XBTC_USDT = "XBTC_USDT";

    @LocalServerPort
    protected int randomServerPort;

    @Autowired
    protected TestService gatewayTestClient;

    protected void addAsset(String assetCode, int assetId, int scale) throws Exception {
        gatewayTestClient.addAsset(new RestApiAdminAsset(assetCode, assetId, scale));
    }

    protected RestApiAddSymbol currencyPair(
            String symbol,
            int symbolId,
            String baseAsset,
            String quoteCurrency,
            BigDecimal lotSize,
            BigDecimal stepSize,
            BigDecimal takerFee,
            BigDecimal makerFee,
            BigDecimal priceHighLimit,
            BigDecimal priceLowLimit) {

        return new RestApiAddSymbol(
                symbol,
                symbolId,
                SymbolType.CURRENCY_EXCHANGE_PAIR,
                baseAsset,
                quoteCurrency,
                lotSize,
                stepSize,
                takerFee,
                makerFee,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                priceHighLimit,
                priceLowLimit);
    }

    protected BigDecimal balance(UUID uid, String currency) throws Exception {
        return gatewayTestClient.getUserState(uid).accounts().stream()
                .filter(account -> account.currency().equals(currency))
                .findFirst().orElseThrow().balance();
    }
}
