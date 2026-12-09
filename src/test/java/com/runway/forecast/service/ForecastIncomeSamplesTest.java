package com.runway.forecast.service;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import com.runway.accounts.repository.AccountRepository;
import com.runway.categorize.MerchantNormalizer;
import com.runway.forecast.client.AnalyticsClient;
import com.runway.forecast.client.ForecastContract.IncomeStreamInput;
import com.runway.identity.repository.AppUserRepository;
import com.runway.income.IncomeStreamAnalyzer;
import com.runway.income.IncomeStreamAnalyzer.Credit;

class ForecastIncomeSamplesTest {

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void shouldAttachMatchingHistoricalCreditsToIncomeStream() throws Exception {

        JdbcTemplate jdbc = mock(JdbcTemplate.class);

        IncomeStreamAnalyzer analyzer =
                new IncomeStreamAnalyzer(new MerchantNormalizer());

        ForecastApplicationService service =
                new ForecastApplicationService(
                        jdbc,
                        mock(AccountRepository.class),
                        mock(AppUserRepository.class),
                        mock(AnalyticsClient.class),
                        mock(ForecastPersistenceService.class),
                        analyzer,
                        Clock.fixed(
                                Instant.parse("2025-02-01T00:00:00Z"),
                                ZoneOffset.UTC),
                        2000,
                        90,
                        20261206L);

        // Construct a synthetic accepted income-stream database row.
        Class<?> rowType = Class.forName(
                ForecastApplicationService.class.getName()
                        + "$IncomeStreamRow");

        Constructor<?> constructor = rowType.getDeclaredConstructor(
                String.class,
                long.class,
                int.class,
                LocalDate.class,
                double.class,
                double.class,
                int.class);

        constructor.setAccessible(true);

        Object streamRow = constructor.newInstance(
                "acme",
                10000L,
                30,
                LocalDate.of(2025, 2, 15),
                0.10,
                0.0,
                85);

        // Synthetic historical credits: two match Acme; one does not.
        List<Credit> credits = List.of(
                new Credit(
                        LocalDate.of(2025, 1, 31),
                        "Acme UPI Payment",
                        12500L),
                new Credit(
                        LocalDate.of(2025, 1, 1),
                        "Acme Payment",
                        9500L),
                new Credit(
                        LocalDate.of(2025, 1, 20),
                        "Beta Ltd Payment",
                        20000L),
                new Credit(
                        LocalDate.of(2025, 1, 10),
                        "Opening Balance",
                        50000L));

        // First query returns the accepted stream; second returns credits.
        doReturn(List.of(streamRow))
                .doReturn(credits)
                .when(jdbc)
                .query(
                        anyString(),
                        any(RowMapper.class),
                        any(Object[].class));

        Method method = ForecastApplicationService.class.getDeclaredMethod(
                "loadIncomeStreams",
                String.class,
                String.class,
                LocalDate.class);

        method.setAccessible(true);

        List<IncomeStreamInput> result =
                (List<IncomeStreamInput>) method.invoke(
                        service,
                        "test-account",
                        "test-user",
                        LocalDate.of(2025, 2, 1));

        assertThat(result).hasSize(1);

        IncomeStreamInput input = result.getFirst();

        assertThat(input.meanAmountMinor()).isEqualTo(10000L);
        assertThat(input.amountSamplesMinor())
                .containsExactly(12500L, 9500L);
    }
}