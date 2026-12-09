
package com.runway.alerts.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.springframework.jdbc.core.JdbcTemplate;

import com.runway.alerts.repository.AlertRepository.AlertRecord;

class AlertRepositoryTest {

    private JdbcTemplate jdbc;
    private AlertRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        repository = new AlertRepository(jdbc);
    }

    @Test
    void insertsNewShortfallAlert() {
        AlertRecord alert = validAlert();

        when(jdbc.update(anyString(), any(Object[].class)))
                .thenReturn(0, 1);

        AlertRecord saved = repository.saveOrRefresh(alert);

        assertThat(saved).isEqualTo(alert);

        ArgumentCaptor<String> sql =
                ArgumentCaptor.forClass(String.class);

        verify(jdbc, org.mockito.Mockito.times(2))
                .update(sql.capture(), any(Object[].class));

        assertThat(sql.getAllValues().get(0))
                .contains("UPDATE alert")
                .contains("WHERE user_id = ?")
                .contains("dedupe_key = ?");

        assertThat(sql.getAllValues().get(1))
                .contains("INSERT INTO alert")
                .contains("suggested_actions_text");
    }

    @Test
    void refreshesExistingAlertWithoutInsertingDuplicate() {
        AlertRecord alert = validAlert();

        when(jdbc.update(anyString(), any(Object[].class)))
                .thenReturn(1);

        repository.saveOrRefresh(alert);

        verify(jdbc, org.mockito.Mockito.times(1))
                .update(anyString(), any(Object[].class));
    }

    @Test
    void rejectsNullAlert() {
        assertThatThrownBy(() -> repository.saveOrRefresh(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnsupportedSeverity() {
        assertThatThrownBy(() -> new AlertRecord(
                "alert-1",
                "account-1",
                "user-1",
                "CASH_SHORTFALL",
                "CASH_SHORTFALL:account-1",
                "URGENT",
                "Shortfall",
                "Balance may fall below buffer.",
                LocalDate.now(),
                100L,
                "Review spending.",
                "ACTIVE",
                LocalDateTime.now(),
                null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("severity");
    }

    @Test
    void rejectsNegativeGap() {
        assertThatThrownBy(() -> new AlertRecord(
                "alert-1",
                "account-1",
                "user-1",
                "CASH_SHORTFALL",
                "CASH_SHORTFALL:account-1",
                "WARNING",
                "Shortfall",
                "Balance may fall below buffer.",
                LocalDate.now(),
                -100L,
                "Review spending.",
                "ACTIVE",
                LocalDateTime.now(),
                null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("gap");
    }

    @Test
    void createsAccountScopedDeduplicationKey() {
        AlertRecord alert = validAlert();

        assertThat(alert.dedupeKey())
                .isEqualTo("CASH_SHORTFALL:account-1");
    }

    @Test
    void resolvesAlertUsingBothUserAndDeduplicationKey() {
        when(jdbc.update(anyString(), any(Object[].class)))
                .thenReturn(1);

        boolean resolved = repository.resolveByUserAndDedupeKey(
                "user-1",
                "CASH_SHORTFALL:account-1",
                LocalDateTime.of(2026, 12, 7, 10, 0));

        assertThat(resolved).isTrue();

        ArgumentCaptor<String> sql =
                ArgumentCaptor.forClass(String.class);

        verify(jdbc).update(sql.capture(), any(Object[].class));

        assertThat(sql.getValue())
                .contains("WHERE user_id = ?")
                .contains("dedupe_key = ?");
    }

    private AlertRecord validAlert() {
        return AlertRecord.newShortfall(
                "account-1",
                "user-1",
                "WARNING",
                "Cash buffer shortfall expected",
                "The projected balance may fall below your chosen buffer.",
                LocalDate.of(2026, 12, 20),
                5000L,
                "1. Review upcoming expenses.\n"
                        + "2. Check expected income dates.\n"
                        + "3. Consider adjusting your buffer.",
                LocalDateTime.of(2026, 12, 7, 10, 0));
    }
}
