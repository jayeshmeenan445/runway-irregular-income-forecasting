package com.runway.audit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "audit_event")
public class AuditEvent {

    @Id
    @Column(name = "id", length = 36, nullable = false)
    private String id;

    @Column(name = "user_id", length = 36)
    private String userId;

    @Column(name = "action", length = 50, nullable = false)
    private String action;

    @Column(name = "outcome", length = 30, nullable = false)
    private String outcome;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    @Column(name = "details", length = 2000)
    private String details;

    protected AuditEvent() {
        // Required by JPA
    }

    public AuditEvent(
            String userId,
            String action,
            String outcome,
            LocalDateTime occurredAt,
            String details
    ) {
        this.id = UUID.randomUUID().toString();
        this.userId = userId;
        this.action = requireText(action, "Action", 50);
        this.outcome = requireText(outcome, "Outcome", 30);

        if (occurredAt == null) {
            throw new IllegalArgumentException(
                    "Occurrence timestamp is required"
            );
        }

        if (details != null && details.length() > 2000) {
            throw new IllegalArgumentException(
                    "Audit details cannot exceed 2000 characters"
            );
        }

        this.occurredAt = occurredAt;
        this.details = details;
    }

    private static String requireText(
            String value,
            String field,
            int maximumLength
    ) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }

        String normalized = value.trim();

        if (normalized.length() > maximumLength) {
            throw new IllegalArgumentException(
                    field + " cannot exceed " + maximumLength + " characters"
            );
        }

        return normalized;
    }

    public String getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getAction() {
        return action;
    }

    public String getOutcome() {
        return outcome;
    }

    public LocalDateTime getOccurredAt() {
        return occurredAt;
    }

    public String getDetails() {
        return details;
    }
}