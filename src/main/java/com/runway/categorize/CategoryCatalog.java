package com.runway.categorize;

import java.util.List;

public final class CategoryCatalog {

    private CategoryCatalog() {
    }

    public static final String UNCATEGORIZED = "Uncategorized";

    private static final List<String> BUILT_IN_CATEGORIES = List.of(
            "Food & Dining",
            "Groceries",
            "Transport",
            "Shopping",
            "Bills & Utilities",
            "Housing",
            "Healthcare",
            "Education",
            "Entertainment",
            "Travel",
            "Personal Care",
            "Subscriptions",
            "Income",
            "Transfers",
            "Fees & Charges",
            "Other"
    );

    public static List<String> getAll() {
        return BUILT_IN_CATEGORIES;
    }

    public static boolean isBuiltIn(String category) {
        return category != null
                && BUILT_IN_CATEGORIES.contains(category);
    }
}