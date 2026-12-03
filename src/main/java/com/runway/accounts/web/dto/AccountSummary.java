
package com.runway.accounts.web.dto;

import java.time.LocalDate;

public record AccountSummary(
        String name,
        String currencyCode,
        String openingBalance,
        LocalDate openedOn
) {
}
