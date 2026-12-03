
package com.runway.leaks;

import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import com.runway.leaks.LeakFinderAnalyzer.LeakAnalysis;
import com.runway.leaks.LeakFinderAnalyzer.Transaction;

@Service
public class LeakFinderService {

    private final JdbcTemplate jdbcTemplate;
    private final AccountRepository accountRepository;
    private final AppUserRepository userRepository;
    private final LeakFinderAnalyzer analyzer;

    public LeakFinderService(
            JdbcTemplate jdbcTemplate,
            AccountRepository accountRepository,
            AppUserRepository userRepository,
            LeakFinderAnalyzer analyzer) {

        this.jdbcTemplate = jdbcTemplate;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.analyzer = analyzer;
    }

    @Transactional(readOnly = true)
    public LeakAnalysis analyze(String email, String accountId) {

        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "Authenticated user email is required."
            );
        }

        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException(
                    "Select an account."
            );
        }

        AppUser user = userRepository.findByEmail(
                email.trim().toLowerCase(Locale.ROOT)
        ).orElseThrow(() -> new IllegalStateException(
                "Authenticated user was not found."
        ));

        Account account = accountRepository
                .findByIdAndUserId(accountId, user.getId())
                .filter(Account::isActive)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Select one of your active accounts."
                ));

        List<Transaction> transactions = jdbcTemplate.query(
                """
                SELECT
                    transaction_date,
                    description,
                    category,
                    amount_minor
                FROM ledger_transaction
                WHERE account_id = ?
                  AND user_id = ?
                  AND amount_minor < 0
                  AND transaction_date IS NOT NULL
                  AND description IS NOT NULL
                  AND TRIM(description) <> ''
                ORDER BY transaction_date ASC
                """,
                (rs, rowNum) -> new Transaction(
                        rs.getDate("transaction_date").toLocalDate(),
                        rs.getString("description"),
                        rs.getString("category"),
                        rs.getLong("amount_minor")
                ),
                account.getId(),
                user.getId()
        );

        return analyzer.analyze(transactions);
    }
}
