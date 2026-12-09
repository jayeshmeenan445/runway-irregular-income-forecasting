
package com.runway.scenarios.web;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.forecast.client.AnalyticsUnavailableException;
import com.runway.forecast.client.ForecastContract.ForecastPoint;
import com.runway.forecast.client.ForecastContract.ForecastResponse;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;
import com.runway.scenarios.repository.ScenarioRepository;
import com.runway.scenarios.repository.ScenarioRepository.ScenarioRecord;
import com.runway.scenarios.service.ScenarioApplicationService;
import com.runway.scenarios.service.ScenarioApplicationService.ScenarioResult;
import com.runway.shared.Money;

@Controller
public class ScenarioController {

    private final ScenarioApplicationService scenarios;
    private final AccountRepository accounts;
    private final AppUserRepository users;
    private final ScenarioRepository scenarioRepository;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final int horizonDays;

    public ScenarioController(
            ScenarioApplicationService scenarios,
            AccountRepository accounts,
            AppUserRepository users,
            ScenarioRepository scenarioRepository,
            JdbcTemplate jdbc,
            Clock clock,
            @Value("${runway.forecast.default-horizon:90}") int horizonDays) {
        this.scenarios = scenarios;
        this.accounts = accounts;
        this.users = users;
        this.scenarioRepository = scenarioRepository;
        this.jdbc = jdbc;
        this.clock = clock;
        this.horizonDays = horizonDays;
    }

    @GetMapping("/scenarios")
    public String page(
            Principal principal,
            @RequestParam(required = false) String accountId,
            Model model) {

        String userId = resolveUserId(
                principal == null ? null : principal.getName());

        List<Account> activeAccounts =
                accounts.findAllByUserIdAndActiveTrueOrderByNameAsc(userId);

        model.addAttribute("accounts", activeAccounts);
        model.addAttribute("pageTitle", "What-if Scenarios · Runway");

        if (activeAccounts.isEmpty()) {
            model.addAttribute("selectedAccountId", "");
            model.addAttribute("incomeOptions", List.of());
            model.addAttribute("billOptions", List.of());
            model.addAttribute("scenarioHistory", List.of());
            model.addAttribute("comparisonPoints", List.of());
            return "scenarios/list";
        }

        String selectedAccountId = accountId;
        if (selectedAccountId == null || selectedAccountId.isBlank()) {
            selectedAccountId = activeAccounts.getFirst().getId();
        }

        final String chosenAccountId = selectedAccountId;

        Account selectedAccount = activeAccounts.stream()
                .filter(account -> account.getId().equals(chosenAccountId))
                .findFirst()
                .orElse(null);

        if (selectedAccount == null) {
            model.addAttribute("selectedAccountId", "");
            model.addAttribute("incomeOptions", List.of());
            model.addAttribute("billOptions", List.of());
            model.addAttribute("scenarioHistory", List.of());
            model.addAttribute("comparisonPoints", List.of());
            model.addAttribute(
                    "errorMessage",
                    "Select one of your active accounts.");
            return "scenarios/list";
        }

        model.addAttribute("selectedAccount", selectedAccount);
        model.addAttribute("selectedAccountId", selectedAccount.getId());
        model.addAttribute(
                "incomeOptions",
                loadIncomeOptions(selectedAccount, userId));
        model.addAttribute(
                "billOptions",
                loadBillOptions(selectedAccount, userId));
        model.addAttribute(
                "scenarioHistory",
                loadScenarioHistory(selectedAccount, userId));
        model.addAttribute(
                "firstAllowedDate",
                LocalDate.now(clock).plusDays(1));
        model.addAttribute(
                "lastAllowedDate",
                LocalDate.now(clock).plusDays(horizonDays));

        Object result = model.getAttribute("scenarioResult");

        if (result instanceof ScenarioResult scenarioResult
                && selectedAccount.getId().equals(scenarioResult.accountId())) {
            model.addAttribute(
                    "comparisonPoints",
                    buildComparisonPoints(scenarioResult));
        } else {
            model.addAttribute("comparisonPoints", List.of());
        }

        return "scenarios/list";
    }

