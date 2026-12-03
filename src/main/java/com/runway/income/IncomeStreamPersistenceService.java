package com.runway.income;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@Service
public class IncomeStreamPersistenceService {

    private final JdbcTemplate jdbc;
    private final AccountRepository accountRepository;
    private final AppUserRepository userRepository;
    private final IncomeStreamAnalyzer analyzer;
    private final Clock clock;

    public IncomeStreamPersistenceService(
            JdbcTemplate jdbc,
            AccountRepository accountRepository,
            AppUserRepository userRepository,
            IncomeStreamAnalyzer analyzer,
            Clock clock) {

        this.jdbc = jdbc;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.analyzer = analyzer;
        this.clock = clock;
    }

    @Transactional
    public List<IncomeStreamAnalyzer.IncomeStreamResult> recompute(
            String email,
            String accountId) {

        String userId = resolveUserId(email);
        Account account = resolveAccount(accountId, userId);

        List<IncomeStreamAnalyzer.Credit> credits = jdbc.query(
                """
                SELECT transaction_date,
                       description,
                       amount_minor
                FROM ledger_transaction
                WHERE account_id = ?
                  AND user_id = ?
                  AND amount_minor > 0
                ORDER BY transaction_date ASC, id ASC
                """,
                (rs, rowNum) -> new IncomeStreamAnalyzer.Credit(
                        rs.getObject("transaction_date", LocalDate.class),
                        rs.getString("description"),
                        rs.getLong("amount_minor")
                ),
                account.getId(),
                userId
        );

        List<IncomeStreamAnalyzer.IncomeStreamProposal> proposals =
                analyzer.analyzeProposals(credits);

        LocalDateTime computedAt = LocalDateTime.now(clock);

        /*
         * Remove only old pending proposals.
         * Accepted and rejected decisions must survive recomputation.
         */
        jdbc.update(
                """
                DELETE FROM income_stream_proposal
                WHERE account_id = ?
                  AND user_id = ?
                  AND status = 'PENDING'
                """,
                account.getId(),
                userId
        );

        for (IncomeStreamAnalyzer.IncomeStreamProposal proposal : proposals) {
            saveProposal(
                    account.getId(),
                    userId,
                    proposal,
                    computedAt
            );
        }

        return proposals.stream()
                .map(IncomeStreamAnalyzer.IncomeStreamProposal::toIncomeStreamResult)
                .toList();
    }

