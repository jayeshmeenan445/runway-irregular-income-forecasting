package com.runway.ingestion.web;

import com.runway.audit.service.AuditService;
import com.runway.ingestion.dto.ImportMappingForm;
import com.runway.ingestion.service.ImportResult;
import com.runway.ingestion.service.ImportWorkspaceService;
import com.runway.ingestion.service.ParsedStatement;
import com.runway.ingestion.service.StatementImportService;
import com.runway.ingestion.service.StatementParseException;
import com.runway.ingestion.service.StatementParser;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Controller
public class ImportController {

    private static final String DRAFT_KEY = "runway.import.preview";

    private final StatementParser parser;
    private final StatementImportService importService;
    private final ImportWorkspaceService workspace;
    private final AuditService auditService;

    public ImportController(
            StatementParser parser,
            StatementImportService importService,
            ImportWorkspaceService workspace,
            AuditService auditService) {
        this.parser = parser;
        this.importService = importService;
        this.workspace = workspace;
        this.auditService = auditService;
    }

    @GetMapping("/imports")
    public String imports(Principal principal, Model model) {
        model.addAttribute("imports", workspace.imports(principal.getName()));
        model.addAttribute("pageTitle", "Statement imports · Runway");
        return "imports/list";
    }

    @GetMapping("/imports/new")
    public String newImport(Principal principal, Model model) {
        model.addAttribute("accounts", workspace.activeAccounts(principal.getName()));
        model.addAttribute("pageTitle", "Import a statement · Runway");
        return "imports/new";
    }

    @PostMapping("/imports/preview")
    public String preview(
            @RequestParam("accountId") String accountId,
            @RequestParam("file") MultipartFile file,
            Principal principal,
            HttpSession session,
            Model model) {

        try {
            List<String> ownedAccountIds = workspace.activeAccounts(principal.getName())
                    .stream()
                    .map(account -> account.getId())
                    .toList();

            if (!ownedAccountIds.contains(accountId)) {
                throw new IllegalArgumentException(
                        "Select one of your active accounts.");
            }

            ParsedStatement parsed = parser.parse(file);

            session.setAttribute(
                    DRAFT_KEY,
                    new ImportDraft(
                            file.getOriginalFilename(),
                            file.getBytes(),
                            parsed,
                            accountId));

            populatePreviewModel(
                    model,
                    parsed,
                    accountId,
                    principal.getName(),
                    defaultMapping(parsed, accountId));

            return "imports/preview";

        } catch (StatementParseException | IllegalArgumentException exception) {
            model.addAttribute("error", exception.getMessage());
            model.addAttribute(
                    "accounts",
                    workspace.activeAccounts(principal.getName()));
            model.addAttribute("pageTitle", "Import a statement · Runway");
            return "imports/new";

        } catch (Exception exception) {
            model.addAttribute(
                    "error",
                    "The file could not be prepared. Please try again.");
            model.addAttribute(
                    "accounts",
                    workspace.activeAccounts(principal.getName()));
            model.addAttribute("pageTitle", "Import a statement · Runway");
            return "imports/new";
        }
    }

    @PostMapping("/imports/commit")
    public String commit(
            @Valid @ModelAttribute("mapping") ImportMappingForm mapping,
            BindingResult binding,
            Principal principal,
            HttpSession session,
            Model model) {

        ImportDraft draft =
                (ImportDraft) session.getAttribute(DRAFT_KEY);

        if (draft == null) {
            return "redirect:/imports/new?expired";
        }

        if (binding.hasErrors()) {
            model.addAttribute(
                    "error",
                    "Complete the required column selections.");

            populatePreviewModel(
                    model,
                    draft.statement(),
                    draft.accountId(),
                    principal.getName(),
                    mapping);

            return "imports/preview";
        }

        try {
            if (!draft.accountId().equals(mapping.getAccountId())) {
                throw new IllegalArgumentException(
                        "The selected account does not match the uploaded preview. "
                                + "Start the import again.");
            }

            ImportResult result = importService.importStatement(
                    principal.getName(),
                    draft.filename(),
                    draft.bytes(),
                    draft.statement(),
                    mapping);

            session.removeAttribute(DRAFT_KEY);

            auditService.record(
                    workspace.userId(principal.getName()),
                    "STATEMENT_IMPORT",
                    "SUCCESS",
                    "A statement import was processed");

            session.setAttribute("runway.import.result", result);

            return "redirect:/imports/result";

        } catch (RuntimeException exception) {
            model.addAttribute("error", exception.getMessage());

            populatePreviewModel(
                    model,
                    draft.statement(),
                    draft.accountId(),
                    principal.getName(),
                    mapping);

            return "imports/preview";
        }
    }

    @GetMapping("/imports/result")
    public String result(HttpSession session, Model model) {
        ImportResult result =
                (ImportResult) session.getAttribute("runway.import.result");

        if (result == null) {
            return "redirect:/imports";
        }

        model.addAttribute("result", result);
        model.addAttribute("pageTitle", "Import result · Runway");
        return "imports/result";
    }

