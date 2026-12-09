package com.runway.income;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.runway.categorize.MerchantNormalizer;

@Component
public class IncomeStreamAnalyzer {

    private static final Pattern PROJECT_IDENTIFIER =
            Pattern.compile("\\bproject\\s+([a-z0-9]+)\\b");

    private final MerchantNormalizerAdapter normalizer;

    public IncomeStreamAnalyzer(MerchantNormalizer normalizer) {
        this.normalizer = normalizer::normalize;
    }

    /**
     * Backward-compatible method.
     * Returns income results without proposal metadata.
     */
    public List<IncomeStreamResult> analyze(List<Credit> credits) {

        return analyzeProposals(credits).stream()
                .map(IncomeStreamProposal::toIncomeStreamResult)
                .toList();
    }

    /**
     * Groups credits using exact normalized descriptions or
     * an explicitly shared project identifier.
     *
     * Results are proposals. They must be reviewed before
     * being accepted as confirmed income streams.
     */
    public List<IncomeStreamProposal> analyzeProposals(
            List<Credit> credits) {

        if (credits == null || credits.isEmpty()) {
            return List.of();
        }

        Map<String, List<Credit>> grouped = new TreeMap<>();
        Map<String, MatchMetadata> metadata = new TreeMap<>();

        for (Credit credit : credits) {

            if (!isValidCredit(credit)) {
                continue;
            }

            String normalized = normalizer.normalize(
                    credit.description()
            );

            if (normalized == null || normalized.isBlank()) {
                continue;
            }

            if (isOpeningBalance(normalized)) {
                continue;
            }

            MatchMetadata match = identify(normalized);

            grouped.computeIfAbsent(
                    match.groupKey(),
                    ignored -> new ArrayList<>()
            ).add(credit);

            metadata.putIfAbsent(
                    match.groupKey(),
                    match
            );
        }

        List<IncomeStreamProposal> proposals =
                new ArrayList<>();

        for (Map.Entry<String, List<Credit>> entry
                : grouped.entrySet()) {

            MatchMetadata match = metadata.get(entry.getKey());

            analyzeGroup(
                    match,
                    entry.getValue()
            ).ifPresent(proposals::add);
        }

        return List.copyOf(proposals);
    }

    private boolean isValidCredit(Credit credit) {

        return credit != null
                && credit.description() != null
                && !credit.description().isBlank()
                && credit.transactionDate() != null
                && credit.amountMinor() > 0;
    }

    private boolean isOpeningBalance(String normalized) {

        return normalized.equals("opening balance")
                || normalized.startsWith("opening balance ");
    }

    private MatchMetadata identify(String normalized) {

        Matcher matcher = PROJECT_IDENTIFIER.matcher(normalized);

        if (matcher.find()) {

            String identifier = matcher.group(1);

            return new MatchMetadata(
                    "project " + identifier,
                    "project " + identifier,
                    90,
                    "Descriptions share the project identifier: Project "
                            + identifier
            );
        }

        return new MatchMetadata(
                normalized,
                normalized,
                100,
                "Exact normalized payer description"
        );
    }

    private java.util.Optional<IncomeStreamProposal> analyzeGroup(
            MatchMetadata match,
            List<Credit> credits) {

        if (credits.size() < 2) {
            return java.util.Optional.empty();
        }

        List<Credit> sorted = credits.stream()
                .sorted(
                        Comparator.comparing(Credit::transactionDate)
                                .thenComparing(Credit::description)
                )
                .toList();

        List<Long> intervals = new ArrayList<>();

        for (int i = 1; i < sorted.size(); i++) {

            long days = ChronoUnit.DAYS.between(
                    sorted.get(i - 1).transactionDate(),
                    sorted.get(i).transactionDate()
            );

            if (days > 0) {
                intervals.add(days);
            }
        }

        if (intervals.isEmpty()) {
            return java.util.Optional.empty();
        }

        int cadenceDays = medianLong(intervals);

        if (cadenceDays <= 0) {
            return java.util.Optional.empty();
        }

        long meanAmount = calculateMeanAmount(sorted);

        double coefficientVariation =
                calculateCoefficientVariation(
                        sorted,
                        meanAmount
                );

        double meanLateness = calculateMeanLateness(
                sorted,
                cadenceDays
        );

        int reliability = calculateReliability(
                coefficientVariation,
                meanLateness,
                sorted.size()
        );

        LocalDate expectedNextDate =
                sorted.getLast().transactionDate()
                        .plusDays(cadenceDays);

        IncomeStreamResult result = new IncomeStreamResult(
                match.normalizedPayer(),
                cadenceDays,
                meanAmount,
                coefficientVariation,
                meanLateness,
                reliability,
                sorted.size(),
                expectedNextDate
        );

        return java.util.Optional.of(
                new IncomeStreamProposal(
                        result.normalizedPayer(),
                        match.confidenceScore(),
                        match.matchReason(),
                        result.cadenceDays(),
                        result.meanAmountMinor(),
                        result.coefficientVariation(),
                        result.meanLatenessDays(),
                        result.reliabilityScore(),
                        result.occurrences(),
                        result.expectedNextDate()
                )
        );
    }

