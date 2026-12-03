package com.runway.identity.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class LoginAttemptServiceTest {

    private LoginAttemptService service;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(
                Instant.parse("2026-12-01T15:00:00Z"),
                ZoneOffset.UTC
        );

        service = new LoginAttemptService(fixedClock);
    }

    @Test
    void shouldNotBlockBeforeFiveFailedAttempts() {

        for (int i = 0; i < 4; i++) {
            service.recordFailure("user@example.com");
        }

        assertFalse(service.isBlocked("user@example.com"));
    }

    @Test
    void shouldBlockAfterFiveFailedAttempts() {

        for (int i = 0; i < 5; i++) {
            service.recordFailure("user@example.com");
        }

        assertTrue(service.isBlocked("user@example.com"));
    }

    @Test
    void shouldTreatEmailCaseInsensitively() {

        for (int i = 0; i < 5; i++) {
            service.recordFailure("User@Example.com");
        }

        assertTrue(service.isBlocked("user@example.com"));
    }

    @Test
    void successfulLoginShouldResetFailedAttempts() {

        for (int i = 0; i < 4; i++) {
            service.recordFailure("user@example.com");
        }

        service.reset("user@example.com");

        for (int i = 0; i < 4; i++) {
            service.recordFailure("user@example.com");
        }

        assertFalse(service.isBlocked("user@example.com"));
    }

    @Test
    void shouldTrackDifferentUsersSeparately() {

        for (int i = 0; i < 5; i++) {
            service.recordFailure("usera@example.com");
        }

        assertTrue(service.isBlocked("usera@example.com"));
        assertFalse(service.isBlocked("userb@example.com"));
    }
}