package com.projectmemory.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class VerificationController {

    private final EmailVerificationService verification;
    private final RegistrationRateLimiter rateLimiter;

    public VerificationController(EmailVerificationService verification, RegistrationRateLimiter rateLimiter) {
        this.verification = verification;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping(path = "/api/auth/verify-email", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> verify(@Valid @RequestBody VerifyEmailRequest request, HttpServletRequest httpRequest) {
        limit(httpRequest);
        verification.verify(request.token());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping(path = "/api/auth/resend-verification", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RegisterResponse> resend(
            @Valid @RequestBody ResendVerificationRequest request, HttpServletRequest httpRequest) {
        limit(httpRequest);
        verification.resend(request.email());
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .cacheControl(CacheControl.noStore())
                .body(new RegisterResponse("verification_requested"));
    }

    private void limit(HttpServletRequest request) {
        if (!rateLimiter.allow(request.getRemoteAddr())) {
            throw new RegistrationRateLimitException();
        }
    }
}