    @GetMapping("/imports/sample.csv")
    public ResponseEntity<byte[]> sampleCsv() {
        String csv = """
                Date,Description,Amount,Balance
                2026-11-01,Sample client payment,12500.00,42500.00
                2026-11-03,Groceries,-1850.50,40649.50
                2026-11-07,Sample utility bill,-920.00,39729.50
                """;

        return ResponseEntity.ok()
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=runway-sample-statement.csv")
                .contentType(
                        MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8));
    }

    @GetMapping("/transactions")
    public String transactions(Principal principal, Model model) {
        List<Map<String, Object>> transactions =
                workspace.transactions(principal.getName());

        model.addAttribute(
                "transactions",
                transactions.stream().map(row -> {
                    String currencyCode =
                            (String) row.get("currency_code");

                    int digits = Currency.getInstance(currencyCode)
                            .getDefaultFractionDigits();

                    BigDecimal amount = BigDecimal.valueOf(
                            ((Number) row.get("amount_minor")).longValue(),
                            digits);

                    return new TransactionRow(
                            LocalDate.parse(
                                    row.get("transaction_date").toString()),
                            (String) row.get("description"),
                            (String) row.get("account_name"),
                            (String) row.get("category"),
                            currencyCode,
                            amount.toPlainString());
                }).toList());

        model.addAttribute("pageTitle", "Transactions · Runway");
        return "transactions/list";
    }

    private void populatePreviewModel(
            Model model,
            ParsedStatement parsed,
            String accountId,
            String email,
            ImportMappingForm mapping) {

        model.addAttribute("headers", parsed.headers());

        // Show up to 20 rows, matching the import preview requirement.
        model.addAttribute(
                "sampleRows",
                parsed.rows().stream().limit(20).toList());

        model.addAttribute(
                "accounts",
                workspace.activeAccounts(email));

        model.addAttribute("selectedAccountId", accountId);
        model.addAttribute("mapping", mapping);
        model.addAttribute(
                "pageTitle",
                "Map statement columns · Runway");
    }

    private ImportMappingForm defaultMapping(
            ParsedStatement parsed,
            String accountId) {

        ImportMappingForm form = new ImportMappingForm();

        form.setAccountId(accountId);

        form.setDateColumn(
                guess(parsed.headers(),
                        "date",
                        "transaction date",
                        "value date"));

        form.setDateFormat(
                guessDateFormat(parsed));

        form.setDescriptionColumn(
                guess(parsed.headers(),
                        "description",
                        "narration",
                        "particulars",
                        "details"));

        form.setAmountColumn(
                guess(parsed.headers(),
                        "amount",
                        "transaction amount"));

        form.setDebitColumn(
                guess(parsed.headers(),
                        "debit",
                        "withdrawal"));

        form.setCreditColumn(
                guess(parsed.headers(),
                        "credit",
                        "deposit"));

        form.setBalanceColumn(
                guess(parsed.headers(),
                        "balance",
                        "closing balance"));

        if (form.getAmountColumn() != null
                && !form.getAmountColumn().isBlank()) {
            form.setDebitColumn("");
            form.setCreditColumn("");
        } else {
            form.setAmountColumn("");
        }

        return form;
    }

    private String guessDateFormat(ParsedStatement parsed) {
        String dateColumn = guess(
                parsed.headers(),
                "date",
                "transaction date",
                "value date");

        if (dateColumn == null || dateColumn.isBlank()) {
            return "yyyy-MM-dd";
        }

        int dateIndex = parsed.headers().indexOf(dateColumn);

        for (List<String> row : parsed.rows()) {
            if (dateIndex < 0 || dateIndex >= row.size()) {
                continue;
            }

            String sample = row.get(dateIndex);

            if (sample == null || sample.isBlank()) {
                continue;
            }

            String value = sample.trim();

            for (String format : List.of(
                    "yyyy-MM-dd",
                    "dd/MM/yyyy",
                    "dd-MM-yyyy",
                    "MM/dd/yyyy",
                    "d/M/yyyy")) {

                try {
                    DateTimeFormatter formatter =
                            DateTimeFormatter.ofPattern(
                                    format.replace("yyyy", "uuuu"),
                                    Locale.ROOT);

                    LocalDate.parse(value, formatter);
                    return format;

                } catch (DateTimeParseException ignored) {
                    // Try the next supported date format.
                }
            }
        }

        // Safe fallback. The user can still select another format.
        return "yyyy-MM-dd";
    }

    private String guess(
            List<String> headers,
            String... candidates) {

        for (String candidate : candidates) {
            for (String header : headers) {
                if (header.trim().equalsIgnoreCase(candidate)) {
                    return header;
                }
            }
        }

        return "";
    }

    private record ImportDraft(
            String filename,
            byte[] bytes,
            ParsedStatement statement,
            String accountId) {
    }

    public record TransactionRow(
            LocalDate date,
            String description,
            String accountName,
            String category,
            String currencyCode,
            String amount) {
    }
}