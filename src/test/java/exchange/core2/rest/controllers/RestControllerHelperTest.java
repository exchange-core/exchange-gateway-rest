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
import exchange.core2.rest.events.RestGenericResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class RestControllerHelperTest {

    private static OrderCommand command(CommandResultCode resultCode) {
        OrderCommand cmd = new OrderCommand();
        cmd.resultCode = resultCode;
        return cmd;
    }

    // a mapper that would build the payload of a successful response
    private static Supplier<Object> successPayload() {
        return () -> "order";
    }

    // a mapper that fails the test when it is called at all
    private static Supplier<Object> mapperThatMustNotRun() {
        return () -> {
            throw new IllegalStateException("the success mapper must not run for a command that failed");
        };
    }

    @Test
    void successKeepsThePayloadAndTheStatus() {
        ResponseEntity<RestGenericResponse<?>> response =
                RestControllerHelper.coreResponse(command(CommandResultCode.SUCCESS), successPayload(), HttpStatus.CREATED);

        assertEquals(HttpStatus.CREATED, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("order", response.getBody().data());
    }

    // the payload of a failed command must not be built at all, so a rejected order cannot
    // come back with the order object that the success path would have returned
    @Test
    void aFailedCommandDoesNotRunTheSuccessMapper() {
        ResponseEntity<RestGenericResponse<?>> response = RestControllerHelper.coreResponse(
                command(CommandResultCode.MATCHING_UNKNOWN_ORDER_ID), mapperThatMustNotRun(), HttpStatus.CREATED);

        assertNotNull(response.getBody());
        assertNull(response.getBody().data());
        assertEquals(CommandResultCode.MATCHING_UNKNOWN_ORDER_ID.getCode(), response.getBody().coreResultCode());
        assertEquals("MATCHING_UNKNOWN_ORDER_ID", response.getBody().description());
    }

    @Test
    void anUnknownOrderIsNotFound() {
        ResponseEntity<RestGenericResponse<?>> response = RestControllerHelper.coreResponse(
                command(CommandResultCode.MATCHING_UNKNOWN_ORDER_ID), successPayload(), HttpStatus.CREATED);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void anUnknownUserIsNotFound() {
        ResponseEntity<RestGenericResponse<?>> response = RestControllerHelper.coreResponse(
                command(CommandResultCode.USER_MGMT_USER_NOT_FOUND), successPayload(), HttpStatus.OK);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void notEnoughFundsIsUnprocessable() {
        ResponseEntity<RestGenericResponse<?>> response = RestControllerHelper.coreResponse(
                command(CommandResultCode.RISK_NSF), successPayload(), HttpStatus.CREATED);

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode());
    }

    @Test
    void aDuplicateIsAConflict() {
        ResponseEntity<RestGenericResponse<?>> response = RestControllerHelper.coreResponse(
                command(CommandResultCode.USER_MGMT_USER_ALREADY_EXISTS), successPayload(), HttpStatus.CREATED);

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
    }

    @Test
    void anInvalidSymbolIsABadRequest() {
        ResponseEntity<RestGenericResponse<?>> response = RestControllerHelper.coreResponse(
                command(CommandResultCode.INVALID_SYMBOL), successPayload(), HttpStatus.CREATED);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void aSymbolThatIsGoneIsNotFound() {
        ResponseEntity<RestGenericResponse<?>> response = RestControllerHelper.coreResponse(
                command(CommandResultCode.SYMBOL_MGMT_SYMBOL_NOT_FOUND), successPayload(), HttpStatus.CREATED);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }
}
