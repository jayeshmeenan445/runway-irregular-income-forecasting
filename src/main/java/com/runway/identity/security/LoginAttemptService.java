package com.runway.identity.security;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class LoginAttemptService {

    private static final int MAX_ATTEMPTS = 5;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final ConcurrentMap<String, AttemptState> attempts =
            new ConcurrentHashMap<>();

    private final Clock clock;

    public LoginAttemptService(Clock clock) {
        this.clock = clock;
    }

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

        attempts.remove(key, state);
        return false;
    }

    public void recordFailure(String username) {

        String key = normalize(username);

        if (key == null) {
            return;
        }

        Instant now = clock.instant();

        attempts.compute(key, (ignored, current) -> {

            if (current == null
                    || Duration.between(
                            current.windowStartedAt(),
                            now
                    ).compareTo(WINDOW) >= 0
                    || (current.lockedUntil() != null
                        && !now.isBefore(current.lockedUntil()))) {

                return new AttemptState(1, now, null);
            }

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

    public void reset(String username) {

        String key = normalize(username);

        if (key != null) {
            attempts.remove(key);
        }
    }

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
    ) {}
}