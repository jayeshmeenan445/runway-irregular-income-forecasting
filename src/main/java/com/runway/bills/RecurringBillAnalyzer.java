
package com.runway.bills;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.runway.categorize.MerchantNormalizer;

@Component
public class RecurringBillAnalyzer {

    private static final BigDecimal MAX_AMOUNT_TOLERANCE =
            new BigDecimal("10.00");

    private static final int MONTHLY_DATE_TOLERANCE_DAYS = 3;

    private final MerchantNormalizer normalizer;

    public RecurringBillAnalyzer(MerchantNormalizer normalizer) {
        this.normalizer = normalizer;
    }

    public List<RecurringBillResult> analyze(List<Debit> debits) {

        if (debits == null || debits.isEmpty()) {
            return List.of();
        }

        Map<String, List<Debit>> grouped = new TreeMap<>();

        for (Debit debit : debits) {

            if (!isValidDebit(debit)) {
                continue;
            }

            String merchant = normalizer.normalize(
                    debit.description()
            );

            if (merchant == null || merchant.isBlank()) {
                continue;
            }

            grouped.computeIfAbsent(
                    merchant,
                    ignored -> new ArrayList<>()
            ).add(debit);
        }

        List<RecurringBillResult> results = new ArrayList<>();

        for (Map.Entry<String, List<Debit>> entry
                : grouped.entrySet()) {

            analyzeMerchant(
                    entry.getKey(),
                    entry.getValue()
            ).ifPresent(results::add);
        }

        return List.copyOf(results);
    }

    private boolean isValidDebit(Debit debit) {

        return debit != null
                && debit.description() != null
                && !debit.description().isBlank()
                && debit.transactionDate() != null
                && debit.amountMinor() < 0
                && debit.amountMinor() != Long.MIN_VALUE;
    }

    private java.util.Optional<RecurringBillResult> analyzeMerchant(
            String merchant,
            List<Debit> debits) {

        if (debits.size() < 3) {
            return java.util.Optional.empty();
        }

        List<Debit> sorted = debits.stream()
                .sorted(
                        Comparator.comparing(Debit::transactionDate)
                                .thenComparing(Debit::description)
                )
                .toList();

        List<Long> intervals = calculateIntervals(sorted);

        if (intervals.size() < 2) {
            return java.util.Optional.empty();
        }

        int medianInterval = median(intervals);

        boolean monthly = isMonthlySchedule(sorted);

        String intervalType;

        if (monthly) {
            intervalType = "MONTHLY";
        } else {
            intervalType = classifyInterval(
                    medianInterval,
                    intervals
            );
        }

        if (intervalType == null) {
            return java.util.Optional.empty();
        }

        List<Long> amounts = sorted.stream()
                .map(debit -> Math.abs(debit.amountMinor()))
                .toList();

        long meanAmount = calculateMeanAmount(amounts);

        BigDecimal tolerance = calculateAmountTolerance(
                amounts,
                meanAmount
        );

        if (tolerance.compareTo(MAX_AMOUNT_TOLERANCE) > 0) {
            return java.util.Optional.empty();
        }

        String category = mostCommonCategory(sorted);

        LocalDate nextDueDate;

        if ("MONTHLY".equals(intervalType)) {
            nextDueDate = calculateNextMonthlyDueDate(
                    sorted.getFirst().transactionDate(),
                    sorted.getLast().transactionDate()
            );
        } else {
            nextDueDate = sorted.getLast().transactionDate()
                    .plusDays(medianInterval);
        }

        return java.util.Optional.of(
                new RecurringBillResult(
                        merchant,
                        category,
                        intervalType,
                        meanAmount,
                        tolerance,
                        sorted.size(),
                        nextDueDate
                )
        );
    }

    private boolean isMonthlySchedule(List<Debit> debits) {

        if (debits.size() < 3) {
            return false;
        }

        int anchorDay = debits.getFirst()
                .transactionDate()
                .getDayOfMonth();

        for (int i = 1; i < debits.size(); i++) {

            LocalDate previousDate =
                    debits.get(i - 1).transactionDate();

            LocalDate currentDate =
                    debits.get(i).transactionDate();

            YearMonth expectedMonth =
                    YearMonth.from(previousDate).plusMonths(1);

            YearMonth currentMonth =
                    YearMonth.from(currentDate);

            if (!expectedMonth.equals(currentMonth)) {
                return false;
            }

            int expectedDay = Math.min(
                    anchorDay,
                    currentMonth.lengthOfMonth()
            );

            int actualDay = currentDate.getDayOfMonth();

            if (Math.abs(actualDay - expectedDay)
                    > MONTHLY_DATE_TOLERANCE_DAYS) {
                return false;
            }
        }

        return true;
    }

