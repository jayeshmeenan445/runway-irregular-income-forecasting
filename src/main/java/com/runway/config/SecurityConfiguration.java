
package com.runway.config;

import com.runway.audit.service.AuditService;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import com.runway.identity.security.LoginAttemptService;
import com.runway.identity.security.LoginThrottleFilter;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

import java.util.Locale;

@Configuration
public class SecurityConfiguration {

    private final AuditService auditService;
    private final AppUserRepository appUserRepository;
    private final LoginAttemptService loginAttemptService;

    public SecurityConfiguration(
            AuditService auditService,
            AppUserRepository appUserRepository,
            LoginAttemptService loginAttemptService
    ) {
        this.auditService = auditService;
        this.appUserRepository = appUserRepository;
        this.loginAttemptService = loginAttemptService;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http)
            throws Exception {

        LoginThrottleFilter loginThrottleFilter =
                new LoginThrottleFilter(
                        loginAttemptService,
                        auditService,
                        appUserRepository
                );

        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/login",
                    "/register",
                    "/css/**",
                    "/js/**",
                    "/vendor/**",
                    "/actuator/health"
                ).permitAll()
                .anyRequest().authenticated()
            )

            // Keep CSRF protection enabled for browser requests.
            .csrf(Customizer.withDefaults())

            // Apply login throttling before username/password authentication.
            .addFilterBefore(
                    loginThrottleFilter,
                    UsernamePasswordAuthenticationFilter.class
            )

            .formLogin(form -> form
                .loginPage("/login")

                .successHandler((request, response, authentication) -> {

                    String email = authentication.getName()
                            .trim()
                            .toLowerCase(Locale.ROOT);

                    loginAttemptService.reset(email);

                    appUserRepository.findByEmail(email)
                            .ifPresent(user -> auditService.record(
                                    user.getId(),
                                    "LOGIN",
                                    "SUCCESS",
                                    "User logged in successfully"
                            ));

                    response.sendRedirect(
                            request.getContextPath() + "/"
                    );
                })

                .failureHandler((request, response, exception) -> {

                    String email = request.getParameter("username");

                    loginAttemptService.recordFailure(email);

                    if (email != null && !email.isBlank()) {

                        String normalizedEmail = email.trim()
                                .toLowerCase(Locale.ROOT);

                        appUserRepository.findByEmail(normalizedEmail)
                                .map(AppUser::getId)
                                .ifPresentOrElse(
                                        userId -> auditService.record(
                                                userId,
                                                "LOGIN",
                                                "FAILURE",
                                                "A login attempt failed"
                                        ),
                                        () -> auditService.record(
                                                null,
                                                "LOGIN",
                                                "FAILURE",
                                                "A login attempt failed for an unknown account"
                                        )
                                );

                    } else {
                        auditService.record(
                                null,
                                "LOGIN",
                                "FAILURE",
                                "A login attempt failed without an account identifier"
                        );
                    }

                    response.sendRedirect(
                            request.getContextPath() + "/login?error"
                    );
                })

                .permitAll()
            )

            .logout(logout -> logout
                .logoutUrl("/logout")
                .logoutSuccessUrl("/login?logout")
                .invalidateHttpSession(true)
                .clearAuthentication(true)
                .deleteCookies("JSESSIONID")
                .permitAll()
            )

            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                .sessionFixation(sessionFixation ->
                        sessionFixation.changeSessionId()
                )
            )

            .headers(headers -> headers
                .contentTypeOptions(Customizer.withDefaults())

                .frameOptions(frame -> frame.deny())

                .referrerPolicy(referrer -> referrer
                    .policy(
                        ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN
                    )
                )

                .contentSecurityPolicy(csp -> csp
                    .policyDirectives(
                        "default-src 'self'; "
                        + "script-src 'self'; "
                        + "style-src 'self'; "
                        + "img-src 'self' data:; "
                        + "font-src 'self'; "
                        + "connect-src 'self'; "
                        + "object-src 'none'; "
                        + "base-uri 'self'; "
                        + "frame-ancestors 'none'; "
                        + "form-action 'self'"
                    )
                )
            );

        return http.build();
    }
}
