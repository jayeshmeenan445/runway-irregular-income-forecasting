
package com.runway.ingestion.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Currency;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.categorize.CategorizationService;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import com.runway.ingestion.dto.ImportMappingForm;

@Service
public class StatementImportService {

    private static final Set<String> SUPPORTED_DATE_FORMATS = Set.of(
            "yyyy-MM-dd",
            "dd/MM/yyyy",
            "dd-MM-yyyy",
            "MM/dd/yyyy",
            "d/M/yyyy"
    );

    private final JdbcTemplate jdbc;
    private final AccountRepository accountRepository;
    private final AppUserRepository userRepository;
    private final Clock clock;
    private final CategorizationService categorizationService;

    public StatementImportService(
            JdbcTemplate jdbc,
            AccountRepository accountRepository,
            AppUserRepository userRepository,
            Clock clock,
            CategorizationService categorizationService) {

        this.jdbc = jdbc;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.clock = clock;
        this.categorizationService = categorizationService;
    }

    @Transactional
    public ImportResult importStatement(
            String email,
            String filename,
            byte[] originalBytes,
            ParsedStatement statement,
            ImportMappingForm mapping) {

        AppUser user = userRepository.findByEmail(
                        email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Authenticated user was not found."));

        Account account = accountRepository
        .findByIdAndUserIdForUpdate(
                mapping.getAccountId(),
                user.getId()
        )
        .filter(Account::isActive)
        .orElseThrow(() ->
                new IllegalArgumentException(
                        "Select one of your active accounts."));

        validateMapping(statement, mapping);

        String contentHash = sha256(originalBytes);

        /*
         * A completed import of the exact same file is a no-op.
         *
         * A failed, partially completed, or stale processing
         * import can be reused.
         */
        ExistingImport existing = findExistingImport(
                account.getId(),
                user.getId(),
                contentHash);

        if (existing != null
                && "COMPLETED".equals(existing.status())) {

            return new ImportResult(
                    statement.rows().size(),
                    0,
                    statement.rows().size(),
                    0,
                    true);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        String importId;

        if (existing != null) {

            importId = existing.id();

            jdbc.update(
                    """
                    UPDATE statement_import
                    SET import_status = 'PROCESSING',
                        total_rows = ?,
                        imported_rows = 0,
                        skipped_rows = 0,
                        error_rows = 0
                    WHERE id = ? AND user_id = ?
                    """,
                    statement.rows().size(),
                    importId,
                    user.getId());

        } else {

            importId = UUID.randomUUID().toString();

            jdbc.update(
                    """
                    INSERT INTO statement_import
                    (id, account_id, user_id, content_sha256,
                     original_filename, import_status, total_rows,
                     imported_rows, skipped_rows, error_rows, created_at)
                    VALUES (?, ?, ?, ?, ?, 'PROCESSING', ?, 0, 0, 0, ?)
                    """,
                    importId,
                    account.getId(),
                    user.getId(),
                    contentHash,
                    safeFilename(filename),
                    statement.rows().size(),
                    now);
        }

        if (mapping.isSaveMapping()) {

            if (mapping.getMappingName() == null
                    || mapping.getMappingName().isBlank()) {

                throw new IllegalArgumentException(
                        "Enter a name for the saved column mapping.");
            }

            saveMapping(
                    account.getId(),
                    user.getId(),
                    mapping,
                    now);
        }

        Map<String, Integer> batchOccurrences = new HashMap<>();

        int imported = 0;
        int skipped = 0;
        int errors = 0;

        for (List<String> row : statement.rows()) {

            try {

                LocalDate date = parseDate(
                        value(statement, row, mapping.getDateColumn()),
                        mapping.getDateFormat());

                String description = value(
                        statement,
                        row,
                        mapping.getDescriptionColumn()).trim();

                if (description.isBlank()) {
                    throw new IllegalArgumentException(
                            "Description is empty.");
                }

                if (description.length() > 500) {
                    description = description.substring(0, 500);
                }

                long amount = resolveAmount(
                        statement,
                        row,
                        mapping,
                        account.getCurrencyCode());

                Long balance = optionalAmount(
                        statement,
                        row,
                        mapping.getBalanceColumn(),
                        account.getCurrencyCode());

                String normalized = normalizeDescription(description);

                if (normalized.isBlank()) {
                    throw new IllegalArgumentException(
                            "Description cannot be normalized.");
                }

                /*
                 * Preserve genuinely identical transactions appearing
                 * more than once in the same statement.
                 */
                String base = sha256(
                        date + "|" + normalized + "|" + amount);

                int occurrence = batchOccurrences.merge(
                        base,
                        1,
                        Integer::sum) - 1;

                String fingerprint = sha256(
                        base + ":" + occurrence);

                Integer exists = jdbc.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM ledger_transaction
                        WHERE account_id = ?
                          AND user_id = ?
                          AND fingerprint = ?
                        """,
                        Integer.class,
                        account.getId(),
                        user.getId(),
                        fingerprint);

                if (exists != null && exists > 0) {
                    skipped++;
                    continue;
                }

                /*
                 * Generate the transaction ID before insertion so
                 * categorization can immediately use the same ID.
                 */
                String transactionId = UUID.randomUUID().toString();

                jdbc.update(
                        """
                        INSERT INTO ledger_transaction
                        (id, account_id, user_id, import_id,
                         transaction_date, description,
                         normalized_description, amount_minor,
                         balance_minor, category, category_source,
                         original_amount_minor, original_currency_code,
                         fingerprint, occurrence_index,
                         created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?,
                                'Uncategorized', 'NONE', NULL, NULL,
                                ?, ?, ?, ?)
                        """,
                        transactionId,
                        account.getId(),
                        user.getId(),
                        importId,
                        date,
                        description,
                        normalized,
                        amount,
                        balance,
                        fingerprint,
                        occurrence,
                        now,
                        now);

                imported++;

                /*
                 * Phase 3 integration:
                 * 1. Try the user's merchant rules.
                 * 2. If no rule matches, try the Naive Bayes model.
                 * 3. If neither can categorize, retain Uncategorized.
                 *
                 * Manual categories are never overwritten.
                 */
                categorizationService.categorizeNewTransaction(
                        transactionId,
                        user.getId());

            } catch (IllegalArgumentException | ArithmeticException exception) {

                /*
                 * Keep the import moving when an individual row is invalid.
                 * Do not expose raw financial data in application logs.
                 */
                errors++;
            }
        }

        String status;

        if (errors == 0) {
            status = "COMPLETED";
        } else if (imported > 0 || skipped > 0) {
            status = "COMPLETED_WITH_ERRORS";
        } else {
            status = "FAILED";
        }

        jdbc.update(
                """
                UPDATE statement_import
                SET import_status = ?,
                    imported_rows = ?,
                    skipped_rows = ?,
                    error_rows = ?
                WHERE id = ? AND user_id = ?
                """,
                status,
                imported,
                skipped,
                errors,
                importId,
                user.getId());

        return new ImportResult(
                statement.rows().size(),
                imported,
                skipped,
                errors,
                false);
    }

    private ExistingImport findExistingImport(
            String accountId,
            String userId,
            String contentHash) {

        List<ExistingImport> matches = jdbc.query(
                """
                SELECT id, import_status
                FROM statement_import
                WHERE account_id = ?
                  AND user_id = ?
                  AND content_sha256 = ?
                """,
                (rs, rowNum) -> new ExistingImport(
                        rs.getString("id"),
                        rs.getString("import_status")),
                accountId,
                userId,
                contentHash);

        return matches.isEmpty() ? null : matches.getFirst();
    }

    private void saveMapping(
            String accountId,
            String userId,
            ImportMappingForm form,
            LocalDateTime now) {

        String name = form.getMappingName().trim();

        Integer exists = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM import_column_mapping
                WHERE account_id = ?
                  AND user_id = ?
                  AND mapping_name = ?
                """,
                Integer.class,
                accountId,
                userId,
                name);

        if (exists != null && exists > 0) {
            throw new IllegalArgumentException(
                    "A mapping with that name already exists for this account. "
                            + "Choose another name or disable saving.");
        }

        jdbc.update(
                """
                INSERT INTO import_column_mapping
                (id, account_id, user_id, mapping_name,
                 date_column, date_format, description_column,
                 amount_column, debit_column, credit_column,
                 balance_column, original_amount_column,
                 original_currency_column, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, NULL, ?, ?)
                """,
                UUID.randomUUID().toString(),
                accountId,
                userId,
                name,
                form.getDateColumn(),
                form.getDateFormat(),
                form.getDescriptionColumn(),
                blankToNull(form.getAmountColumn()),
                blankToNull(form.getDebitColumn()),
                blankToNull(form.getCreditColumn()),
                blankToNull(form.getBalanceColumn()),
                now,
                now);
    }

    private void validateMapping(
            ParsedStatement statement,
            ImportMappingForm mapping) {

        requireColumn(statement, mapping.getDateColumn(), "date");

        requireColumn(
                statement,
                mapping.getDescriptionColumn(),
                "description");

        boolean singleAmount =
                mapping.getAmountColumn() != null
                        && !mapping.getAmountColumn().isBlank();

        boolean debitSelected =
                mapping.getDebitColumn() != null
                        && !mapping.getDebitColumn().isBlank();

        boolean creditSelected =
                mapping.getCreditColumn() != null
                        && !mapping.getCreditColumn().isBlank();

        boolean splitAmount = debitSelected && creditSelected;

        if (singleAmount == splitAmount) {
            throw new IllegalArgumentException(
                    "Choose either one signed amount column "
                            + "or both debit and credit columns.");
        }

        if (debitSelected != creditSelected) {
            throw new IllegalArgumentException(
                    "Choose both debit and credit columns, "
                            + "or leave both unused.");
        }

        if (singleAmount) {
            requireColumn(
                    statement,
                    mapping.getAmountColumn(),
                    "amount");
        }

        if (splitAmount) {
            requireColumn(
                    statement,
                    mapping.getDebitColumn(),
                    "debit");

            requireColumn(
                    statement,
                    mapping.getCreditColumn(),
                    "credit");
        }

        if (mapping.getBalanceColumn() != null
                && !mapping.getBalanceColumn().isBlank()) {

            requireColumn(
                    statement,
                    mapping.getBalanceColumn(),
                    "balance");
        }

        if (!SUPPORTED_DATE_FORMATS.contains(mapping.getDateFormat())) {
            throw new IllegalArgumentException(
                    "Choose a supported date format.");
        }
    }

    private void requireColumn(
            ParsedStatement statement,
            String name,
            String label) {

        if (name == null || !statement.headers().contains(name)) {
            throw new IllegalArgumentException(
                    "Choose a valid " + label
                            + " column from the uploaded file.");
        }
    }

    private long resolveAmount(
            ParsedStatement statement,
            List<String> row,
            ImportMappingForm mapping,
            String currencyCode) {

        if (mapping.getAmountColumn() != null
                && !mapping.getAmountColumn().isBlank()) {

            return toMinor(
                    parseDecimal(value(
                            statement,
                            row,
                            mapping.getAmountColumn())),
                    currencyCode);
        }

        String debitValue = value(
                statement,
                row,
                mapping.getDebitColumn());

        String creditValue = value(
                statement,
                row,
                mapping.getCreditColumn());

        if ((debitValue == null || debitValue.isBlank())
                && (creditValue == null || creditValue.isBlank())) {
            throw new IllegalArgumentException(
                    "Both debit and credit amounts are empty.");
        }

        BigDecimal debit = parseOptionalDecimal(debitValue);
        BigDecimal credit = parseOptionalDecimal(creditValue);

        return toMinor(
                credit.subtract(debit),
                currencyCode);
    }

    private Long optionalAmount(
            ParsedStatement statement,
            List<String> row,
            String column,
            String currency) {

        if (column == null || column.isBlank()) {
            return null;
        }

        String value = value(statement, row, column);

        return value.isBlank()
                ? null
                : toMinor(parseDecimal(value), currency);
    }

    private long toMinor(
            BigDecimal amount,
            String currencyCode) {

        int digits = Currency.getInstance(currencyCode)
                .getDefaultFractionDigits();

        return amount
                .setScale(digits, RoundingMode.UNNECESSARY)
                .movePointRight(digits)
                .longValueExact();
    }

    private BigDecimal parseDecimal(String value) {

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    "Amount is empty.");
        }

        String cleaned = value.trim()
                .replaceAll("[₹$€£,\\s]", "");

        boolean negative =
                cleaned.startsWith("(")
                        && cleaned.endsWith(")");

        if (negative) {
            cleaned = cleaned.substring(
                    1,
                    cleaned.length() - 1);
        }

        BigDecimal result = new BigDecimal(cleaned);

        return negative ? result.negate() : result;
    }

    private BigDecimal parseOptionalDecimal(String value) {

        return value == null || value.isBlank()
                ? BigDecimal.ZERO
                : parseDecimal(value);
    }

    private LocalDate parseDate(
            String value,
            String format) {

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    "Date is empty.");
        }

