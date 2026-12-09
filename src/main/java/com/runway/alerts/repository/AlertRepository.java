
package com.runway.alerts.repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AlertRepository {

    private static final RowMapper<AlertRecord> ROW_MAPPER =
            (rs, rowNum) -> new AlertRecord(
                    rs.getString("id"),
                    rs.getString("account_id"),
                    rs.getString("user_id"),
                    rs.getString("alert_type"),
                    rs.getString("dedupe_key"),
                    rs.getString("severity"),
                    rs.getString("title"),
                    rs.getString("message"),
                    rs.getObject("expected_date", LocalDate.class),
                    rs.getObject("gap_minor", Long.class),
                    rs.getString("suggested_actions_text"),
                    rs.getString("alert_status"),
                    rs.getTimestamp("created_at").toLocalDateTime(),
                    rs.getTimestamp("resolved_at") == null
                            ? null
                            : rs.getTimestamp("resolved_at")
                                    .toLocalDateTime()
            );

    private static final String SELECT_COLUMNS = """
            id, account_id, user_id, alert_type, dedupe_key,
            severity, title, message, expected_date, gap_minor,
            suggested_actions_text, alert_status, created_at, resolved_at
            """;

    private final JdbcTemplate jdbc;

    public AlertRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts a new alert or refreshes the existing alert with the same
     * user-scoped deduplication key.
     */
    @Transactional
    public AlertRecord saveOrRefresh(AlertRecord alert) {

        if (alert == null) {
            throw new IllegalArgumentException("Alert is required.");
        }

        int updated = jdbc.update("""
                UPDATE alert
                SET account_id = ?,
                    alert_type = ?,
                    severity = ?,
                    title = ?,
                    message = ?,
                    expected_date = ?,
                    gap_minor = ?,
                    suggested_actions_text = ?,
                    alert_status = 'ACTIVE',
                    resolved_at = NULL
                WHERE user_id = ?
                  AND dedupe_key = ?
                """,
                alert.accountId(),
                alert.alertType(),
                alert.severity(),
                alert.title(),
                alert.message(),
                alert.expectedDate(),
                alert.gapMinor(),
                alert.suggestedActionsText(),
                alert.userId(),
                alert.dedupeKey());

        if (updated == 1) {
            return alert;
        }

        if (updated > 1) {
            throw new IllegalStateException(
                    "The alert deduplication key is not unique.");
        }

        int inserted = jdbc.update("""
                INSERT INTO alert (
                    id, account_id, user_id, alert_type, dedupe_key,
                    severity, title, message, expected_date, gap_minor,
                    suggested_actions_text, alert_status, created_at,
                    resolved_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, NULL)
                """,
                alert.id(),
                alert.accountId(),
                alert.userId(),
                alert.alertType(),
                alert.dedupeKey(),
                alert.severity(),
                alert.title(),
                alert.message(),
                alert.expectedDate(),
                alert.gapMinor(),
                alert.suggestedActionsText(),
                Timestamp.valueOf(alert.createdAt()));

        if (inserted != 1) {
            throw new IllegalStateException("The alert could not be saved.");
        }

        return alert;
    }

    public List<AlertRecord> findActiveByAccountAndUser(
            String accountId,
            String userId) {

        if (isBlank(accountId) || isBlank(userId)) {
            return List.of();
        }

        return jdbc.query("""
                SELECT %s
                FROM alert
                WHERE account_id = ?
                  AND user_id = ?
                  AND alert_status = 'ACTIVE'
                ORDER BY
                    CASE severity
                        WHEN 'CRITICAL' THEN 1
                        WHEN 'WARNING' THEN 2
                        ELSE 3
                    END,
                    expected_date ASC,
                    created_at DESC
                """.formatted(SELECT_COLUMNS),
                ROW_MAPPER,
                accountId,
                userId);
    }

    public int countActiveByUser(String userId) {

        if (isBlank(userId)) {
            return 0;
        }

        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM alert
                WHERE user_id = ?
                  AND alert_status = 'ACTIVE'
                """,
                Integer.class,
                userId);

        return count == null ? 0 : count;
    }

    @Transactional
    public boolean resolveByUserAndDedupeKey(
            String userId,
            String dedupeKey,
            LocalDateTime resolvedAt) {

        if (isBlank(userId) || isBlank(dedupeKey)
                || resolvedAt == null) {
            return false;
        }

        return jdbc.update("""
                UPDATE alert
                SET alert_status = 'RESOLVED',
                    resolved_at = ?
                WHERE user_id = ?
                  AND dedupe_key = ?
                  AND alert_status = 'ACTIVE'
                """,
                Timestamp.valueOf(resolvedAt),
                userId,
                dedupeKey) == 1;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public record AlertRecord(
            String id,
            String accountId,
            String userId,
            String alertType,
            String dedupeKey,
            String severity,
            String title,
            String message,
            LocalDate expectedDate,
            Long gapMinor,
            String suggestedActionsText,
            String alertStatus,
            LocalDateTime createdAt,
            LocalDateTime resolvedAt) {

        public AlertRecord {
            requireText(id, "Alert ID");
            requireText(accountId, "Account ID");
            requireText(userId, "User ID");
            requireText(alertType, "Alert type");
            requireText(dedupeKey, "Deduplication key");
            requireText(severity, "Severity");
            requireText(title, "Title");
            requireText(message, "Message");
            requireText(suggestedActionsText, "Suggested actions");
            requireText(alertStatus, "Alert status");

            if (title.length() > 200
                    || message.length() > 1000
                    || dedupeKey.length() > 255
                    || suggestedActionsText.length() > 2000) {
                throw new IllegalArgumentException(
                        "Alert text exceeds the supported length.");
            }

            if (!List.of("INFO", "WARNING", "CRITICAL")
                    .contains(severity)) {
                throw new IllegalArgumentException(
                        "Unsupported alert severity.");
            }

            if (!List.of("ACTIVE", "RESOLVED")
                    .contains(alertStatus)) {
                throw new IllegalArgumentException(
                        "Unsupported alert status.");
            }

            if (gapMinor != null && gapMinor < 0) {
                throw new IllegalArgumentException(
                        "Alert gap cannot be negative.");
            }

            if (createdAt == null) {
                throw new IllegalArgumentException(
                        "Alert creation time is required.");
            }

            if ("RESOLVED".equals(alertStatus) && resolvedAt == null) {
                throw new IllegalArgumentException(
                        "A resolved alert requires a resolution time.");
            }
        }

        public static AlertRecord newShortfall(
                String accountId,
                String userId,
                String severity,
                String title,
                String message,
                LocalDate expectedDate,
                long gapMinor,
                String suggestedActions,
                LocalDateTime createdAt) {

            return new AlertRecord(
                    UUID.randomUUID().toString(),
                    accountId,
                    userId,
                    "CASH_SHORTFALL",
                    "CASH_SHORTFALL:" + accountId,
                    severity,
                    title,
                    message,
                    expectedDate,
                    gapMinor,
                    suggestedActions,
                    "ACTIVE",
                    createdAt,
                    null);
        }

        private static void requireText(String value, String field) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException(
                        field + " is required.");
            }
        }
    }
}
