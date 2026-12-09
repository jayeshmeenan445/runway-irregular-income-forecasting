
package com.runway.forecast.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.forecast.client.AnalyticsClient;
import com.runway.forecast.client.AnalyticsUnavailableException;
import com.runway.forecast.client.ForecastContract.ExpenseObservation;
import com.runway.forecast.client.ForecastContract.ForecastPoint;
import com.runway.forecast.client.ForecastContract.ForecastRequest;
import com.runway.forecast.client.ForecastContract.ForecastResponse;
import com.runway.forecast.client.ForecastContract.IncomeStreamInput;
import com.runway.forecast.client.ForecastContract.RecurringBillInput;
import com.runway.forecast.client.ForecastContract.VariableSpendingHistory;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import com.runway.income.IncomeStreamAnalyzer;
import com.runway.income.IncomeStreamAnalyzer.Credit;

@Service
public class ForecastApplicationService {

    private static final int HISTORY_DAYS = 180;
    private static final int MAX_EXPENSE_OBSERVATIONS = 5000;
    private static final int MAX_INCOME_CREDIT_LOOKUP = 10000;
    private static final int MAX_INCOME_SAMPLES = 120;

    private final JdbcTemplate jdbc;
    private final AccountRepository accounts;
    private final AppUserRepository users;
    private final AnalyticsClient analytics;
    private final ForecastPersistenceService persistence;
    private final IncomeStreamAnalyzer incomeAnalyzer;
    private final Clock clock;
    private final int simulationRuns;
    private final int horizonDays;
    private final long seedBase;

    public ForecastApplicationService(
            JdbcTemplate jdbc,
            AccountRepository accounts,
            AppUserRepository users,
            AnalyticsClient analytics,
            ForecastPersistenceService persistence,
            IncomeStreamAnalyzer incomeAnalyzer,
            Clock clock,
            @Value("${runway.forecast.simulation-runs:2000}") int simulationRuns,
            @Value("${runway.forecast.default-horizon:90}") int horizonDays,
            @Value("${runway.forecast.seed:20261206}") long seedBase) {

        this.jdbc = jdbc;
        this.accounts = accounts;
        this.users = users;
        this.analytics = analytics;
        this.persistence = persistence;
        this.incomeAnalyzer = incomeAnalyzer;
        this.clock = clock;
        this.simulationRuns = simulationRuns;
        this.horizonDays = horizonDays;
        this.seedBase = seedBase;
    }

    public ForecastResult generate(String email, String accountId) {
        String userId = resolveUser(email);

        Account account = accounts.findByIdAndUserId(accountId, userId)
                .filter(Account::isActive)
                .orElseThrow(() ->
                        new IllegalArgumentException("Select one of your active accounts."));

        LocalDate asOfDate = LocalDate.now(clock);

        BalanceAnchor anchor = findReliableBalance(
                account.getId(), userId, asOfDate);

        long currentBalance = calculateCurrentBalance(
                anchor, account.getId(), userId, asOfDate);

        List<IncomeStreamInput> incomeStreams =
                loadIncomeStreams(account.getId(), userId, asOfDate);

        List<RecurringBillInput> bills =
                loadRecurringBills(account.getId(), userId, asOfDate);

        VariableSpendingHistory spendingHistory =
                loadVariableSpendingHistory(account.getId(), userId, asOfDate);

        long seed = stableSeed(account.getId(), asOfDate);

        ForecastRequest request = new ForecastRequest(
                "1",
                account.getCurrencyCode(),
                asOfDate,
                currentBalance,
                horizonDays,
                simulationRuns,
                seed,
                incomeStreams,
                bills,
                spendingHistory,
                List.of(),
                1.10,
                1.10);

        ForecastResponse response = analytics.forecast(request);

        validateResponse(request, response);

        String snapshotId = persistence.save(
                account.getId(), userId, horizonDays, response);

        List<String> assumptions = new ArrayList<>(response.assumptions());

        assumptions.add(
                "Starting balance is anchored to the latest imported running balance; transactions on later dates are added. Same-day transaction ordering is not inferred.");

        assumptions.add(
                "Variable spending history uses the available account history up to 180 calendar days and excludes detected active recurring-bill merchants.");

        assumptions.add(
                "Income amounts use up to 120 of the most recent matching positive ledger credits per accepted income stream. The lookup is bounded to the latest 10,000 positive account transactions; streams without matching samples use the mean and coefficient-of-variation fallback.");

        return new ForecastResult(
                snapshotId,
                account.getId(),
                account.getName(),
                account.getCurrencyCode(),
                currentBalance,
                asOfDate,
                horizonDays,
                response.simulationRuns(),
                response.seed(),
                response.points(),
                List.copyOf(assumptions));
    }

