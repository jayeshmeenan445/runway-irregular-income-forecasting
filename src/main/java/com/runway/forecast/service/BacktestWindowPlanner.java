
package com.runway.forecast.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

final class BacktestWindowPlanner {

    private static final int HISTORY_DAYS = 180;
    private static final int HORIZON_DAYS = 90;
    private static final int MAX_ORIGINS = 12;
    private static final int ORIGIN_SPACING_DAYS = 30;

    private BacktestWindowPlanner() {}

    static List<LocalDate> selectCandidateOrigins(
            LocalDate firstDate,
            LocalDate lastDate) {

        if (firstDate == null || lastDate == null) {
            throw new IllegalStateException(
                    "Import transaction history before running a backtest.");
        }

        if (lastDate.isBefore(firstDate)) {
            throw new IllegalArgumentException(
                    "The last transaction date cannot precede the first.");
        }

        LocalDate latestOrigin =
                lastDate.minusDays(HORIZON_DAYS);

        LocalDate earliestOrigin =
                firstDate.plusDays(HISTORY_DAYS - 1L);

        if (latestOrigin.isBefore(earliestOrigin)
                || latestOrigin.equals(earliestOrigin)) {
            throw new IllegalStateException(
                    "Backtesting needs at least 300 calendar days "
                    + "of transaction history to evaluate two origins.");
        }

        List<LocalDate> candidates = new ArrayList<>();

        for (int index = 0; index < MAX_ORIGINS; index++) {
            LocalDate candidate = latestOrigin.minusDays(
                    (long) index * ORIGIN_SPACING_DAYS);

            if (candidate.isBefore(earliestOrigin)) {
                break;
            }

            candidates.add(candidate);
        }

        if (candidates.size() < 2) {
            throw new IllegalStateException(
                    "At least two historical evaluation origins are required.");
        }

        return List.copyOf(candidates);
    }
}
