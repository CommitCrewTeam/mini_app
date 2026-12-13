package com.miniecommerce.partner.controller;

import com.miniecommerce.partner.exception.UnknownPartnerException;

import java.util.Set;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Maps partner lookup failures to a small, predictable JSON error body.
 */
@RestControllerAdvice
public class PartnerExceptionHandler {

    @ExceptionHandler(UnknownPartnerException.class)
    public ResponseEntity<ApiError> handleUnknownPartner(UnknownPartnerException error) {
        return ResponseEntity.badRequest()
                .body(
                        new ApiError(
                                "UNKNOWN_PARTNER",
                                error.getMessage(),
                                error.partnerType(),
                                error.code(),
                                error.supported()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> handleBadRequest(IllegalArgumentException error) {
        return ResponseEntity.badRequest()
                .body(new ApiError("BAD_REQUEST", error.getMessage(), null, null, Set.of()));
    }

    public record ApiError(
            String error,
            String message,
            String partnerType,
            String code,
            Set<String> supported) {
    }
}
