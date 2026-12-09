package com.runway.cashflow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Currency;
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
public class SafeToSpendService {

    private static final int BILL_WINDOW_DAYS = 30;

    private final JdbcTemplate jdbc;
    private final AccountRepository accounts;
    private final AppUserRepository users;
    private final Clock clock;

    public SafeToSpendService(
            JdbcTemplate jdbc,
            AccountRepository accounts,
            AppUserRepository users,
            Clock clock) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.users = users;
        this.clock = clock;
    }

    public List<Account> activeAccounts(String email) {
        AppUser user = resolveUser(email);
        return accounts.findAllByUserIdAndActiveTrueOrderByNameAsc(
                user.getId());
    }

    public Settings settings(String email, String accountId) {
        Account account = resolveAccount(email, accountId);

        List<Settings> rows = jdbc.query("""
                SELECT tax_rate_percent, buffer_minor
                FROM cashflow_settings
                WHERE account_id = ? AND user_id = ?
                """,
                (rs, rowNum) -> new Settings(
                        rs.getBigDecimal("tax_rate_percent"),
                        rs.getLong("buffer_minor"),
                        minorToMajor(
                                rs.getLong("buffer_minor"),
                                account.getCurrencyCode())),
                account.getId(),
                account.getUserId());

        if (rows.isEmpty()) {
            return new Settings(
                    BigDecimal.ZERO,
                    0L,
                    BigDecimal.ZERO);
        }

        return rows.getFirst();
    }

    @Transactional
    public void updateSettings(
            String email,
            String accountId,
            BigDecimal taxRatePercent,
            BigDecimal bufferAmount) {

        Account account = resolveAccount(email, accountId);

        if (taxRatePercent == null
                || taxRatePercent.compareTo(BigDecimal.ZERO) < 0
                || taxRatePercent.compareTo(new BigDecimal("100")) > 0
                || taxRatePercent.scale() > 2) {
            throw new IllegalArgumentException(
                    "Tax percentage must be between 0 and 100, "
                            + "with at most two decimal places.");
        }

        if (bufferAmount == null
                || bufferAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(
                    "Buffer amount cannot be negative.");
        }

        long bufferMinor;

        try {
            int fractionDigits = Currency.getInstance(
                    account.getCurrencyCode()).getDefaultFractionDigits();

            bufferMinor = bufferAmount
                    .setScale(fractionDigits, RoundingMode.UNNECESSARY)
                    .movePointRight(fractionDigits)
                    .longValueExact();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(
                    "Buffer amount has too many decimal places "
                            + "or exceeds the supported range.",
                    exception);
        }

        LocalDateTime now = LocalDateTime.now(clock);

        int updated = jdbc.update("""
                UPDATE cashflow_settings
                SET tax_rate_percent = ?,
                    buffer_minor = ?,
                    updated_at = ?
                WHERE account_id = ? AND user_id = ?
                """,
                taxRatePercent,
                bufferMinor,
                now,
                account.getId(),
                account.getUserId());

        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO cashflow_settings (
                        id, account_id, user_id,
                        tax_rate_percent, buffer_minor,
                        fx_tolerance_percent, forecast_runs,
                        created_at, updated_at
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    UUID.randomUUID().toString(),
                    account.getId(),
                    account.getUserId(),
                    taxRatePercent,
                    bufferMinor,
                    new BigDecimal("0.50"),
                    2000,
                    now,
                    now);
        }
    }

    public SafeToSpendResult calculate(
            String email,
            String accountId) {

        Account account = resolveAccount(email, accountId);
        LocalDate today = LocalDate.now(clock);

        Settings settings = settings(email, accountId);

        BalanceAnchor anchor = findReliableBalance(
                account.getId(),
                account.getUserId(),
                today);

        long currentBalance = calculateCurrentBalance(
                anchor,
                account.getId(),
                account.getUserId(),
                today);

        List<UpcomingBill> upcomingBills = loadUpcomingBills(
                account.getId(),
                account.getUserId(),
                today);

        long billsDueMinor = sumBills(upcomingBills);

        long incomeReceivedThisMonth = loadIncomeReceivedThisMonth(
                account.getId(),
                account.getUserId(),
                today);

        long taxSetAsideMinor = calculateTaxSetAside(
                incomeReceivedThisMonth,
                settings.taxRatePercent());

        long deductions;

        try {
            deductions = Math.addExact(
                    Math.addExact(billsDueMinor, taxSetAsideMinor),
                    settings.bufferMinor());

            long remaining = Math.subtractExact(
                    currentBalance, deductions);

            return new SafeToSpendResult(
                    account.getId(),
                    account.getName(),
                    account.getCurrencyCode(),
                    today,
                    currentBalance,
                    billsDueMinor,
                    incomeReceivedThisMonth,
                    settings.taxRatePercent(),
                    taxSetAsideMinor,
                    settings.bufferMinor(),
                    Math.max(0L, remaining),
                    List.copyOf(upcomingBills));

        } catch (ArithmeticException exception) {
            throw new IllegalStateException(
                    "The safe-to-spend calculation exceeds "
                            + "the supported monetary range.",
                    exception);
        }
    }

    private BalanceAnchor findReliableBalance(
            String accountId,
            String userId,
            LocalDate asOfDate) {

        List<BalanceAnchor> anchors = jdbc.query("""
                SELECT balance_minor, transaction_date
                FROM ledger_transaction
                WHERE account_id = ?
                  AND user_id = ?
                  AND balance_minor IS NOT NULL
                  AND transaction_date <= ?
                  AND LOWER(TRIM(description))
                      NOT LIKE 'opening balance%'
                ORDER BY transaction_date DESC, created_at DESC, id DESC
                LIMIT 1
                """,
                (rs, rowNum) -> new BalanceAnchor(
                        rs.getLong("balance_minor"),
                        rs.getObject("transaction_date", LocalDate.class)),
                accountId,
                userId,
                asOfDate);

        if (anchors.isEmpty()) {
            throw new IllegalStateException(
                    "Safe to spend cannot be calculated yet. "
                            + "Import a statement containing a reliable "
                            + "running balance first.");
        }

        BalanceAnchor anchor = anchors.getFirst();

        Integer distinctBalances = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT balance_minor)
                FROM ledger_transaction
                WHERE account_id = ?
                  AND user_id = ?
                  AND transaction_date = ?
                  AND balance_minor IS NOT NULL
                  AND LOWER(TRIM(description))
                      NOT LIKE 'opening balance%'
                """,
                Integer.class,
                accountId,
                userId,
                anchor.balanceDate());

        if (distinctBalances != null && distinctBalances > 1) {
            throw new IllegalStateException(
                    "A reliable current balance cannot be established "
                            + "because multiple different running balances "
                            + "exist on the latest statement date.");
        }

        return anchor;
    }

    private long calculateCurrentBalance(
            BalanceAnchor anchor,
            String accountId,
            String userId,
            LocalDate today) {

        Long subsequentNet = jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount_minor), 0)
                FROM ledger_transaction
                WHERE account_id = ?
                  AND user_id = ?
                  AND transaction_date > ?
                  AND transaction_date <= ?
                  AND LOWER(TRIM(description))
                      NOT LIKE 'opening balance%'
                """,
                Long.class,
                accountId,
                userId,
                anchor.balanceDate(),
                today);

        try {
            return Math.addExact(
                    anchor.balanceMinor(),
                    subsequentNet == null ? 0L : subsequentNet);
        } catch (ArithmeticException exception) {
            throw new IllegalStateException(
                    "The current balance exceeds the supported range.",
                    exception);
        }
    }

    private List<UpcomingBill> loadUpcomingBills(
            String accountId,
            String userId,
            LocalDate today) {

        LocalDate endExclusive = today.plusDays(BILL_WINDOW_DAYS);

        List<BillRow> rows = jdbc.query("""
                SELECT normalized_merchant, interval_type,
                       mean_amount_minor, next_due_date
                FROM recurring_bill
                WHERE account_id = ?
                  AND user_id = ?
                  AND active = TRUE
                  AND next_due_date IS NOT NULL
                ORDER BY next_due_date ASC
                """,
                (rs, rowNum) -> new BillRow(
                        rs.getString("normalized_merchant"),
                        rs.getString("interval_type"),
                        rs.getLong("mean_amount_minor"),
                        rs.getObject("next_due_date", LocalDate.class)),
                accountId,
                userId);

        List<UpcomingBill> result = new ArrayList<>();

        for (BillRow bill : rows) {
            int intervalDays = intervalDays(bill.intervalType());

            LocalDate dueDate = bill.nextDueDate();

            while (dueDate.isBefore(today)) {
                dueDate = dueDate.plusDays(intervalDays);
            }

            long amount = absoluteAmount(bill.meanAmountMinor());

            while (dueDate.isBefore(endExclusive)) {
                result.add(new UpcomingBill(
                        bill.merchant(),
                        dueDate,
                        amount));

                dueDate = dueDate.plusDays(intervalDays);
            }
        }

        result.sort((left, right) ->
                left.dueDate().compareTo(right.dueDate()));

        return List.copyOf(result);
    }

    private int intervalDays(String intervalType) {
        return switch (intervalType) {
            case "WEEKLY" -> 7;
            case "BIWEEKLY" -> 14;
            case "MONTHLY" -> 30;
            default -> throw new IllegalStateException(
                    "Unsupported recurring-bill interval: "
                            + intervalType);
        };
    }

    private long loadIncomeReceivedThisMonth(
            String accountId,
            String userId,
            LocalDate today) {

        Long income = jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount_minor), 0)
                FROM ledger_transaction
                WHERE account_id = ?
                  AND user_id = ?
                  AND amount_minor > 0
                  AND transaction_date >= ?
                  AND transaction_date <= ?
                  AND LOWER(TRIM(description))
                      NOT LIKE 'opening balance%'
                """,
                Long.class,
                accountId,
                userId,
                today.withDayOfMonth(1),
                today);

        return income == null ? 0L : income;
    }

    static long calculateTaxSetAside(
            long incomeMinor,
            BigDecimal taxRatePercent) {

        if (incomeMinor < 0
                || taxRatePercent == null
                || taxRatePercent.compareTo(BigDecimal.ZERO) < 0
                || taxRatePercent.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException(
                    "Income and tax rate are invalid.");
        }

        return BigDecimal.valueOf(incomeMinor)
                .multiply(taxRatePercent)
                .divide(new BigDecimal("100"), 0, RoundingMode.HALF_UP)
                .longValueExact();
    }

    static long sumBills(List<UpcomingBill> bills) {
        long total = 0L;

        for (UpcomingBill bill : bills) {
            total = Math.addExact(total, bill.amountMinor());
        }

        return total;
    }

    private long absoluteAmount(long amount) {
        try {
            return Math.absExact(amount);
        } catch (ArithmeticException exception) {
            throw new IllegalStateException(
                    "A recurring bill amount exceeds the supported range.",
                    exception);
        }
    }

    private BigDecimal minorToMajor(long minor, String currencyCode) {
        int fractionDigits = Currency.getInstance(
                currencyCode).getDefaultFractionDigits();

        return BigDecimal.valueOf(minor, fractionDigits);
    }

    private Account resolveAccount(String email, String accountId) {
        AppUser user = resolveUser(email);

        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException("Select an account.");
        }

        return accounts.findByIdAndUserId(accountId, user.getId())
                .filter(Account::isActive)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Select one of your active accounts."));
    }

    private AppUser resolveUser(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalStateException(
                    "An authenticated user is required.");
        }

        return users.findByEmail(
                        email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Authenticated user was not found."));
    }

    private record BalanceAnchor(
            long balanceMinor,
            LocalDate balanceDate) {
    }

    private record BillRow(
            String merchant,
            String intervalType,
            long meanAmountMinor,
            LocalDate nextDueDate) {
    }

    public record Settings(
            BigDecimal taxRatePercent,
            long bufferMinor,
            BigDecimal bufferAmount) {
    }

    public record UpcomingBill(
            String merchant,
            LocalDate dueDate,
            long amountMinor) {
    }

    public record SafeToSpendResult(
            String accountId,
            String accountName,
            String currencyCode,
            LocalDate asOfDate,
            long currentBalanceMinor,
            long billsDueMinor,
            long incomeReceivedThisMonthMinor,
            BigDecimal taxRatePercent,
            long taxSetAsideMinor,
            long bufferMinor,
            long safeToSpendMinor,
            List<UpcomingBill> upcomingBills) {
    }
}