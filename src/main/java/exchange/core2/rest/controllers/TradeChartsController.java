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
import exchange.core2.rest.model.api.RestApiBar;
import exchange.core2.rest.model.api.TimeFrame;
import exchange.core2.rest.model.internal.GatewayBarStatic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class TradeChartsController {

    private static final Logger log = LoggerFactory.getLogger(TradeChartsController.class);

    public static final int DEFAULT_BARS_LIMIT = 100;
    public static final int MIN_BARS_LIMIT = 1;
    public static final int MAX_BARS_LIMIT = 1000;

    private final GatewayState gatewayState;

    public TradeChartsController(GatewayState gatewayState) {
        this.gatewayState = gatewayState;
    }

    @GetMapping("/symbols/{symbol}/bars/{timeFrame}")
    public ResponseEntity<RestGenericResponse<?>> getBars(
            @PathVariable String symbol,
            @PathVariable TimeFrame timeFrame,
            @RequestParam(defaultValue = "100") int limit) {

        log.info("GET BARS >>> {} - {} limit={}", symbol, timeFrame, limit);

        if (limit < MIN_BARS_LIMIT || limit > MAX_BARS_LIMIT) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.INVALID_LIMIT);
        }

        return gatewayState.getBars(symbol, limit, timeFrame)
                .map(bars -> RestControllerHelper.successResponse(
                        bars.stream()
                                .map((GatewayBarStatic bar) -> new RestApiBar(
                                        bar.open(),
                                        bar.high(),
                                        bar.low(),
                                        bar.close(),
                                        bar.volume(),
                                        bar.timestamp()))
                                .toList(),
                        HttpStatus.OK))
                .orElseGet(() -> RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_SYMBOL_404));
    }
}
