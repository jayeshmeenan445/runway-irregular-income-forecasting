
package com.runway.identity.service;

import java.util.Locale;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private static final String INVALID_CREDENTIALS =
            "Invalid email or password.";

    private final AppUserRepository userRepository;

    public CustomUserDetailsService(AppUserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String email)
            throws UsernameNotFoundException {

        if (email == null || email.isBlank()) {
            throw new UsernameNotFoundException(INVALID_CREDENTIALS);
        }

        String normalizedEmail = email
                .trim()
                .toLowerCase(Locale.ROOT);

        AppUser appUser = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new UsernameNotFoundException(
                        INVALID_CREDENTIALS
                ));

        return User.withUsername(appUser.getEmail())
                .password(appUser.getPasswordHash())
                .disabled(!appUser.isEnabled())
                .authorities("ROLE_USER")
                .build();
    }
}
