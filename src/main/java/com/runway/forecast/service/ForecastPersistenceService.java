package com.runway.forecast.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.runway.forecast.client.ForecastContract.ForecastPoint;
import com.runway.forecast.client.ForecastContract.ForecastResponse;

@Service
public class ForecastPersistenceService {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ForecastPersistenceService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    public String save(String accountId, String userId, int horizonDays, ForecastResponse response) {
        String snapshotId = UUID.randomUUID().toString();
        String assumptions = String.join("\n", response.assumptions());
        if (assumptions.length() > 4000) {
            assumptions = assumptions.substring(0, 4000);
        }
        jdbc.update("""
                INSERT INTO forecast_snapshot
                    (id, account_id, user_id, forecast_date, horizon_days,
                     seed, simulation_runs, assumptions_text, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                snapshotId, accountId, userId,
                response.points().getFirst().forecastDate(), horizonDays,
                response.seed(), response.simulationRuns(), assumptions,
                LocalDateTime.now(clock));

        for (ForecastPoint point : response.points()) {
            jdbc.update("""
                    INSERT INTO forecast_point
                        (id, snapshot_id, user_id, day_offset, forecast_date,
                         p10_minor, p50_minor, p90_minor)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    UUID.randomUUID().toString(), snapshotId, userId,
                    point.dayOffset(), point.forecastDate(),
                    point.p10Minor(), point.p50Minor(), point.p90Minor());
        }
        return snapshotId;
    }

    public List<ForecastPoint> latestPoints(String accountId, String userId) {
        return jdbc.query("""
                SELECT p.day_offset, p.forecast_date,
                       p.p10_minor, p.p50_minor, p.p90_minor
                FROM forecast_point p
                JOIN forecast_snapshot s
                  ON s.id = p.snapshot_id AND s.user_id = p.user_id
                WHERE s.account_id = ? AND s.user_id = ?
                  AND s.id = (
                      SELECT s2.id FROM forecast_snapshot s2
                      WHERE s2.account_id = ? AND s2.user_id = ?
                      ORDER BY s2.created_at DESC, s2.id DESC
                      LIMIT 1
                  )
                ORDER BY p.day_offset ASC
                """,
                (rs, rowNum) -> new ForecastPoint(
                        rs.getInt("day_offset"),
                        rs.getObject("forecast_date", java.time.LocalDate.class),
                        rs.getLong("p10_minor"),
                        rs.getLong("p50_minor"),
                        rs.getLong("p90_minor")),
                accountId, userId, accountId, userId);
    }
}
