package com.runway.identity.security;

import com.runway.audit.service.AuditService;
import com.runway.identity.repository.AppUserRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;

public class LoginThrottleFilter extends OncePerRequestFilter {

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
                && "/login".equals(request.getServletPath());

        if (!loginRequest) {
            filterChain.doFilter(request, response);
            return;
        }

        String username = request.getParameter("username");

        if (!loginAttemptService.isBlocked(username)) {
            filterChain.doFilter(request, response);
            return;
        }

        String normalizedEmail = username == null
                ? null
                : username.trim().toLowerCase(Locale.ROOT);

        if (normalizedEmail != null && !normalizedEmail.isBlank()) {

            appUserRepository.findByEmail(normalizedEmail)
                    .map(user -> user.getId())
                    .ifPresentOrElse(
                            userId -> auditService.record(
                                    userId,
                                    "LOGIN",
                                    "FAILURE",
                                    "Login attempt blocked by throttling"
                            ),
                            () -> auditService.record(
                                    null,
                                    "LOGIN",
                                    "FAILURE",
                                    "Login attempt blocked by throttling"
                            )
                    );

        } else {
            auditService.record(
                    null,
                    "LOGIN",
                    "FAILURE",
                    "Login attempt blocked by throttling"
            );
        }

        response.sendError(
            429,
            "Too many failed login attempts. Try again later."
        );
    }
}