    private long calculateMeanAmount(List<Credit> credits) {

        BigDecimal total = BigDecimal.ZERO;

        for (Credit credit : credits) {
            total = total.add(
                    BigDecimal.valueOf(credit.amountMinor())
            );
        }

        return total.divide(
                BigDecimal.valueOf(credits.size()),
                0,
                RoundingMode.HALF_UP
        ).longValueExact();
    }

    private double calculateCoefficientVariation(
            List<Credit> credits,
            long meanAmount) {

        if (meanAmount <= 0 || credits.size() < 2) {
            return 1.0;
        }

        double mean = meanAmount;
        double squaredDifferenceTotal = 0.0;

        for (Credit credit : credits) {

            double difference = credit.amountMinor() - mean;

            squaredDifferenceTotal += difference * difference;
        }

        double variance =
                squaredDifferenceTotal / credits.size();

        return Math.sqrt(variance) / mean;
    }

    private double calculateMeanLateness(
            List<Credit> credits,
            int cadenceDays) {

        if (credits.size() < 2) {
            return 0.0;
        }

        LocalDate firstPayment =
                credits.getFirst().transactionDate();

        double totalLateness = 0.0;

        for (int i = 1; i < credits.size(); i++) {

            LocalDate expectedDate = firstPayment.plusDays(
                    (long) cadenceDays * i
            );

            LocalDate actualDate =
                    credits.get(i).transactionDate();

            long lateness = ChronoUnit.DAYS.between(
                    expectedDate,
                    actualDate
            );

            totalLateness += Math.max(0, lateness);
        }

        return totalLateness / (credits.size() - 1);
    }

    private int calculateReliability(
            double coefficientVariation,
            double meanLateness,
            int occurrences) {

        double score = 100.0 * (
                0.4 * (1.0 - Math.min(
                        coefficientVariation, 1.0
                ))
                +
                0.3 * (1.0 - Math.min(
                        meanLateness / 14.0, 1.0
                ))
                +
                0.3 * Math.min(
                        occurrences / 6.0, 1.0
                )
        );

        return (int) Math.round(
                Math.max(0.0, Math.min(100.0, score))
        );
    }

    private int medianLong(List<Long> values) {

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

    private record MatchMetadata(
            String groupKey,
            String normalizedPayer,
            int confidenceScore,
            String matchReason) {
    }

    public record Credit(
            LocalDate transactionDate,
            String description,
            long amountMinor) {
    }

    public record IncomeStreamResult(
            String normalizedPayer,
            int cadenceDays,
            long meanAmountMinor,
            double coefficientVariation,
            double meanLatenessDays,
            int reliabilityScore,
            int occurrences,
            LocalDate expectedNextDate) {
    }
    /**
 * Returns the same normalized payer key used by income detection.
 * Empty descriptions and opening-balance entries are not valid income payers.
 */
public Optional<String> normalizedPayerKey(String description) {
    String normalized = normalizer.normalize(description);

    if (normalized == null || normalized.isBlank() || isOpeningBalance(normalized)) {
        return Optional.empty();
    }

    return Optional.of(identify(normalized).normalizedPayer());
}

    public record IncomeStreamProposal(
            String normalizedPayer,
            int confidenceScore,
            String matchReason,
            int cadenceDays,
            long meanAmountMinor,
            double coefficientVariation,
            double meanLatenessDays,
            int reliabilityScore,
            int occurrences,
            LocalDate expectedNextDate) {

        public IncomeStreamResult toIncomeStreamResult() {

            return new IncomeStreamResult(
                    normalizedPayer,
                    cadenceDays,
                    meanAmountMinor,
                    coefficientVariation,
                    meanLatenessDays,
                    reliabilityScore,
                    occurrences,
                    expectedNextDate
            );
        }
    }

    @FunctionalInterface
    private interface MerchantNormalizerAdapter {
        String normalize(String value);
    }
}