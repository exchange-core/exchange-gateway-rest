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
import exchange.core2.core.common.L2MarketData;
import exchange.core2.core.common.cmd.CommandResultCode;
import exchange.core2.core.common.cmd.OrderCommand;
import jakarta.validation.Valid;
import exchange.core2.rest.GatewayState;
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.commands.RestApiMoveOrder;
import exchange.core2.rest.commands.RestApiPlaceOrder;
import exchange.core2.rest.commands.util.ArithmeticHelper;
import exchange.core2.rest.events.RestGenericResponse;
import exchange.core2.rest.model.api.GatewayOrderState;
import exchange.core2.rest.model.api.RestApiOrder;
import exchange.core2.rest.model.api.RestApiOrderBook;
import exchange.core2.rest.model.internal.GatewaySymbolSpec;
import exchange.core2.rest.model.internal.GatewayUserProfile;
import exchange.core2.rest.monitoring.CoreActivity;
import exchange.core2.rest.monitoring.GatewayMetrics;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

@RestController
@RequestMapping(value = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class TradeOrdersController {

    private static final Logger log = LoggerFactory.getLogger(TradeOrdersController.class);

    private final ExchangeCore exchangeCore;
    private final GatewayState gatewayState;
    private final GatewayMetrics metrics;
    private final CoreActivity coreActivity;
    private final Duration commandTimeout;

    public TradeOrdersController(
            ExchangeCore exchangeCore,
            GatewayState gatewayState,
            GatewayMetrics metrics,
            CoreActivity coreActivity,
            @Value("${exchange.gateway.command-timeout:5s}") Duration commandTimeout) {
        this.exchangeCore = exchangeCore;
        this.gatewayState = gatewayState;
        this.metrics = metrics;
        this.commandTimeout = commandTimeout;
        this.coreActivity = coreActivity;
    }

    @GetMapping("/symbols/{symbol}/orderbook")
    public ResponseEntity<RestGenericResponse<?>> getOrderBook(
            @PathVariable String symbol,
            @RequestParam(defaultValue = "-1") Integer depth)
            throws ExecutionException, InterruptedException, TimeoutException {

        log.info("ORDERBOOK >>> {} {}", symbol, depth);

        GatewaySymbolSpec symbolSpec = gatewayState.getSymbolSpec(symbol);
        if (symbolSpec == null) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_SYMBOL_404);
        }

        ExchangeApi api = exchangeCore.getApi();
        CompletableFuture<ResponseEntity<RestGenericResponse<?>>> future = new CompletableFuture<>();
        api.orderBookRequest(symbolSpec.symbolId(), depth, orderCommand -> {
            L2MarketData marketData = orderCommand.marketData;
            future.complete(RestControllerHelper.coreResponse(
                    orderCommand,
                    () -> new RestApiOrderBook(
                            symbol,
                            Arrays.stream(marketData.askPrices)
                                    .mapToObj(p -> ArithmeticHelper.fromLongPrice(p, symbolSpec))
                                    .toList(),
                            Arrays.stream(marketData.askVolumes).boxed().toList(),
                            Arrays.stream(marketData.bidPrices)
                                    .mapToObj(p -> ArithmeticHelper.fromLongPrice(p, symbolSpec))
                                    .toList(),
                            Arrays.stream(marketData.bidVolumes).boxed().toList()),
                    HttpStatus.OK));
        });

        ResponseEntity<RestGenericResponse<?>> response = RestControllerHelper.await(future, commandTimeout);
        log.info("<<< ORDERBOOK {}", response);

        return response;
    }

    @PostMapping("/users/{uid}/symbols/{symbol}/orders")
    public ResponseEntity<RestGenericResponse<?>> placeOrder(
            @PathVariable UUID uid,
            @PathVariable String symbol,
            @Valid @RequestBody RestApiPlaceOrder placeOrder)
            throws ExecutionException, InterruptedException, TimeoutException {

        log.info("PLACE ORDER >>> {}", placeOrder);

        GatewaySymbolSpec symbolSpec = gatewayState.getSymbolSpec(symbol);
        if (symbolSpec == null) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_SYMBOL_404);
        }

        // the core does not check them, an order without a type stops the matching engine
        if (placeOrder.price() == null || placeOrder.action() == null || placeOrder.orderType() == null) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.INCOMPLETE_ORDER);
        }

        final OptionalLong priceInSteps = ArithmeticHelper.toLongPrice(placeOrder.price(), symbolSpec);
        if (priceInSteps.isEmpty()) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.INVALID_PRICE);
        }

        final long price = priceInSteps.getAsLong();
        final UUID orderId = placeOrder.orderId() != null ? placeOrder.orderId() : UUID.randomUUID();

        // Register before submitting so CommandEventsRouter sees the order even on immediate execution.
        final GatewayUserProfile userProfile = gatewayState.getOrCreateUserProfile(uid);
        if (!userProfile.addNewOrder(orderId, symbol, placeOrder)) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.ORDER_ALREADY_EXISTS);
        }

        ExchangeApi api = exchangeCore.getApi();
        CompletableFuture<OrderCommand> future = new CompletableFuture<>();

        final OrderCommand orderCommand;
        final Timer.Sample coreCall = metrics.startCoreCall();
        coreActivity.commandStarted();
        try {
            api.placeNewOrder(
                    orderId,
                    placeOrder.userCookie(),
                    price,
                    price,
                    placeOrder.size(),
                    placeOrder.action(),
                    placeOrder.orderType(),
                    symbolSpec.symbolId(),
                    uid,
                    cmd -> future.complete(cmd.copy()));
            log.info("placing orderId {}", orderId);

            orderCommand = RestControllerHelper.await(future, commandTimeout);
        } finally {
            coreActivity.commandFinished();
            metrics.finishCoreCall(coreCall, "place");
        }
        log.info("<<< PLACE ORDER {}", orderCommand);

        if (orderCommand.resultCode != CommandResultCode.SUCCESS) {
            userProfile.discardOrder(orderId);
        }

        RestApiOrder result = new RestApiOrder(
                orderCommand.getOrderId(),
                placeOrder.price(),
                orderCommand.size,
                0,
                orderCommand.userCookie,
                GatewayOrderState.NEW,
                orderCommand.action,
                orderCommand.orderType,
                gatewayState.getSymbolSpec(orderCommand.symbol).symbolCode(),
                Collections.emptyList());

        return RestControllerHelper.coreResponse(orderCommand, () -> result, HttpStatus.CREATED);
    }

    @PutMapping("/users/{uid}/symbols/{symbol}/orders/{orderId}")
    public ResponseEntity<RestGenericResponse<?>> moveOrder(
            @PathVariable UUID uid,
            @PathVariable String symbol,
            @PathVariable UUID orderId,
            @Valid @RequestBody RestApiMoveOrder moveOrder)
            throws ExecutionException, InterruptedException, TimeoutException {

        log.info("MOVE ORDER >>> {} uid={} {}", orderId, uid, moveOrder);

        GatewaySymbolSpec symbolSpec = gatewayState.getSymbolSpec(symbol);
        if (symbolSpec == null) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_SYMBOL_404);
        }

        final OptionalLong priceInSteps = ArithmeticHelper.toLongPrice(moveOrder.price(), symbolSpec);
        if (priceInSteps.isEmpty()) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.INVALID_PRICE);
        }

        ExchangeApi api = exchangeCore.getApi();
        CompletableFuture<OrderCommand> future = new CompletableFuture<>();

        final OrderCommand orderCommand;
        final Timer.Sample coreCall = metrics.startCoreCall();
        coreActivity.commandStarted();
        try {
            api.moveOrder(
                    priceInSteps.getAsLong(),
                    orderId,
                    symbolSpec.symbolId(),
                    uid,
                    cmd -> future.complete(cmd.copy()));

            orderCommand = RestControllerHelper.await(future, commandTimeout);
        } finally {
            coreActivity.commandFinished();
            metrics.finishCoreCall(coreCall, "move");
        }
        log.info("<<< MOVE ORDER {}", orderCommand);

        RestApiOrder result = new RestApiOrder(
                orderCommand.getOrderId(),
                moveOrder.price(),
                orderCommand.size,
                -1,
                orderCommand.userCookie,
                GatewayOrderState.ACTIVE,
                orderCommand.action,
                orderCommand.orderType,
                gatewayState.getSymbolSpec(orderCommand.symbol).symbolCode(),
                Collections.emptyList());

        return RestControllerHelper.coreResponse(orderCommand, () -> result, HttpStatus.OK);
    }

    @DeleteMapping("/users/{uid}/symbols/{symbol}/orders/{orderId}")
    public ResponseEntity<RestGenericResponse<?>> cancelOrder(
            @PathVariable UUID uid,
            @PathVariable String symbol,
            @PathVariable UUID orderId)
            throws ExecutionException, InterruptedException, TimeoutException {

        log.info("CANCEL ORDER >>> {}", orderId);

        GatewaySymbolSpec specification = gatewayState.getSymbolSpec(symbol);
        if (specification == null) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_SYMBOL_404);
        }

        ExchangeApi api = exchangeCore.getApi();
        CompletableFuture<OrderCommand> future = new CompletableFuture<>();

        final OrderCommand orderCommand;
        final Timer.Sample coreCall = metrics.startCoreCall();
        coreActivity.commandStarted();
        try {
            api.cancelOrder(
                    orderId,
                    specification.symbolId(),
                    uid,
                    cmd -> future.complete(cmd.copy()));

            orderCommand = RestControllerHelper.await(future, commandTimeout);
        } finally {
            coreActivity.commandFinished();
            metrics.finishCoreCall(coreCall, "cancel");
        }
        log.info("<<< CANCEL ORDER {}", orderCommand);

        RestApiOrder result = new RestApiOrder(
                orderCommand.getOrderId(),
                null,
                orderCommand.size,
                -1,
                orderCommand.userCookie,
                GatewayOrderState.CANCELLED,
                orderCommand.action,
                orderCommand.orderType,
                gatewayState.getSymbolSpec(orderCommand.symbol).symbolCode(),
                Collections.emptyList());

        return RestControllerHelper.coreResponse(orderCommand, () -> result, HttpStatus.OK);
    }
}
