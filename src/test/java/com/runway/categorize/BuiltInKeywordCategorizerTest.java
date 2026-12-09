
package com.runway.categorize;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BuiltInKeywordCategorizerTest {

    private BuiltInKeywordCategorizer categorizer;

    @BeforeEach
    void setUp() {
        categorizer = new BuiltInKeywordCategorizer();
    }

    @Test
    void categorizesFoodAndDining() {
        assertEquals(
                Optional.of("Food & Dining"),
                categorizer.categorize("Swiggy restaurant payment")
        );
    }

    @Test
    void categorizesGroceries() {
        assertEquals(
                Optional.of("Groceries"),
                categorizer.categorize("Supermarket purchase")
        );
    }

    @Test
    void categorizesTransport() {
        assertEquals(
                Optional.of("Transport"),
                categorizer.categorize("Uber cab payment")
        );
    }

    @Test
    void categorizesBillsAndUtilities() {
        assertEquals(
                Optional.of("Bills & Utilities"),
                categorizer.categorize("Electricity bill payment")
        );
    }

    @Test
    void categorizesHousing() {
        assertEquals(
                Optional.of("Housing"),
                categorizer.categorize("Apartment rent payment")
        );
    }

    @Test
    void categorizesHealthcare() {
        assertEquals(
                Optional.of("Healthcare"),
                categorizer.categorize("Pharmacy purchase")
        );
    }

    @Test
    void categorizesIncome() {
        assertEquals(
                Optional.of("Income"),
                categorizer.categorize("Client payment received")
        );
    }

    @Test
    void returnsEmptyForUnknownDescription() {
        assertEquals(
                Optional.empty(),
                categorizer.categorize("XYZ random transaction")
        );
    }

    @Test
    void returnsEmptyForBlankDescription() {
        assertEquals(
                Optional.empty(),
                categorizer.categorize(" ")
        );
    }

    @Test
    void returnsEmptyForNullDescription() {
        assertEquals(
                Optional.empty(),
                categorizer.categorize(null)
        );
    }

    @Test
    void categorizesTransferDescriptions() {
        assertEquals(
                Optional.of("Transfers"),
                categorizer.categorize("UPI transfer payment")
        );
    }

    @Test
    void doesNotCategorizeOpeningBalanceAsIncomeOrExpense() {
        assertEquals(
                Optional.empty(),
                categorizer.categorize("Opening balance")
        );
    }

    @Test
    void doesNotCategorizeInitialAccountBalance() {
        assertEquals(
                Optional.empty(),
                categorizer.categorize("Initial account balance")
        );
    }

    @Test
    void doesNotCategorizeOpeningBalanceWithAccountReference() {
        assertEquals(
                Optional.empty(),
                categorizer.categorize("Opening balance Main Savings")
        );
    }
}
