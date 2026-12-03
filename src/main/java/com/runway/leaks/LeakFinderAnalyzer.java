
package com.runway.leaks;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.stereotype.Component;

import com.runway.categorize.MerchantNormalizer;

@Component
public class LeakFinderAnalyzer {

    private static final BigDecimal MIN_PRICE_INCREASE =
            new BigDecimal("5.00");

    private static final int DUPLICATE_WINDOW_DAYS = 7;

    private static final Set<String> BANK_FEE_KEYWORDS = Set.of(
            "bank fee",
            "service fee",
            "service charge",
            "maintenance charge",
            "account fee",
            "annual fee",
            "atm fee",
            "sms charge",
            "minimum balance charge",
            "debit card fee",
            "processing fee",
            "bank charges"
    );

    private static final Set<String> SUBSCRIPTION_KEYWORDS = Set.of(
            "subscription",
            "monthly plan",
            "annual plan",
            "membership",
            "streaming",
            "premium plan"
    );

    private final MerchantNormalizer normalizer;

    public LeakFinderAnalyzer(MerchantNormalizer normalizer) {
        this.normalizer = normalizer;
    }

    public LeakAnalysis analyze(List<Transaction> transactions) {

        if (transactions == null || transactions.isEmpty()) {
            return new LeakAnalysis(List.of(), 0);
        }

        List<Transaction> validTransactions = transactions.stream()
                .filter(this::isValidDebit)
                .sorted(Comparator.comparing(Transaction::date))
                .toList();

        if (validTransactions.isEmpty()) {
            return new LeakAnalysis(List.of(), 0);
        }

        LocalDate firstDate = validTransactions.getFirst().date();
        LocalDate lastDate = validTransactions.getLast().date();

        long observationDays = Math.max(
                1,
                ChronoUnit.DAYS.between(firstDate, lastDate) + 1
        );

        List<Leak> leaks = new ArrayList<>();

        detectBankFees(validTransactions, observationDays, leaks);

        Map<String, List<Transaction>> subscriptions =
                groupSubscriptions(validTransactions);

        detectDuplicateSubscriptions(
                subscriptions,
                observationDays,
                leaks
        );

        detectPriceIncreases(subscriptions, leaks);

        long annualAvoidableAmount = leaks.stream()
                .map(Leak::annualizedAvoidableAmountMinor)
                .reduce(0L, Math::addExact);

        return new LeakAnalysis(
                List.copyOf(leaks),
                annualAvoidableAmount
        );
    }

    private boolean isValidDebit(Transaction transaction) {

        return transaction != null
                && transaction.date() != null
                && transaction.description() != null
                && !transaction.description().isBlank()
                && transaction.amountMinor() < 0
                && transaction.amountMinor() != Long.MIN_VALUE;
    }

    private void detectBankFees(
            List<Transaction> transactions,
            long observationDays,
            List<Leak> leaks) {

        for (Transaction transaction : transactions) {

            if (!isBankFee(transaction)) {
                continue;
            }

            long amount = Math.abs(transaction.amountMinor());

            long annualizedAmount = annualize(
                    amount,
                    observationDays
            );

            leaks.add(new Leak(
                    LeakType.BANK_FEE,
                    transaction.description(),
                    transaction.date(),
                    amount,
                    annualizedAmount,
                    "A bank fee or service charge was identified.",
                    "HIGH"
            ));
        }
    }

    private boolean isBankFee(Transaction transaction) {

        String category = normalizeText(transaction.category());

        if ("fees charges".equals(category)
                || "bank fees".equals(category)
                || "bank charges".equals(category)) {
            return true;
        }

        String description = normalizeText(
                transaction.description()
        );

        return BANK_FEE_KEYWORDS.stream()
                .anyMatch(description::contains);
    }

    private Map<String, List<Transaction>> groupSubscriptions(
            List<Transaction> transactions) {

        Map<String, List<Transaction>> grouped = new TreeMap<>();

        for (Transaction transaction : transactions) {

            if (!isSubscription(transaction)) {
                continue;
            }

            String merchant = normalizer.normalize(
                    transaction.description()
            );

            if (merchant == null || merchant.isBlank()) {
                continue;
            }

            grouped.computeIfAbsent(
                    merchant,
                    ignored -> new ArrayList<>()
            ).add(transaction);
        }

        return grouped;
    }

    private boolean isSubscription(Transaction transaction) {

        String category = normalizeText(transaction.category());

        if ("subscriptions".equals(category)) {
            return true;
        }

        String description = normalizeText(
                transaction.description()
        );

        return SUBSCRIPTION_KEYWORDS.stream()
                .anyMatch(description::contains);
    }

