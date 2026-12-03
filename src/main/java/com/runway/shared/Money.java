
package com.runway.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Locale;
import java.util.Objects;

public record Money(long minorUnits, String currencyCode) {

    public Money {
        Objects.requireNonNull(currencyCode, "Currency is required");

        currencyCode = currencyCode.toUpperCase(Locale.ROOT);

        Currency currency = Currency.getInstance(currencyCode);

        if (currency.getDefaultFractionDigits() < 0) {
            throw new IllegalArgumentException(
                    "Unsupported currency fraction digits"
            );
        }
    }

    public static Money zero(String currencyCode) {
        return new Money(0L, currencyCode);
    }

    public static Money ofMinor(long minorUnits, String currencyCode) {
        return new Money(minorUnits, currencyCode);
    }

    public static Money ofMajor(
            BigDecimal majorUnits,
            String currencyCode
    ) {
        Objects.requireNonNull(majorUnits);

        Currency currency = Currency.getInstance(currencyCode);

        int fractionDigits = currency.getDefaultFractionDigits();

        BigDecimal minor = majorUnits
                .movePointRight(fractionDigits)
                .setScale(0, RoundingMode.UNNECESSARY);

        return new Money(minor.longValueExact(), currencyCode);
    }

    public Money add(Money other) {
        requireSameCurrency(other);

        return new Money(
                Math.addExact(minorUnits, other.minorUnits),
                currencyCode
        );
    }

    public Money subtract(Money other) {
        requireSameCurrency(other);

        return new Money(
                Math.subtractExact(minorUnits, other.minorUnits),
                currencyCode
        );
    }

    public Money negate() {
        return new Money(
                Math.negateExact(minorUnits),
                currencyCode
        );
    }

    public Money abs() {
        return new Money(
                Math.absExact(minorUnits),
                currencyCode
        );
    }

    public boolean isPositive() {
        return minorUnits > 0;
    }

    public boolean isNegative() {
        return minorUnits < 0;
    }

    public boolean isZero() {
        return minorUnits == 0;
    }

    public BigDecimal toMajorUnits() {
        int digits = Currency.getInstance(currencyCode)
                .getDefaultFractionDigits();

        return BigDecimal.valueOf(minorUnits, digits);
    }

    public String format(Locale locale) {
        NumberFormat formatter =
                NumberFormat.getCurrencyInstance(locale);

        formatter.setCurrency(Currency.getInstance(currencyCode));

        return formatter.format(toMajorUnits());
    }

    private void requireSameCurrency(Money other) {
        Objects.requireNonNull(other);

        if (!currencyCode.equals(other.currencyCode)) {
            throw new IllegalArgumentException(
                    "Currency mismatch: "
                            + currencyCode
                            + " and "
                            + other.currencyCode
            );
        }
    }
}
