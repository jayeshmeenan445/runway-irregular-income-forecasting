
package com.runway.scenarios.repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class ScenarioRepository {

    private static final String INSERT_SQL = """
            INSERT INTO scenario (
                id,
                account_id,
                user_id,
                name,
                income_stream_id,
                delay_days,
                remove_income,
                one_off_amount_minor,
                one_off_date,
                recurring_bill_id,
                changed_bill_amount_minor,
                seed,
                created_at,
                updated_at
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_COLUMNS = """
            id,
            account_id,
            user_id,
            name,
            income_stream_id,
            delay_days,
            remove_income,
            one_off_amount_minor,
            one_off_date,
            recurring_bill_id,
            changed_bill_amount_minor,
            seed,
            created_at,
            updated_at
            """;

    private static final RowMapper<ScenarioRecord> ROW_MAPPER =
            (rs, rowNum) -> new ScenarioRecord(
                    rs.getString("id"),
                    rs.getString("account_id"),
                    rs.getString("user_id"),
                    rs.getString("name"),
                    rs.getString("income_stream_id"),
                    rs.getInt("delay_days"),
                    rs.getBoolean("remove_income"),
                    rs.getObject("one_off_amount_minor", Long.class),
                    rs.getObject("one_off_date", LocalDate.class),
                    rs.getString("recurring_bill_id"),
                    rs.getObject("changed_bill_amount_minor", Long.class),
                    rs.getLong("seed"),
                    rs.getTimestamp("created_at").toLocalDateTime(),
                    rs.getTimestamp("updated_at").toLocalDateTime()
            );

    private final JdbcTemplate jdbc;

    public ScenarioRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ScenarioRecord save(ScenarioRecord scenario) {

        if (scenario == null) {
            throw new IllegalArgumentException(
                    "Scenario is required.");
        }

        int inserted = jdbc.update(
                INSERT_SQL,
                scenario.id(),
                scenario.accountId(),
                scenario.userId(),
                scenario.name(),
                scenario.incomeStreamId(),
                scenario.delayDays(),
                scenario.removeIncome(),
                scenario.oneOffAmountMinor(),
                scenario.oneOffDate(),
                scenario.recurringBillId(),
                scenario.changedBillAmountMinor(),
                scenario.seed(),
                Timestamp.valueOf(scenario.createdAt()),
                Timestamp.valueOf(scenario.updatedAt())
        );

        if (inserted != 1) {
            throw new IllegalStateException(
                    "The scenario could not be saved.");
        }

        return scenario;
    }

    public Optional<ScenarioRecord> findByIdAndUserId(
            String scenarioId,
            String userId) {

        if (isBlank(scenarioId) || isBlank(userId)) {
            return Optional.empty();
        }

        List<ScenarioRecord> results = jdbc.query(
                """
                SELECT %s
                FROM scenario
                WHERE id = ?
                  AND user_id = ?
                """.formatted(SELECT_COLUMNS),
                ROW_MAPPER,
                scenarioId,
                userId
        );

        return results.stream().findFirst();
    }

    public List<ScenarioRecord> findAllByAccountIdAndUserId(
            String accountId,
            String userId) {

        if (isBlank(accountId) || isBlank(userId)) {
            return List.of();
        }

        return jdbc.query(
                """
                SELECT %s
                FROM scenario
                WHERE account_id = ?
                  AND user_id = ?
                ORDER BY created_at DESC, id DESC
                """.formatted(SELECT_COLUMNS),
                ROW_MAPPER,
                accountId,
                userId
        );
    }

    public boolean deleteByIdAndUserId(
            String scenarioId,
            String userId) {

        if (isBlank(scenarioId) || isBlank(userId)) {
            return false;
        }

        return jdbc.update(
                """
                DELETE FROM scenario
                WHERE id = ?
                  AND user_id = ?
                """,
                scenarioId,
                userId
        ) == 1;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public record ScenarioRecord(
            String id,
            String accountId,
            String userId,
            String name,
            String incomeStreamId,
            int delayDays,
            boolean removeIncome,
            Long oneOffAmountMinor,
            LocalDate oneOffDate,
            String recurringBillId,
            Long changedBillAmountMinor,
            long seed,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {

        public ScenarioRecord {

            requireText(id, "Scenario ID");
            requireText(accountId, "Account ID");
            requireText(userId, "User ID");

            if (name == null || name.isBlank()
                    || name.trim().length() > 120) {
                throw new IllegalArgumentException(
                        "Scenario name must contain 1 to 120 characters.");
            }

            name = name.trim();

            if (delayDays < 0 || delayDays > 365) {
                throw new IllegalArgumentException(
                        "Income delay must be between 0 and 365 days.");
            }

            if (incomeStreamId == null) {
                if (delayDays != 0 || removeIncome) {
                    throw new IllegalArgumentException(
                            "An income action requires an income stream.");
                }
            } else {
                requireText(incomeStreamId, "Income stream ID");

                if (delayDays == 0 && !removeIncome) {
                    throw new IllegalArgumentException(
                            "Select an income delay or income removal.");
                }

                if (delayDays > 0 && removeIncome) {
                    throw new IllegalArgumentException(
                            "An income stream cannot be delayed and removed together.");
                }
            }

            boolean hasOneOffAmount = oneOffAmountMinor != null;
            boolean hasOneOffDate = oneOffDate != null;

            if (hasOneOffAmount != hasOneOffDate) {
                throw new IllegalArgumentException(
                        "A one-off amount and date must be supplied together.");
            }

            if (oneOffAmountMinor != null
                    && (oneOffAmountMinor == 0
                    || oneOffAmountMinor == Long.MIN_VALUE)) {
                throw new IllegalArgumentException(
                        "The one-off amount is outside the supported range.");
            }

            if (recurringBillId == null) {
                if (changedBillAmountMinor != null) {
                    throw new IllegalArgumentException(
                            "A changed bill amount requires a recurring bill.");
                }
            } else {
                requireText(recurringBillId, "Recurring bill ID");

                if (changedBillAmountMinor == null
                        || changedBillAmountMinor <= 0) {
                    throw new IllegalArgumentException(
                            "The changed bill amount must be positive.");
                }
            }

            if (incomeStreamId == null
                    && oneOffAmountMinor == null
                    && recurringBillId == null) {
                throw new IllegalArgumentException(
                        "At least one scenario change is required.");
            }

            if (createdAt == null || updatedAt == null) {
                throw new IllegalArgumentException(
                        "Scenario timestamps are required.");
            }
        }

        private static void requireText(
                String value,
                String fieldName) {

            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(
                        fieldName + " is required.");
            }
        }
    }
}
