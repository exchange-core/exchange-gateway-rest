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
package exchange.core2.rest.controllers;

import exchange.core2.rest.GatewayState;
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.events.RestGenericResponse;
import exchange.core2.rest.model.api.TimeFrame;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TradeChartsControllerTest {

    private final TradeChartsController controller = new TradeChartsController(new GatewayState());

    @Test
    void shouldRejectLimitBelowRange() {
        assertInvalidLimit(controller.getBars("XBTC_USDT", TimeFrame.M1, 0));
        assertInvalidLimit(controller.getBars("XBTC_USDT", TimeFrame.M1, -1));
    }

    @Test
    void shouldRejectLimitAboveRange() {
        assertInvalidLimit(controller.getBars("XBTC_USDT", TimeFrame.M1, 1001));
        assertInvalidLimit(controller.getBars("XBTC_USDT", TimeFrame.M1, Integer.MAX_VALUE));
    }

    @Test
    void shouldAcceptLimitsAtRangeBounds() {
        // unknown symbol: the limit passes validation and the lookup returns 404
        assertEquals(HttpStatus.NOT_FOUND, controller.getBars("XBTC_USDT", TimeFrame.M1, 1).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.getBars("XBTC_USDT", TimeFrame.M1, 1000).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, controller.getBars("XBTC_USDT", TimeFrame.M1, 100).getStatusCode());
    }

    private static void assertInvalidLimit(ResponseEntity<RestGenericResponse<?>> response) {
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(ApiErrorCodes.INVALID_LIMIT.gatewayErrorCode, response.getBody().gatewayResultCode());
        assertEquals(ApiErrorCodes.INVALID_LIMIT.errorDescription, response.getBody().description());
    }
}
