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
import exchange.core2.core.common.CoreSymbolSpecification;
import exchange.core2.core.common.SymbolType;
import exchange.core2.core.common.api.binary.BatchAddSymbolsCommand;
import exchange.core2.core.common.cmd.OrderCommand;
import exchange.core2.rest.GatewayState;
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.commands.admin.RestApiAddSymbol;
import exchange.core2.rest.commands.admin.RestApiAdminAsset;
import exchange.core2.rest.commands.util.ArithmeticHelper;
import exchange.core2.rest.events.RestGenericResponse;
import exchange.core2.rest.model.internal.GatewayAssetSpec;
import exchange.core2.rest.model.internal.GatewaySymbolSpec;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

@RestController
@RequestMapping(value = "/admin/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminSymbolsController {

    private static final Logger log = LoggerFactory.getLogger(AdminSymbolsController.class);

    private final ExchangeCore exchangeCore;
    private final GatewayState gatewayState;
    private final Duration commandTimeout;

    public AdminSymbolsController(
            ExchangeCore exchangeCore,
            GatewayState gatewayState,
            @Value("${exchange.gateway.command-timeout:5s}") Duration commandTimeout) {
        this.exchangeCore = exchangeCore;
        this.gatewayState = gatewayState;
        this.commandTimeout = commandTimeout;
    }

    @PostMapping("/assets")
    public ResponseEntity<RestGenericResponse<?>> createAsset(@Valid @RequestBody RestApiAdminAsset request) {
        log.info(">>> ADD ASSET {}", request);

        final GatewayAssetSpec spec = new GatewayAssetSpec(
                request.assetCode(),
                request.assetId(),
                request.scale(),
                true);

        if (!gatewayState.registerNewAsset(spec)) {
            log.warn("Cannot add asset, already exists: {}", request.assetCode());
            return RestControllerHelper.errorResponse(ApiErrorCodes.ASSET_ALREADY_EXISTS);
        }
        return RestControllerHelper.successResponse(request, HttpStatus.CREATED);
    }

    @PostMapping("/symbols")
    public ResponseEntity<RestGenericResponse<?>> createSymbol(@Valid @RequestBody RestApiAddSymbol request)
            throws ExecutionException, InterruptedException, TimeoutException {

        log.info("ADD SYMBOL >>> {}", request);

        final GatewayAssetSpec baseAsset = gatewayState.getAssetSpec(request.baseAsset());
        if (baseAsset == null) {
            log.warn("UNKNOWN_BASE_ASSET : {}", request.baseAsset());
            return RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_BASE_ASSET);
        }

        final GatewayAssetSpec quoteCurrency = gatewayState.getAssetSpec(request.quoteCurrency());
        if (quoteCurrency == null) {
            log.warn("UNKNOWN_QUOTE_CURRENCY : {}", request.quoteCurrency());
            return RestControllerHelper.errorResponse(ApiErrorCodes.UNKNOWN_QUOTE_CURRENCY);
        }

        final int symbolId = request.symbolId();

        final BigDecimal lotSizeInBaseAssetUnits = request.lotSize().scaleByPowerOfTen(baseAsset.scale());
        if (!ArithmeticHelper.isIntegerPositiveNotZeroValue(lotSizeInBaseAssetUnits)) {
            return RestControllerHelper.errorResponse(
                    ApiErrorCodes.INVALID_CONFIGURATION,
                    "lot size must be integer and positive when converted to base asset units: " + lotSizeInBaseAssetUnits);
        }

        final BigDecimal stepSizeInQuoteCurrencyUnits = request.stepSize().scaleByPowerOfTen(quoteCurrency.scale());
        if (!ArithmeticHelper.isIntegerPositiveNotZeroValue(stepSizeInQuoteCurrencyUnits)) {
            return RestControllerHelper.errorResponse(
                    ApiErrorCodes.INVALID_CONFIGURATION,
                    "step size must be integer and positive when converted to quote currency units: " + stepSizeInQuoteCurrencyUnits);
        }

        final BigDecimal takerFeeInQuoteCurrencyUnits = request.takerFee().scaleByPowerOfTen(quoteCurrency.scale());
        if (!ArithmeticHelper.isIntegerNotNegativeValue(takerFeeInQuoteCurrencyUnits)) {
            return RestControllerHelper.errorResponse(
                    ApiErrorCodes.INVALID_CONFIGURATION,
                    "taker fee must be integer and not negative when converted to quote currency units: " + takerFeeInQuoteCurrencyUnits);
        }

        final BigDecimal makerFeeInQuoteCurrencyUnits = request.makerFee().scaleByPowerOfTen(quoteCurrency.scale());
        if (!ArithmeticHelper.isIntegerNotNegativeValue(makerFeeInQuoteCurrencyUnits)) {
            return RestControllerHelper.errorResponse(
                    ApiErrorCodes.INVALID_CONFIGURATION,
                    "maker fee must be integer and not negative when converted to quote currency units: " + makerFeeInQuoteCurrencyUnits);
        }

        if (takerFeeInQuoteCurrencyUnits.longValue() < makerFeeInQuoteCurrencyUnits.longValue()) {
            return RestControllerHelper.errorResponse(
                    ApiErrorCodes.INVALID_CONFIGURATION,
                    "taker fee " + takerFeeInQuoteCurrencyUnits + " can not be less than maker fee " + makerFeeInQuoteCurrencyUnits);
        }

        final BigDecimal marginBuyInQuoteCurrencyUnits = request.marginBuy().scaleByPowerOfTen(quoteCurrency.scale());
        final BigDecimal marginSellInQuoteCurrencyUnits = request.marginSell().scaleByPowerOfTen(quoteCurrency.scale());

        log.debug("MARGIN {} {}", marginBuyInQuoteCurrencyUnits, marginSellInQuoteCurrencyUnits);
        if (request.symbolType() == SymbolType.CURRENCY_EXCHANGE_PAIR) {
            if (!ArithmeticHelper.isZero(marginBuyInQuoteCurrencyUnits) || !ArithmeticHelper.isZero(marginSellInQuoteCurrencyUnits)) {
                return RestControllerHelper.errorResponse(ApiErrorCodes.INVALID_CONFIGURATION, "margin must be zero in exchange mode");
            }
        } else {
            if (!ArithmeticHelper.isIntegerPositiveNotZeroValue(marginBuyInQuoteCurrencyUnits)) {
                return RestControllerHelper.errorResponse(
                        ApiErrorCodes.INVALID_CONFIGURATION,
                        "buy margin must be integer and positive when converted to quote currency units: " + marginBuyInQuoteCurrencyUnits);
            }
            if (!ArithmeticHelper.isIntegerPositiveNotZeroValue(marginSellInQuoteCurrencyUnits)) {
                return RestControllerHelper.errorResponse(
                        ApiErrorCodes.INVALID_CONFIGURATION,
                        "sell margin must be integer and positive when converted to quote currency units: " + marginSellInQuoteCurrencyUnits);
            }
        }

        final GatewaySymbolSpec spec = new GatewaySymbolSpec(
                symbolId,
                request.symbolCode(),
                request.symbolType(),
                baseAsset,
                quoteCurrency,
                request.lotSize(),
                request.stepSize(),
                request.takerFee(),
                request.makerFee(),
                request.marginBuy(),
                request.marginSell(),
                request.priceHighLimit(),
                request.priceLowLimit(),
                GatewaySymbolSpec.GatewaySymbolLifecycle.NEW);

        if (!gatewayState.registerNewSymbol(spec)) {
            log.warn("SYMBOL_ALREADY_EXISTS : id={} code={}", symbolId, request.symbolCode());
            return RestControllerHelper.errorResponse(ApiErrorCodes.SYMBOL_ALREADY_EXISTS);
        }

        final CoreSymbolSpecification coreSpec = CoreSymbolSpecification.builder()
                .symbolId(symbolId)
                .type(request.symbolType())
                .baseCurrency(baseAsset.assetId())
                .quoteCurrency(quoteCurrency.assetId())
                .baseScaleK(lotSizeInBaseAssetUnits.longValue())
                .quoteScaleK(stepSizeInQuoteCurrencyUnits.longValue())
                .takerFee(takerFeeInQuoteCurrencyUnits.longValue())
                .makerFee(makerFeeInQuoteCurrencyUnits.longValue())
                .marginBuy(marginBuyInQuoteCurrencyUnits.longValue())
                .marginSell(marginSellInQuoteCurrencyUnits.longValue())
                .build();

        log.debug("Adding symbol {}", coreSpec);

        BatchAddSymbolsCommand batchAddSymbols = new BatchAddSymbolsCommand(coreSpec);

        ExchangeApi api = exchangeCore.getApi();
        OrderCommand orderCommand = RestControllerHelper.await(api.submitBinaryCommandAsync(batchAddSymbols, 123567, OrderCommand::copy), commandTimeout);

        log.info("<<< ADD SYMBOL {}", orderCommand);

        GatewaySymbolSpec newSpec = gatewayState.activateSymbol(symbolId);

        return RestControllerHelper.coreResponse(orderCommand, () -> newSpec, HttpStatus.CREATED);
    }
}
