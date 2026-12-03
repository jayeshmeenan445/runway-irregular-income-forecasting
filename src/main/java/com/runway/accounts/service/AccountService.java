
package com.runway.accounts.service;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final AppUserRepository appUserRepository;
    private final Clock clock;

    public AccountService(
            AccountRepository accountRepository,
            AppUserRepository appUserRepository,
            Clock clock
    ) {
        this.accountRepository = accountRepository;
        this.appUserRepository = appUserRepository;
        this.clock = clock;
    }

    @Transactional
    public Account createAccount(
            String authenticatedEmail,
            String name,
            String currencyCode,
            long openingBalanceMinor,
            LocalDate openedOn
    ) {
        AppUser user = findAuthenticatedUser(authenticatedEmail);

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(
                    "Account name is required"
            );
        }

        String normalizedName = name.trim();

        if (normalizedName.length() > 100) {
            throw new IllegalArgumentException(
                    "Account name cannot exceed 100 characters"
            );
        }

        boolean duplicate = accountRepository
                .existsByNameIgnoreCaseAndUserId(
                        normalizedName,
                        user.getId()
                );

        if (duplicate) {
            throw new AccountNameAlreadyExistsException(normalizedName);
        }

        LocalDateTime timestamp = LocalDateTime.now(clock);

        Account account = new Account(
                user.getId(),
                normalizedName,
                currencyCode,
                openingBalanceMinor,
                openedOn,
                timestamp
        );

        return accountRepository.save(account);
    }

    @Transactional(readOnly = true)
    public List<Account> findActiveAccounts(String authenticatedEmail) {

        AppUser user = findAuthenticatedUser(authenticatedEmail);

        return accountRepository
                .findAllByUserIdAndActiveTrueOrderByNameAsc(user.getId());
    }

    private AppUser findAuthenticatedUser(String authenticatedEmail) {

        if (authenticatedEmail == null || authenticatedEmail.isBlank()) {
            throw new IllegalArgumentException(
                    "Authenticated user is required"
            );
        }

        String normalizedEmail = authenticatedEmail
                .trim()
                .toLowerCase(Locale.ROOT);

        return appUserRepository.findByEmail(normalizedEmail)
                .orElseThrow(() -> new IllegalStateException(
                        "Authenticated user could not be found"
                ));
    }
}
