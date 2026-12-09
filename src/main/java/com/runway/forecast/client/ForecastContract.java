
package com.runway.forecast.client;

import java.time.LocalDate;
import java.util.List;

public final class ForecastContract {

    private ForecastContract() {}

    public record IncomeStreamInput(
            long meanAmountMinor,
            int cadenceDays,
            LocalDate expectedNextDate,
            double coefficientVariation,
            double meanLatenessDays,
            int reliabilityScore,
            List<Long> amountSamplesMinor) {}

    public record RecurringBillInput(
            long meanAmountMinor,
            int intervalDays,
            LocalDate nextDueDate,
            double amountTolerancePercent) {}

    public record ExpenseObservation(
            long amountMinor,
            int weekday) {}

    public record VariableSpendingHistory(
            int observedDays,
            List<ExpenseObservation> expenses) {}

    public record ForecastRequest(
            String contractVersion,
            String currencyCode,
            LocalDate asOfDate,
            long currentBalanceMinor,
            int horizonDays,
            int simulationRuns,
            long seed,
            List<IncomeStreamInput> incomeStreams,
            List<RecurringBillInput> recurringBills,
            VariableSpendingHistory variableSpendingHistory,
            List<LocalDate> holidayDates,
            double weekendSpendingMultiplier,
            double holidaySpendingMultiplier) {}

    public record ForecastPoint(
            Integer dayOffset,
            LocalDate forecastDate,
            Long p10Minor,
            Long p50Minor,
            Long p90Minor) {}

    public record ForecastResponse(
            String contractVersion,
            String currencyCode,
            String serviceStatus,
            Integer simulationRuns,
            Long seed,
            List<String> assumptions,
            List<ForecastPoint> points) {}

    // Backtesting: actual outcomes remain separate from forecast inputs.
    public record BacktestObservation(
            LocalDate observedDate,
            long actualBalanceMinor) {}

    public record BacktestOriginInput(
            ForecastRequest forecastRequest,
            List<BacktestObservation> actualBalances) {}

    public record BacktestRequest(
            String contractVersion,
            String currencyCode,
            List<BacktestOriginInput> origins) {}

    public record BacktestOriginResult(
            LocalDate originDate,
            Integer horizonDays,
            Integer observations,
            Integer coveredObservations,
            Double coveragePercent,
            Long maeMinor) {}

    public record BacktestResponse(
            String contractVersion,
            String currencyCode,
            String serviceStatus,
            List<BacktestOriginResult> origins,
            Integer observations,
            Integer coveredObservations,
            Double coveragePercent,
            Long maeMinor) {}

    // What-if scenario request.
    // Optional fields are nullable; delayDays and removeIncome have defaults.
    public record ScenarioRequest(
            ForecastRequest forecastRequest,
            Integer incomeStreamIndex,
            int delayDays,
            boolean removeIncome,
            Long oneOffAmountMinor,
            LocalDate oneOffDate,
            Integer recurringBillIndex,
            Long changedBillAmountMinor) {}

    // Python returns both the unchanged baseline and modified scenario.
    public record ScenarioResponse(
            String contractVersion,
            String currencyCode,
            String serviceStatus,
            ForecastResponse baselineForecast,
            ForecastResponse scenarioForecast) {}
}
