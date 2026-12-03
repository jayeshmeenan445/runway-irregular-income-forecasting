package com.runway.categorize;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;

@Component
public class CategorizationModelInitializer {

    private static final String DATASET_PATH =
            "categorize/training-data.txt";

    private static final int MINIMUM_DATASET_SIZE = 300;

    private static final double MINIMUM_ACCURACY = 0.75;

    private final NaiveBayesCategorizer categorizer;

    public CategorizationModelInitializer(
            NaiveBayesCategorizer categorizer
    ) {
        this.categorizer = categorizer;
    }

    @PostConstruct
    public void initializeModel() {
        List<NaiveBayesCategorizer.TrainingExample> trainingExamples =
                new ArrayList<>();

        List<NaiveBayesCategorizer.TrainingExample> testExamples =
                new ArrayList<>();

        int totalExamples = 0;

        try (
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(
                                new ClassPathResource(DATASET_PATH)
                                        .getInputStream(),
                                StandardCharsets.UTF_8
                        )
                )
        ) {
            String line;
            int lineNumber = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;

                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }

                String[] parts = line.split("\\|", -1);

                if (parts.length != 3) {
                    throw new IllegalStateException(
                            "Invalid dataset format at line " + lineNumber
                    );
                }

                String type = parts[0].trim();
                String description = parts[1].trim();
                String category = parts[2].trim();

                if (description.isBlank()
                        || !CategoryCatalog.isBuiltIn(category)) {
                    throw new IllegalStateException(
                            "Invalid dataset entry at line " + lineNumber
                    );
                }

                var example =
                        new NaiveBayesCategorizer.TrainingExample(
                                description,
                                category
                        );

                if ("TRAIN".equals(type)) {
                    trainingExamples.add(example);
                } else if ("TEST".equals(type)) {
                    testExamples.add(example);
                } else {
                    throw new IllegalStateException(
                            "Unknown dataset type at line " + lineNumber
                    );
                }

                totalExamples++;
            }

        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Unable to load categorization training data.",
                    exception
            );
        }

        if (totalExamples < MINIMUM_DATASET_SIZE) {
            throw new IllegalStateException(
                    "Dataset must contain at least "
                            + MINIMUM_DATASET_SIZE
                            + " examples. Found: "
                            + totalExamples
            );
        }

        if (trainingExamples.isEmpty() || testExamples.isEmpty()) {
            throw new IllegalStateException(
                    "Training and test datasets must both contain examples."
            );
        }

        categorizer.train(trainingExamples);

        int correctPredictions = 0;

        for (var example : testExamples) {
            Optional<String> prediction =
                    categorizer.predict(example.description());

            if (prediction.isPresent()
                    && prediction.get().equals(example.category())) {
                correctPredictions++;
            }
        }

        double accuracy =
                (double) correctPredictions / testExamples.size();

        double accuracyPercentage = accuracy * 100.0;

        System.out.printf(
                Locale.ROOT,
                "Runway categorization model: "
                        + "total=%d, training=%d, test=%d, "
                        + "correct=%d, accuracy=%.2f%%%n",
                totalExamples,
                trainingExamples.size(),
                testExamples.size(),
                correctPredictions,
                accuracyPercentage
        );

        if (accuracy < MINIMUM_ACCURACY) {
            throw new IllegalStateException(
                    String.format(
                            Locale.ROOT,
                            "Categorization model accuracy %.2f%% "
                                    + "is below the required %.2f%%.",
                            accuracyPercentage,
                            MINIMUM_ACCURACY * 100.0
                    )
            );
        }
    }
}