
package com.runway.shared;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    @Test
    void shouldAddMoneyWithoutLosingMinorUnits() {
        Money first = Money.ofMinor(125050, "INR");
        Money second = Money.ofMinor(25050, "INR");

        Money result = first.add(second);

        assertThat(result.minorUnits()).isEqualTo(150100);
    }

    @Test
    void shouldSubtractMoneyCorrectly() {
        Money first = Money.ofMinor(100000, "INR");
        Money second = Money.ofMinor(25000, "INR");

        assertThat(first.subtract(second).minorUnits())
                .isEqualTo(75000);
    }

    @Test
    void shouldRejectDifferentCurrencies() {
        Money inr = Money.ofMinor(10000, "INR");
        Money usd = Money.ofMinor(10000, "USD");

        assertThatThrownBy(() -> inr.add(usd))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldConvertMajorUnitsCorrectly() {
        Money money = Money.ofMajor(
                new BigDecimal("1240.50"),
                "INR"
        );

        assertThat(money.minorUnits()).isEqualTo(124050);
    }

    @Test
    void shouldRejectUnrepresentableFractionalAmount() {
        assertThatThrownBy(() ->
                Money.ofMajor(
                        new BigDecimal("100.123"),
                        "INR"
                )
        ).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void shouldPreventIntegerOverflow() {
        Money first = Money.ofMinor(Long.MAX_VALUE, "INR");
        Money second = Money.ofMinor(1, "INR");

        assertThatThrownBy(() -> first.add(second))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void shouldFormatMoney() {
        Money money = Money.ofMinor(125050, "INR");

        assertThat(money.format(java.util.Locale.forLanguageTag("en-IN")))
                .contains("1,250.50");
    }
}
