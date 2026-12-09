package com.runway.forecast.web;

import java.security.Principal;
import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.runway.accounts.domain.Account;
import com.runway.forecast.client.AnalyticsUnavailableException;
import com.runway.forecast.client.ForecastContract.ForecastPoint;
import com.runway.forecast.service.ForecastApplicationService;
import com.runway.forecast.service.ForecastApplicationService.ForecastResult;
import com.runway.forecast.service.ForecastBacktestService;
import com.runway.forecast.service.ForecastBacktestService.BacktestResult;

@Controller
public class ForecastController {

    private final ForecastApplicationService forecasts;
    private final ForecastBacktestService backtests;

    public ForecastController(
            ForecastApplicationService forecasts,
            ForecastBacktestService backtests) {
        this.forecasts = forecasts;
        this.backtests = backtests;
    }

    @GetMapping("/forecast")
    public String page(
            Principal principal,
            @RequestParam(required = false) String accountId,
            Model model) {

        List<Account> accounts =
                forecasts.activeAccounts(principal.getName());

        model.addAttribute("accounts", accounts);
        model.addAttribute("pageTitle", "Balance Forecast · Runway");

        if (accounts.isEmpty()) {
            model.addAttribute("selectedAccountId", "");
            model.addAttribute("points", List.of());
            return "forecast/list";
        }

        String selectedId = accountId;

        if (selectedId == null || selectedId.isBlank()) {
            selectedId = accounts.getFirst().getId();
        }

        final String chosenId = selectedId;

        boolean owned = accounts.stream()
                .anyMatch(account -> account.getId().equals(chosenId));

        if (!owned) {
            model.addAttribute("selectedAccountId", "");
            model.addAttribute("points", List.of());
            model.addAttribute(
                    "errorMessage",
                    "Select one of your active accounts.");
            return "forecast/list";
        }

        Account selected = accounts.stream()
                .filter(account -> account.getId().equals(chosenId))
                .findFirst()
                .orElseThrow();

        model.addAttribute("selectedAccountId", chosenId);
        model.addAttribute("selectedAccount", selected);

        try {
            List<ForecastPoint> points =
                    forecasts.latest(principal.getName(), chosenId);

            model.addAttribute("points", points);
            addChartData(model, points);

        } catch (IllegalArgumentException | IllegalStateException exception) {
            model.addAttribute("points", List.of());
            model.addAttribute("errorMessage", exception.getMessage());
        }

        return "forecast/list";
    }

    @PostMapping("/forecast/generate")
    public String generate(
            Principal principal,
            @RequestParam String accountId,
            RedirectAttributes redirect) {

        try {
            ForecastResult result =
                    forecasts.generate(principal.getName(), accountId);

            redirect.addFlashAttribute(
                    "successMessage",
                    "Your " + result.horizonDays()
                            + "-day forecast was generated using "
                            + result.simulationRuns() + " simulations.");

        } catch (AnalyticsUnavailableException exception) {
            redirect.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage());

        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirect.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage());
        }

        redirect.addAttribute("accountId", accountId);
        return "redirect:/forecast";
    }

    @PostMapping("/forecast/backtest")
    public String backtest(
            Principal principal,
            @RequestParam String accountId,
            RedirectAttributes redirect) {

        try {
            BacktestResult result =
                    backtests.run(principal.getName(), accountId);

            redirect.addFlashAttribute("backtestResult", result);

        } catch (AnalyticsUnavailableException exception) {
            redirect.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage());

        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirect.addFlashAttribute(
                    "errorMessage",
                    exception.getMessage());
        }

        redirect.addAttribute("accountId", accountId);
        return "redirect:/forecast";
    }

    private void addChartData(
            Model model,
            List<ForecastPoint> points) {

        model.addAttribute(
                "chartLabels",
                points.stream()
                        .map(point -> point.forecastDate().toString())
                        .toList());

        model.addAttribute(
                "p10Values",
                points.stream().map(ForecastPoint::p10Minor).toList());

        model.addAttribute(
                "p50Values",
                points.stream().map(ForecastPoint::p50Minor).toList());

        model.addAttribute(
                "p90Values",
                points.stream().map(ForecastPoint::p90Minor).toList());
    }
}