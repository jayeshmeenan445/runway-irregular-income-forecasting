
package com.runway.shared;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.LongRange;

import static org.assertj.core.api.Assertions.assertThat;

class MoneyProperties {

    @Property(tries = 500)
    void convertingMinorUnitsToMajorAndBackPreservesValue(
            @ForAll
            @LongRange(
                min = -1000000000000L,
                max = 1000000000000L
            )
            long minorUnits
    ) {
        Money original = Money.ofMinor(minorUnits, "INR");

        Money restored = Money.ofMajor(
                original.toMajorUnits(),
                "INR"
        );

        assertThat(restored).isEqualTo(original);
    }

    @Property(tries = 500)
    void addingZeroDoesNotChangeMoney(
            @ForAll
            @LongRange(
                min = -1000000000000L,
                max = 1000000000000L
            )
            long minorUnits
    ) {
        Money original = Money.ofMinor(minorUnits, "INR");

        Money result = original.add(Money.zero("INR"));

        assertThat(result).isEqualTo(original);
    }
}
