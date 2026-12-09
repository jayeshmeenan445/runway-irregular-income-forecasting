package com.runway.income;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.runway.categorize.MerchantNormalizer;

class IncomeStreamAnalyzerTest {

    private IncomeStreamAnalyzer analyzer;

    @BeforeEach
    void setUp() {
        analyzer = new IncomeStreamAnalyzer(
                new MerchantNormalizer()
        );
    }

    @Test
    void shouldDetectMonthlyIncomeStream() {

        List<IncomeStreamAnalyzer.Credit> credits = List.of(
                credit("2025-01-01", "Acme", 12000),
                credit("2025-01-31", "Acme", 12000),
                credit("2025-03-02", "Acme", 12000)
        );

        List<IncomeStreamAnalyzer.IncomeStreamResult> results =
                analyzer.analyze(credits);

        assertThat(results).hasSize(1);

        IncomeStreamAnalyzer.IncomeStreamResult result =
                results.getFirst();

        assertThat(result.cadenceDays()).isEqualTo(30);
        assertThat(result.meanAmountMinor()).isEqualTo(12000);
        assertThat(result.coefficientVariation()).isEqualTo(0.0);
        assertThat(result.meanLatenessDays()).isEqualTo(0.0);
        assertThat(result.reliabilityScore()).isEqualTo(85);
        assertThat(result.occurrences()).isEqualTo(3);
        assertThat(result.expectedNextDate())
                .isEqualTo(LocalDate.of(2025, 4, 1));
    }

    @Test
    void shouldGroupCreditsFromSameNormalizedPayer() {

        List<IncomeStreamAnalyzer.Credit> credits = List.of(
                credit("2025-01-01", "Acme UPI Payment", 10000),
                credit("2025-01-31", "Acme Payment", 10000),
                credit("2025-03-02", "Acme Transfer", 10000)
        );

        List<IncomeStreamAnalyzer.IncomeStreamResult> results =
                analyzer.analyze(credits);

        assertThat(results).hasSize(1);
        assertThat(results.getFirst().occurrences()).isEqualTo(3);
    }

    @Test
    void shouldIgnoreDebitsAndInvalidTransactions() {

        List<IncomeStreamAnalyzer.Credit> credits = List.of(
                credit("2025-01-01", "Acme", 10000),
                credit("2025-01-31", "Acme", 10000),
                credit("2025-03-02", "Acme", -5000),
                new IncomeStreamAnalyzer.Credit(
                        LocalDate.of(2025, 4, 1),
                        "Acme",
                        0
                ),
                new IncomeStreamAnalyzer.Credit(
                        null,
                        "Acme",
                        10000
                )
        );

        List<IncomeStreamAnalyzer.IncomeStreamResult> results =
                analyzer.analyze(credits);

        assertThat(results).hasSize(1);
        assertThat(results.getFirst().occurrences()).isEqualTo(2);
        assertThat(results.getFirst().meanAmountMinor())
                .isEqualTo(10000);
    }

    @Test
    void shouldNotDetectStreamWithOnlyOnePayment() {

        List<IncomeStreamAnalyzer.Credit> credits = List.of(
                credit("2025-01-01", "Acme", 10000)
        );

        assertThat(analyzer.analyze(credits)).isEmpty();
    }

    @Test
    void shouldKeepDifferentPayersSeparate() {

        List<IncomeStreamAnalyzer.Credit> credits = List.of(
                credit("2025-01-01", "Acme", 10000),
                credit("2025-01-31", "Acme", 10000),
                credit("2025-01-01", "Beta Ltd", 20000),
                credit("2025-01-31", "Beta Ltd", 20000)
        );

        List<IncomeStreamAnalyzer.IncomeStreamResult> results =
                analyzer.analyze(credits);

        assertThat(results).hasSize(2);
        assertThat(results)
                .extracting(
                        IncomeStreamAnalyzer.IncomeStreamResult::meanAmountMinor
                )
                .containsExactlyInAnyOrder(10000L, 20000L);
    }

    @Test
    void shouldReturnEmptyForNullOrEmptyInput() {

        assertThat(analyzer.analyze(null)).isEmpty();
        assertThat(analyzer.analyze(List.of())).isEmpty();
    }

    private IncomeStreamAnalyzer.Credit credit(
            String date,
            String description,
            long amountMinor) {

        return new IncomeStreamAnalyzer.Credit(
                LocalDate.parse(date),
                description,
                amountMinor
        );
    }
    @Test
void shouldReturnSamePayerKeyUsedByIncomeGrouping() {
    assertThat(analyzer.normalizedPayerKey("Acme UPI Payment"))
            .contains("acme");

    assertThat(analyzer.normalizedPayerKey("Project A payment"))
            .contains("project a");

    assertThat(analyzer.normalizedPayerKey("Project A transfer"))
            .contains("project a");
}

@Test
void shouldNotReturnPayerKeyForOpeningBalanceOrInvalidDescription() {
    assertThat(analyzer.normalizedPayerKey("Opening Balance"))
            .isEmpty();

    assertThat(analyzer.normalizedPayerKey("Opening Balance Adjustment"))
            .isEmpty();

    assertThat(analyzer.normalizedPayerKey(null))
            .isEmpty();

    assertThat(analyzer.normalizedPayerKey("UPI 123456"))
            .isEmpty();
}
@Test
void shouldMatchHistoricalSampleKeyWithAcceptedIncomeStreamPayer() {

    List<IncomeStreamAnalyzer.Credit> credits = List.of(
            credit("2025-01-01", "Acme UPI Payment", 10000),
            credit("2025-01-31", "Acme Payment", 10000),
            credit("2025-01-01", "Project A payment", 20000),
            credit("2025-01-31", "Project A transfer", 20000)
    );

    List<IncomeStreamAnalyzer.IncomeStreamResult> results =
            analyzer.analyze(credits);

    assertThat(results).hasSize(2);

    for (IncomeStreamAnalyzer.IncomeStreamResult result : results) {
        assertThat(analyzer.normalizedPayerKey(
                result.normalizedPayer()))
                .contains(result.normalizedPayer());
    }

    assertThat(results)
            .extracting(
                    IncomeStreamAnalyzer.IncomeStreamResult::normalizedPayer)
            .containsExactlyInAnyOrder("acme", "project a");
}
}