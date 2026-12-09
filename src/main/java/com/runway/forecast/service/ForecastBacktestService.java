
package com.runway.forecast.service;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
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
import com.runway.bills.RecurringBillAnalyzer;
import com.runway.bills.RecurringBillAnalyzer.Debit;
import com.runway.bills.RecurringBillAnalyzer.RecurringBillResult;
import com.runway.categorize.MerchantNormalizer;
import com.runway.forecast.client.AnalyticsClient;
import com.runway.forecast.client.AnalyticsUnavailableException;
import com.runway.forecast.client.ForecastContract.BacktestObservation;
import com.runway.forecast.client.ForecastContract.BacktestOriginInput;
import com.runway.forecast.client.ForecastContract.BacktestOriginResult;
import com.runway.forecast.client.ForecastContract.BacktestRequest;
import com.runway.forecast.client.ForecastContract.BacktestResponse;
import com.runway.forecast.client.ForecastContract.ExpenseObservation;
import com.runway.forecast.client.ForecastContract.ForecastRequest;
import com.runway.forecast.client.ForecastContract.IncomeStreamInput;
import com.runway.forecast.client.ForecastContract.RecurringBillInput;
import com.runway.forecast.client.ForecastContract.VariableSpendingHistory;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import com.runway.income.IncomeStreamAnalyzer;
import com.runway.income.IncomeStreamAnalyzer.Credit;
import com.runway.income.IncomeStreamAnalyzer.IncomeStreamProposal;

@Service
public class ForecastBacktestService {

    private static final int HISTORY_DAYS = 180;
    private static final int HORIZON_DAYS = 90;
    private static final int MAX_ORIGINS = 12;
    private static final int ORIGIN_SPACING_DAYS = 30;
    private static final int SIMULATION_RUNS = 500;
    private static final int MAX_CREDITS = 10_000;
    private static final int MAX_EXPENSES = 5_000;
    private static final int MAX_INCOME_SAMPLES = 120;

    private final JdbcTemplate jdbc;
    private final AccountRepository accounts;
    private final AppUserRepository users;
    private final AnalyticsClient analytics;
    private final IncomeStreamAnalyzer incomeAnalyzer;
    private final RecurringBillAnalyzer billAnalyzer;
    private final MerchantNormalizer merchantNormalizer;
    private final Clock clock;
    private final long seedBase;

    public ForecastBacktestService(
            JdbcTemplate jdbc,
            AccountRepository accounts,
            AppUserRepository users,
            AnalyticsClient analytics,
            IncomeStreamAnalyzer incomeAnalyzer,
            RecurringBillAnalyzer billAnalyzer,
            MerchantNormalizer merchantNormalizer,
            Clock clock,
            @Value("${runway.forecast.seed:20261206}") long seedBase) {

        this.jdbc = jdbc;
        this.accounts = accounts;
        this.users = users;
        this.analytics = analytics;
        this.incomeAnalyzer = incomeAnalyzer;
        this.billAnalyzer = billAnalyzer;
        this.merchantNormalizer = merchantNormalizer;
        this.clock = clock;
        this.seedBase = seedBase;
    }

