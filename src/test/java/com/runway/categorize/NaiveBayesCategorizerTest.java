package com.runway.categorize;

import com.runway.categorize.NaiveBayesCategorizer.TrainingExample;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NaiveBayesCategorizerTest {

    private final NaiveBayesCategorizer categorizer =
            new NaiveBayesCategorizer(
                    new MerchantNormalizer()
            );

    private final List<TrainingExample> trainingData = List.of(

            new TrainingExample(
                    "swiggy food restaurant",
                    "Food & Dining"
            ),

            new TrainingExample(
                    "restaurant swiggy order",
                    "Food & Dining"
            ),

            new TrainingExample(
                    "uber cab ride",
                    "Transport"
            ),

            new TrainingExample(
                    "uber transport trip",
                    "Transport"
            )
    );

    @Test
    void predictsFoodCategory() {

        Optional<String> result = categorizer.predict(
                "swiggy food order",
                trainingData
        );

        assertEquals(
                Optional.of("Food & Dining"),
                result
        );
    }

    @Test
    void predictsTransportCategory() {

        Optional<String> result = categorizer.predict(
                "uber cab ride",
                trainingData
        );

        assertEquals(
                Optional.of("Transport"),
                result
        );
    }

    @Test
    void doesNotPredictWithInsufficientTrainingData() {

        Optional<String> result = categorizer.predict(
                "swiggy restaurant",
                trainingData.subList(0, 2)
        );

        assertTrue(result.isEmpty());
    }
}