package com.projectmemory.auth;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mail.MailException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = VerificationController.class)
public class VerificationExceptionHandler {

    @ExceptionHandler({ MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            InvalidVerificationException.class })
    ResponseEntity<RegistrationExceptionHandler.ApiError> invalid(Exception ignored) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new RegistrationExceptionHandler.ApiError("invalid_verification", "Verification request is invalid."));
    }

    @ExceptionHandler(RegistrationRateLimitException.class)
    ResponseEntity<RegistrationExceptionHandler.ApiError> rateLimited(RegistrationRateLimitException ignored) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(RegistrationRateLimiter.RETRY_AFTER_SECONDS))
                .cacheControl(CacheControl.noStore())
                .body(new RegistrationExceptionHandler.ApiError("rate_limited", "Try again later."));
    }

    @ExceptionHandler({ DataAccessException.class, VerificationDeliveryException.class, MailException.class })
    ResponseEntity<RegistrationExceptionHandler.ApiError> unavailable(Exception ignored) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                .body(new RegistrationExceptionHandler.ApiError("verification_unavailable", "Try again later."));
    }
}