    public List<ForecastPoint> latest(String email, String accountId) {
        String userId = resolveUser(email);

        Account account = accounts.findByIdAndUserId(accountId, userId)
                .filter(Account::isActive)
                .orElseThrow(() ->
                        new IllegalArgumentException("Select one of your active accounts."));

        return persistence.latestPoints(account.getId(), userId);
    }

    public List<Account> activeAccounts(String email) {
        String userId = resolveUser(email);

        return accounts.findAllByUserIdAndActiveTrueOrderByNameAsc(userId);
    }

    /**
     * Builds the same forecast inputs used by normal forecasting and resolves
     * optional scenario selections to their positions in those exact inputs.
     * The supplied IDs are always checked against both the selected account
     * and the authenticated user.
     */
    public ScenarioContext prepareScenarioContext(
            String email,
            String accountId,
            String incomeStreamId,
            String recurringBillId) {

        String userId = resolveUser(email);

        Account account = accounts.findByIdAndUserId(accountId, userId)
                .filter(Account::isActive)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Select one of your active accounts."));

        LocalDate asOfDate = LocalDate.now(clock);

        BalanceAnchor anchor = findReliableBalance(
                account.getId(), userId, asOfDate);

        long currentBalance = calculateCurrentBalance(
                anchor, account.getId(), userId, asOfDate);

        List<IncomeStreamInput> incomeStreams =
                loadIncomeStreams(account.getId(), userId, asOfDate);

        List<RecurringBillInput> bills =
                loadRecurringBills(account.getId(), userId, asOfDate);

        VariableSpendingHistory spendingHistory =
                loadVariableSpendingHistory(
                        account.getId(), userId, asOfDate);

        long seed = stableSeed(account.getId(), asOfDate);

        ForecastRequest request = new ForecastRequest(
                "1",
                account.getCurrencyCode(),
                asOfDate,
                currentBalance,
                horizonDays,
                simulationRuns,
                seed,
                incomeStreams,
                bills,
                spendingHistory,
                List.of(),
                1.10,
                1.10);

        List<String> incomeIds = jdbc.query("""
                SELECT id
                FROM income_stream
                WHERE account_id = ? AND user_id = ?
                  AND expected_next_date IS NOT NULL
                ORDER BY normalized_payer ASC, id ASC
                """,
                (rs, rowNum) -> rs.getString("id"),
                account.getId(),
                userId);

        Integer incomeIndex = null;

        if (incomeStreamId != null && !incomeStreamId.isBlank()) {
            incomeIndex = incomeIds.indexOf(incomeStreamId);

            if (incomeIndex < 0) {
                throw new IllegalArgumentException(
                        "The selected income stream is not available "
                        + "for this account.");
            }
        } else if (incomeStreamId != null) {
            throw new IllegalArgumentException(
                    "The selected income stream ID is invalid.");
        }

        List<ScenarioBillRow> billRows = jdbc.query("""
                SELECT id, interval_type
                FROM recurring_bill
                WHERE account_id = ? AND user_id = ?
                  AND active = TRUE AND next_due_date IS NOT NULL
                ORDER BY normalized_merchant ASC, id ASC
                """,
                (rs, rowNum) -> new ScenarioBillRow(
                        rs.getString("id"),
                        rs.getString("interval_type")),
                account.getId(),
                userId);

        List<String> billIds = billRows.stream()
                .filter(row -> isSupportedBillInterval(row.intervalType()))
                .map(ScenarioBillRow::id)
                .toList();

        Integer billIndex = null;

        if (recurringBillId != null && !recurringBillId.isBlank()) {
            billIndex = billIds.indexOf(recurringBillId);

            if (billIndex < 0) {
                throw new IllegalArgumentException(
                        "The selected recurring bill is not available "
                        + "for this account.");
            }
        } else if (recurringBillId != null) {
            throw new IllegalArgumentException(
                    "The selected recurring bill ID is invalid.");
        }

        return new ScenarioContext(
                userId,
                account.getId(),
                account.getName(),
                account.getCurrencyCode(),
                asOfDate,
                request,
                incomeIndex,
                billIndex);
    }

