
package com.runway.bills;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.bills.RecurringBillAnalyzer.Debit;
import com.runway.bills.RecurringBillAnalyzer.RecurringBillResult;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@Service
public class RecurringBillPersistenceService {

    private final JdbcTemplate jdbcTemplate;
    private final AccountRepository accountRepository;
    private final AppUserRepository userRepository;
    private final RecurringBillAnalyzer analyzer;
    private final Clock clock;

    public RecurringBillPersistenceService(
            JdbcTemplate jdbcTemplate,
            AccountRepository accountRepository,
            AppUserRepository userRepository,
            RecurringBillAnalyzer analyzer,
            Clock clock) {

        this.jdbcTemplate = jdbcTemplate;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.analyzer = analyzer;
        this.clock = clock;
    }

    @Transactional
    public List<RecurringBillResult> recompute(
            String email,
            String accountId) {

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

        List<Debit> debits = jdbcTemplate.query(
                """
                SELECT
                    transaction_date,
                    description,
                    amount_minor,
                    category
                FROM ledger_transaction
                WHERE account_id = ?
                  AND user_id = ?
                  AND amount_minor < 0
                  AND transaction_date IS NOT NULL
                  AND description IS NOT NULL
                  AND TRIM(description) <> ''
                ORDER BY transaction_date ASC
                """,
                (rs, rowNum) -> new Debit(
                        rs.getDate("transaction_date").toLocalDate(),
                        rs.getString("description"),
                        rs.getLong("amount_minor"),
                        rs.getString("category")
                ),
                account.getId(),
                user.getId()
        );

        List<RecurringBillResult> results =
                analyzer.analyze(debits);

        Timestamp computedTimestamp = Timestamp.valueOf(
                LocalDateTime.now(clock)
        );

        // Deactivate previous detections for this account.
        // Matching detections are reactivated below.
        jdbcTemplate.update(
                """
                UPDATE recurring_bill
                SET active = FALSE,
                    computed_at = ?
                WHERE account_id = ?
                  AND user_id = ?
                """,
                computedTimestamp,
                account.getId(),
                user.getId()
        );

        for (RecurringBillResult result : results) {

            Date nextDueDate = result.nextDueDate() == null
                    ? null
                    : Date.valueOf(result.nextDueDate());

            int updated = jdbcTemplate.update(
                    """
                    UPDATE recurring_bill
                    SET category = ?,
                        mean_amount_minor = ?,
                        amount_tolerance_percent = ?,
                        occurrences = ?,
                        next_due_date = ?,
                        active = TRUE,
                        computed_at = ?
                    WHERE account_id = ?
                      AND user_id = ?
                      AND normalized_merchant = ?
                      AND interval_type = ?
                    """,
                    result.category(),
                    result.meanAmountMinor(),
                    result.amountTolerancePercent(),
                    result.occurrences(),
                    nextDueDate,
                    computedTimestamp,
                    account.getId(),
                    user.getId(),
                    result.normalizedMerchant(),
                    result.intervalType()
            );

            if (updated == 0) {
                jdbcTemplate.update(
                        """
                        INSERT INTO recurring_bill (
                            id,
                            account_id,
                            user_id,
                            normalized_merchant,
                            category,
                            interval_type,
                            mean_amount_minor,
                            amount_tolerance_percent,
                            occurrences,
                            next_due_date,
                            active,
                            computed_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        UUID.randomUUID().toString(),
                        account.getId(),
                        user.getId(),
                        result.normalizedMerchant(),
                        result.category(),
                        result.intervalType(),
                        result.meanAmountMinor(),
                        result.amountTolerancePercent(),
                        result.occurrences(),
                        nextDueDate,
                        true,
                        computedTimestamp
                );
            }
        }

        return results;
    }
}