        try {

            String strictPattern = format.replace("yyyy", "uuuu");

            DateTimeFormatter formatter =
                    DateTimeFormatter
                            .ofPattern(strictPattern, Locale.ROOT)
                            .withResolverStyle(ResolverStyle.STRICT);

            return LocalDate.parse(value.trim(), formatter);

        } catch (DateTimeParseException exception) {

            throw new IllegalArgumentException(
                    "Date '" + value.trim()
                            + "' does not match the selected format "
                            + format + ".");
        }
    }

    private String value(
            ParsedStatement statement,
            List<String> row,
            String column) {

        int index = statement.headers().indexOf(column);

        if (index < 0 || index >= row.size()) {
            return "";
        }

        return row.get(index);
    }

    private String normalizeDescription(String description) {

        return description
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .trim()
                .replaceAll("\\s+", " ");
    }

    private String safeFilename(String filename) {

        String safe = filename == null
                ? "statement"
                : filename.replaceAll("[\\\\/\\r\\n]", "_");

        return safe.length() > 255
                ? safe.substring(safe.length() - 255)
                : safe;
    }

    private String blankToNull(String value) {

        return value == null || value.isBlank()
                ? null
                : value;
    }

    private String sha256(byte[] value) {

        try {

            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value));

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "SHA-256 is unavailable.",
                    exception);
        }
    }

    private String sha256(String value) {

        return sha256(
                value.getBytes(StandardCharsets.UTF_8));
    }

    private record ExistingImport(
            String id,
            String status) {
    }
}