    private boolean isSupportedBillInterval(String intervalType) {
        return "WEEKLY".equals(intervalType)
                || "BIWEEKLY".equals(intervalType)
                || "MONTHLY".equals(intervalType);
    }

    private String resolveUser(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalStateException(
                    "An authenticated user is required.");
        }

        AppUser user = users.findByEmail(
                        email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Authenticated user was not found."));

        return user.getId();
    }

    private BalanceAnchor findReliableBalance(
            String accountId,
            String userId,
            LocalDate asOfDate) {

        List<BalanceAnchor> anchors = jdbc.query("""
                SELECT balance_minor, transaction_date, created_at
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND balance_minor IS NOT NULL
                  AND transaction_date <= ?
                ORDER BY transaction_date DESC, created_at DESC, id DESC
                LIMIT 1
                """,
                (rs, rowNum) -> new BalanceAnchor(
                        rs.getLong("balance_minor"),
                        rs.getObject("transaction_date", LocalDate.class),
                        rs.getTimestamp("created_at").toLocalDateTime()),
                accountId, userId, asOfDate);

        if (anchors.isEmpty()) {
            throw new IllegalStateException(
                    "A forecast cannot be generated yet. Import a statement containing a running-balance column first.");
        }

        BalanceAnchor anchor = anchors.getFirst();

        Integer distinctBalancesOnAnchorDate = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT balance_minor)
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND transaction_date = ?
                  AND balance_minor IS NOT NULL
                """,
                Integer.class,
                accountId,
                userId,
                anchor.balanceDate());

        if (distinctBalancesOnAnchorDate != null
                && distinctBalancesOnAnchorDate > 1) {

            throw new IllegalStateException(
                    "A reliable starting balance cannot be established because multiple distinct running balances share the latest statement date and source-row order is not stored. Forecasting is disabled rather than guessing.");
        }

        return anchor;
    }

    private long calculateCurrentBalance(
            BalanceAnchor anchor,
            String accountId,
            String userId,
            LocalDate asOfDate) {

        Long subsequentNet = jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount_minor), 0)
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND transaction_date > ? AND transaction_date <= ?
                """,
                Long.class,
                accountId,
                userId,
                anchor.balanceDate(),
                asOfDate);

        try {
            return Math.addExact(
                    anchor.balanceMinor(),
                    subsequentNet == null ? 0L : subsequentNet);
        } catch (ArithmeticException exception) {
            throw new IllegalStateException(
                    "The current balance exceeds the supported monetary range.",
                    exception);
        }
    }

    private List<IncomeStreamInput> loadIncomeStreams(
            String accountId,
            String userId,
            LocalDate asOfDate) {

        List<IncomeStreamRow> streams = jdbc.query("""
                SELECT normalized_payer, mean_amount_minor, cadence_days,
                       expected_next_date, coefficient_variation,
                       mean_lateness_days, reliability_score
                FROM income_stream
                WHERE account_id = ? AND user_id = ?
                  AND expected_next_date IS NOT NULL
                ORDER BY normalized_payer ASC, id ASC
                """,
                (rs, rowNum) -> new IncomeStreamRow(
                        rs.getString("normalized_payer"),
                        rs.getLong("mean_amount_minor"),
                        rs.getInt("cadence_days"),
                        rs.getObject("expected_next_date", LocalDate.class),
                        rs.getBigDecimal("coefficient_variation").doubleValue(),
                        rs.getBigDecimal("mean_lateness_days").doubleValue(),
                        rs.getInt("reliability_score")),
                accountId,
                userId);

        if (streams.isEmpty()) {
            return List.of();
        }

        Map<String, List<Long>> historicalSamples =
                loadHistoricalIncomeSamples(accountId, userId);

        List<IncomeStreamInput> result =
                new ArrayList<>(streams.size());

        for (IncomeStreamRow stream : streams) {

            LocalDate next = advanceToOnOrAfter(
                    stream.expectedNextDate(),
                    stream.cadenceDays(),
                    asOfDate);

            List<Long> samples = historicalSamples.getOrDefault(
                    stream.normalizedPayer(),
                    List.of());

            result.add(new IncomeStreamInput(
                    stream.meanAmountMinor(),
                    stream.cadenceDays(),
                    next,
                    stream.coefficientVariation(),
                    stream.meanLatenessDays(),
                    stream.reliabilityScore(),
                    samples));
        }

        return List.copyOf(result);
    }

    private Map<String, List<Long>> loadHistoricalIncomeSamples(
            String accountId,
            String userId) {

        List<Credit> credits = jdbc.query("""
                SELECT transaction_date, description, amount_minor
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND amount_minor > 0
                ORDER BY transaction_date DESC, created_at DESC, id DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new Credit(
                        rs.getObject("transaction_date", LocalDate.class),
                        rs.getString("description"),
                        rs.getLong("amount_minor")),
                accountId,
                userId,
                MAX_INCOME_CREDIT_LOOKUP);

        Map<String, List<Long>> samples = new HashMap<>();

        // Credits are newest-first, so the first 120 matching amounts
        // for each payer are the most recent observations.
        for (Credit credit : credits) {

            Optional<String> payerKey =
                    incomeAnalyzer.normalizedPayerKey(credit.description());

            payerKey.ifPresent(payer -> {

                List<Long> payerSamples = samples.computeIfAbsent(
                        payer,
                        ignored -> new ArrayList<>());

                if (payerSamples.size() < MAX_INCOME_SAMPLES) {
                    payerSamples.add(credit.amountMinor());
                }
            });
        }

        Map<String, List<Long>> immutableSamples = new HashMap<>();

        samples.forEach((payer, amounts) ->
                immutableSamples.put(payer, List.copyOf(amounts)));

        return Map.copyOf(immutableSamples);
    }

    private List<RecurringBillInput> loadRecurringBills(
            String accountId,
            String userId,
            LocalDate asOfDate) {

        return jdbc.query("""
                SELECT mean_amount_minor, interval_type, next_due_date,
                       amount_tolerance_percent
                FROM recurring_bill
                WHERE account_id = ? AND user_id = ?
                  AND active = TRUE AND next_due_date IS NOT NULL
                ORDER BY normalized_merchant ASC, id ASC
                """,
                (rs, rowNum) -> {

                    String type = rs.getString("interval_type");

                    int intervalDays = switch (type) {
                        case "WEEKLY" -> 7;
                        case "BIWEEKLY" -> 14;
                        case "MONTHLY" -> 30;
                        default -> 0;
                    };

                    if (intervalDays == 0) {
                        return null;
                    }

                    LocalDate next = advanceToOnOrAfter(
                            rs.getObject("next_due_date", LocalDate.class),
                            intervalDays,
                            asOfDate);

                    BigDecimal tolerance =
                            rs.getBigDecimal("amount_tolerance_percent");

                    return new RecurringBillInput(
                            rs.getLong("mean_amount_minor"),
                            intervalDays,
                            next,
                            tolerance == null
                                    ? 0.0
                                    : tolerance.doubleValue());
                },
                accountId,
                userId)
                .stream()
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private VariableSpendingHistory loadVariableSpendingHistory(
            String accountId,
            String userId,
            LocalDate asOfDate) {

        LocalDate startDate = asOfDate.minusDays(HISTORY_DAYS - 1L);

        LocalDate earliestObservedDate = jdbc.queryForObject("""
                SELECT MIN(transaction_date)
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND transaction_date BETWEEN ? AND ?
                """,
                LocalDate.class,
                accountId,
                userId,
                startDate,
                asOfDate);

        int observedDays = earliestObservedDate == null
                ? 1
                : Math.max(
                        1,
                        Math.toIntExact(
                                ChronoUnit.DAYS.between(
                                        earliestObservedDate,
                                        asOfDate) + 1));

        List<ExpenseRow> rows = jdbc.query("""
                SELECT t.amount_minor, t.transaction_date
                FROM ledger_transaction t
                WHERE t.account_id = ? AND t.user_id = ?
                  AND t.amount_minor < 0
                  AND t.transaction_date BETWEEN ? AND ?
                  AND NOT EXISTS (
                      SELECT 1 FROM recurring_bill b
                      WHERE b.account_id = t.account_id
                        AND b.user_id = t.user_id
                        AND b.active = TRUE
                        AND LOWER(t.normalized_description) LIKE
                            CONCAT('%', LOWER(b.normalized_merchant), '%')
                  )
                ORDER BY t.transaction_date DESC, t.created_at DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new ExpenseRow(
                        rs.getLong("amount_minor"),
                        rs.getObject("transaction_date", LocalDate.class)),
                accountId,
                userId,
                startDate,
                asOfDate,
                MAX_EXPENSE_OBSERVATIONS);

        List<ExpenseObservation> result =
                new ArrayList<>(rows.size());

        for (ExpenseRow row : rows) {
            try {
                result.add(new ExpenseObservation(
                        Math.negateExact(row.amountMinor()),
                        row.transactionDate().getDayOfWeek().getValue() - 1));
            } catch (ArithmeticException exception) {
                throw new IllegalStateException(
                        "A transaction amount is outside the supported monetary range.",
                        exception);
            }
        }

        return new VariableSpendingHistory(
                observedDays,
                List.copyOf(result));
    }

    private LocalDate advanceToOnOrAfter(
            LocalDate dueDate,
            int cadenceDays,
            LocalDate asOfDate) {

        if (dueDate == null || cadenceDays < 1) {
            throw new IllegalStateException(
                    "A forecast input contains an invalid recurring date.");
        }

        if (dueDate.isBefore(asOfDate)) {

            long days = ChronoUnit.DAYS.between(dueDate, asOfDate);
            long periods = (days + cadenceDays - 1L) / cadenceDays;

            try {
                return dueDate.plusDays(
                        Math.multiplyExact(periods, (long) cadenceDays));
            } catch (ArithmeticException exception) {
                throw new IllegalStateException(
                        "A recurring schedule is outside the supported date range.",
                        exception);
            }
        }

        return dueDate;
    }

    private long stableSeed(String accountId, LocalDate asOfDate) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((seedBase + ":" + accountId + ":" + asOfDate)
                            .getBytes(StandardCharsets.UTF_8));

            long value = java.nio.ByteBuffer.wrap(digest).getLong()
                    & Long.MAX_VALUE;

            return value;

        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 is unavailable.",
                    exception);
        }
    }

    /**
     * Validates an analytics forecast returned as part of a what-if response
     * using the same contract checks as a normal forecast.
     */
    public void validateScenarioForecast(
            ForecastRequest request,
            ForecastResponse response) {
        validateResponse(request, response);
    }

    private void validateResponse(
            ForecastRequest request,
            ForecastResponse response) {

        if (response == null
                || !"1".equals(response.contractVersion())
                || !request.currencyCode().equals(response.currencyCode())
                || !"SUCCESS".equals(response.serviceStatus())
                || response.simulationRuns() == null
                || response.simulationRuns() != request.simulationRuns()
                || response.seed() == null
                || response.seed() != request.seed()
                || response.points() == null
                || response.assumptions() == null
                || response.points().size() != request.horizonDays() + 1) {

            throw new AnalyticsUnavailableException(
                    "The analytics service returned an incompatible forecast response.");
        }

        for (int i = 0; i < response.points().size(); i++) {

            ForecastPoint point = response.points().get(i);
            LocalDate expectedDate = request.asOfDate().plusDays(i);

            if (point == null
                    || point.dayOffset() == null
                    || point.forecastDate() == null
                    || point.p10Minor() == null
                    || point.p50Minor() == null
                    || point.p90Minor() == null
                    || point.dayOffset() != i
                    || !expectedDate.equals(point.forecastDate())
                    || point.p10Minor() > point.p50Minor()
                    || point.p50Minor() > point.p90Minor()) {

                throw new AnalyticsUnavailableException(
                        "The analytics service returned invalid forecast points.");
            }
        }
    }

    private record BalanceAnchor(
            long balanceMinor,
            LocalDate balanceDate,
            java.time.LocalDateTime createdAt) {}

    private record ExpenseRow(
            long amountMinor,
            LocalDate transactionDate) {}

    private record ScenarioBillRow(
            String id,
            String intervalType) {}

    private record IncomeStreamRow(
            String normalizedPayer,
            long meanAmountMinor,
            int cadenceDays,
            LocalDate expectedNextDate,
            double coefficientVariation,
            double meanLatenessDays,
            int reliabilityScore) {}

    public record ScenarioContext(
            String userId,
            String accountId,
            String accountName,
            String currencyCode,
            LocalDate asOfDate,
            ForecastRequest forecastRequest,
            Integer incomeStreamIndex,
            Integer recurringBillIndex) {}

    public record ForecastResult(
            String snapshotId,
            String accountId,
            String accountName,
            String currencyCode,
            long currentBalanceMinor,
            LocalDate asOfDate,
            int horizonDays,
            int simulationRuns,
            long seed,
            List<ForecastPoint> points,
            List<String> assumptions) {}
}
