
package com.runway.forecast.service;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

class BacktestWindowPlannerTest {

    private final LocalDate firstDate =
            LocalDate.of(2025, 1, 1);

    @Test
    void rejects269DaysOfHistory() {
        LocalDate lastDate = firstDate.plusDays(268);

        assertThrows(
                IllegalStateException.class,
                () -> BacktestWindowPlanner.selectCandidateOrigins(
                        firstDate, lastDate));
    }

    @Test
    void rejects270DaysOfHistory() {
        LocalDate lastDate = firstDate.plusDays(269);

        assertThrows(
                IllegalStateException.class,
                () -> BacktestWindowPlanner.selectCandidateOrigins(
                        firstDate, lastDate));
    }

    @Test
    void rejects299DaysOfHistory() {
        LocalDate lastDate = firstDate.plusDays(298);

        assertThrows(
                IllegalStateException.class,
                () -> BacktestWindowPlanner.selectCandidateOrigins(
                        firstDate, lastDate));
    }

    @Test
    void accepts300DaysWithTwoOrigins() {
        LocalDate lastDate = firstDate.plusDays(299);

        List<LocalDate> origins =
                BacktestWindowPlanner.selectCandidateOrigins(
                        firstDate, lastDate);

        assertEquals(2, origins.size());
        assertEquals(firstDate.plusDays(209), origins.get(0));
        assertEquals(firstDate.plusDays(179), origins.get(1));
    }

    @Test
    void limitsOriginsToTwelve() {
        LocalDate lastDate = firstDate.plusDays(599);

        List<LocalDate> origins =
                BacktestWindowPlanner.selectCandidateOrigins(
                        firstDate, lastDate);

        assertEquals(12, origins.size());

        for (int i = 1; i < origins.size(); i++) {
            assertEquals(
                    30,
                    java.time.temporal.ChronoUnit.DAYS.between(
                            origins.get(i), origins.get(i - 1)));
        }
    }

    @Test
    void rejectsMissingDates() {
        assertThrows(
                IllegalStateException.class,
                () -> BacktestWindowPlanner.selectCandidateOrigins(
                        null, firstDate));
    }

    @Test
    void rejectsReversedDates() {
        assertThrows(
                IllegalArgumentException.class,
                () -> BacktestWindowPlanner.selectCandidateOrigins(
                        firstDate.plusDays(10), firstDate));
    }
}
