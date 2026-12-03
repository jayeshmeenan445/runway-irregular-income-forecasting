
package com.runway.categorize;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

@Component
public class NaiveBayesCategorizer {

    private static final int MINIMUM_TRAINING_EXAMPLES = 4;

    private final MerchantNormalizer normalizer;

    private volatile Model bundledModel;

    public NaiveBayesCategorizer(MerchantNormalizer normalizer) {
        this.normalizer = normalizer;
    }

    /**
     * Trains and stores the reusable bundled model.
     */
    public synchronized void train(List<TrainingExample> examples) {

        Model model = buildModel(examples);

        if (model == null) {
            throw new IllegalArgumentException(
                    "Bundled training data is insufficient."
            );
        }

        this.bundledModel = model;
    }

    /**
     * Predicts using the startup-trained bundled model.
     */
    public Optional<String> predict(String description) {

        Model model = bundledModel;

        if (model == null) {
            return Optional.empty();
        }

        return predictWithModel(description, model);
    }

    /**
     * First attempts user-specific learning.
     * Falls back to the bundled model if user data is insufficient
     * or does not produce a confident prediction.
     */
    public Optional<String> predict(
            String description,
            List<TrainingExample> examples) {

        if (description == null || examples == null) {
            return predict(description);
        }

        Model userModel = buildModel(examples);

        if (userModel != null) {
            Optional<String> userPrediction =
                    predictWithModel(description, userModel);

            if (userPrediction.isPresent()) {
                return userPrediction;
            }
        }

        return predict(description);
    }

    private Model buildModel(List<TrainingExample> examples) {

        if (examples == null) {
            return null;
        }

        Map<String, Integer> documentCounts = new HashMap<>();

        Map<String, Map<String, Integer>> wordCounts =
                new HashMap<>();

        Map<String, Integer> totalWordsByCategory =
                new HashMap<>();

        Set<String> vocabulary = new HashSet<>();

        int validExamples = 0;

        for (TrainingExample example : examples) {

            if (example == null
                    || !CategoryCatalog.isBuiltIn(example.category())) {
                continue;
            }

            List<String> tokens = tokenize(example.description());

            if (tokens.isEmpty()) {
                continue;
            }

            String category = example.category();

            validExamples++;

            documentCounts.merge(
                    category,
                    1,
                    Integer::sum
            );

            Map<String, Integer> categoryWordCounts =
                    wordCounts.computeIfAbsent(
                            category,
                            ignored -> new HashMap<>()
                    );

            for (String token : tokens) {

                categoryWordCounts.merge(
                        token,
                        1,
                        Integer::sum
                );

                totalWordsByCategory.merge(
                        category,
                        1,
                        Integer::sum
                );

                vocabulary.add(token);
            }
        }

        if (validExamples < MINIMUM_TRAINING_EXAMPLES
                || documentCounts.size() < 2) {
            return null;
        }

        return new Model(
                documentCounts,
                wordCounts,
                totalWordsByCategory,
                vocabulary,
                validExamples
        );
    }

    private Optional<String> predictWithModel(
            String description,
            Model model) {

        if (description == null || model == null) {
            return Optional.empty();
        }

        List<String> inputTokens = tokenize(description);

        if (inputTokens.isEmpty()) {
            return Optional.empty();
        }

        int vocabularySize = Math.max(
                1,
                model.vocabulary().size()
        );

        Map<String, Double> scores = new HashMap<>();

        for (String category : model.documentCounts().keySet()) {

            double score = Math.log(
                    (double) model.documentCounts().get(category)
                            / model.validExamples()
            );

            Map<String, Integer> categoryWords =
                    model.wordCounts().get(category);

            int totalWords =
                    model.totalWordsByCategory().get(category);

            for (String token : inputTokens) {

                int occurrences = categoryWords.getOrDefault(
                        token,
                        0
                );

                double probability =
                        (occurrences + 1.0)
                                / (totalWords + vocabularySize);

                score += Math.log(probability);
            }

            scores.put(category, score);
        }

        List<Map.Entry<String, Double>> ranked =
                new ArrayList<>(scores.entrySet());

        ranked.sort(
                Map.Entry.<String, Double>comparingByValue()
                        .reversed()
        );

        if (ranked.size() < 2) {
            return Optional.empty();
        }

        double bestScore = ranked.get(0).getValue();
        double secondScore = ranked.get(1).getValue();

        // Avoid arbitrary predictions when the result is tied.
        if (Math.abs(bestScore - secondScore) < 0.0000001) {
            return Optional.empty();
        }

        return Optional.of(ranked.get(0).getKey());
    }

    private List<String> tokenize(String text) {

        if (text == null || text.isBlank()) {
            return List.of();
        }

        String normalized = normalizer.normalize(text);

        if (normalized.isBlank()) {
            return List.of();
        }

        return List.of(normalized.split("\\s+"));
    }

    private record Model(
            Map<String, Integer> documentCounts,
            Map<String, Map<String, Integer>> wordCounts,
            Map<String, Integer> totalWordsByCategory,
            Set<String> vocabulary,
            int validExamples
    ) {
    }

    public record TrainingExample(
            String description,
            String category
    ) {
    }
}