    private void detectDuplicateSubscriptions(
            Map<String, List<Transaction>> subscriptions,
            long observationDays,
            List<Leak> leaks) {

        for (Map.Entry<String, List<Transaction>> entry
                : subscriptions.entrySet()) {

            List<Transaction> charges = entry.getValue().stream()
                    .sorted(Comparator.comparing(Transaction::date))
                    .toList();

            List<Transaction> duplicateCharges = new ArrayList<>();

            for (int i = 0; i < charges.size(); i++) {

                Transaction current = charges.get(i);
                long currentAmount = Math.abs(current.amountMinor());

                boolean duplicate = false;

                for (int j = i - 1; j >= 0; j--) {

                    Transaction previous = charges.get(j);

                    long days = ChronoUnit.DAYS.between(
                            previous.date(),
                            current.date()
                    );

                    if (days > DUPLICATE_WINDOW_DAYS) {
                        break;
                    }

                    long previousAmount = Math.abs(
                            previous.amountMinor()
                    );

                    if (previousAmount == currentAmount) {
                        duplicate = true;
                        break;
                    }
                }

                if (duplicate) {
                    duplicateCharges.add(current);
                }
            }

            for (Transaction duplicate : duplicateCharges) {

                long duplicateAmount = Math.abs(
                        duplicate.amountMinor()
                );

                long annualizedAmount = annualize(
                        duplicateAmount,
                        observationDays
                );

                leaks.add(new Leak(
                        LeakType.DUPLICATE_SUBSCRIPTION,
                        entry.getKey(),
                        duplicate.date(),
                        duplicateAmount,
                        annualizedAmount,
                        "The same subscription merchant was charged "
                                + "the same amount again within "
                                + DUPLICATE_WINDOW_DAYS + " days.",
                        "MEDIUM"
                ));
            }
        }
    }

    private void detectPriceIncreases(
            Map<String, List<Transaction>> subscriptions,
            List<Leak> leaks) {

        for (Map.Entry<String, List<Transaction>> entry
                : subscriptions.entrySet()) {

            List<Transaction> charges = entry.getValue().stream()
                    .sorted(Comparator.comparing(Transaction::date))
                    .toList();

            if (charges.size() < 2) {
                continue;
            }

            Transaction previous = charges.get(charges.size() - 2);
            Transaction latest = charges.getLast();

            long previousAmount = Math.abs(previous.amountMinor());
            long latestAmount = Math.abs(latest.amountMinor());

            if (previousAmount <= 0 || latestAmount <= previousAmount) {
                continue;
            }

            BigDecimal increase = BigDecimal.valueOf(
                    latestAmount - previousAmount
            );

            BigDecimal percentage = increase
                    .multiply(BigDecimal.valueOf(100))
                    .divide(
                            BigDecimal.valueOf(previousAmount),
                            2,
                            RoundingMode.HALF_UP
                    );

            if (percentage.compareTo(MIN_PRICE_INCREASE) < 0) {
                continue;
            }

            long intervalDays = ChronoUnit.DAYS.between(
                    previous.date(),
                    latest.date()
            );

            if (intervalDays <= 0) {
                continue;
            }

            long annualizedIncrease = increase
                    .multiply(BigDecimal.valueOf(365))
                    .divide(
                            BigDecimal.valueOf(intervalDays),
                            0,
                            RoundingMode.HALF_UP
                    )
                    .longValueExact();

            leaks.add(new Leak(
                    LeakType.SUBSCRIPTION_PRICE_INCREASE,
                    entry.getKey(),
                    latest.date(),
                    latestAmount - previousAmount,
                    annualizedIncrease,
                    "Subscription price increased by "
                            + percentage.toPlainString()
                            + "% compared with the previous payment.",
                    "HIGH"
            ));
        }
    }

    private long annualize(long amountMinor, long observationDays) {

        if (amountMinor <= 0 || observationDays <= 0) {
            return 0;
        }

        return BigDecimal.valueOf(amountMinor)
                .multiply(BigDecimal.valueOf(365))
                .divide(
                        BigDecimal.valueOf(observationDays),
                        0,
                        RoundingMode.HALF_UP
                )
                .longValueExact();
    }

    private String normalizeText(String value) {

        if (value == null || value.isBlank()) {
            return "";
        }

        return value.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim();
    }

    public enum LeakType {
        BANK_FEE,
        DUPLICATE_SUBSCRIPTION,
        SUBSCRIPTION_PRICE_INCREASE
    }

    public record Transaction(
            LocalDate date,
            String description,
            String category,
            long amountMinor) {
    }

    public record Leak(
            LeakType type,
            String merchant,
            LocalDate detectedDate,
            long amountMinor,
            long annualizedAvoidableAmountMinor,
            String explanation,
            String confidence) {
    }

    public record LeakAnalysis(
            List<Leak> leaks,
            long annualAvoidableAmountMinor) {
    }
}