    private LocalDate calculateNextMonthlyDueDate(
            LocalDate firstPaymentDate,
            LocalDate lastPaymentDate) {

        int anchorDay = firstPaymentDate.getDayOfMonth();

        YearMonth nextMonth = YearMonth.from(lastPaymentDate)
                .plusMonths(1);

        int dueDay = Math.min(
                anchorDay,
                nextMonth.lengthOfMonth()
        );

        return nextMonth.atDay(dueDay);
    }

    private List<Long> calculateIntervals(List<Debit> debits) {

        List<Long> intervals = new ArrayList<>();

        for (int i = 1; i < debits.size(); i++) {

            long days = ChronoUnit.DAYS.between(
                    debits.get(i - 1).transactionDate(),
                    debits.get(i).transactionDate()
            );

            intervals.add(days);
        }

        return intervals;
    }

    private String classifyInterval(
            int medianInterval,
            List<Long> intervals) {

        String intervalType;

        if (medianInterval >= 6 && medianInterval <= 8) {
            intervalType = "WEEKLY";
        } else if (medianInterval >= 12 && medianInterval <= 16) {
            intervalType = "BIWEEKLY";
        } else {
            return null;
        }

        for (long interval : intervals) {

            boolean valid = switch (intervalType) {
                case "WEEKLY" ->
                        interval >= 6 && interval <= 8;

                case "BIWEEKLY" ->
                        interval >= 12 && interval <= 16;

                default -> false;
            };

            if (!valid) {
                return null;
            }
        }

        return intervalType;
    }

    private long calculateMeanAmount(List<Long> amounts) {

        BigDecimal total = BigDecimal.ZERO;

        for (long amount : amounts) {
            total = total.add(BigDecimal.valueOf(amount));
        }

        return total.divide(
                BigDecimal.valueOf(amounts.size()),
                0,
                RoundingMode.HALF_UP
        ).longValueExact();
    }

    private BigDecimal calculateAmountTolerance(
            List<Long> amounts,
            long meanAmount) {

        if (meanAmount <= 0) {
            return BigDecimal.valueOf(100);
        }

        BigDecimal mean = BigDecimal.valueOf(meanAmount);
        BigDecimal maximumDeviation = BigDecimal.ZERO;

        for (long amount : amounts) {

            BigDecimal difference = BigDecimal.valueOf(amount)
                    .subtract(mean)
                    .abs();

            if (difference.compareTo(maximumDeviation) > 0) {
                maximumDeviation = difference;
            }
        }

        return maximumDeviation
                .multiply(BigDecimal.valueOf(100))
                .divide(mean, 2, RoundingMode.HALF_UP);
    }

    private String mostCommonCategory(List<Debit> debits) {

        return debits.stream()
                .map(Debit::category)
                .filter(category ->
                        category != null && !category.isBlank()
                )
                .collect(Collectors.groupingBy(
                        Function.identity(),
                        TreeMap::new,
                        Collectors.counting()
                ))
                .entrySet()
                .stream()
                .max(
                        Comparator.<Map.Entry<String, Long>>comparingLong(
                                Map.Entry::getValue
                        ).thenComparing(
                                Map.Entry::getKey,
                                Comparator.reverseOrder()
                        )
                )
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private int median(List<Long> values) {

        List<Long> sorted = values.stream()
                .sorted()
                .toList();

        int middle = sorted.size() / 2;

        if (sorted.size() % 2 == 1) {
            return Math.toIntExact(sorted.get(middle));
        }

        long lower = sorted.get(middle - 1);
        long upper = sorted.get(middle);

        return Math.toIntExact(
                Math.round((lower + upper) / 2.0)
        );
    }

    public record Debit(
            LocalDate transactionDate,
            String description,
            long amountMinor,
            String category) {
    }

    public record RecurringBillResult(
            String normalizedMerchant,
            String category,
            String intervalType,
            long meanAmountMinor,
            BigDecimal amountTolerancePercent,
            int occurrences,
            LocalDate nextDueDate) {
    }
}
