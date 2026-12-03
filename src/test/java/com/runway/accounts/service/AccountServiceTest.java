
package com.runway.accounts.service;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private AppUserRepository appUserRepository;

    private AccountService accountService;

    private final Clock fixedClock = Clock.fixed(
            Instant.parse("2026-12-01T10:00:00Z"),
            ZoneOffset.UTC
    );

    private AppUser user;

    @BeforeEach
    void setUp() {
        accountService = new AccountService(
                accountRepository,
                appUserRepository,
                fixedClock
        );

        user = new AppUser(
                "test@example.com",
                "hashed-password",
                "Test User",
                LocalDateTime.now(fixedClock)
        );
    }

    @Test
    void shouldCreateAccountForAuthenticatedUser() {

        when(appUserRepository.findByEmail("test@example.com"))
                .thenReturn(Optional.of(user));

        when(accountRepository.existsByNameIgnoreCaseAndUserId(
                "Savings",
                user.getId()
        )).thenReturn(false);

        when(accountRepository.save(any(Account.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Account result = accountService.createAccount(
                "test@example.com",
                "Savings",
                "INR",
                500000L,
                LocalDate.of(2026, 12, 1)
        );

        assertThat(result).isNotNull();
        assertThat(result.getUserId()).isEqualTo(user.getId());
        assertThat(result.getName()).isEqualTo("Savings");
        assertThat(result.getCurrencyCode()).isEqualTo("INR");
        assertThat(result.getOpeningBalanceMinor()).isEqualTo(500000L);
        assertThat(result.isActive()).isTrue();

        assertThat(result.getCreatedAt())
                .isEqualTo(LocalDateTime.now(fixedClock));

        verify(accountRepository).save(any(Account.class));
    }

    @Test
    void shouldRejectDuplicateAccountNameForSameUser() {

        when(appUserRepository.findByEmail("test@example.com"))
                .thenReturn(Optional.of(user));

        when(accountRepository.existsByNameIgnoreCaseAndUserId(
                "Savings",
                user.getId()
        )).thenReturn(true);

        assertThatThrownBy(() -> accountService.createAccount(
                "test@example.com",
                "Savings",
                "INR",
                500000L,
                LocalDate.of(2026, 12, 1)
        )).isInstanceOf(AccountNameAlreadyExistsException.class);

        verify(accountRepository, never()).save(any(Account.class));
    }

    @Test
    void shouldRejectUnknownAuthenticatedUser() {

        when(appUserRepository.findByEmail("unknown@example.com"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> accountService.createAccount(
                "unknown@example.com",
                "Savings",
                "INR",
                500000L,
                LocalDate.of(2026, 12, 1)
        )).isInstanceOf(IllegalStateException.class);

        verify(accountRepository, never()).save(any(Account.class));
    }

    @Test
    void shouldRejectBlankAuthenticatedEmail() {

        assertThatThrownBy(() -> accountService.createAccount(
                " ",
                "Savings",
                "INR",
                500000L,
                LocalDate.of(2026, 12, 1)
        )).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(accountRepository);
        verifyNoInteractions(appUserRepository);
    }
}
