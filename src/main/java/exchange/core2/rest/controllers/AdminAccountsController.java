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

import exchange.core2.core.ExchangeApi;
import exchange.core2.core.ExchangeCore;
import exchange.core2.core.common.BalanceAdjustmentType;
import exchange.core2.core.common.cmd.OrderCommand;
import exchange.core2.rest.GatewayState;
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.commands.admin.RestApiAccountBalanceAdjustment;
import exchange.core2.rest.commands.admin.RestApiAddUser;
import exchange.core2.rest.events.RestGenericResponse;
import exchange.core2.rest.model.internal.GatewayAssetSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

@RestController
@RequestMapping(value = "/admin/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminAccountsController {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountsController.class);

    private final ExchangeCore exchangeCore;
    private final GatewayState gatewayState;
    private final Duration commandTimeout;

    public AdminAccountsController(
            ExchangeCore exchangeCore,
            GatewayState gatewayState,
            @Value("${exchange.gateway.command-timeout:5s}") Duration commandTimeout) {
        this.exchangeCore = exchangeCore;
        this.gatewayState = gatewayState;
        this.commandTimeout = commandTimeout;
    }

    @PostMapping("/users")
    public ResponseEntity<RestGenericResponse<?>> createUser(@Valid @RequestBody RestApiAddUser request)
            throws ExecutionException, InterruptedException, TimeoutException {

        log.info("ADD USER >>> {}", request);

        ExchangeApi api = exchangeCore.getApi();
        CompletableFuture<OrderCommand> future = new CompletableFuture<>();
        api.createUser(request.uid(), cmd -> future.complete(cmd.copy()));

        OrderCommand cmd = RestControllerHelper.await(future, commandTimeout);
        log.info("<<< ADD USER {}", cmd);

        return RestControllerHelper.coreResponse(cmd, () -> cmd.getUid(), HttpStatus.CREATED);
    }

    @PostMapping("/users/{uid}/accounts")
    public ResponseEntity<RestGenericResponse<?>> adjustBalance(
            @PathVariable UUID uid,
            @Valid @RequestBody RestApiAccountBalanceAdjustment request)
            throws ExecutionException, InterruptedException, TimeoutException {

        log.info("ADD BALANCE >>> {} {}", uid, request);

        final GatewayAssetSpec currency = gatewayState.getAssetSpec(request.currency());
        if (currency == null) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_CURRENCY);
        }

        final BigDecimal amount = request.amount().scaleByPowerOfTen(currency.scale()).stripTrailingZeros();
        if (amount.scale() > 0) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.PRECISION_IS_TOO_HIGH);
        }

        final long longAmount = amount.longValue();

        ExchangeApi api = exchangeCore.getApi();
        CompletableFuture<OrderCommand> future = new CompletableFuture<>();
        api.balanceAdjustment(
                uid,
                request.transactionId(),
                currency.assetId(),
                longAmount,
                BalanceAdjustmentType.ADJUSTMENT,
                cmd -> future.complete(cmd.copy()));

        OrderCommand orderCommand = RestControllerHelper.await(future, commandTimeout);
        log.info("<<< ADD BALANCE {}", orderCommand);

        return RestControllerHelper.coreResponse(orderCommand, () -> uid, HttpStatus.CREATED);
    }
}
