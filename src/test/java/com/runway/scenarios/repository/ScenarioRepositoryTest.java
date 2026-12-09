
package com.runway.scenarios.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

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

import com.runway.scenarios.repository.ScenarioRepository.ScenarioRecord;

class ScenarioRepositoryTest {

    private JdbcTemplate jdbc;
    private ScenarioRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        repository = new ScenarioRepository(jdbc);
    }

    @Test
    void saveShouldInsertScenarioWithOwnerScope() {

        ScenarioRecord scenario = validScenario();

        when(jdbc.update(
                anyString(),
                any(Object[].class)))
                .thenReturn(1);

        ScenarioRecord saved = repository.save(scenario);

        assertThat(saved).isEqualTo(scenario);

        ArgumentCaptor<String> sqlCaptor =
                ArgumentCaptor.forClass(String.class);

        ArgumentCaptor<Object[]> argumentsCaptor =
                ArgumentCaptor.forClass(Object[].class);

        verify(jdbc).update(
                sqlCaptor.capture(),
                argumentsCaptor.capture());

        assertThat(sqlCaptor.getValue())
                .contains("INSERT INTO scenario")
                .contains("account_id")
                .contains("user_id");

        assertThat(argumentsCaptor.getValue())
                .contains(
                        scenario.id(),
                        scenario.accountId(),
                        scenario.userId(),
                        scenario.name());
    }

    @Test
    void saveShouldRejectMissingScenario() {

        assertThatThrownBy(() -> repository.save(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void scenarioShouldRejectIncomeDelayWithoutIncomeStream() {

        assertThatThrownBy(() -> new ScenarioRecord(
                UUID.randomUUID().toString(),
                "account-1",
                "user-1",
                "Delayed income",
                null,
                14,
                false,
                null,
                null,
                null,
                null,
                123L,
                LocalDateTime.now(),
                LocalDateTime.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("income stream");
    }

    @Test
    void scenarioShouldRejectIncomeDelayAndRemovalTogether() {

        assertThatThrownBy(() -> new ScenarioRecord(
                UUID.randomUUID().toString(),
                "account-1",
                "user-1",
                "Invalid income change",
                "income-1",
                14,
                true,
                null,
                null,
                null,
                null,
                123L,
                LocalDateTime.now(),
                LocalDateTime.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot be delayed and removed");
    }

    @Test
    void scenarioShouldRejectIncompleteOneOffChange() {

        assertThatThrownBy(() -> new ScenarioRecord(
                UUID.randomUUID().toString(),
                "account-1",
                "user-1",
                "One-off expense",
                null,
                0,
                false,
                -5000L,
                null,
                null,
                null,
                123L,
                LocalDateTime.now(),
                LocalDateTime.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amount and date");
    }

    @Test
    void scenarioShouldRejectInvalidBillAmount() {

        assertThatThrownBy(() -> new ScenarioRecord(
                UUID.randomUUID().toString(),
                "account-1",
                "user-1",
                "Higher rent",
                null,
                0,
                false,
                null,
                null,
                "bill-1",
                0L,
                123L,
                LocalDateTime.now(),
                LocalDateTime.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be positive");
    }

    @Test
    void scenarioShouldRejectNoChanges() {

        assertThatThrownBy(() -> new ScenarioRecord(
                UUID.randomUUID().toString(),
                "account-1",
                "user-1",
                "No changes",
                null,
                0,
                false,
                null,
                null,
                null,
                null,
                123L,
                LocalDateTime.now(),
                LocalDateTime.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("At least one");
    }

    @Test
    void validOneOffExpenseShouldBeAccepted() {

        ScenarioRecord scenario = new ScenarioRecord(
                UUID.randomUUID().toString(),
                "account-1",
                "user-1",
                "Unexpected repair",
                null,
                0,
                false,
                -5000L,
                LocalDate.now().plusDays(5),
                null,
                null,
                123L,
                LocalDateTime.now(),
                LocalDateTime.now());

        assertThat(scenario.oneOffAmountMinor()).isEqualTo(-5000L);
    }

    private ScenarioRecord validScenario() {

        LocalDateTime now = LocalDateTime.of(
                2026, 12, 7, 3, 0);

        return new ScenarioRecord(
                UUID.randomUUID().toString(),
                "account-1",
                "user-1",
                "Client payment delayed",
                "income-1",
                14,
                false,
                null,
                null,
                null,
                null,
                20261207L,
                now,
                now);
    }
}
