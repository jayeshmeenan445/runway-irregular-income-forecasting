
package com.runway.identity.security;

import java.io.IOException;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import com.runway.audit.service.AuditService;
import com.runway.identity.repository.AppUserRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class LoginThrottleFilter extends OncePerRequestFilter {

    private static final Logger logger =
            LoggerFactory.getLogger(LoginThrottleFilter.class);

    private static final String LOGIN_PATH = "/login";

    private static final String TOO_MANY_REQUESTS_MESSAGE =
            "Too many failed login attempts. Try again later.";

    private final LoginAttemptService loginAttemptService;
    private final AuditService auditService;
    private final AppUserRepository appUserRepository;

    public LoginThrottleFilter(
            LoginAttemptService loginAttemptService,
            AuditService auditService,
            AppUserRepository appUserRepository
    ) {
        this.loginAttemptService = loginAttemptService;
        this.auditService = auditService;
        this.appUserRepository = appUserRepository;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        boolean loginRequest =
                "POST".equalsIgnoreCase(request.getMethod())
                && LOGIN_PATH.equals(request.getServletPath());

        if (!loginRequest) {
            filterChain.doFilter(request, response);
            return;
        }

        String username = request.getParameter("username");

        long remainingSeconds =
                loginAttemptService.getRemainingLockSeconds(username);

        if (remainingSeconds <= 0) {
            filterChain.doFilter(request, response);
            return;
        }

        recordBlockedLogin(username);

        response.setHeader(
                "Retry-After",
                String.valueOf(remainingSeconds)
        );

        response.sendError(
                429,
                TOO_MANY_REQUESTS_MESSAGE
        );
    }

    private void recordBlockedLogin(String username) {

        try {
            String normalizedEmail = normalize(username);

            String userId = null;

            if (normalizedEmail != null) {
                userId = appUserRepository
                        .findByEmail(normalizedEmail)
                        .map(user -> user.getId())
                        .orElse(null);
            }

            auditService.record(
                    userId,
                    "LOGIN",
                    "FAILURE",
                    "Login attempt blocked by throttling"
            );

        } catch (RuntimeException exception) {
            logger.warn(
                    "Unable to record blocked login audit event"
            );
        }
    }

    private String normalize(String username) {

        if (username == null || username.isBlank()) {
            return null;
        }

        return username.trim().toLowerCase(Locale.ROOT);
    }
}
