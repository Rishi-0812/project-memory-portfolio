package com.projectmemory.auth;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = SessionController.class)
public class SessionExceptionHandler {

    @ExceptionHandler({ MethodArgumentNotValidException.class, HttpMessageNotReadableException.class })
    ResponseEntity<RegistrationExceptionHandler.ApiError> invalid(Exception ignored) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new RegistrationExceptionHandler.ApiError("invalid_login", "Provide an email and password."));
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<RegistrationExceptionHandler.ApiError> unauthorized(AuthenticationException ignored) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(CacheControl.noStore())
                .body(new RegistrationExceptionHandler.ApiError("invalid_credentials", "Invalid email or password."));
    }

    @ExceptionHandler(LoginRateLimitException.class)
    ResponseEntity<RegistrationExceptionHandler.ApiError> rateLimited(LoginRateLimitException ignored) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(LoginRateLimiter.RETRY_AFTER_SECONDS))
                .cacheControl(CacheControl.noStore())
                .body(new RegistrationExceptionHandler.ApiError("rate_limited", "Try again later."));
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<RegistrationExceptionHandler.ApiError> unavailable(DataAccessException ignored) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                .body(new RegistrationExceptionHandler.ApiError("login_unavailable", "Try again later."));
    }
}