    @PostMapping("/scenarios/run")
    public String run(
            Principal principal,
            @RequestParam String accountId,
            @RequestParam String name,
            @RequestParam(required = false) String incomeStreamId,
            @RequestParam(defaultValue = "0") int delayDays,
            @RequestParam(defaultValue = "false") boolean removeIncome,
            @RequestParam(required = false) BigDecimal oneOffAmount,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate oneOffDate,
            @RequestParam(required = false) String recurringBillId,
            @RequestParam(required = false) BigDecimal changedBillAmount,
            RedirectAttributes redirect) {

        try {
            if (principal == null || principal.getName() == null) {
                throw new IllegalArgumentException(
                        "A signed-in user is required.");
            }

            String email = principal.getName();

            Account account = requireActiveAccount(email, accountId);

            Long oneOffMinor = oneOffAmount == null
                    ? null
                    : Money.ofMajor(
                            oneOffAmount,
                            account.getCurrencyCode()).minorUnits();

            Long changedBillMinor = changedBillAmount == null
                    ? null
                    : Money.ofMajor(
                            changedBillAmount,
                            account.getCurrencyCode()).minorUnits();

            ScenarioResult result = scenarios.run(
                    email,
                    accountId,
                    name,
                    blankToNull(incomeStreamId),
                    delayDays,
                    removeIncome,
                    oneOffMinor,
                    oneOffDate,
                    blankToNull(recurringBillId),
                    changedBillMinor);

            redirect.addFlashAttribute("scenarioResult", result);
            redirect.addFlashAttribute(
                    "successMessage",
                    "Scenario calculated and its definition saved.");

        } catch (AnalyticsUnavailableException exception) {
            redirect.addFlashAttribute(
                    "errorMessage",
                    "The analytics service is unavailable or returned an invalid result. "
                            + "Your scenario was not saved.");

        } catch (IllegalArgumentException
                | IllegalStateException
                | ArithmeticException exception) {
            redirect.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage());
        }

