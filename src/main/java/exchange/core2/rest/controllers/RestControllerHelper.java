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

import exchange.core2.core.common.cmd.CommandResultCode;
import exchange.core2.core.common.cmd.OrderCommand;
import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.events.RestGenericResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

public final class RestControllerHelper {

    private static final Logger log = LoggerFactory.getLogger(RestControllerHelper.class);

    private RestControllerHelper() {
    }

    /**
     * Waits for the answer of the core with a limit, so a core that stops answering costs one
     * request thread instead of one thread per request.
     */
    public static <T> T await(CompletableFuture<T> future, Duration timeout)
            throws ExecutionException, InterruptedException, TimeoutException {
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            throw new TimeoutException(String.valueOf(timeout.toMillis()));
        }
    }

    public static ResponseEntity<RestGenericResponse<?>> errorResponse(ApiErrorCodes errMessage, String... args) {
        RestGenericResponse<Object> response = new RestGenericResponse<>(
                0,
                errMessage.gatewayErrorCode,
                0,
                String.format(errMessage.errorDescription, (Object[]) args),
                null);

        log.info("return error: {}", response);

        return ResponseEntity.status(errMessage.httpStatus).body(response);
    }

    public static ResponseEntity<RestGenericResponse<?>> coreResponse(
            OrderCommand cmd,
            Supplier<Object> successMapper,
            HttpStatus successCode) {
        CommandResultCode resultCode = cmd.resultCode;
        if (resultCode == CommandResultCode.SUCCESS) {
            return ResponseEntity
                    .status(successCode)
                    .body(new RestGenericResponse<>(
                            0,
                            0,
                            resultCode.getCode(),
                            resultCode.toString(),
                            successMapper.get()));
        }
        // the payload of a successful command describes an accepted request. Building it for a
        // rejected command would return an order, a user or a symbol that the core never accepted
        return ResponseEntity
                .status(httpStatus(resultCode))
                .body(new RestGenericResponse<>(
                        0,
                        0,
                        resultCode.getCode(),
                        resultCode.toString(),
                        null));
    }

    // the status of a rejected command, so that a missing order is not the same answer as a
    // duplicate one or a request that asks for more than the account holds
    static HttpStatus httpStatus(CommandResultCode resultCode) {
        if (resultCode == null) return HttpStatus.INTERNAL_SERVER_ERROR;
        return switch (resultCode) {
            case MATCHING_UNKNOWN_ORDER_ID, USER_MGMT_USER_NOT_FOUND, SYMBOL_MGMT_SYMBOL_NOT_FOUND ->
                    HttpStatus.NOT_FOUND;
            case USER_MGMT_USER_ALREADY_EXISTS, SYMBOL_MGMT_SYMBOL_ALREADY_EXISTS,
                 USER_MGMT_ACCOUNT_BALANCE_ADJUSTMENT_ALREADY_APPLIED_SAME,
                 USER_MGMT_ACCOUNT_BALANCE_ADJUSTMENT_ALREADY_APPLIED_MANY,
                 USER_MGMT_USER_ALREADY_SUSPENDED, USER_MGMT_USER_NOT_SUSPENDED,
                 USER_MGMT_USER_NOT_SUSPENDABLE_HAS_POSITIONS,
                 USER_MGMT_USER_NOT_SUSPENDABLE_NON_EMPTY_ACCOUNTS,
                 USER_MGMT_USER_NOT_REMOVABLE_HAS_POSITIONS,
                 USER_MGMT_USER_NOT_REMOVABLE_NON_EMPTY_ACCOUNTS,
                 SYMBOL_MGMT_SYMBOL_NOT_REMOVABLE_HAS_ORDERS,
                 SYMBOL_MGMT_SYMBOL_NOT_REMOVABLE_HAS_POSITIONS ->
                    HttpStatus.CONFLICT;
            case RISK_NSF, USER_MGMT_ACCOUNT_BALANCE_ADJUSTMENT_NSF, MATCHING_REDUCE_FAILED_WRONG_SIZE ->
                    HttpStatus.UNPROCESSABLE_ENTITY;
            case AUTH_INVALID_USER, AUTH_TOKEN_EXPIRED, RISK_USER_SUSPENDED ->
                    HttpStatus.FORBIDDEN;
            default -> HttpStatus.BAD_REQUEST;
        };
    }

    public static ResponseEntity<RestGenericResponse<?>> successResponse(Object data, HttpStatus code) {
        return ResponseEntity
                .status(code)
                .body(new RestGenericResponse<>(
                        0,
                        0,
                        0,
                        null,
                        data));
    }
}
