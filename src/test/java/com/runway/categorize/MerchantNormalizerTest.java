package com.runway.categorize;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MerchantNormalizerTest {

    private final MerchantNormalizer normalizer =
            new MerchantNormalizer();

    @Test
    void removesPaymentPrefixesAndReferenceNumbers() {

        String result = normalizer.normalize(
                "UPI-Swiggy-1234567890"
        );

        assertEquals("swiggy", result);
    }

    @Test
    void removesSpecialCharacters() {

        String result = normalizer.normalize(
                "Amazon-Pay/Online"
        );

        assertEquals("amazon pay online", result);
    }

    @Test
    void handlesNullAndBlankInput() {

        assertEquals("", normalizer.normalize(null));
        assertEquals("", normalizer.normalize("   "));
    }
}