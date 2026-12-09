
package com.runway.identity.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import org.mockito.Mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@ExtendWith(MockitoExtension.class)
class RegistrationServiceTest {

    @Mock
    private AppUserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private RegistrationService registrationService;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(
                Instant.parse("2026-12-01T15:30:00Z"),
                ZoneOffset.UTC
        );

        registrationService = new RegistrationService(
                userRepository,
                passwordEncoder,
                clock
        );
    }

    @Test
    void registerShouldNormalizeEmailAndSaveUser() {
        when(userRepository.existsByEmail("jayesh@example.com"))
                .thenReturn(false);

        when(passwordEncoder.encode("StrongPassword123"))
                .thenReturn("encoded-password");

        when(userRepository.saveAndFlush(any(AppUser.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        String userId = registrationService.register(
                "  Jayesh@Example.com  ",
                "StrongPassword123",
                " Jayesh Meenan "
        );

        ArgumentCaptor<AppUser> captor =
                ArgumentCaptor.forClass(AppUser.class);

        verify(userRepository).saveAndFlush(captor.capture());

        AppUser savedUser = captor.getValue();

        assertThat(userId).isEqualTo(savedUser.getId());
        assertThat(savedUser.getEmail())
                .isEqualTo("jayesh@example.com");
        assertThat(savedUser.getDisplayName())
                .isEqualTo("Jayesh Meenan");
        assertThat(savedUser.getPasswordHash())
                .isEqualTo("encoded-password");
        assertThat(savedUser.isEnabled()).isTrue();
    }

    @Test
    void registerShouldRejectNullEmail() {
        assertThatThrownBy(() ->
                registrationService.register(
                        null,
                        "StrongPassword123",
                        "Jayesh"
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Email is required");

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void registerShouldRejectBlankEmail() {
        assertThatThrownBy(() ->
                registrationService.register(
                        "   ",
                        "StrongPassword123",
                        "Jayesh"
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Email is required");

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void registerShouldRejectEmailLongerThan254Characters() {
        String email = "a".repeat(245) + "@example.com";

        assertThatThrownBy(() ->
                registrationService.register(
                        email,
                        "StrongPassword123",
                        "Jayesh"
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Email cannot exceed 254 characters");

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void registerShouldRejectPasswordOutsideAllowedLength() {
        assertThatThrownBy(() ->
                registrationService.register(
                        "jayesh@example.com",
                        "short",
                        "Jayesh"
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "Password must contain between 12 and 128 characters"
                );

        assertThatThrownBy(() ->
                registrationService.register(
                        "jayesh@example.com",
                        "P".repeat(129),
                        "Jayesh"
                )
        )
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void registerShouldRejectMissingDisplayName() {
        assertThatThrownBy(() ->
                registrationService.register(
                        "jayesh@example.com",
                        "StrongPassword123",
                        " "
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Display name is required");

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void registerShouldRejectDisplayNameLongerThan100Characters() {
        assertThatThrownBy(() ->
                registrationService.register(
                        "jayesh@example.com",
                        "StrongPassword123",
                        "J".repeat(101)
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "Display name cannot exceed 100 characters"
                );

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void registerShouldRejectExistingEmail() {
        when(userRepository.existsByEmail("jayesh@example.com"))
                .thenReturn(true);

        assertThatThrownBy(() ->
                registrationService.register(
                        "Jayesh@Example.com",
                        "StrongPassword123",
                        "Jayesh"
                )
        )
                .isInstanceOf(EmailAlreadyRegisteredException.class);

        verify(userRepository, never()).saveAndFlush(any());
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void registerShouldHandleConcurrentDuplicateEmail() {
        when(userRepository.existsByEmail("jayesh@example.com"))
                .thenReturn(false);

        when(passwordEncoder.encode("StrongPassword123"))
                .thenReturn("encoded-password");

        when(userRepository.saveAndFlush(any(AppUser.class)))
                .thenThrow(new DataIntegrityViolationException(
                        "Duplicate email"
                ));

        assertThatThrownBy(() ->
                registrationService.register(
                        "jayesh@example.com",
                        "StrongPassword123",
                        "Jayesh"
                )
        )
                .isInstanceOf(EmailAlreadyRegisteredException.class);
    }
}