    private void saveProposal(
            String accountId,
            String userId,
            IncomeStreamAnalyzer.IncomeStreamProposal proposal,
            LocalDateTime computedAt) {

        Integer existing = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM income_stream_proposal
                WHERE account_id = ?
                  AND user_id = ?
                  AND normalized_payer = ?
                """,
                Integer.class,
                accountId,
                userId,
                proposal.normalizedPayer()
        );

        if (existing != null && existing > 0) {

            /*
             * Refresh the analysis but preserve the user's decision.
             * In particular, never turn ACCEPTED or REJECTED back
             * into PENDING.
             */
            jdbc.update(
                    """
                    UPDATE income_stream_proposal
                    SET confidence_score = ?,
                        match_reason = ?,
                        cadence_days = ?,
                        mean_amount_minor = ?,
                        coefficient_variation = ?,
                        mean_lateness_days = ?,
                        reliability_score = ?,
                        occurrences = ?,
                        expected_next_date = ?,
                        computed_at = ?
                    WHERE account_id = ?
                      AND user_id = ?
                      AND normalized_payer = ?
                    """,
                    proposal.confidenceScore(),
                    proposal.matchReason(),
                    proposal.cadenceDays(),
                    proposal.meanAmountMinor(),
                    decimal(proposal.coefficientVariation(), 6),
                    decimal(proposal.meanLatenessDays(), 3),
                    proposal.reliabilityScore(),
                    proposal.occurrences(),
                    proposal.expectedNextDate(),
                    computedAt,
                    accountId,
                    userId,
                    proposal.normalizedPayer()
            );

            return;
        }

        jdbc.update(
                """
                INSERT INTO income_stream_proposal
                (
                    id,
                    account_id,
                    user_id,
                    normalized_payer,
                    confidence_score,
                    match_reason,
                    cadence_days,
                    mean_amount_minor,
                    coefficient_variation,
                    mean_lateness_days,
                    reliability_score,
                    occurrences,
                    expected_next_date,
                    status,
                    computed_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)
                """,
                UUID.randomUUID().toString(),
                accountId,
                userId,
                proposal.normalizedPayer(),
                proposal.confidenceScore(),
                proposal.matchReason(),
                proposal.cadenceDays(),
                proposal.meanAmountMinor(),
                decimal(proposal.coefficientVariation(), 6),
                decimal(proposal.meanLatenessDays(), 3),
                proposal.reliabilityScore(),
                proposal.occurrences(),
                proposal.expectedNextDate(),
                computedAt
        );
    }

@Transactional
public void acceptProposal(
        String email,
        String accountId,
        String proposalId) {

    String userId = resolveUserId(email);
    Account account = resolveAccount(accountId, userId);

    if (proposalId == null || proposalId.isBlank()) {
        throw new IllegalArgumentException("Invalid income proposal.");
    }

    IncomeProposalRow proposal = jdbc.query(
            """
            SELECT id,
                   normalized_payer,
                   cadence_days,
                   mean_amount_minor,
                   coefficient_variation,
                   mean_lateness_days,
                   reliability_score,
                   occurrences,
                   expected_next_date
            FROM income_stream_proposal
            WHERE id = ?
              AND account_id = ?
              AND user_id = ?
              AND status = 'PENDING'
            """,
            (rs, rowNum) -> new IncomeProposalRow(
                    rs.getString("id"),
                    rs.getString("normalized_payer"),
                    0,
                    "",
                    rs.getInt("cadence_days"),
                    rs.getLong("mean_amount_minor"),
                    rs.getBigDecimal("coefficient_variation"),
                    rs.getBigDecimal("mean_lateness_days"),
                    rs.getInt("reliability_score"),
                    rs.getInt("occurrences"),
                    rs.getObject("expected_next_date", LocalDate.class),
                    "PENDING",
                    null
            ),
            proposalId,
            account.getId(),
            userId
    ).stream().findFirst().orElseThrow(() ->
            new IllegalArgumentException(
                    "Pending income proposal was not found."
            )
    );

    LocalDateTime computedAt = LocalDateTime.now(clock);

    int updated = jdbc.update(
            """
            UPDATE income_stream
            SET cadence_days = ?,
                mean_amount_minor = ?,
                coefficient_variation = ?,
                mean_lateness_days = ?,
                reliability_score = ?,
                occurrences = ?,
                expected_next_date = ?,
                computed_at = ?
            WHERE account_id = ?
              AND user_id = ?
              AND normalized_payer = ?
            """,
            proposal.cadenceDays(),
            proposal.meanAmountMinor(),
            proposal.coefficientVariation(),
            proposal.meanLatenessDays(),
            proposal.reliabilityScore(),
            proposal.occurrences(),
            proposal.expectedNextDate(),
            computedAt,
            account.getId(),
            userId,
            proposal.normalizedPayer()
    );

    if (updated == 0) {
        jdbc.update(
                """
                INSERT INTO income_stream
                (
                    id,
                    account_id,
                    user_id,
                    normalized_payer,
                    cadence_days,
                    mean_amount_minor,
                    coefficient_variation,
                    mean_lateness_days,
                    reliability_score,
                    occurrences,
                    expected_next_date,
                    computed_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                UUID.randomUUID().toString(),
                account.getId(),
                userId,
                proposal.normalizedPayer(),
                proposal.cadenceDays(),
                proposal.meanAmountMinor(),
                proposal.coefficientVariation(),
                proposal.meanLatenessDays(),
                proposal.reliabilityScore(),
                proposal.occurrences(),
                proposal.expectedNextDate(),
                computedAt
        );
    }

    int statusUpdated = jdbc.update(
            """
            UPDATE income_stream_proposal
            SET status = 'ACCEPTED'
            WHERE id = ?
              AND account_id = ?
              AND user_id = ?
              AND status = 'PENDING'
            """,
            proposalId,
            account.getId(),
            userId
    );

    if (statusUpdated != 1) {
        throw new IllegalStateException(
                "The proposal could not be accepted."
        );
    }
}

