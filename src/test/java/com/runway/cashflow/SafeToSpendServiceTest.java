package com.runway.cashflow;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.Test;

import com.runway.cashflow.SafeToSpendService.UpcomingBill;

class SafeToSpendServiceTest {

    @Test
    void calculatesTaxSetAsideUsingMinorUnits() {
        long tax = SafeToSpendService.calculateTaxSetAside(
                100_000L,
                new BigDecimal("10.00"));

        assertThat(tax).isEqualTo(10_000L);
    }

    @Test
    void roundsTaxSetAsideHalfUpToMinorUnit() {
        long tax = SafeToSpendService.calculateTaxSetAside(
                101L,
                new BigDecimal("0.50"));

        assertThat(tax).isEqualTo(1L);
    }

    @Test
    void zeroTaxRateProducesZeroSetAside() {
        long tax = SafeToSpendService.calculateTaxSetAside(
                50_000L,
                BigDecimal.ZERO);

        assertThat(tax).isZero();
    }

    @Test
    void rejectsInvalidTaxInputs() {
        assertThatThrownBy(() ->
                SafeToSpendService.calculateTaxSetAside(
                        100L,
                        new BigDecimal("101")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                SafeToSpendService.calculateTaxSetAside(
                        -100L,
                        BigDecimal.TEN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sumsAllUpcomingBillOccurrences() {
        List<UpcomingBill> bills = List.of(
                new UpcomingBill(
                        "weekly rent",
                        LocalDate.of(2026, 12, 8),
                        5_000L),
                new UpcomingBill(
                        "monthly subscription",
                        LocalDate.of(2026, 12, 15),
                        1_000L),
                new UpcomingBill(
                        "weekly rent",
                        LocalDate.of(2026, 12, 15),
                        5_000L));

        assertThat(SafeToSpendService.sumBills(bills))
                .isEqualTo(11_000L);
    }

    @Test
    void detectsBillSumOverflow() {
        List<UpcomingBill> bills = List.of(
                new UpcomingBill(
                        "first",
                        LocalDate.of(2026, 12, 8),
                        Long.MAX_VALUE),
                new UpcomingBill(
                        "second",
                        LocalDate.of(2026, 12, 9),
                        1L));

        assertThatThrownBy(() ->
                SafeToSpendService.sumBills(bills))
                .isInstanceOf(ArithmeticException.class);
    }
}