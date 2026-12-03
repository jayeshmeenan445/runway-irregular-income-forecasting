
package com.runway.leaks;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.runway.categorize.MerchantNormalizer;

class LeakFinderAnalyzerTest {

    private LeakFinderAnalyzer analyzer;

    @BeforeEach
    void setUp() {
        analyzer = new LeakFinderAnalyzer(new MerchantNormalizer());
    }

    @Test
    void shouldDetectBankFees() {

        var transactions = List.of(
                transaction("2026-11-01", "Bank service fee",
                        "Fees & Charges", -15000)
        );

        var result = analyzer.analyze(transactions);

        assertEquals(1, result.leaks().size());
        assertEquals(
                LeakFinderAnalyzer.LeakType.BANK_FEE,
                result.leaks().getFirst().type()
        );
        assertEquals(15000, result.leaks().getFirst().amountMinor());
    }

    @Test
    void shouldDetectDuplicateSubscriptionCharges() {

        var transactions = List.of(
                transaction("2026-11-01", "Netflix subscription",
                        "Subscriptions", -49900),
                transaction("2026-11-05", "Netflix subscription",
                        "Subscriptions", -49900)
        );

        var result = analyzer.analyze(transactions);

        assertEquals(1, result.leaks().size());
        assertEquals(
                LeakFinderAnalyzer.LeakType.DUPLICATE_SUBSCRIPTION,
                result.leaks().getFirst().type()
        );
    }

    @Test
    void shouldDetectSubscriptionPriceIncreaseOfAtLeastFivePercent() {

        var transactions = List.of(
                transaction("2026-10-01", "Netflix subscription",
                        "Subscriptions", -10000),
                transaction("2026-11-01", "Netflix subscription",
                        "Subscriptions", -11000)
        );

        var result = analyzer.analyze(transactions);

        var leak = result.leaks().stream()
                .filter(item -> item.type()
                        == LeakFinderAnalyzer.LeakType.SUBSCRIPTION_PRICE_INCREASE)
                .findFirst()
                .orElseThrow();

        assertEquals(1000, leak.amountMinor());
        assertTrue(leak.explanation().contains("10.00%"));
    }

    @Test
    void shouldNotDetectPriceIncreaseBelowFivePercent() {

        var transactions = List.of(
                transaction("2026-10-01", "Netflix subscription",
                        "Subscriptions", -10000),
                transaction("2026-11-01", "Netflix subscription",
                        "Subscriptions", -10400)
        );

        var result = analyzer.analyze(transactions);

        assertTrue(result.leaks().stream()
                .noneMatch(item -> item.type()
                        == LeakFinderAnalyzer.LeakType.SUBSCRIPTION_PRICE_INCREASE));
    }

    @Test
    void shouldIgnoreCredits() {

        var transactions = List.of(
                transaction("2026-11-01", "Netflix subscription",
                        "Subscriptions", 49900),
                transaction("2026-11-05", "Bank service fee",
                        "Fees & Charges", 15000)
        );

        var result = analyzer.analyze(transactions);

        assertTrue(result.leaks().isEmpty());
        assertEquals(0, result.annualAvoidableAmountMinor());
    }

    @Test
    void shouldIgnoreOrdinaryTransactions() {

        var transactions = List.of(
                transaction("2026-11-01", "Groceries",
                        "Groceries", -120000),
                transaction("2026-11-05", "Fuel station",
                        "Transport", -80000)
        );

        var result = analyzer.analyze(transactions);

        assertTrue(result.leaks().isEmpty());
    }

    @Test
void shouldNotDoubleCountDuplicateSubscriptionAmounts() {

    var transactions = List.of(
            transaction("2026-11-01", "Netflix subscription",
                    "Subscriptions", -49900),
            transaction("2026-11-03", "Netflix subscription",
                    "Subscriptions", -49900),
            transaction("2026-11-05", "Netflix subscription",
                    "Subscriptions", -49900)
    );

    var result = analyzer.analyze(transactions);

    long expectedAnnualAmount =
            2L * 49900L * 365L / 5L;

    assertEquals(
            expectedAnnualAmount,
            result.annualAvoidableAmountMinor()
    );
}

    @Test
    void shouldHandleEmptyInput() {

        var result = analyzer.analyze(List.of());

        assertTrue(result.leaks().isEmpty());
        assertEquals(0, result.annualAvoidableAmountMinor());
    }

    private LeakFinderAnalyzer.Transaction transaction(
            String date,
            String description,
            String category,
            long amountMinor) {

        return new LeakFinderAnalyzer.Transaction(
                LocalDate.parse(date),
                description,
                category,
                amountMinor
        );
    }
}
