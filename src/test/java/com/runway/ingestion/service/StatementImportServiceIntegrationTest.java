
package com.runway.ingestion.service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import com.runway.ingestion.dto.ImportMappingForm;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:runway-statement-import;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"
})
@Transactional
class StatementImportServiceIntegrationTest {

    @Autowired
    private StatementImportService importService;

    @Autowired
    private AppUserRepository userRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private AppUser user;
    private Account account;

    private final byte[] originalFile =
            "sample bank statement".getBytes();

    @BeforeEach
    void setUp() {

        LocalDateTime timestamp =
                LocalDateTime.of(2026, 12, 1, 10, 0);

        user = userRepository.save(
                new AppUser(
                        "import-test-" + java.util.UUID.randomUUID() + "@example.com",
                        "test-password-hash",
                        "Import Test User",
                        timestamp
                )
        );

        account = accountRepository.save(
                new Account(
                        user.getId(),
                        "Test Bank Account",
                        "INR",
                        500000,
                        LocalDate.of(2026, 12, 1),
                        timestamp
                )
        );
    }

    @Test
    void shouldImportValidStatementRow() {

        ImportResult result = importService.importStatement(
                user.getEmail(),
                "statement.csv",
                originalFile,
                validStatement(),
                validMapping()
        );

        assertEquals(1, result.totalRows());
        assertEquals(1, result.importedRows());
        assertEquals(0, result.skippedRows());
        assertEquals(0, result.errorRows());
        assertFalse(result.duplicateFile());

        assertEquals(1, transactionCount());

        Long amountMinor = jdbc.queryForObject(
                """
                SELECT amount_minor
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                """,
                Long.class,
                account.getId(),
                user.getId()
        );

        assertEquals(12500L, amountMinor);
        assertEquals(1, importCount());
    }

    @Test
    void shouldNotImportSameFileTwice() {

        ImportResult firstResult = importService.importStatement(
                user.getEmail(),
                "statement.csv",
                originalFile,
                validStatement(),
                validMapping()
        );

        ImportResult secondResult = importService.importStatement(
                user.getEmail(),
                "statement.csv",
                originalFile,
                validStatement(),
                validMapping()
        );

        assertEquals(1, firstResult.importedRows());

        assertTrue(secondResult.duplicateFile());
        assertEquals(1, secondResult.totalRows());

        assertEquals(1, transactionCount());
        assertEquals(1, importCount());
    }

    @Test
    void shouldSkipTransactionAlreadyImportedFromDifferentFile() {

        ImportResult firstResult = importService.importStatement(
                user.getEmail(),
                "statement-a.csv",
                "file-a".getBytes(),
                validStatement(),
                validMapping()
        );

        ImportResult secondResult = importService.importStatement(
                user.getEmail(),
                "statement-b.csv",
                "file-b".getBytes(),
                validStatement(),
                validMapping()
        );

        assertEquals(1, firstResult.importedRows());

        assertEquals(1, secondResult.totalRows());
        assertEquals(0, secondResult.importedRows());
        assertEquals(1, secondResult.skippedRows());
        assertEquals(0, secondResult.errorRows());
        assertFalse(secondResult.duplicateFile());

        assertEquals(1, transactionCount());
        assertEquals(2, importCount());
    }

    @Test
    void shouldImportValidRowsAndReportInvalidRows() {

        ParsedStatement statement = new ParsedStatement(
                List.of("Date", "Description", "Amount"),
                List.of(
                        List.of("12/01/2026", "Valid transaction", "125.00"),
                        List.of("invalid-date", "Invalid transaction", "50.00"),
                        List.of("12/02/2026", "Another valid transaction", "200.00")
                ),
                "CSV"
        );

        ImportResult result = importService.importStatement(
                user.getEmail(),
                "partial-statement.csv",
                "partial-file".getBytes(),
                statement,
                validMapping()
        );

        assertEquals(3, result.totalRows());
        assertEquals(2, result.importedRows());
        assertEquals(0, result.skippedRows());
        assertEquals(1, result.errorRows());
        assertFalse(result.duplicateFile());

        assertEquals(2, transactionCount());

        String status = jdbc.queryForObject(
                """
                SELECT import_status
                FROM statement_import
                WHERE account_id = ? AND user_id = ?
                """,
                String.class,
                account.getId(),
                user.getId()
        );

        assertEquals("COMPLETED_WITH_ERRORS", status);
    }

