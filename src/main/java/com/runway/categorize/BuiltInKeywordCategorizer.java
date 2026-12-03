package com.runway.categorize;

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Component;

@Component
public class BuiltInKeywordCategorizer {

    private final Map<String, List<String>> categoryKeywords =
            new LinkedHashMap<>();

    public BuiltInKeywordCategorizer() {

        categoryKeywords.put("Food & Dining", List.of(
                "swiggy", "zomato", "restaurant", "cafe",
                "food delivery", "dominos", "pizza"
        ));

        categoryKeywords.put("Groceries", List.of(
                "grocery", "supermarket", "vegetables",
                "fruits", "dairy", "groceries"
        ));

        categoryKeywords.put("Transport", List.of(
                "uber", "ola", "taxi", "cab", "metro",
                "fuel station", "petrol", "diesel",
                "parking", "toll"
        ));

        categoryKeywords.put("Shopping", List.of(
                "amazon", "flipkart", "clothing store",
                "electronics store", "retail store"
        ));

        categoryKeywords.put("Bills & Utilities", List.of(
                "electricity", "water bill", "internet bill",
                "broadband", "mobile recharge", "gas bill"
        ));

        categoryKeywords.put("Housing", List.of(
                "house rent", "apartment rent",
                "landlord", "property maintenance"
        ));

        categoryKeywords.put("Healthcare", List.of(
                "pharmacy", "hospital", "medical clinic",
                "doctor consultation", "medical store"
        ));

        categoryKeywords.put("Education", List.of(
                "tuition", "school fees", "university",
                "education books", "online course"
        ));

        categoryKeywords.put("Entertainment", List.of(
                "cinema", "movie tickets", "concert",
                "video game"
        ));

        categoryKeywords.put("Travel", List.of(
                "flight booking", "hotel booking",
                "train ticket", "holiday travel"
        ));

        categoryKeywords.put("Personal Care", List.of(
                "salon", "barber", "beauty service", "spa"
        ));

        categoryKeywords.put("Subscriptions", List.of(
                "netflix", "spotify", "subscription",
                "monthly membership", "software subscription"
        ));

        categoryKeywords.put("Income", List.of(
                "monthly salary", "salary received",
                "freelance income", "client payment",
                "invoice received"
        ));

        categoryKeywords.put("Transfers", List.of(
                "bank transfer", "upi transfer",
                "wallet transfer", "account transfer"
        ));

        categoryKeywords.put("Fees & Charges", List.of(
                "bank service fee", "atm withdrawal fee",
                "late payment fee", "overdraft fee"
        ));
    }

    public Optional<String> categorize(String description) {

        if (description == null || description.isBlank()) {
            return Optional.empty();
        }

        String searchableText = " " + normalize(description) + " ";

        if (searchableText.isBlank()) {
            return Optional.empty();
        }

        for (Map.Entry<String, List<String>> entry
                : categoryKeywords.entrySet()) {

            for (String keyword : entry.getValue()) {

                String phrase = " " + normalize(keyword) + " ";

                if (searchableText.contains(phrase)) {
                    return Optional.of(entry.getKey());
                }
            }
        }

        return Optional.empty();
    }

    private String normalize(String text) {

        String normalized = Normalizer.normalize(
                text,
                Normalizer.Form.NFD
        );

        return normalized
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim()
                .replaceAll("\\s+", " ");
    }
}