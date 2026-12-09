package com.runway.scenarios.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.runway.forecast.client.AnalyticsClient;
import com.runway.forecast.client.AnalyticsUnavailableException;
import com.runway.forecast.client.ForecastContract.ForecastRequest;
import com.runway.forecast.client.ForecastContract.ScenarioRequest;
import com.runway.forecast.client.ForecastContract.ScenarioResponse;
import com.runway.forecast.service.ForecastApplicationService;
import com.runway.forecast.service.ForecastApplicationService.ScenarioContext;
import com.runway.scenarios.repository.ScenarioRepository;
import com.runway.scenarios.repository.ScenarioRepository.ScenarioRecord;

/**
 * Coordinates authorized what-if calculations and persists only validated
 * scenario definitions. Forecast outputs remain transient and are not stored
 * in the current scenario schema.
 */
@Service
public class ScenarioApplicationService {

    private final ForecastApplicationService forecasts;
    private final AnalyticsClient analytics;
    private final ScenarioRepository scenarios;
    private final Clock clock;

    public ScenarioApplicationService(
            ForecastApplicationService forecasts,
            AnalyticsClient analytics,
            ScenarioRepository scenarios,
            Clock clock) {
        this.forecasts = forecasts;
        this.analytics = analytics;
        this.scenarios = scenarios;
        this.clock = clock;
    }

    public ScenarioResult run(
            String email,
            String accountId,
            String name,
            String incomeStreamId,
            int delayDays,
            boolean removeIncome,
            Long oneOffAmountMinor,
            LocalDate oneOffDate,
            String recurringBillId,
            Long changedBillAmountMinor) {

        String normalizedName = validateAndNormalizeName(name);
        validateChanges(
                incomeStreamId,
                delayDays,
                removeIncome,
                oneOffAmountMinor,
                oneOffDate,
                recurringBillId,
                changedBillAmountMinor);

        ScenarioContext context = forecasts.prepareScenarioContext(
                email,
                accountId,
                incomeStreamId,
                recurringBillId);

        ForecastRequest forecastRequest = context.forecastRequest();
        validateOneOffDate(oneOffDate, forecastRequest);

        ScenarioRequest request = new ScenarioRequest(
                forecastRequest,
                context.incomeStreamIndex(),
                delayDays,
                removeIncome,
                oneOffAmountMinor,
                oneOffDate,
                context.recurringBillIndex(),
                changedBillAmountMinor);

        // The analytics call is intentionally outside a database transaction.
        // Persist only after both returned forecasts pass contract validation.
        ScenarioResponse response = analytics.scenario(request);
        validateScenarioResponse(forecastRequest, response, context);

        LocalDateTime now = LocalDateTime.now(clock);
        String scenarioId = UUID.randomUUID().toString();

        ScenarioRecord record = new ScenarioRecord(
                scenarioId,
                context.accountId(),
                context.userId(),
                normalizedName,
                incomeStreamId,
                delayDays,
                removeIncome,
                oneOffAmountMinor,
                oneOffDate,
                recurringBillId,
                changedBillAmountMinor,
                forecastRequest.seed(),
                now,
                now);

        scenarios.save(record);

        return new ScenarioResult(
                scenarioId,
                context.accountId(),
                context.accountName(),
                context.currencyCode(),
                normalizedName,
                forecastRequest.seed(),
                response.baselineForecast(),
                response.scenarioForecast(),
                now);
    }

    private void validateScenarioResponse(
            ForecastRequest request,
            ScenarioResponse response,
            ScenarioContext context) {

        if (response == null
                || !"1".equals(response.contractVersion())
                || !context.currencyCode().equals(response.currencyCode())
                || !"SUCCESS".equals(response.serviceStatus())
                || response.baselineForecast() == null
                || response.scenarioForecast() == null) {
            throw new AnalyticsUnavailableException(
                    "The analytics service returned an incompatible scenario response.");
        }

        forecasts.validateScenarioForecast(
                request,
                response.baselineForecast());

        forecasts.validateScenarioForecast(
                request,
                response.scenarioForecast());
    }

    private String validateAndNormalizeName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(
                    "Enter a name for this scenario.");
        }

        String normalized = name.trim();

        if (normalized.length() > 120) {
            throw new IllegalArgumentException(
                    "Scenario names must be 120 characters or fewer.");
        }

        return normalized;
    }

    private void validateChanges(
            String incomeStreamId,
            int delayDays,
            boolean removeIncome,
            Long oneOffAmountMinor,
            LocalDate oneOffDate,
            String recurringBillId,
            Long changedBillAmountMinor) {

        boolean hasIncomeId = hasText(incomeStreamId);
        boolean hasIncomeAction = delayDays > 0 || removeIncome;

        if (delayDays < 0 || delayDays > 365) {
            throw new IllegalArgumentException(
                    "Income delay must be between 0 and 365 days.");
        }

        if (hasIncomeId != hasIncomeAction) {
            throw new IllegalArgumentException(
                    "Select an income stream and either delay or remove it.");
        }

        if (removeIncome && delayDays > 0) {
            throw new IllegalArgumentException(
                    "An income stream cannot be delayed and removed together.");
        }

        if (!hasIncomeId && incomeStreamId != null) {
            throw new IllegalArgumentException(
                    "The selected income stream ID is invalid.");
        }

        boolean hasOneOffAmount = oneOffAmountMinor != null;
        boolean hasOneOffDate = oneOffDate != null;

        if (hasOneOffAmount != hasOneOffDate) {
            throw new IllegalArgumentException(
                    "A one-off amount and date must be supplied together.");
        }

        if (oneOffAmountMinor != null
                && (oneOffAmountMinor == 0L
                || oneOffAmountMinor == Long.MIN_VALUE)) {
            throw new IllegalArgumentException(
                    "The one-off amount is outside the supported money range.");
        }

        boolean hasBillId = hasText(recurringBillId);
        boolean hasChangedBillAmount = changedBillAmountMinor != null;

        if (hasBillId != hasChangedBillAmount) {
            throw new IllegalArgumentException(
                    "Select a recurring bill and enter its new positive amount.");
        }

        if (changedBillAmountMinor != null
                && changedBillAmountMinor <= 0) {
            throw new IllegalArgumentException(
                    "The changed recurring bill amount must be positive.");
        }

        if (!hasBillId && recurringBillId != null) {
            throw new IllegalArgumentException(
                    "The selected recurring bill ID is invalid.");
        }

        if (!hasIncomeAction && !hasOneOffAmount && !hasChangedBillAmount) {
            throw new IllegalArgumentException(
                    "Add at least one change to the scenario.");
        }
    }

    private void validateOneOffDate(
            LocalDate oneOffDate,
            ForecastRequest request) {

        if (oneOffDate == null) {
            return;
        }

        LocalDate firstAllowed = request.asOfDate().plusDays(1);
        LocalDate lastAllowed = request.asOfDate()
                .plusDays(request.horizonDays());

        if (oneOffDate.isBefore(firstAllowed)
                || oneOffDate.isAfter(lastAllowed)) {
            throw new IllegalArgumentException(
                    "The one-off date must fall inside the forecast horizon.");
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record ScenarioResult(
            String scenarioId,
            String accountId,
            String accountName,
            String currencyCode,
            String name,
            long seed,
            com.runway.forecast.client.ForecastContract.ForecastResponse baselineForecast,
            com.runway.forecast.client.ForecastContract.ForecastResponse scenarioForecast,
            LocalDateTime createdAt) {}
}
