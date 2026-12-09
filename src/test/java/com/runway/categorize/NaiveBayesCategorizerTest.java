
package com.runway.categorize;

import com.runway.categorize.NaiveBayesCategorizer.TrainingExample;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

    @Test
    void doesNotPredictWhenInputContainsOnlyUnknownWords() {

        Optional<String> result = categorizer.predict(
                "unknownmerchant unknownreference",
                trainingData
        );

        assertTrue(result.isEmpty());
    }

    @Test
    void doesNotPredictWhenCategoryScoresAreTied() {

        List<TrainingExample> ambiguousData = List.of(
                new TrainingExample("shared alpha", "Food & Dining"),
                new TrainingExample("shared alpha", "Food & Dining"),
                new TrainingExample("shared beta", "Transport"),
                new TrainingExample("shared beta", "Transport")
        );

        Optional<String> result = categorizer.predict(
                "shared",
                ambiguousData
        );

        assertTrue(result.isEmpty());
    }

    @Test
    void predictsWhenBestProbabilityIsBelowSixtyPercentButMarginIsSufficient() {

        List<TrainingExample> data = new ArrayList<>();

        for (int i = 0; i < 5; i++) {
            data.add(new TrainingExample(
                    "common merchant",
                    "Food & Dining"
            ));
        }

        for (int i = 0; i < 3; i++) {
            data.add(new TrainingExample(
                    "common merchant",
                    "Transport"
            ));
        }

        for (int i = 0; i < 2; i++) {
            data.add(new TrainingExample(
                    "common merchant",
                    "Shopping"
            ));
        }

        Optional<String> result = categorizer.predict(
                "common merchant",
                data
        );

        assertEquals(
                Optional.of("Food & Dining"),
                result
        );
    }

    @Test
    void fallsBackToBundledModelWhenUserPredictionIsUncertain() {

        categorizer.train(trainingData);

        List<TrainingExample> ambiguousUserData = List.of(
                new TrainingExample("shared alpha", "Food & Dining"),
                new TrainingExample("shared alpha", "Food & Dining"),
                new TrainingExample("shared beta", "Transport"),
                new TrainingExample("shared beta", "Transport")
        );

        Optional<String> result = categorizer.predict(
                "swiggy food order",
                ambiguousUserData
        );

        assertEquals(
                Optional.of("Food & Dining"),
                result
        );
    }

    @Test
    void doesNotPredictWithoutBundledModelWhenUserModelIsInsufficient() {

        Optional<String> result = categorizer.predict(
                "swiggy food order",
                trainingData.subList(0, 2)
        );

        assertTrue(result.isEmpty());
    }

    @Test
    void rejectsInsufficientBundledTrainingData() {

        assertThrows(
                IllegalArgumentException.class,
                () -> categorizer.train(trainingData.subList(0, 2))
        );
    }
}
