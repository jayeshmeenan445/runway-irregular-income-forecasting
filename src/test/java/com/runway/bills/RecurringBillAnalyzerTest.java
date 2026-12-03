
package com.runway.bills;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.runway.categorize.MerchantNormalizer;

class RecurringBillAnalyzerTest {

    private RecurringBillAnalyzer analyzer;

    @BeforeEach
    void setUp() {
        analyzer = new RecurringBillAnalyzer(
                new MerchantNormalizer()
        );
    }

    @Test
    void detectsWeeklyRecurringBill() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-11-01", "Electricity bill", -10000),
                debit("2026-11-08", "Electricity bill", -10000),
                debit("2026-11-15", "Electricity bill", -10000)
        );

        var results = analyzer.analyze(debits);

        assertThat(results).hasSize(1);

        var result = results.getFirst();

        assertThat(result.normalizedMerchant())
                .isEqualTo("electricity bill");

        assertThat(result.intervalType())
                .isEqualTo("WEEKLY");

        assertThat(result.meanAmountMinor())
                .isEqualTo(10000);

        assertThat(result.occurrences())
                .isEqualTo(3);

        assertThat(result.nextDueDate())
                .isEqualTo(LocalDate.of(2026, 11, 22));
    }

    @Test
    void detectsBiweeklyRecurringBill() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-10-01", "Internet bill", -89900),
                debit("2026-10-15", "Internet bill", -89900),
                debit("2026-10-29", "Internet bill", -89900)
        );

        var results = analyzer.analyze(debits);

        assertThat(results).hasSize(1);

        assertThat(results.getFirst().intervalType())
                .isEqualTo("BIWEEKLY");

        assertThat(results.getFirst().nextDueDate())
                .isEqualTo(LocalDate.of(2026, 11, 12));
    }

    @Test
    void detectsMonthlyRecurringBill() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-01-01", "Rent payment", -850000),
                debit("2026-02-01", "Rent payment", -850000),
                debit("2026-03-01", "Rent payment", -850000)
        );

        var results = analyzer.analyze(debits);

        assertThat(results).hasSize(1);

        assertThat(results.getFirst().intervalType())
                .isEqualTo("MONTHLY");

        assertThat(results.getFirst().nextDueDate())
                .isEqualTo(LocalDate.of(2026, 4, 1));
    }

    @Test
    void ignoresMerchantWithFewerThanThreePayments() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-11-01", "Internet bill", -89900),
                debit("2026-12-01", "Internet bill", -89900)
        );

        assertThat(analyzer.analyze(debits)).isEmpty();
    }

    @Test
    void rejectsIrregularPaymentIntervals() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-11-01", "Internet bill", -89900),
                debit("2026-11-08", "Internet bill", -89900),
                debit("2026-11-22", "Internet bill", -89900)
        );

        assertThat(analyzer.analyze(debits)).isEmpty();
    }

    @Test
    void rejectsAmountsOutsideTenPercentTolerance() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-11-01", "Internet bill", -10000),
                debit("2026-11-08", "Internet bill", -10000),
                debit("2026-11-15", "Internet bill", -13000)
        );

        assertThat(analyzer.analyze(debits)).isEmpty();
    }

    @Test
    void acceptsAmountsWithinTenPercentTolerance() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-11-01", "Internet bill", -10000),
                debit("2026-11-08", "Internet bill", -10500),
                debit("2026-11-15", "Internet bill", -9500)
        );

        var results = analyzer.analyze(debits);

        assertThat(results).hasSize(1);

        assertThat(results.getFirst().meanAmountMinor())
                .isEqualTo(10000);

        assertThat(results.getFirst().amountTolerancePercent())
                .isEqualByComparingTo("5.00");
    }

    @Test
    void ignoresCreditsAndKeepsDebitTransactions() {

        List<RecurringBillAnalyzer.Debit> transactions = List.of(
                debit("2026-11-01", "Internet bill", -89900),
                debit("2026-11-08", "Internet bill", -89900),
                debit("2026-11-15", "Internet bill", -89900),
                debit("2026-11-22", "Internet bill", 50000)
        );

        var results = analyzer.analyze(transactions);

        assertThat(results).hasSize(1);

        assertThat(results.getFirst().occurrences())
                .isEqualTo(3);
    }

    @Test
    void keepsDifferentMerchantsSeparate() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-11-01", "Electricity bill", -10000),
                debit("2026-11-08", "Electricity bill", -10000),
                debit("2026-11-15", "Electricity bill", -10000),

                debit("2026-11-01", "Internet bill", -20000),
                debit("2026-11-08", "Internet bill", -20000),
                debit("2026-11-15", "Internet bill", -20000)
        );

        var results = analyzer.analyze(debits);

        assertThat(results).hasSize(2);

        assertThat(results)
                .extracting(
                        RecurringBillAnalyzer.RecurringBillResult
                                ::normalizedMerchant
                )
                .containsExactly(
                        "electricity bill",
                        "internet bill"
                );
    }

    @Test
    void returnsEmptyForNullOrEmptyInput() {

        assertThat(analyzer.analyze(null)).isEmpty();
        assertThat(analyzer.analyze(List.of())).isEmpty();
    }

    @Test
    void ignoresInvalidTransactions() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                new RecurringBillAnalyzer.Debit(
                        null,
                        "Internet bill",
                        -89900,
                        "Bills & Utilities"
                ),
                new RecurringBillAnalyzer.Debit(
                        LocalDate.of(2026, 11, 1),
                        null,
                        -89900,
                        "Bills & Utilities"
                ),
                new RecurringBillAnalyzer.Debit(
                        LocalDate.of(2026, 11, 8),
                        "Internet bill",
                        Long.MIN_VALUE,
                        "Bills & Utilities"
                )
        );

        assertThat(analyzer.analyze(debits)).isEmpty();
    }

    @Test
    void returnsMostCommonCategory() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                new RecurringBillAnalyzer.Debit(
                        LocalDate.of(2026, 11, 1),
                        "Internet bill",
                        -89900,
                        "Bills & Utilities"
                ),
                new RecurringBillAnalyzer.Debit(
                        LocalDate.of(2026, 11, 8),
                        "Internet bill",
                        -89900,
                        "Bills & Utilities"
                ),
                new RecurringBillAnalyzer.Debit(
                        LocalDate.of(2026, 11, 15),
                        "Internet bill",
                        -89900,
                        "Utilities"
                )
        );

        var results = analyzer.analyze(debits);

        assertThat(results).hasSize(1);

        assertThat(results.getFirst().category())
                .isEqualTo("Bills & Utilities");
    }

    @Test
    void detectsMonthlyBillWithSlightDateVariations() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-01-01", "Internet bill", -89900),
                debit("2026-02-03", "Internet bill", -89900),
                debit("2026-03-02", "Internet bill", -89900)
        );

        var results = analyzer.analyze(debits);

        assertThat(results).hasSize(1);

        assertThat(results.getFirst().intervalType())
                .isEqualTo("MONTHLY");

        assertThat(results.getFirst().nextDueDate())
                .isEqualTo(LocalDate.of(2026, 4, 1));
    }

    @Test
    void groupsSimilarMerchantDescriptionsWhenNormalizedEqually() {

        List<RecurringBillAnalyzer.Debit> debits = List.of(
                debit("2026-11-01", "Netflix", -49900),
                debit("2026-11-08", "Netflix payment", -49900),
                debit("2026-11-15", "Netflix", -49900)
        );

        var results = analyzer.analyze(debits);

        assertThat(results).hasSize(1);
    }

    private RecurringBillAnalyzer.Debit debit(
            String date,
            String description,
            long amountMinor) {

        return new RecurringBillAnalyzer.Debit(
                LocalDate.parse(date),
                description,
                amountMinor,
                "Bills & Utilities"
        );
    }
}
