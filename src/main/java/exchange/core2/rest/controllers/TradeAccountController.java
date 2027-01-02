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
import exchange.core2.core.common.Order;
import exchange.core2.core.common.OrderType;
import exchange.core2.core.common.api.reports.SingleUserReportQuery;
import exchange.core2.core.common.api.reports.SingleUserReportResult;
import exchange.core2.core.common.api.reports.SingleUserReportResult.QueryExecutionStatus;
import exchange.core2.rest.GatewayState;
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.commands.util.ArithmeticHelper;
import exchange.core2.rest.events.RestGenericResponse;
import exchange.core2.rest.model.api.GatewayOrderState;
import exchange.core2.rest.model.api.RestApiAccountState;
import exchange.core2.rest.model.api.RestApiDeal;
import exchange.core2.rest.model.api.RestApiOrder;
import exchange.core2.rest.model.api.RestApiPosition;
import exchange.core2.rest.model.api.RestApiUserState;
import exchange.core2.rest.model.api.RestApiUserTradesHistory;
import exchange.core2.rest.model.internal.GatewayAssetSpec;
import exchange.core2.rest.model.internal.GatewaySymbolSpec;
import exchange.core2.rest.model.internal.GatewayUserProfile;
import org.eclipse.collections.impl.map.mutable.primitive.IntLongHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

@RestController
@RequestMapping(value = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class TradeAccountController {

    private static final AtomicInteger transferId = new AtomicInteger(0);

    private static final Logger log = LoggerFactory.getLogger(TradeAccountController.class);

    public static final int MIN_HISTORY_LIMIT = 1;
    public static final int MAX_HISTORY_LIMIT = 1000;

    private final ExchangeCore exchangeCore;
    private final GatewayState gatewayState;
    private final Duration commandTimeout;

    public TradeAccountController(
            ExchangeCore exchangeCore,
            GatewayState gatewayState,
            @Value("${exchange.gateway.command-timeout:5s}") Duration commandTimeout) {
        this.exchangeCore = exchangeCore;
        this.gatewayState = gatewayState;
        this.commandTimeout = commandTimeout;
    }

    @GetMapping("/users/{uid}/state")
    public ResponseEntity<RestGenericResponse<?>> getUserState(@PathVariable UUID uid)
            throws ExecutionException, InterruptedException, TimeoutException {

        log.info("USER REPORT >>> {}", uid);
        final ExchangeApi api = exchangeCore.getApi();
        final SingleUserReportResult reportResult = RestControllerHelper.await(api.processReport(new SingleUserReportQuery(uid), transferId.incrementAndGet()), commandTimeout);

        log.debug("{}", reportResult);

        if (reportResult.getQueryExecutionStatus() == QueryExecutionStatus.OK) {
            final List<RestApiOrder> activeOrders = new ArrayList<>();

            Stream<Order> ordersStream = reportResult.getOrders().stream().flatMap(Collection::stream);
            Stream<Order> dealsStream = reportResult.getOrders().stream().flatMap(Collection::stream);
            final GatewayUserProfile userProfile = gatewayState.getOrCreateUserProfile(uid);
            final Map<UUID, Integer> userCookies = userProfile.findUserCookies(ordersStream);
            final Map<UUID, List<RestApiDeal>> userDeals = userProfile.getDeals(dealsStream);

            reportResult.getOrders().forEachKeyValue((symbolId, ordersList) -> {
                final GatewaySymbolSpec symbolSpec = gatewayState.getSymbolSpec(symbolId);
                ordersList.forEach(coreOrder -> activeOrders.add(new RestApiOrder(
                        coreOrder.getOrderId(),
                        ArithmeticHelper.fromLongPrice(coreOrder.price, symbolSpec),
                        coreOrder.size,
                        coreOrder.filled,
                        userCookies.getOrDefault(coreOrder.getOrderId(), 0),
                        GatewayOrderState.ACTIVE,
                        coreOrder.action,
                        OrderType.GTC,
                        symbolSpec.symbolCode(),
                        userDeals.get(coreOrder.getOrderId()))));
            });

            final IntLongHashMap profileAccounts = reportResult.getAccounts();
            final List<RestApiAccountState> accounts = new ArrayList<>(profileAccounts.size());
            profileAccounts.forEachKeyValue((assetId, balance) -> {
                final GatewayAssetSpec assetSpec = gatewayState.getAssetSpec(assetId);
                accounts.add(new RestApiAccountState(
                        assetSpec.assetCode(),
                        ArithmeticHelper.fromLongPrice(balance, assetSpec)));
            });

            final List<RestApiPosition> positions = new ArrayList<>();
            reportResult.getPositions().forEachKeyValue((symbolId, position) -> {
                final GatewaySymbolSpec symbolSpec = gatewayState.getSymbolSpec(symbolId);
                positions.add(new RestApiPosition(
                        symbolSpec.symbolCode(),
                        position.direction,
                        position.openVolume,
                        ArithmeticHelper.fromLongPrice(position.openPriceSum, symbolSpec),
                        ArithmeticHelper.fromLongPrice(position.profit, symbolSpec.quoteCurrency()),
                        position.pendingSellSize,
                        position.pendingBuySize
                ));
            });

            final RestApiUserState state = new RestApiUserState(uid, activeOrders, accounts, positions, reportResult.getUserStatus());
            return RestControllerHelper.successResponse(state, HttpStatus.OK);
        }

        return RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_USER_404);
    }

    @GetMapping("/users/{uid}/history")
    public ResponseEntity<RestGenericResponse<?>> getUserTradesHistory(@PathVariable UUID uid,
                                                                       @RequestParam(required = false) String symbol,
                                                                       @RequestParam(defaultValue = "0") int offset,
                                                                       @RequestParam(defaultValue = "100") int limit) {
        log.info("TRADES HISTORY >>> {}", uid);

        if (offset < 0) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.INVALID_REQUEST, "offset must not be negative");
        }
        if (limit < MIN_HISTORY_LIMIT || limit > MAX_HISTORY_LIMIT) {
            return RestControllerHelper.errorResponse(ApiErrorCodes.INVALID_LIMIT);
        }

        return gatewayState.getUserProfile(uid)
                .map(up -> RestControllerHelper.successResponse(
                        new RestApiUserTradesHistory(
                                uid,
                                up.mapHistoryOrders(coreOrder -> new RestApiOrder(
                                        coreOrder.getOrderId(),
                                        coreOrder.getPrice(),
                                        coreOrder.getSize(),
                                        coreOrder.getFilled(),
                                        coreOrder.getUserCookie(),
                                        coreOrder.getState(),
                                        coreOrder.getAction(),
                                        coreOrder.getOrderType(),
                                        coreOrder.getSymbol(),
                                        coreOrder.getDeals().stream()
                                                .map(deal -> new RestApiDeal(
                                                        deal.price(),
                                                        deal.size(),
                                                        deal.matchingRole()))
                                                .toList()),
                                        symbol, offset, limit)),
                        HttpStatus.OK))
                .orElseGet(() -> RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_USER_404));
    }
}