@Transactional
public void rejectProposal(
        String email,
        String accountId,
        String proposalId) {

    String userId = resolveUserId(email);
    Account account = resolveAccount(accountId, userId);

    if (proposalId == null || proposalId.isBlank()) {
        throw new IllegalArgumentException("Invalid income proposal.");
    }

    int updated = jdbc.update(
            """
            UPDATE income_stream_proposal
            SET status = 'REJECTED'
            WHERE id = ?
              AND account_id = ?
              AND user_id = ?
              AND status = 'PENDING'
            """,
            proposalId,
            account.getId(),
            userId
    );

    if (updated != 1) {
        throw new IllegalArgumentException(
                "Pending income proposal was not found."
        );
    }
}

    @Transactional(readOnly = true)
    public List<IncomeProposalRow> getIncomeProposals(
            String email,
            String accountId) {

        String userId = resolveUserId(email);
        Account account = resolveAccount(accountId, userId);

        return jdbc.query(
                """
                SELECT id,
                       normalized_payer,
                       confidence_score,
                       match_reason,
                       cadence_days,
                       mean_amount_minor,
                       coefficient_variation,
                       mean_lateness_days,
                       reliability_score,
                       occurrences,
                       expected_next_date,
                       status,
                       computed_at
                FROM income_stream_proposal
                WHERE account_id = ?
                  AND user_id = ?
                ORDER BY
                    CASE status
                        WHEN 'PENDING' THEN 0
                        WHEN 'ACCEPTED' THEN 1
                        ELSE 2
                    END,
                    normalized_payer ASC
                """,
                (rs, rowNum) -> new IncomeProposalRow(
                        rs.getString("id"),
                        rs.getString("normalized_payer"),
                        rs.getInt("confidence_score"),
                        rs.getString("match_reason"),
                        rs.getInt("cadence_days"),
                        rs.getLong("mean_amount_minor"),
                        rs.getBigDecimal("coefficient_variation"),
                        rs.getBigDecimal("mean_lateness_days"),
                        rs.getInt("reliability_score"),
                        rs.getInt("occurrences"),
                        rs.getObject("expected_next_date", LocalDate.class),
                        rs.getString("status"),
                        rs.getTimestamp("computed_at").toLocalDateTime()
                ),
                account.getId(),
                userId
        );
    }

    @Transactional(readOnly = true)
    public List<IncomeStreamRow> getIncomeStreams(
            String email,
            String accountId) {

        String userId = resolveUserId(email);
        Account account = resolveAccount(accountId, userId);

        return jdbc.query(
                """
                SELECT normalized_payer,
                       cadence_days,
                       mean_amount_minor,
                       coefficient_variation,
                       mean_lateness_days,
                       reliability_score,
                       occurrences,
                       expected_next_date,
                       computed_at
                FROM income_stream
                WHERE account_id = ?
                  AND user_id = ?
                ORDER BY normalized_payer ASC
                """,
                (rs, rowNum) -> new IncomeStreamRow(
                        rs.getString("normalized_payer"),
                        rs.getInt("cadence_days"),
                        rs.getLong("mean_amount_minor"),
                        rs.getBigDecimal("coefficient_variation"),
                        rs.getBigDecimal("mean_lateness_days"),
                        rs.getInt("reliability_score"),
                        rs.getInt("occurrences"),
                        rs.getObject("expected_next_date", LocalDate.class),
                        rs.getTimestamp("computed_at").toLocalDateTime()
                ),
                account.getId(),
                userId
        );
    }

    private String resolveUserId(String email) {

        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "Authenticated user is required."
            );
        }

        AppUser user = userRepository.findByEmail(
                        email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Authenticated user was not found."
                        )
                );

        return user.getId();
    }

    private Account resolveAccount(String accountId, String userId) {

        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException("Select an account.");
        }

        return accountRepository
                .findByIdAndUserId(accountId, userId)
                .filter(Account::isActive)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Select one of your active accounts."
                        )
                );
    }

    private BigDecimal decimal(double value, int scale) {

        return BigDecimal.valueOf(value)
                .setScale(scale, RoundingMode.HALF_UP);
    }

    public record IncomeStreamRow(
            String normalizedPayer,
            int cadenceDays,
            long meanAmountMinor,
            BigDecimal coefficientVariation,
            BigDecimal meanLatenessDays,
            int reliabilityScore,
            int occurrences,
            LocalDate expectedNextDate,
            LocalDateTime computedAt) {
    }

    public record IncomeProposalRow(
            String id,
            String normalizedPayer,
            int confidenceScore,
            String matchReason,
            int cadenceDays,
            long meanAmountMinor,
            BigDecimal coefficientVariation,
            BigDecimal meanLatenessDays,
            int reliabilityScore,
            int occurrences,
            LocalDate expectedNextDate,
            String status,
            LocalDateTime computedAt) {
    }
}