
package com.runway.web;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.Currency;
import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.runway.accounts.domain.Account;
import com.runway.alerts.repository.AlertRepository.AlertRecord;
import com.runway.alerts.service.ShortfallAlertService;
import com.runway.cashflow.SafeToSpendService;
import com.runway.cashflow.SafeToSpendService.SafeToSpendResult;

@Controller
public class HomeController {

    private final SafeToSpendService safeToSpend;
    private final ShortfallAlertService shortfallAlerts;

    public HomeController(
            SafeToSpendService safeToSpend,
            ShortfallAlertService shortfallAlerts) {
        this.safeToSpend = safeToSpend;
        this.shortfallAlerts = shortfallAlerts;
    }

    @GetMapping("/")
    public String home(
            Principal principal,
            @RequestParam(required = false) String accountId,
            Model model) {

        List<Account> accounts =
                safeToSpend.activeAccounts(principal.getName());

        model.addAttribute("accounts", accounts);
        model.addAttribute("pageTitle", "Dashboard · Runway");
        model.addAttribute("alerts", List.of());
        model.addAttribute("activeAlertCount", 0);

        if (accounts.isEmpty()) {
            model.addAttribute("selectedAccountId", "");
            return "home";
        }

        String selectedId = accountId;

        if (selectedId == null || selectedId.isBlank()) {
            selectedId = accounts.getFirst().getId();
        }

        final String chosenId = selectedId;

        Account selected = accounts.stream()
                .filter(account -> account.getId().equals(chosenId))
                .findFirst()
                .orElse(null);

        if (selected == null) {
            model.addAttribute("selectedAccountId", "");
            model.addAttribute(
                    "errorMessage",
                    "Select one of your active accounts.");
            return "home";
        }

        model.addAttribute("selectedAccount", selected);
        model.addAttribute("selectedAccountId", selected.getId());

        var settings = safeToSpend.settings(
                principal.getName(),
                selected.getId());

        model.addAttribute("settings", settings);

        // Alert evaluation is independent of the Safe-to-Spend calculation.
        try {
            List<AlertRecord> activeAlerts = shortfallAlerts.refresh(
                    principal.getName(),
                    selected.getId());

            List<DashboardAlert> dashboardAlerts = activeAlerts.stream()
                    .map(alert -> toDashboardAlert(
                            alert,
                            selected.getCurrencyCode()))
                    .toList();

            model.addAttribute("alerts", dashboardAlerts);
            model.addAttribute(
                    "activeAlertCount",
                    dashboardAlerts.size());

        } catch (IllegalArgumentException | IllegalStateException exception) {
            model.addAttribute(
                    "alertLoadError",
                    "Cash-flow alerts are temporarily unavailable. "
                            + "Your existing dashboard calculations are unaffected.");
        }

        // Keep the existing Safe-to-Spend calculation independent.
        try {
            SafeToSpendResult result = safeToSpend.calculate(
                    principal.getName(),
                    selected.getId());

            model.addAttribute("safeToSpend", result);
            addFormattedAmounts(model, result);

        } catch (IllegalArgumentException | IllegalStateException exception) {
            model.addAttribute("errorMessage", exception.getMessage());
        }

        return "home";
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @PostMapping("/safe-to-spend/settings")
    public String updateSettings(
            Principal principal,
            @RequestParam String accountId,
            @RequestParam BigDecimal taxRatePercent,
            @RequestParam BigDecimal bufferAmount,
            RedirectAttributes redirect) {

        try {
            safeToSpend.updateSettings(
                    principal.getName(),
                    accountId,
                    taxRatePercent,
                    bufferAmount);

            redirect.addFlashAttribute(
                    "successMessage",
                    "Safe-to-spend settings were updated.");

        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirect.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage());
        }

        redirect.addAttribute("accountId", accountId);
        return "redirect:/";
    }

    private DashboardAlert toDashboardAlert(
            AlertRecord alert,
            String currencyCode) {

        String gapDisplay = alert.gapMinor() == null
                ? "Not available"
                : formatMinor(alert.gapMinor(), currencyCode);

        List<String> actions = alert.suggestedActionsText()
                .lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .toList();

        return new DashboardAlert(
                alert.id(),
                alert.severity(),
                alert.title(),
                alert.message(),
                alert.expectedDate(),
                gapDisplay,
                actions);
    }

    private void addFormattedAmounts(
            Model model,
            SafeToSpendResult result) {

        model.addAttribute(
                "currentBalanceDisplay",
                formatMinor(result.currentBalanceMinor(),
                        result.currencyCode()));

        model.addAttribute(
                "billsDueDisplay",
                formatMinor(result.billsDueMinor(),
                        result.currencyCode()));

        model.addAttribute(
                "incomeDisplay",
                formatMinor(result.incomeReceivedThisMonthMinor(),
                        result.currencyCode()));

        model.addAttribute(
                "taxDisplay",
                formatMinor(result.taxSetAsideMinor(),
                        result.currencyCode()));

        model.addAttribute(
                "bufferDisplay",
                formatMinor(result.bufferMinor(),
                        result.currencyCode()));

        model.addAttribute(
                "safeToSpendDisplay",
                formatMinor(result.safeToSpendMinor(),
                        result.currencyCode()));
    }

    private String formatMinor(long amountMinor, String currencyCode) {
        int fractionDigits = Currency.getInstance(
                currencyCode).getDefaultFractionDigits();

        return currencyCode + " "
                + BigDecimal.valueOf(amountMinor, fractionDigits)
                        .toPlainString();
    }

    public record DashboardAlert(
            String id,
            String severity,
            String title,
            String message,
            java.time.LocalDate expectedDate,
            String gapDisplay,
            List<String> suggestedActions) {
    }
}