    @Test
    void shouldSaveColumnMapping() {

        ImportMappingForm mapping = validMapping();
        mapping.setMappingName("  My Bank CSV  ");
        mapping.setSaveMapping(true);

        ImportResult result = importService.importStatement(
                user.getEmail(),
                "mapped-statement.csv",
                "mapping-file".getBytes(),
                validStatement(),
                mapping
        );

        assertEquals(1, result.importedRows());

        Integer mappingCount = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM import_column_mapping
                WHERE account_id = ?
                  AND user_id = ?
                  AND mapping_name = ?
                """,
                Integer.class,
                account.getId(),
                user.getId(),
                "My Bank CSV"
        );

        assertEquals(1, mappingCount);

        String dateColumn = jdbc.queryForObject(
                """
                SELECT date_column
                FROM import_column_mapping
                WHERE account_id = ?
                  AND user_id = ?
                  AND mapping_name = ?
                """,
                String.class,
                account.getId(),
                user.getId(),
                "My Bank CSV"
        );

        assertEquals("Date", dateColumn);
    }

    @Test
    void shouldRejectAccountOwnedByAnotherUser() {

        LocalDateTime timestamp =
                LocalDateTime.of(2026, 12, 1, 11, 0);

        AppUser anotherUser = userRepository.save(
                new AppUser(
                        "another-user@example.com",
                        "test-password-hash",
                        "Another User",
                        timestamp
                )
        );

        Account anotherAccount = accountRepository.save(
                new Account(
                        anotherUser.getId(),
                        "Another User Account",
                        "INR",
                        100000,
                        LocalDate.of(2026, 12, 1),
                        timestamp
                )
        );

        ImportMappingForm mapping = validMapping();
        mapping.setAccountId(anotherAccount.getId());

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.importStatement(
                        user.getEmail(),
                        "unauthorized.csv",
                        "unauthorized-file".getBytes(),
                        validStatement(),
                        mapping
                )
        );

        assertEquals(0, transactionCount());
        assertEquals(0, importCount());
    }

    @Test
    void shouldRejectImportIntoInactiveAccount() {

        account.deactivate(
                LocalDateTime.of(2026, 12, 1, 12, 0)
        );

        accountRepository.save(account);

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.importStatement(
                        user.getEmail(),
                        "inactive-account.csv",
                        "inactive-file".getBytes(),
                        validStatement(),
                        validMapping()
                )
        );

        assertEquals(0, transactionCount());
        assertEquals(0, importCount());
    }

    @Test
    void shouldConvertDebitAndCreditColumnsToSignedAmounts() {

        ParsedStatement statement = new ParsedStatement(
                List.of("Date", "Description", "Debit", "Credit"),
                List.of(
                        List.of("12/01/2026", "Debit transaction", "50.00", ""),
                        List.of("12/02/2026", "Credit transaction", "", "75.00")
                ),
                "CSV"
        );

        ImportMappingForm mapping = validMapping();
        mapping.setAmountColumn(null);
        mapping.setDebitColumn("Debit");
        mapping.setCreditColumn("Credit");

        ImportResult result = importService.importStatement(
                user.getEmail(),
                "debit-credit.csv",
                "debit-credit-file".getBytes(),
                statement,
                mapping
        );

        assertEquals(2, result.importedRows());
        assertEquals(0, result.errorRows());
        assertEquals(2, transactionCount());

        List<Long> amounts = jdbc.query(
                """
                SELECT amount_minor
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                ORDER BY amount_minor
                """,
                (rs, rowNum) -> rs.getLong("amount_minor"),
                account.getId(),
                user.getId()
        );

        assertEquals(List.of(-5000L, 7500L), amounts);
    }

    @Test
    void shouldPreserveRepeatedTransactionsUsingOccurrenceIndex() {

        ParsedStatement statement = new ParsedStatement(
                List.of("Date", "Description", "Amount"),
                List.of(
                        List.of("12/01/2026", "Same transaction", "100.00"),
                        List.of("12/01/2026", "Same transaction", "100.00")
                ),
                "CSV"
        );

        ImportResult firstResult = importService.importStatement(
                user.getEmail(),
                "repeated-a.csv",
                "repeated-file-a".getBytes(),
                statement,
                validMapping()
        );

        ImportResult secondResult = importService.importStatement(
                user.getEmail(),
                "repeated-b.csv",
                "repeated-file-b".getBytes(),
                statement,
                validMapping()
        );

        assertEquals(2, firstResult.importedRows());
        assertEquals(0, firstResult.errorRows());

        assertEquals(0, secondResult.importedRows());
        assertEquals(2, secondResult.skippedRows());
        assertEquals(0, secondResult.errorRows());

        assertEquals(2, transactionCount());
        assertEquals(2, importCount());
    }

    @Test
    void shouldRecoverExistingProcessingImport()
            throws NoSuchAlgorithmException {

        String contentHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(originalFile)
        );

        entityManager.flush();

        jdbc.update(
                """
                INSERT INTO statement_import
                (id, account_id, user_id, content_sha256,
                 original_filename, import_status, total_rows,
                 imported_rows, skipped_rows, error_rows, created_at)
                VALUES (?, ?, ?, ?, ?, 'PROCESSING', ?, 0, 0, 0, ?)
                """,
                "stale-processing-import",
                account.getId(),
                user.getId(),
                contentHash,
                "statement.csv",
                1,
                LocalDateTime.of(2026, 12, 1, 10, 0)
        );

        ImportResult result = importService.importStatement(
                user.getEmail(),
                "statement.csv",
                originalFile,
                validStatement(),
                validMapping()
        );

        assertFalse(result.duplicateFile());
assertEquals(1, result.totalRows());
assertEquals(1, result.importedRows());
assertEquals(0, result.skippedRows());
assertEquals(0, result.errorRows());

assertEquals(1, transactionCount());
assertEquals(1, importCount());
    }
    @Test
@Transactional(propagation = Propagation.NOT_SUPPORTED)
void shouldHandleTwoConcurrentImportsOfSameFile() throws Exception {

    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);

    Callable<ImportResult> importTask = () -> {

        ready.countDown();

        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException(
                    "Concurrent import test timed out.");
        }

        return importService.importStatement(
                user.getEmail(),
                "concurrent-statement.csv",
                originalFile,
                validStatement(),
                validMapping()
        );
    };

    ExecutorService executor = Executors.newFixedThreadPool(2);

    try {

        Future<ImportResult> first =
                executor.submit(importTask);

        Future<ImportResult> second =
                executor.submit(importTask);

        assertTrue(
                ready.await(10, TimeUnit.SECONDS),
                "Both import tasks should be ready."
        );

        start.countDown();

        ImportResult firstResult =
                first.get(30, TimeUnit.SECONDS);

        ImportResult secondResult =
                second.get(30, TimeUnit.SECONDS);

        assertEquals(
                1,
                firstResult.importedRows()
                        + secondResult.importedRows()
        );

        assertEquals(
                1,
                (firstResult.duplicateFile() ? 1 : 0)
                        + (secondResult.duplicateFile() ? 1 : 0)
        );

        assertEquals(1, transactionCount());
        assertEquals(1, importCount());

    } finally {
        executor.shutdownNow();
    }
}
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void shouldRollbackImportWhenMappingAlreadyExists() {

        ImportMappingForm firstMapping = validMapping();
        firstMapping.setMappingName("My Bank Mapping");
        firstMapping.setSaveMapping(true);

        ImportResult firstResult = importService.importStatement(
                user.getEmail(),
                "first-statement.csv",
                "first-mapping-file".getBytes(),
                validStatement(),
                firstMapping
        );

        assertEquals(1, firstResult.importedRows());
        assertEquals(1, transactionCount());
        assertEquals(1, importCount());

        ImportMappingForm duplicateMapping = validMapping();
        duplicateMapping.setMappingName("My Bank Mapping");
        duplicateMapping.setSaveMapping(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> importService.importStatement(
                        user.getEmail(),
                        "second-statement.csv",
                        "second-mapping-file".getBytes(),
                        validStatement(),
                        duplicateMapping
                )
        );

        assertEquals(1, transactionCount());
        assertEquals(1, importCount());
    }

    @Test
    void shouldRejectRowWhenBothDebitAndCreditAreBlank() {

        ParsedStatement statement = new ParsedStatement(
                List.of("Date", "Description", "Debit", "Credit"),
                List.of(
                        List.of("12/01/2026", "Missing amount", "", "")
                ),
                "CSV"
        );

        ImportMappingForm mapping = validMapping();
        mapping.setAmountColumn(null);
        mapping.setDebitColumn("Debit");
        mapping.setCreditColumn("Credit");

        ImportResult result = importService.importStatement(
                user.getEmail(),
                "blank-debit-credit.csv",
                "blank-debit-credit-file".getBytes(),
                statement,
                mapping
        );

        assertEquals(1, result.totalRows());
        assertEquals(0, result.importedRows());
        assertEquals(0, result.skippedRows());
        assertEquals(1, result.errorRows());

        assertEquals(0, transactionCount());
        assertEquals(1, importCount());

        String status = jdbc.queryForObject(
                """
                SELECT import_status
                FROM statement_import
                WHERE account_id = ? AND user_id = ?
                """,
                String.class,
                account.getId(),
                user.getId()
        );

        assertEquals("FAILED", status);
    }

    @Test
    void shouldRejectAmountWithMoreFractionDigitsThanCurrencyAllows() {

        ParsedStatement statement = new ParsedStatement(
                List.of("Date", "Description", "Amount"),
                List.of(
                        List.of("12/01/2026", "Excess precision", "125.001")
                ),
                "CSV"
        );

        ImportResult result = importService.importStatement(
                user.getEmail(),
                "excess-precision.csv",
                "excess-precision-file".getBytes(),
                statement,
                validMapping()
        );

        assertEquals(1, result.totalRows());
        assertEquals(0, result.importedRows());
        assertEquals(1, result.errorRows());
        assertEquals(0, transactionCount());

        String status = jdbc.queryForObject(
                """
                SELECT import_status
                FROM statement_import
                WHERE account_id = ? AND user_id = ?
                """,
                String.class,
                account.getId(),
                user.getId()
        );

        assertEquals("FAILED", status);
    }

    private int transactionCount() {

        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM ledger_transaction
                WHERE account_id = ? AND user_id = ?
                """,
                Integer.class,
                account.getId(),
                user.getId()
        );
    }

    private int importCount() {

        return jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM statement_import
                WHERE account_id = ? AND user_id = ?
                """,
                Integer.class,
                account.getId(),
                user.getId()
        );
    }

    private ParsedStatement validStatement() {

        return new ParsedStatement(
                List.of("Date", "Description", "Amount"),
                List.of(
                        List.of("12/01/2026", "Test transaction", "125.00")
                ),
                "CSV"
        );
    }

    private ImportMappingForm validMapping() {

        ImportMappingForm mapping = new ImportMappingForm();

        mapping.setAccountId(account.getId());
        mapping.setDateColumn("Date");
        mapping.setDateFormat("MM/dd/yyyy");
        mapping.setDescriptionColumn("Description");
        mapping.setAmountColumn("Amount");
        mapping.setSaveMapping(false);

        return mapping;
    }
}
