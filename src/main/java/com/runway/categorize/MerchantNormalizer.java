package com.runway.categorize;

import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class MerchantNormalizer {

    private static final Set<String> NOISE_WORDS = Set.of(
            "upi",
            "imps",
            "neft",
            "rtgs",
            "pos",
            "txn",
            "transaction",
            "ref",
            "reference",
            "transfer",
            "debit",
            "credit",
            "payment",
            "from",
            "to",
            "via",
            "at"
    );

    public String normalize(String input) {

        if (input == null || input.isBlank()) {
            return "";
        }

        String normalized = Normalizer.normalize(
                input,
                Normalizer.Form.NFD
        );

        normalized = normalized
                .replaceAll("\\p{M}+", "")
                .toLowerCase()
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim();

        if (normalized.isBlank()) {
            return "";
        }

        return Arrays.stream(normalized.split("\\s+"))
                .filter(token -> !token.isBlank())
                .filter(token -> !NOISE_WORDS.contains(token))
                .filter(token -> !token.matches("\\d+"))
                .filter(token -> !token.matches(
                        "(?=.*\\d)[a-z0-9]{8,}"
                ))
                .collect(Collectors.joining(" "));
    }
}