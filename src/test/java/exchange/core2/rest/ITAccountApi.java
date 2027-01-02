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

import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.model.api.RestApiUserState;
import exchange.core2.rest.support.ITSupport;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;

import java.math.BigDecimal;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The account part of the trade API: the state of a user and its trade history.
 */
class ITAccountApi extends ITSupport {

    @Test
    @DirtiesContext
    void shouldReportTheBalanceOfANewUser() throws Exception {
        final UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);
        addAsset("USDT", 3412, 2);
        gatewayTestClient.adjustUserBalance(uid, "USDT", new BigDecimal("2692.44"), 713223L);

        final RestApiUserState userState = gatewayTestClient.getUserState(uid);

        assertThat(userState.accounts().size(), is(1));
        assertThat(userState.accounts().get(0).currency(), is("USDT"));
        assertThat(userState.accounts().get(0).balance(), is(new BigDecimal("2692.44")));
        assertTrue(userState.activeOrders().isEmpty());
    }

    @Test
    @DirtiesContext
    void shouldAnswerAnUnknownUserWithNotFound() throws Exception {
        gatewayTestClient.getUserStateRefused(
                UUID.randomUUID(),
                ApiErrorCodes.UNKNOWN_USER_404.gatewayErrorCode);
    }

    @Test
    @DirtiesContext
    void shouldReportAnEmptyTradeHistoryOnceTheStateWasRead() throws Exception {
        final UUID uid = UUID.randomUUID();
        gatewayTestClient.createUser(uid);
        addAsset("USDT", 3412, 2);
        gatewayTestClient.adjustUserBalance(uid, "USDT", new BigDecimal("10.00"), 1L);

        // the history answers for a profile the gateway knows, and reading the state creates it
        gatewayTestClient.getUserState(uid);

        assertTrue(gatewayTestClient.getUserTradesHistory(uid).orders().isEmpty());
    }

    @Test
    @DirtiesContext
    void shouldAnswerTheTradeHistoryOfAnUnknownUserWithNotFound() throws Exception {
        gatewayTestClient.getUserTradesHistoryRefused(
                UUID.randomUUID(),
                ApiErrorCodes.UNKNOWN_USER_404.gatewayErrorCode);
    }
}
