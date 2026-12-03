
package com.runway.accounts.web.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public record AccountForm(

        @NotBlank(message = "Account name is required")
        @Size(max = 100, message = "Account name cannot exceed 100 characters")
        String name,

        @NotBlank(message = "Currency code is required")
        @Pattern(
                regexp = "[A-Za-z]{3}",
                message = "Enter a three-letter currency code, such as INR"
        )
        String currencyCode,

        @NotNull(message = "Opening balance is required")
        @Digits(
                integer = 15,
                fraction = 3,
                message = "Enter a valid amount with up to 3 decimal places"
        )
        BigDecimal openingBalance,

        @NotNull(message = "Opening date is required")
        LocalDate openedOn
) {
}
