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

import exchange.core2.rest.commands.ApiErrorCodes;
import exchange.core2.rest.events.RestGenericResponse;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

/**
 * Answers with the same {@link RestGenericResponse} body as the controllers, so a client reads one
 * shape for every failure and never the default error page of Spring.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<RestGenericResponse<?>> onInvalidBody(MethodArgumentNotValidException ex) {
        final String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(GlobalExceptionHandler::describe)
                .sorted()
                .collect(Collectors.joining(", "));
        return invalid(detail);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<RestGenericResponse<?>> onInvalidParameter(ConstraintViolationException ex) {
        final String detail = ex.getConstraintViolations().stream()
                .map(violation -> violation.getPropertyPath() + " " + violation.getMessage())
                .sorted()
                .collect(Collectors.joining(", "));
        return invalid(detail);
    }

    // a body that is not JSON, or a value that is not one of the enum constants
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<RestGenericResponse<?>> onUnreadableBody(HttpMessageNotReadableException ex) {
        log.info("unreadable request body: {}", ex.getMostSpecificCause().getMessage());
        return invalid("the body could not be read, check the JSON and the enum values");
    }

    // a path variable or a query parameter of the wrong type, such as a malformed UUID
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<RestGenericResponse<?>> onWrongParameter(MethodArgumentTypeMismatchException ex) {
        return invalid(ex.getName() + " has the wrong format");
    }

    @ExceptionHandler(java.util.concurrent.TimeoutException.class)
    public ResponseEntity<RestGenericResponse<?>> onTimeout(java.util.concurrent.TimeoutException ex) {
        log.warn("core command timed out after {} ms", ex.getMessage());
        return RestControllerHelper.errorResponse(ApiErrorCodes.COMMAND_TIMEOUT, ex.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<RestGenericResponse<?>> onUnexpected(Exception ex) {
        // Spring's own failures keep their status: an unknown path stays 404 and a wrong method
        // stays 405. Only the body changes, so a client reads one shape for every failure
        if (ex instanceof ErrorResponse framework) {
            final String detail = framework.getBody().getDetail() != null
                    ? framework.getBody().getDetail()
                    : String.valueOf(framework.getStatusCode());

            log.info("framework error {}: {}", framework.getStatusCode(), detail);

            // the headers are part of the answer too: a 405 carries the Allow header that tells
            // the client which methods the path supports
            return ResponseEntity
                    .status(framework.getStatusCode())
                    .headers(framework.getHeaders())
                    .body(new RestGenericResponse<>(0, 0, 0, detail, null));
        }

        log.error("unexpected failure", ex);
        return RestControllerHelper.errorResponse(ApiErrorCodes.INTERNAL_ERROR);
    }

    private static String describe(FieldError error) {
        return error.getField() + " " + error.getDefaultMessage();
    }

    private static ResponseEntity<RestGenericResponse<?>> invalid(String detail) {
        return RestControllerHelper.errorResponse(ApiErrorCodes.INVALID_REQUEST, detail);
    }
}
