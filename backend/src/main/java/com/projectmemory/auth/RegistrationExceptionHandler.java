package com.projectmemory.auth;

import org.springframework.dao.DataAccessException;
import org.springframework.mail.MailException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = RegistrationController.class)
public class RegistrationExceptionHandler {

    @ExceptionHandler({ MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class, InvalidRegistrationException.class })
    ResponseEntity<ApiError> invalidRequest(Exception ignored) {
        return ResponseEntity.badRequest()
                .cacheControl(CacheControl.noStore())
                .body(new ApiError("invalid_registration", "Provide a valid email and password."));
    }

    @ExceptionHandler(RegistrationRateLimitException.class)
    ResponseEntity<ApiError> rateLimited(RegistrationRateLimitException ignored) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(RegistrationRateLimiter.RETRY_AFTER_SECONDS))
                .cacheControl(CacheControl.noStore())
                .body(new ApiError("rate_limited", "Try again later."));
    }

    @ExceptionHandler({ DataAccessException.class, VerificationDeliveryException.class, MailException.class })
    ResponseEntity<ApiError> databaseUnavailable(Exception ignored) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .body(new ApiError("registration_unavailable", "Registration is temporarily unavailable."));
    }

    public record ApiError(String code, String message) {
    }
}
