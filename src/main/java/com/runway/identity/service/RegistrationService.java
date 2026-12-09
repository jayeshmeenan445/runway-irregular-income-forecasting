
package com.runway.identity.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@Service
public class RegistrationService {

    private static final int MAX_EMAIL_LENGTH = 254;
    private static final int MIN_PASSWORD_LENGTH = 12;
    private static final int MAX_PASSWORD_LENGTH = 128;
    private static final int MAX_DISPLAY_NAME_LENGTH = 100;

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public RegistrationService(
            AppUserRepository userRepository,
            PasswordEncoder passwordEncoder,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional
    public String register(
            String email,
            String rawPassword,
            String displayName
    ) {
        validateInputs(email, rawPassword, displayName);

        String normalizedEmail = email
                .trim()
                .toLowerCase(Locale.ROOT);

        String normalizedName = displayName.trim();

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyRegisteredException();
        }

        String encodedPassword =
                passwordEncoder.encode(rawPassword);

        LocalDateTime now = LocalDateTime.now(clock);

        AppUser user = new AppUser(
                normalizedEmail,
                encodedPassword,
                normalizedName,
                now
        );

        try {
            AppUser savedUser = userRepository.saveAndFlush(user);
            return savedUser.getId();

        } catch (DataIntegrityViolationException exception) {
            // The database unique constraint handles concurrent attempts.
            throw new EmailAlreadyRegisteredException();
        }
    }

    private void validateInputs(
            String email,
            String rawPassword,
            String displayName
    ) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }

        if (email.trim().length() > MAX_EMAIL_LENGTH) {
            throw new IllegalArgumentException(
                    "Email cannot exceed 254 characters"
            );
        }

        if (rawPassword == null
                || rawPassword.length() < MIN_PASSWORD_LENGTH
                || rawPassword.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                    "Password must contain between 12 and 128 characters"
            );
        }

        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException(
                    "Display name is required"
            );
        }

        if (displayName.trim().length() > MAX_DISPLAY_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "Display name cannot exceed 100 characters"
            );
        }
    }
}
