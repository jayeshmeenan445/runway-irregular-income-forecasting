
package com.runway.identity.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@Service
public class RegistrationService {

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

        AppUser savedUser = userRepository.save(user);

        return savedUser.getId();
    }
}