        redirect.addAttribute("accountId", accountId);
        return "redirect:/scenarios";
    }

    private Account requireActiveAccount(
            String email,
            String accountId) {

        String userId = resolveUserId(email);

        return accounts.findByIdAndUserId(accountId, userId)
                .filter(Account::isActive)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Select one of your active accounts."));
    }

    private String resolveUserId(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "A signed-in user is required.");
        }

        return users.findByEmail(
                        email.trim().toLowerCase(Locale.ROOT))
                .map(AppUser::getId)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "The signed-in user could not be found."));
    }

    private List<ScenarioOption> loadIncomeOptions(
            Account account,
            String userId) {

        return jdbc.query("""
                SELECT id, normalized_payer, mean_amount_minor
                FROM income_stream
                WHERE account_id = ? AND user_id = ?
                  AND expected_next_date IS NOT NULL
                ORDER BY normalized_payer ASC, id ASC
                """,
                (rs, rowNum) -> new ScenarioOption(
                        rs.getString("id"),
                        rs.getString("normalized_payer")
                                + " · "
                                + Money.ofMinor(
                                        rs.getLong("mean_amount_minor"),
                                        account.getCurrencyCode())
                                .format(Locale.getDefault())),
                account.getId(),
                userId);
    }

    private List<ScenarioOption> loadBillOptions(
            Account account,
            String userId) {

        return jdbc.query("""
                SELECT id, normalized_merchant, interval_type,
                       mean_amount_minor
                FROM recurring_bill
                WHERE account_id = ? AND user_id = ?
                  AND active = TRUE AND next_due_date IS NOT NULL
                  AND interval_type IN ('WEEKLY', 'BIWEEKLY', 'MONTHLY')
                ORDER BY normalized_merchant ASC, id ASC
                """,
                (rs, rowNum) -> new ScenarioOption(
                        rs.getString("id"),
                        rs.getString("normalized_merchant")
                                + " · "
                                + rs.getString("interval_type")
                                        .toLowerCase(Locale.ROOT)
                                + " · "
                                + Money.ofMinor(
                                        rs.getLong("mean_amount_minor"),
                                        account.getCurrencyCode())
                                .format(Locale.getDefault())),
                account.getId(),
                userId);
    }

    private List<ScenarioHistoryItem> loadScenarioHistory(
            Account account,
            String userId) {

        List<ScenarioRecord> records =
                scenarioRepository.findAllByAccountIdAndUserId(
                        account.getId(),
                        userId);

        Map<String, String> incomeNames = new HashMap<>();

        for (ScenarioOption option : loadIncomeOptions(account, userId)) {
            incomeNames.put(option.id(), option.label());
        }

        Map<String, String> billNames = new HashMap<>();

        for (ScenarioOption option : loadBillOptions(account, userId)) {
            billNames.put(option.id(), option.label());
        }

        List<ScenarioHistoryItem> history = new ArrayList<>();

        for (ScenarioRecord record : records) {
            List<String> changes = new ArrayList<>();

            if (record.incomeStreamId() != null) {
                String label = incomeNames.getOrDefault(
                        record.incomeStreamId(),
                        "Income stream");

                changes.add(record.removeIncome()
                        ? label + " removed"
                        : label + " delayed by "
                                + record.delayDays() + " days");
            }

            if (record.oneOffAmountMinor() != null) {
                String amount = Money.ofMinor(
                        record.oneOffAmountMinor(),
                        account.getCurrencyCode())
                        .format(Locale.getDefault());

                changes.add(
                        "One-off " + amount + " on " + record.oneOffDate());
            }

            if (record.recurringBillId() != null) {
                String label = billNames.getOrDefault(
                        record.recurringBillId(),
                        "Recurring bill");

                String amount = Money.ofMinor(
                        record.changedBillAmountMinor(),
                        account.getCurrencyCode())
                        .format(Locale.getDefault());

                changes.add(label + " changed to " + amount);
            }

            history.add(new ScenarioHistoryItem(
                    record.id(),
                    record.name(),
                    String.join(" · ", changes),
                    record.createdAt()));
        }

        return List.copyOf(history);
    }

    private List<ComparisonPoint> buildComparisonPoints(
            ScenarioResult result) {

        ForecastResponse baseline = result.baselineForecast();
        ForecastResponse modified = result.scenarioForecast();

        if (baseline == null || modified == null
                || baseline.points() == null
                || modified.points() == null
                || baseline.points().size() != modified.points().size()) {
            return List.of();
        }

        List<ComparisonPoint> points =
                new ArrayList<>(baseline.points().size());

        for (int i = 0; i < baseline.points().size(); i++) {
            ForecastPoint basePoint = baseline.points().get(i);
            ForecastPoint scenarioPoint = modified.points().get(i);

            points.add(new ComparisonPoint(
                    basePoint.forecastDate().toString(),
                    basePoint.p10Minor(),
                    basePoint.p50Minor(),
                    basePoint.p90Minor(),
                    scenarioPoint.p10Minor(),
                    scenarioPoint.p50Minor(),
                    scenarioPoint.p90Minor()));
        }

        return List.copyOf(points);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank()
                ? null
                : value.trim();
    }

    public record ScenarioOption(String id, String label) {}

    public record ScenarioHistoryItem(
            String id,
            String name,
            String summary,
            java.time.LocalDateTime createdAt) {}

    public record ComparisonPoint(
            String date,
            long baselineP10,
            long baselineP50,
            long baselineP90,
            long scenarioP10,
            long scenarioP50,
            long scenarioP90) {}
}
