package com.projectmemory.auth;

import java.util.Locale;
import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SessionController {

    private final AuthenticationManager authenticationManager;
    private final LoginRateLimiter rateLimiter;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final SecurityContextRepository securityContexts;

    public SessionController(AuthenticationManager authenticationManager, LoginRateLimiter rateLimiter,
            SessionAuthenticationStrategy sessionStrategy, SecurityContextRepository securityContexts) {
        this.authenticationManager = authenticationManager;
        this.rateLimiter = rateLimiter;
        this.sessionStrategy = sessionStrategy;
        this.securityContexts = securityContexts;
    }

    @GetMapping("/api/auth/csrf")
    public ResponseEntity<CsrfResponse> csrf(HttpServletRequest request) {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(token.getToken()));
    }

    @PostMapping(path = "/api/auth/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AuthenticatedUser> login(@Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (!rateLimiter.allow(httpRequest.getRemoteAddr(), normalizedEmail)) {
            throw new LoginRateLimitException();
        }

        var authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(normalizedEmail, request.password()));
        sessionStrategy.onAuthentication(authentication, httpRequest, httpResponse);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContexts.saveContext(context, httpRequest, httpResponse);
        httpRequest.getSession(false).setAttribute("projectMemoryAuthenticatedAt", Instant.now());

        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body((AuthenticatedUser) authentication.getPrincipal());
    }

    @GetMapping("/api/auth/me")
    public ResponseEntity<AuthenticatedUser> me(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(user);
    }

    public record CsrfResponse(String token) {
    }
}