    public BacktestResult run(String email, String accountId) {
        String userId = resolveUser(email);

        Account account = accounts.findByIdAndUserId(accountId, userId)
                .filter(Account::isActive)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Select one of your active accounts."));

        DateRange range = loadDateRange(accountId, userId);

        List<LocalDate> candidateOrigins =
                selectCandidateOrigins(range);

        List<BacktestOriginInput> origins = new ArrayList<>();

        for (LocalDate originDate : candidateOrigins) {
            Optional<BalanceAnchor> anchor =
                    findReliableBalanceAnchor(
                            accountId,
                            userId,
                            originDate);

            // An ambiguous or missing running balance is not a valid
            // starting point. Skip it rather than guessing.
            if (anchor.isEmpty()) {
                continue;
            }

            long startingBalance = calculateBalanceAt(
                    anchor.get(),
                    accountId,
                    userId,
                    originDate);

            ForecastRequest forecastRequest = buildForecastRequest(
                    account,
                    accountId,
                    userId,
                    originDate,
                    startingBalance);

            List<BacktestObservation> actualBalances =
                    buildActualBalances(
                            accountId,
                            userId,
                            originDate,
                            startingBalance);

            origins.add(new BacktestOriginInput(
                    forecastRequest,
                    actualBalances));
        }

        if (origins.size() < 2) {
            throw new IllegalStateException(
                    "Backtesting needs at least two reliable historical running-balance anchors, "
                    + "with 180 days of earlier history and 90 days of later transactions available.");
        }

        origins.sort(Comparator.comparing(
                origin -> origin.forecastRequest().asOfDate()));

        BacktestRequest request = new BacktestRequest(
                "1",
                account.getCurrencyCode(),
                List.copyOf(origins));

        BacktestResponse response = analytics.backtest(request);
        validateResponse(request, response);

        return new BacktestResult(
                account.getId(),
                account.getName(),
                response.origins(),
                response.observations(),
                response.coveredObservations(),
                response.coveragePercent(),
                response.maeMinor());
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

    private DateRange loadDateRange(
            String accountId,
            String userId) {

        return jdbc.queryForObject("""
                SELECT MIN(transaction_date) AS first_date,
                       MAX(transaction_date) AS last_date
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                """,
                (rs, rowNum) -> new DateRange(
                        rs.getObject("first_date", LocalDate.class),
                        rs.getObject("last_date", LocalDate.class)),
                accountId,
                userId);
    }

    private List<LocalDate> selectCandidateOrigins(DateRange range) {
    if (range == null) {
        throw new IllegalStateException(
                "Import transaction history before running a backtest.");
    }

    return BacktestWindowPlanner.selectCandidateOrigins(
            range.firstDate(),
            range.lastDate());
}

    private Optional<BalanceAnchor> findReliableBalanceAnchor(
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
                accountId,
                userId,
                asOfDate);

        if (anchors.isEmpty()) {
            return Optional.empty();
        }

        BalanceAnchor anchor = anchors.getFirst();

        Integer distinctBalances = jdbc.queryForObject("""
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

        if (distinctBalances != null && distinctBalances > 1) {
            return Optional.empty();
        }

        return Optional.of(anchor);
    }

    private long calculateBalanceAt(
            BalanceAnchor anchor,
            String accountId,
            String userId,
            LocalDate asOfDate) {

        Long net = jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount_minor), 0)
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND transaction_date > ?
                  AND transaction_date <= ?
                """,
                Long.class,
                accountId,
                userId,
                anchor.balanceDate(),
                asOfDate);

        try {
            return Math.addExact(
                    anchor.balanceMinor(),
                    net == null ? 0L : net);
        } catch (ArithmeticException exception) {
            throw new IllegalStateException(
                    "A historical balance exceeds the supported monetary range.",
                    exception);
        }
    }

    private ForecastRequest buildForecastRequest(
            Account account,
            String accountId,
            String userId,
            LocalDate asOfDate,
            long startingBalance) {

        LocalDate historyStart =
                asOfDate.minusDays(HISTORY_DAYS - 1L);

        List<Credit> credits = loadCredits(
                accountId,
                userId,
                historyStart,
                asOfDate);

        List<Debit> debits = loadDebits(
                accountId,
                userId,
                historyStart,
                asOfDate);

        List<IncomeStreamInput> incomeStreams =
                buildIncomeStreams(credits, asOfDate);

        List<RecurringBillResult> detectedBills =
                billAnalyzer.analyze(debits);

        List<RecurringBillInput> recurringBills =
                buildRecurringBills(detectedBills, asOfDate);

        VariableSpendingHistory spending =
                buildVariableSpendingHistory(
                        accountId,
                        userId,
                        debits,
                        detectedBills,
                        historyStart,
                        asOfDate);

        return new ForecastRequest(
                "1",
                account.getCurrencyCode(),
                asOfDate,
                startingBalance,
                HORIZON_DAYS,
                SIMULATION_RUNS,
                stableSeed(accountId, asOfDate),
                incomeStreams,
                recurringBills,
                spending,
                List.of(),
                1.10,
                1.10);
    }

