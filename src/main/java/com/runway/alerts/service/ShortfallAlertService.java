
package com.runway.alerts.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.runway.accounts.repository.AccountRepository;
import com.runway.alerts.repository.AlertRepository;
import com.runway.alerts.repository.AlertRepository.AlertRecord;
import com.runway.cashflow.SafeToSpendService;
import com.runway.cashflow.SafeToSpendService.Settings;
import com.runway.forecast.client.ForecastContract.ForecastPoint;
import com.runway.forecast.service.ForecastApplicationService;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

@Service
public class ShortfallAlertService {

    private static final String ALERT_TYPE = "CASH_SHORTFALL";

    private static final String SUGGESTED_ACTIONS = """
            1. Review upcoming expenses and consider postponing non-essential spending.
            2. Check expected income dates and confirm whether payments are on schedule.
            3. Review your cash buffer and consider adjusting planned spending.
            """;

    private final ForecastApplicationService forecasts;
    private final SafeToSpendService safeToSpend;
    private final AlertRepository alerts;
    private final AppUserRepository users;
    private final AccountRepository accounts;
    private final Clock clock;

    public ShortfallAlertService(
            ForecastApplicationService forecasts,
            SafeToSpendService safeToSpend,
            AlertRepository alerts,
            AppUserRepository users,
            AccountRepository accounts,
            Clock clock) {
        this.forecasts = forecasts;
        this.safeToSpend = safeToSpend;
        this.alerts = alerts;
        this.users = users;
        this.accounts = accounts;
        this.clock = clock;
    }

    @Transactional
    public List<AlertRecord> refresh(
            String email,
            String accountId) {

        String normalizedEmail = normalizeEmail(email);

        AppUser user = users.findByEmail(normalizedEmail)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "The signed-in user could not be found."));

        var account = accounts.findByIdAndUserId(
                accountId,
                user.getId())
                .filter(com.runway.accounts.domain.Account::isActive)
                .orElseThrow(() ->
                        new IllegalArgumentException(
                                "Select one of your active accounts."));

        Settings settings = safeToSpend.settings(
                normalizedEmail,
                accountId);

        List<ForecastPoint> points = forecasts.latest(
                normalizedEmail,
                accountId);

        if (points == null || points.isEmpty()) {
            return alerts.findActiveByAccountAndUser(
                    accountId,
                    user.getId());
        }

        ForecastPoint firstBreach = points.stream()
                .filter(point ->
                        point != null
                                && point.p10Minor() != null
                                && point.p10Minor()
                                        < settings.bufferMinor())
                .findFirst()
                .orElse(null);

        String dedupeKey = ALERT_TYPE + ":" + accountId;

        if (firstBreach == null) {
            alerts.resolveByUserAndDedupeKey(
                    user.getId(),
                    dedupeKey,
                    LocalDateTime.now(clock));

            return alerts.findActiveByAccountAndUser(
                    accountId,
                    user.getId());
        }

        long gapMinor;

        try {
            gapMinor = Math.subtractExact(
                    settings.bufferMinor(),
                    firstBreach.p10Minor());
        } catch (ArithmeticException exception) {
            throw new IllegalStateException(
                    "The shortfall amount exceeds the supported range.",
                    exception);
        }

        String severity = firstBreach.p10Minor() < 0
                ? "CRITICAL"
                : "WARNING";

        String title = severity.equals("CRITICAL")
                ? "Negative balance risk detected"
                : "Cash buffer shortfall expected";

        String message = "The conservative forecast for "
                + firstBreach.forecastDate()
                + " is below your configured cash buffer by "
                + formatMinor(gapMinor, account.getCurrencyCode())
                + ".";

        AlertRecord alert = AlertRecord.newShortfall(
                accountId,
                user.getId(),
                severity,
                title,
                message,
                firstBreach.forecastDate(),
                gapMinor,
                SUGGESTED_ACTIONS,
                LocalDateTime.now(clock));

        alerts.saveOrRefresh(alert);

        return alerts.findActiveByAccountAndUser(
                accountId,
                user.getId());
    }

    private String formatMinor(long amountMinor, String currencyCode) {
        int fractionDigits = Currency.getInstance(
                currencyCode).getDefaultFractionDigits();

        return currencyCode + " "
                + BigDecimal.valueOf(amountMinor, fractionDigits)
                        .toPlainString();
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "A signed-in user is required.");
        }

        return email.trim().toLowerCase(Locale.ROOT);
    }
}
