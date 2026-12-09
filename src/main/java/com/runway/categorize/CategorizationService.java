
package com.runway.categorize;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.runway.categorize.NaiveBayesCategorizer.TrainingExample;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@Service
public class CategorizationService {

    private final JdbcTemplate jdbc;
    private final AppUserRepository users;
    private final MerchantNormalizer normalizer;
    private final BuiltInKeywordCategorizer keywordCategorizer;
    private final NaiveBayesCategorizer categorizer;
    private final Clock clock;

    public CategorizationService(
            JdbcTemplate jdbc,
            AppUserRepository users,
            MerchantNormalizer normalizer,
            BuiltInKeywordCategorizer keywordCategorizer,
            NaiveBayesCategorizer categorizer,
            Clock clock) {

        this.jdbc = jdbc;
        this.users = users;
        this.normalizer = normalizer;
        this.keywordCategorizer = keywordCategorizer;
        this.categorizer = categorizer;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageData getPageData(String email) {

        String userId = userId(email);

        List<TransactionRow> transactions = jdbc.query(
                """
                SELECT t.id,
                       t.transaction_date,
                       t.description,
                       t.category,
                       t.category_source,
                       t.amount_minor,
                       a.currency_code,
                       a.name AS account_name
                FROM ledger_transaction t
                JOIN account a
                  ON a.id = t.account_id
                 AND a.user_id = t.user_id
                WHERE t.user_id = ?
                ORDER BY t.transaction_date DESC, t.created_at DESC
                FETCH FIRST 500 ROWS ONLY
                """,
                (rs, rowNum) -> {

                    String currencyCode =
                            rs.getString("currency_code");

                    int digits = Currency.getInstance(currencyCode)
                            .getDefaultFractionDigits();

                    BigDecimal amount = BigDecimal.valueOf(
                            rs.getLong("amount_minor"),
                            digits
                    );

                    return new TransactionRow(
                            rs.getString("id"),
                            rs.getDate("transaction_date").toLocalDate(),
                            rs.getString("description"),
                            rs.getString("account_name"),
                            rs.getString("category"),
                            rs.getString("category_source"),
                            currencyCode,
                            amount.toPlainString()
                    );
                },
                userId
        );

        List<RuleRow> rules = jdbc.query(
                """
                SELECT id, normalized_merchant, category
                FROM category_rule
                WHERE user_id = ?
                ORDER BY normalized_merchant
                """,
                (rs, rowNum) -> new RuleRow(
                        rs.getString("id"),
                        rs.getString("normalized_merchant"),
                        rs.getString("category")
                ),
                userId
        );

        return new PageData(
                transactions,
                rules,
                CategoryCatalog.getAll()
        );
    }

    @Transactional
    public boolean categorizeNewTransaction(
            String transactionId,
            String userId) {

        List<TransactionForCategorization> transactions =
                jdbc.query(
                        """
                        SELECT normalized_description, category_source
                        FROM ledger_transaction
                        WHERE id = ? AND user_id = ?
                        """,
                        (rs, rowNum) -> new TransactionForCategorization(
                                rs.getString("normalized_description"),
                                rs.getString("category_source")
                        ),
                        transactionId,
                        userId
                );

        if (transactions.isEmpty()) {
            return false;
        }

        TransactionForCategorization transaction =
                transactions.getFirst();

        if ("MANUAL".equals(transaction.categorySource())) {
            return false;
        }

        String normalizedDescription = normalizer.normalize(
                transaction.normalizedDescription()
        );

        if (normalizedDescription.isBlank()) {
            return false;
        }

        Optional<String> ruleCategory =
                findMatchingRule(userId, normalizedDescription);

        String category;
        String source;

        if (ruleCategory.isPresent()) {

            category = ruleCategory.get();
            source = "RULE";

        } else {

            Optional<String> keywordCategory =
                    keywordCategorizer.categorize(
                            normalizedDescription
                    );

            if (keywordCategory.isPresent()) {

                category = keywordCategory.get();
                source = "KEYWORD";

            } else {

                Optional<String> prediction = categorizer.predict(
                        normalizedDescription,
                        findTrainingExamples(userId)
                );

                if (prediction.isEmpty()) {
                    return false;
                }

                category = prediction.get();
                source = "MODEL";
            }
        }

        int updated = jdbc.update(
                """
                UPDATE ledger_transaction
                SET category = ?,
                    category_source = ?,
                    updated_at = ?
                WHERE id = ?
                  AND user_id = ?
                  AND category_source <> 'MANUAL'
                """,
                category,
                source,
                LocalDateTime.now(clock),
                transactionId,
                userId
        );

        return updated > 0;
    }

    @Transactional
    public int categorizeUncategorized(String email) {

        String userId = userId(email);

        List<String> transactionIds = jdbc.query(
                """
                SELECT id
                FROM ledger_transaction
                WHERE user_id = ?
                  AND category_source = 'NONE'
                ORDER BY transaction_date DESC
                """,
                (rs, rowNum) -> rs.getString("id"),
                userId
        );

        int categorized = 0;

        for (String transactionId : transactionIds) {

            if (categorizeNewTransaction(transactionId, userId)) {
                categorized++;
            }
        }

        return categorized;
    }

    @Transactional
    public void correctTransaction(
            String email,
            String transactionId,
            String category,
            boolean createRule) {

        String userId = userId(email);

        validateCategory(category);

        if (createRule
                && CategoryCatalog.UNCATEGORIZED.equals(category)) {
            throw new IllegalArgumentException(
                    "Choose a category before creating a merchant rule."
            );
        }

        List<String> descriptions = jdbc.query(
                """
                SELECT normalized_description
                FROM ledger_transaction
                WHERE id = ? AND user_id = ?
                """,
                (rs, rowNum) ->
                        rs.getString("normalized_description"),
                transactionId,
                userId
        );

        if (descriptions.isEmpty()) {
            throw new IllegalArgumentException(
                    "Transaction was not found."
            );
        }

        String source = CategoryCatalog.UNCATEGORIZED.equals(category)
                ? "NONE"
                : "MANUAL";

        int updated = jdbc.update(
                """
                UPDATE ledger_transaction
                SET category = ?,
                    category_source = ?,
                    updated_at = ?
                WHERE id = ? AND user_id = ?
                """,
                category,
                source,
                LocalDateTime.now(clock),
                transactionId,
                userId
        );

        if (updated == 0) {
            throw new IllegalArgumentException(
                    "Transaction could not be updated."
            );
        }

        if (createRule) {

            String merchant = normalizer.normalize(
                    descriptions.getFirst()
            );

            saveRule(userId, merchant, category);
            applyRuleToExistingTransactions(
                    userId,
                    merchant,
                    category
            );
        }
    }

    @Transactional
    public void createRule(
            String email,
            String merchant,
            String category) {

        String userId = userId(email);

        validateCategory(category);

        if (CategoryCatalog.UNCATEGORIZED.equals(category)) {
            throw new IllegalArgumentException(
                    "Choose a category before creating a merchant rule."
            );
        }

        String normalizedMerchant =
                normalizer.normalize(merchant);

        if (normalizedMerchant.isBlank()) {
            throw new IllegalArgumentException(
                    "Enter a valid merchant name."
            );
        }

        if (normalizedMerchant.length() > 255) {
            throw new IllegalArgumentException(
                    "Merchant name is too long."
            );
        }

        saveRule(userId, normalizedMerchant, category);

        applyRuleToExistingTransactions(
                userId,
                normalizedMerchant,
                category
        );
    }

    @Transactional
    public void deleteRule(
            String email,
            String ruleId) {

        String userId = userId(email);

        int deleted = jdbc.update(
                """
                DELETE FROM category_rule
                WHERE id = ? AND user_id = ?
                """,
                ruleId,
                userId
        );

        if (deleted == 0) {
            throw new IllegalArgumentException(
                    "Category rule was not found."
            );
        }
    }

    private Optional<String> findMatchingRule(
            String userId,
            String normalizedDescription) {

        List<RuleMatch> rules = jdbc.query(
                """
                SELECT normalized_merchant, category
                FROM category_rule
                WHERE user_id = ?
                """,
                (rs, rowNum) -> new RuleMatch(
                        rs.getString("normalized_merchant"),
                        rs.getString("category")
                ),
                userId
        );

        return rules.stream()
                .filter(rule -> !rule.normalizedMerchant().isBlank())
                .filter(rule -> normalizedDescription.contains(
                        rule.normalizedMerchant()
                ))
                .max((first, second) ->
                        Integer.compare(
                                first.normalizedMerchant().length(),
                                second.normalizedMerchant().length()
                        ))
                .map(RuleMatch::category);
    }

    private List<TrainingExample> findTrainingExamples(
            String userId) {

        return jdbc.query(
                """
                SELECT normalized_description, category
                FROM ledger_transaction
                WHERE user_id = ?
                  AND category_source = 'MANUAL'
                  AND category <> ?
                """,
                (rs, rowNum) -> new TrainingExample(
                        rs.getString("normalized_description"),
                        rs.getString("category")
                ),
                userId,
                CategoryCatalog.UNCATEGORIZED
        );
    }

    private void saveRule(
            String userId,
            String merchant,
            String category) {

        if (merchant == null || merchant.isBlank()) {
            throw new IllegalArgumentException(
                    "Merchant name is required."
            );
        }

        LocalDateTime now = LocalDateTime.now(clock);

        int updated = jdbc.update(
                """
                UPDATE category_rule
                SET category = ?, updated_at = ?
                WHERE user_id = ?
                  AND normalized_merchant = ?
                """,
                category,
                now,
                userId,
                merchant
        );

        if (updated == 0) {

            jdbc.update(
                    """
                    INSERT INTO category_rule
                    (id, user_id, normalized_merchant,
                     category, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    UUID.randomUUID().toString(),
                    userId,
                    merchant,
                    category,
                    now,
                    now
            );
        }
    }

    private void applyRuleToExistingTransactions(
            String userId,
            String merchant,
            String category) {

        List<String> transactionIds = jdbc.query(
                """
                SELECT id, normalized_description
                FROM ledger_transaction
                WHERE user_id = ?
                  AND category_source <> 'MANUAL'
                """,
                (rs, rowNum) -> {

                    String description = normalizer.normalize(
                            rs.getString("normalized_description")
                    );

                    if (description.contains(merchant)) {
                        return rs.getString("id");
                    }

                    return null;
                },
                userId
        );

        LocalDateTime now = LocalDateTime.now(clock);

        for (String transactionId : transactionIds) {

            if (transactionId == null) {
                continue;
            }

            jdbc.update(
                    """
                    UPDATE ledger_transaction
                    SET category = ?,
                        category_source = 'RULE',
                        updated_at = ?
                    WHERE id = ?
                      AND user_id = ?
                      AND category_source <> 'MANUAL'
                    """,
                    category,
                    now,
                    transactionId,
                    userId
            );
        }
    }

    private void validateCategory(String category) {

        if (category == null
                || (!CategoryCatalog.isBuiltIn(category)
                && !CategoryCatalog.UNCATEGORIZED.equals(category))) {

            throw new IllegalArgumentException(
                    "Choose a valid built-in category."
            );
        }
    }

    private String userId(String email) {

        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "Authenticated user is required."
            );
        }

        AppUser user = users.findByEmail(
                        email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Authenticated user was not found."
                        ));

        return user.getId();
    }

    private record TransactionForCategorization(
            String normalizedDescription,
            String categorySource) {
    }

    private record RuleMatch(
            String normalizedMerchant,
            String category) {
    }

    public record TransactionRow(
            String id,
            LocalDate date,
            String description,
            String accountName,
            String category,
            String categorySource,
            String currencyCode,
            String amount) {
    }

    public record RuleRow(
            String id,
            String normalizedMerchant,
            String category) {
    }

    public record PageData(
            List<TransactionRow> transactions,
            List<RuleRow> rules,
            List<String> categories) {
    }
}