    private List<Credit> loadCredits(
            String accountId,
            String userId,
            LocalDate from,
            LocalDate through) {

        return jdbc.query("""
                SELECT transaction_date, description, amount_minor
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND amount_minor > 0
                  AND transaction_date BETWEEN ? AND ?
                ORDER BY transaction_date DESC, created_at DESC, id DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new Credit(
                        rs.getObject("transaction_date", LocalDate.class),
                        rs.getString("description"),
                        rs.getLong("amount_minor")),
                accountId,
                userId,
                from,
                through,
                MAX_CREDITS);
    }

    private List<Debit> loadDebits(
            String accountId,
            String userId,
            LocalDate from,
            LocalDate through) {

        return jdbc.query("""
                SELECT transaction_date, description, amount_minor, category
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND amount_minor < 0
                  AND transaction_date BETWEEN ? AND ?
                ORDER BY transaction_date DESC, created_at DESC, id DESC
                LIMIT ?
                """,
                (rs, rowNum) -> new Debit(
                        rs.getObject("transaction_date", LocalDate.class),
                        rs.getString("description"),
                        rs.getLong("amount_minor"),
                        rs.getString("category")),
                accountId,
                userId,
                from,
                through,
                MAX_EXPENSES);
    }

    private List<IncomeStreamInput> buildIncomeStreams(
            List<Credit> credits,
            LocalDate asOfDate) {

        List<IncomeStreamProposal> proposals =
                incomeAnalyzer.analyzeProposals(credits);

        Map<String, List<Long>> samplesByPayer =
                new HashMap<>();

        // Credits arrive newest-first. Keep at most 120 samples per payer.
        for (Credit credit : credits) {
            incomeAnalyzer.normalizedPayerKey(credit.description())
                    .ifPresent(payer -> {
                        List<Long> samples = samplesByPayer.computeIfAbsent(
                                payer,
                                ignored -> new ArrayList<>());

                        if (samples.size() < MAX_INCOME_SAMPLES) {
                            samples.add(credit.amountMinor());
                        }
                    });
        }

        List<IncomeStreamInput> result = new ArrayList<>();

        for (IncomeStreamProposal proposal : proposals) {
            LocalDate nextDate = advanceToOnOrAfter(
                    proposal.expectedNextDate(),
                    proposal.cadenceDays(),
                    asOfDate);

            result.add(new IncomeStreamInput(
                    proposal.meanAmountMinor(),
                    proposal.cadenceDays(),
                    nextDate,
                    proposal.coefficientVariation(),
                    proposal.meanLatenessDays(),
                    proposal.reliabilityScore(),
                    List.copyOf(samplesByPayer.getOrDefault(
                            proposal.normalizedPayer(),
                            List.of()))));
        }

        return List.copyOf(result);
    }

    private List<RecurringBillInput> buildRecurringBills(
            List<RecurringBillResult> detectedBills,
            LocalDate asOfDate) {

        List<RecurringBillInput> result = new ArrayList<>();

        for (RecurringBillResult bill : detectedBills) {
            int intervalDays = switch (bill.intervalType()) {
                case "WEEKLY" -> 7;
                case "BIWEEKLY" -> 14;
                case "MONTHLY" -> 30;
                default -> 0;
            };

            if (intervalDays < 1 || bill.nextDueDate() == null) {
                continue;
            }

            LocalDate nextDue = advanceToOnOrAfter(
                    bill.nextDueDate(),
                    intervalDays,
                    asOfDate);

            BigDecimal tolerance = bill.amountTolerancePercent();

            result.add(new RecurringBillInput(
                    bill.meanAmountMinor(),
                    intervalDays,
                    nextDue,
                    tolerance == null ? 0.0 : tolerance.doubleValue()));
        }

        return List.copyOf(result);
    }

    private VariableSpendingHistory buildVariableSpendingHistory(
            String accountId,
            String userId,
            List<Debit> debits,
            List<RecurringBillResult> bills,
            LocalDate historyStart,
            LocalDate asOfDate) {

        // Determine the observation window from all transaction types,
        // matching the normal forecast input preparation.
        LocalDate earliestObservedDate = jdbc.queryForObject("""
                SELECT MIN(transaction_date)
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND transaction_date BETWEEN ? AND ?
                """,
                LocalDate.class,
                accountId,
                userId,
                historyStart,
                asOfDate);

        int observedDays = earliestObservedDate == null
                ? 1
                : Math.max(
                        1,
                        Math.toIntExact(
                                ChronoUnit.DAYS.between(
                                        earliestObservedDate,
                                        asOfDate) + 1));

        List<String> recurringMerchants = bills.stream()
                .map(RecurringBillResult::normalizedMerchant)
                .filter(value -> value != null && !value.isBlank())
                .toList();

        List<ExpenseObservation> observations = new ArrayList<>();

        for (Debit debit : debits) {
            if (debit.transactionDate() == null) {
                continue;
            }

            String normalizedDescription =
                    merchantNormalizer.normalize(debit.description());

            boolean recurring = recurringMerchants.stream()
                    .anyMatch(merchant ->
                            normalizedDescription != null
                                    && normalizedDescription.contains(merchant));

            if (recurring) {
                continue;
            }

            try {
                observations.add(new ExpenseObservation(
                        Math.negateExact(debit.amountMinor()),
                        debit.transactionDate().getDayOfWeek().getValue() - 1));
            } catch (ArithmeticException exception) {
                throw new IllegalStateException(
                        "An expense amount is outside the supported monetary range.",
                        exception);
            }
        }

        return new VariableSpendingHistory(
                Math.min(observedDays, HISTORY_DAYS),
                List.copyOf(observations));
    }

    private List<BacktestObservation> buildActualBalances(
            String accountId,
            String userId,
            LocalDate originDate,
            long startingBalance) {

        LocalDate endDate = originDate.plusDays(HORIZON_DAYS);

        List<DailyNet> dailyNets = jdbc.query("""
                SELECT transaction_date, SUM(amount_minor) AS net_minor
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                  AND transaction_date > ?
                  AND transaction_date <= ?
                GROUP BY transaction_date
                ORDER BY transaction_date ASC
                """,
                (rs, rowNum) -> new DailyNet(
                        rs.getObject("transaction_date", LocalDate.class),
                        rs.getLong("net_minor")),
                accountId,
                userId,
                originDate,
                endDate);

        Map<LocalDate, Long> netByDate = new HashMap<>();

        for (DailyNet dailyNet : dailyNets) {
            netByDate.put(dailyNet.transactionDate(), dailyNet.netMinor());
        }

        List<BacktestObservation> observations =
                new ArrayList<>(HORIZON_DAYS);

        long balance = startingBalance;

        for (int offset = 1; offset <= HORIZON_DAYS; offset++) {
            LocalDate date = originDate.plusDays(offset);

            try {
                balance = Math.addExact(
                        balance,
                        netByDate.getOrDefault(date, 0L));
            } catch (ArithmeticException exception) {
                throw new IllegalStateException(
                        "An actual historical balance exceeds the supported monetary range.",
                        exception);
            }

            observations.add(new BacktestObservation(date, balance));
        }

        return List.copyOf(observations);
    }

    private LocalDate advanceToOnOrAfter(
            LocalDate dueDate,
            int cadenceDays,
            LocalDate asOfDate) {

        if (dueDate == null || cadenceDays < 1) {
            throw new IllegalStateException(
                    "A historical recurring schedule contains an invalid date.");
        }

        if (!dueDate.isBefore(asOfDate)) {
            return dueDate;
        }

        long days = ChronoUnit.DAYS.between(dueDate, asOfDate);
        long periods = (days + cadenceDays - 1L) / cadenceDays;

        try {
            return dueDate.plusDays(
                    Math.multiplyExact(periods, (long) cadenceDays));
        } catch (ArithmeticException exception) {
            throw new IllegalStateException(
                    "A historical recurring schedule is outside the supported date range.",
                    exception);
        }
    }

    private long stableSeed(String accountId, LocalDate asOfDate) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((seedBase + ":" + accountId + ":" + asOfDate)
                            .getBytes(StandardCharsets.UTF_8));

            return ByteBuffer.wrap(digest).getLong() & Long.MAX_VALUE;

        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 is unavailable.",
                    exception);
        }
    }

    private void validateResponse(
            BacktestRequest request,
            BacktestResponse response) {

        if (response == null
                || !"1".equals(response.contractVersion())
                || !request.currencyCode().equals(response.currencyCode())
                || !"SUCCESS".equals(response.serviceStatus())
                || response.origins() == null
                || response.origins().size() != request.origins().size()
                || response.observations() == null
                || response.coveredObservations() == null
                || response.coveragePercent() == null
                || response.maeMinor() == null
                || response.observations() < 1
                || response.coveredObservations() < 0
                || response.coveredObservations() > response.observations()
                || !Double.isFinite(response.coveragePercent())
                || response.coveragePercent() < 0.0
                || response.coveragePercent() > 100.0
                || response.maeMinor() < 0) {

            throw new AnalyticsUnavailableException(
                    "The analytics service returned an incompatible backtest response.");
        }

        int totalObservations = 0;
        int totalCovered = 0;

        for (int index = 0; index < request.origins().size(); index++) {
            BacktestOriginInput input = request.origins().get(index);
            BacktestOriginResult result = response.origins().get(index);

            if (result == null
                    || result.originDate() == null
                    || !result.originDate().equals(
                            input.forecastRequest().asOfDate())
                    || result.horizonDays() == null
                    || result.horizonDays() != HORIZON_DAYS
                    || result.observations() == null
                    || result.observations() != HORIZON_DAYS
                    || result.coveredObservations() == null
                    || result.coveredObservations() < 0
                    || result.coveredObservations() > HORIZON_DAYS
                    || result.coveragePercent() == null
                    || !Double.isFinite(result.coveragePercent())
                    || result.coveragePercent() < 0.0
                    || result.coveragePercent() > 100.0
                    || result.maeMinor() == null
                    || result.maeMinor() < 0) {

                throw new AnalyticsUnavailableException(
                        "The analytics service returned invalid backtest results.");
            }

            totalObservations += result.observations();
            totalCovered += result.coveredObservations();
        }

        if (response.observations() != totalObservations
                || response.coveredObservations() != totalCovered) {
            throw new AnalyticsUnavailableException(
                    "The analytics service returned inconsistent backtest totals.");
        }
    }

    private record DateRange(
            LocalDate firstDate,
            LocalDate lastDate) {}

    private record BalanceAnchor(
            long balanceMinor,
            LocalDate balanceDate,
            LocalDateTime createdAt) {}

    private record DailyNet(
            LocalDate transactionDate,
            long netMinor) {}

    public record BacktestResult(
            String accountId,
            String accountName,
            List<BacktestOriginResult> origins,
            int observations,
            int coveredObservations,
            double coveragePercent,
            long maeMinor) {}
}
