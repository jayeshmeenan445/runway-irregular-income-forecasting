
package com.runway.identity.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.stereotype.Service;

@Service
public class LoginAttemptService {

    private static final int MAX_ATTEMPTS = 5;

    private static final Duration WINDOW =
            Duration.ofMinutes(15);

    private static final Duration LOCK_DURATION =
            Duration.ofMinutes(15);

    private final ConcurrentMap<String, AttemptState> attempts =
            new ConcurrentHashMap<>();

    private final Clock clock;

    public LoginAttemptService(Clock clock) {
        this.clock = clock;
    }

    /**
     * Returns true when the supplied username is currently locked.
     */
    public boolean isBlocked(String username) {

        String key = normalize(username);

        if (key == null) {
            return false;
        }

        AttemptState state = attempts.get(key);

        if (state == null || state.lockedUntil() == null) {
            return false;
        }

        Instant now = clock.instant();

        if (now.isBefore(state.lockedUntil())) {
            return true;
        }

        // Remove only the state we inspected.
        attempts.remove(key, state);

        return false;
    }

    /**
     * Returns the remaining lockout time in whole seconds.
     * Returns zero when the username is not currently locked.
     */
    public long getRemainingLockSeconds(String username) {

        String key = normalize(username);

        if (key == null) {
            return 0;
        }

        AttemptState state = attempts.get(key);

        if (state == null || state.lockedUntil() == null) {
            return 0;
        }

        Instant now = clock.instant();
        Instant lockedUntil = state.lockedUntil();

        if (!now.isBefore(lockedUntil)) {
            attempts.remove(key, state);
            return 0;
        }

        Duration remaining = Duration.between(now, lockedUntil);

        // Round up so the caller never receives zero
        // while the account is still locked.
        long seconds = remaining.getSeconds();

        if (remaining.getNano() > 0) {
            seconds++;
        }

        return seconds;
    }

    /**
     * Records a failed login attempt.
     *
     * The fifth failed attempt within the configured window
     * activates a temporary lock.
     */
    public void recordFailure(String username) {

        String key = normalize(username);

        if (key == null) {
            return;
        }

        Instant now = clock.instant();

        attempts.compute(key, (ignored, current) -> {

            // Start a new attempt window when:
            // 1. No previous state exists.
            // 2. The previous attempt window has expired.
            // 3. The previous lockout has expired.
            if (current == null
                    || Duration.between(
                            current.windowStartedAt(),
                            now
                    ).compareTo(WINDOW) >= 0
                    || (current.lockedUntil() != null
                        && !now.isBefore(current.lockedUntil()))) {

                return new AttemptState(1, now, null);
            }

            // Do not increase attempts while the user is locked.
            if (current.lockedUntil() != null) {
                return current;
            }

            int updatedCount = current.failureCount() + 1;

            Instant lockedUntil = updatedCount >= MAX_ATTEMPTS
                    ? now.plus(LOCK_DURATION)
                    : null;

            return new AttemptState(
                    updatedCount,
                    current.windowStartedAt(),
                    lockedUntil
            );
        });
    }

    /**
     * Clears failed login attempts after successful authentication.
     */
    public void reset(String username) {

        String key = normalize(username);

        if (key != null) {
            attempts.remove(key);
        }
    }

    /**
     * Normalizes usernames to avoid case and whitespace differences.
     */
    private String normalize(String username) {

        if (username == null || username.isBlank()) {
            return null;
        }

        return username.trim().toLowerCase(Locale.ROOT);
    }

    private record AttemptState(
            int failureCount,
            Instant windowStartedAt,
            Instant lockedUntil
    ) {
    }
}
