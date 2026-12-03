package com.runway.bills;

import java.time.Clock;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import com.runway.accounts.repository.AccountRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@ExtendWith(MockitoExtension.class)
class RecurringBillPersistenceServiceTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private AppUserRepository userRepository;

    @Mock
    private RecurringBillAnalyzer analyzer;

    @Mock
    private Clock clock;

    @Mock
    private AppUser user;

    private RecurringBillPersistenceService service;

    @BeforeEach
    void setUp() {
        service = new RecurringBillPersistenceService(
                jdbcTemplate,
                accountRepository,
                userRepository,
                analyzer,
                clock
        );
    }

    @Test
    void shouldRejectUnknownUser() {

        when(userRepository.findByEmail("unknown@example.com"))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalStateException.class,
                () -> service.recompute(
                        "unknown@example.com",
                        "account-1"
                )
        );

        verifyNoInteractions(accountRepository);
        verifyNoInteractions(jdbcTemplate);
        verifyNoInteractions(analyzer);
    }

    @Test
    void shouldRejectAccountNotOwnedByUser() {

        when(userRepository.findByEmail("user@example.com"))
                .thenReturn(Optional.of(user));

        when(user.getId()).thenReturn("user-1");

        when(accountRepository.findByIdAndUserId(
                "account-1",
                "user-1"
        )).thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.recompute(
                        "user@example.com",
                        "account-1"
                )
        );

        verifyNoInteractions(jdbcTemplate);
        verifyNoInteractions(analyzer);
    }

    @Test
    void shouldNormalizeEmailBeforeLookingUpUser() {

        when(userRepository.findByEmail("user@example.com"))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalStateException.class,
                () -> service.recompute(
                        "  USER@EXAMPLE.COM  ",
                        "account-1"
                )
        );

        verify(userRepository).findByEmail("user@example.com");
        verifyNoInteractions(jdbcTemplate);
    }
}