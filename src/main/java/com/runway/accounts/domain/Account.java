
package com.runway.accounts.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Currency;
import java.util.Locale;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "account")
public class Account {

    @Id
    @Column(name = "id", length = 36, nullable = false)
    private String id;

    @Column(name = "user_id", length = 36, nullable = false)
    private String userId;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency_code", length = 3, nullable = false)
    private String currencyCode;

    @Column(name = "opening_balance_minor", nullable = false)
    private long openingBalanceMinor;

    @Column(name = "opened_on", nullable = false)
    private LocalDate openedOn;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected Account() {
        // Required by JPA
    }

    public Account(
            String userId,
            String name,
            String currencyCode,
            long openingBalanceMinor,
            LocalDate openedOn,
            LocalDateTime createdAt
    ) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("User ID is required");
        }

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Account name is required");
        }

        if (openedOn == null) {
            throw new IllegalArgumentException("Opening date is required");
        }

        if (createdAt == null) {
            throw new IllegalArgumentException("Creation timestamp is required");
        }

        this.id = UUID.randomUUID().toString();
        this.userId = userId;
        this.name = name.trim();
        this.currencyCode = normalizeCurrencyCode(currencyCode);
        this.openingBalanceMinor = openingBalanceMinor;
        this.openedOn = openedOn;
        this.active = true;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    private static String normalizeCurrencyCode(String currencyCode) {
        if (currencyCode == null || currencyCode.isBlank()) {
            throw new IllegalArgumentException("Currency code is required");
        }

        String normalized = currencyCode.trim()
                .toUpperCase(Locale.ROOT);

        if (!normalized.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException(
                    "Currency code must contain three letters"
            );
        }

        try {
            Currency.getInstance(normalized);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "Unsupported ISO currency code: " + normalized,
                    exception
            );
        }

        return normalized;
    }

    @PrePersist
    protected void onCreate() {
        if (id == null) {
            id = UUID.randomUUID().toString();
        }
    }

    public void updateDetails(
            String name,
            String currencyCode,
            long openingBalanceMinor,
            LocalDate openedOn,
            LocalDateTime updatedAt
    ) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Account name is required");
        }

        if (openedOn == null || updatedAt == null) {
            throw new IllegalArgumentException(
                    "Opening date and update timestamp are required"
            );
        }

        this.name = name.trim();
        this.currencyCode = normalizeCurrencyCode(currencyCode);
        this.openingBalanceMinor = openingBalanceMinor;
        this.openedOn = openedOn;
        this.updatedAt = updatedAt;
    }

    public void deactivate(LocalDateTime updatedAt) {
        if (updatedAt == null) {
            throw new IllegalArgumentException(
                    "Update timestamp is required"
            );
        }

        this.active = false;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getName() {
        return name;
    }

    public String getCurrencyCode() {
        return currencyCode;
    }

    public long getOpeningBalanceMinor() {
        return openingBalanceMinor;
    }

    public LocalDate getOpenedOn() {
        return openedOn;
    }

    public boolean isActive() {
        return active;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
