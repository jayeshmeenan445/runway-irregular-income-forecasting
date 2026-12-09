
package com.runway.identity.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoginAttemptServiceTest {

    private static final Instant START_TIME =
            Instant.parse("2026-12-01T15:00:00Z");

    private MutableClock clock;
    private LoginAttemptService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(START_TIME);
        service = new LoginAttemptService(clock);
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
    void shouldIgnoreLeadingAndTrailingWhitespace() {

        for (int i = 0; i < 5; i++) {
            service.recordFailure("  user@example.com  ");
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

    @Test
    void shouldExpireLockAfterFifteenMinutes() {

        recordFiveFailures("user@example.com");

        assertTrue(service.isBlocked("user@example.com"));

        clock.advance(Duration.ofMinutes(15));

        assertFalse(service.isBlocked("user@example.com"));
    }

    @Test
    void shouldStartNewAttemptWindowAfterFifteenMinutes() {

        for (int i = 0; i < 4; i++) {
            service.recordFailure("user@example.com");
        }

        clock.advance(Duration.ofMinutes(15));

        // The previous four attempts have expired.
        service.recordFailure("user@example.com");

        assertFalse(service.isBlocked("user@example.com"));
    }

    @Test
    void shouldReturnRemainingLockSeconds() {

        recordFiveFailures("user@example.com");

        assertEquals(
                Duration.ofMinutes(15).toSeconds(),
                service.getRemainingLockSeconds("user@example.com")
        );

        clock.advance(Duration.ofMinutes(5));

        assertEquals(
                Duration.ofMinutes(10).toSeconds(),
                service.getRemainingLockSeconds("user@example.com")
        );
    }

    @Test
    void shouldRoundRemainingLockTimeUpToWholeSeconds() {

        recordFiveFailures("user@example.com");

        clock.advance(Duration.ofSeconds(1).plusMillis(500));

        assertEquals(
                899,
                service.getRemainingLockSeconds("user@example.com")
        );
    }

    @Test
    void shouldReturnZeroWhenUserIsNotBlocked() {

        assertEquals(
                0,
                service.getRemainingLockSeconds("user@example.com")
        );
    }

    @Test
    void shouldReturnZeroForNullOrBlankUsername() {

        assertFalse(service.isBlocked(null));
        assertFalse(service.isBlocked("   "));

        assertEquals(0, service.getRemainingLockSeconds(null));
        assertEquals(0, service.getRemainingLockSeconds("   "));
    }

    @Test
    void shouldIgnoreAdditionalFailuresWhileUserIsLocked() {

        recordFiveFailures("user@example.com");

        long originalRemaining =
                service.getRemainingLockSeconds("user@example.com");

        service.recordFailure("user@example.com");

        assertEquals(
                originalRemaining,
                service.getRemainingLockSeconds("user@example.com")
        );
    }

    @Test
    void shouldAllowNewAttemptsAfterLockExpires() {

        recordFiveFailures("user@example.com");

        clock.advance(Duration.ofMinutes(15));

        service.recordFailure("user@example.com");

        assertFalse(service.isBlocked("user@example.com"));

        for (int i = 0; i < 3; i++) {
            service.recordFailure("user@example.com");
        }

        assertFalse(service.isBlocked("user@example.com"));
    }

    private void recordFiveFailures(String username) {

        for (int i = 0; i < 5; i++) {
            service.recordFailure(username);
        }
    }

    /**
     * A controllable Clock for testing time-dependent behavior.
     */
    private static class MutableClock extends Clock {

        private Instant currentInstant;

        private MutableClock(Instant initialInstant) {
            this.currentInstant = initialInstant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return currentInstant;
        }

        private void advance(Duration duration) {
            currentInstant = currentInstant.plus(duration);
        }
    }
}
