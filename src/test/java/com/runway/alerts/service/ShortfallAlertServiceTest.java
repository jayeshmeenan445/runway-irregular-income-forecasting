
package com.runway.alerts.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.runway.accounts.domain.Account;
import com.runway.accounts.repository.AccountRepository;
import com.runway.alerts.repository.AlertRepository;
import com.runway.alerts.repository.AlertRepository.AlertRecord;
import com.runway.cashflow.SafeToSpendService;
import com.runway.cashflow.SafeToSpendService.Settings;
import com.runway.forecast.client.ForecastContract.ForecastPoint;
import com.runway.forecast.service.ForecastApplicationService;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

class ShortfallAlertServiceTest {

    private static final String EMAIL = "test@example.com";
    private static final String ACCOUNT_ID = "account-1";
    private static final String USER_ID = "user-1";
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);

    private ForecastApplicationService forecasts;
    private SafeToSpendService safeToSpend;
    private AlertRepository alerts;
    private AppUserRepository users;
    private AccountRepository accounts;

    private ShortfallAlertService service;

    @BeforeEach
    void setUp() {
        forecasts = mock(ForecastApplicationService.class);
        safeToSpend = mock(SafeToSpendService.class);
        alerts = mock(AlertRepository.class);
        users = mock(AppUserRepository.class);
        accounts = mock(AccountRepository.class);

        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(USER_ID);
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(user));

        Account account = mock(Account.class);
        when(account.isActive()).thenReturn(true);
        when(account.getCurrencyCode()).thenReturn("INR");

        when(accounts.findByIdAndUserId(ACCOUNT_ID, USER_ID))
                .thenReturn(Optional.of(account));

        when(safeToSpend.settings(EMAIL, ACCOUNT_ID))
                .thenReturn(new Settings(
                        BigDecimal.ZERO,
                        5000L,
                        BigDecimal.valueOf(50)));

        when(alerts.findActiveByAccountAndUser(ACCOUNT_ID, USER_ID))
                .thenReturn(List.of());

        service = new ShortfallAlertService(
                forecasts,
                safeToSpend,
                alerts,
                users,
                accounts,
                Clock.fixed(
                        Instant.parse("2026-12-07T10:00:00Z"),
                        ZoneOffset.UTC));
    }

    @Test
    void createsWarningWhenP10FallsBelowBuffer() {
        when(forecasts.latest(EMAIL, ACCOUNT_ID))
                .thenReturn(List.of(
                        point(1, 4500L),
                        point(2, 3000L)));

        when(alerts.saveOrRefresh(any(AlertRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.refresh(EMAIL, ACCOUNT_ID);

        verify(alerts).saveOrRefresh(argThat(alert ->
                alert.severity().equals("WARNING")
                        && alert.gapMinor() == 500L
                        && alert.expectedDate().equals(TODAY.plusDays(1))
                        && alert.dedupeKey().equals(
                                "CASH_SHORTFALL:" + ACCOUNT_ID)));
    }

    @Test
    void createsCriticalAlertWhenP10BecomesNegative() {
        when(forecasts.latest(EMAIL, ACCOUNT_ID))
                .thenReturn(List.of(
                        point(1, 6000L),
                        point(2, -2000L)));

        when(alerts.saveOrRefresh(any(AlertRecord.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.refresh(EMAIL, ACCOUNT_ID);

        verify(alerts).saveOrRefresh(argThat(alert ->
                alert.severity().equals("CRITICAL")
                        && alert.gapMinor() == 7000L
                        && alert.expectedDate().equals(TODAY.plusDays(2))));
    }

    @Test
    void resolvesExistingAlertWhenNoShortfallExists() {
        when(forecasts.latest(EMAIL, ACCOUNT_ID))
                .thenReturn(List.of(
                        point(1, 6000L),
                        point(2, 8000L)));

        service.refresh(EMAIL, ACCOUNT_ID);

        verify(alerts).resolveByUserAndDedupeKey(
                USER_ID,
                "CASH_SHORTFALL:" + ACCOUNT_ID,
                LocalDateTime.of(2026, 12, 7, 10, 0));

        verify(alerts, never()).saveOrRefresh(any());
    }

    @Test
    void doesNotResolveAlertWhenForecastIsMissing() {
        when(forecasts.latest(EMAIL, ACCOUNT_ID))
                .thenReturn(List.of());

        service.refresh(EMAIL, ACCOUNT_ID);

        verify(alerts, never()).resolveByUserAndDedupeKey(
                anyString(),
                anyString(),
                any());

        verify(alerts, never()).saveOrRefresh(any());
    }

    @Test
    void ignoresForecastPointsWithoutP10Values() {
        when(forecasts.latest(EMAIL, ACCOUNT_ID))
                .thenReturn(List.of(
                        new ForecastPoint(
                                1, TODAY.plusDays(1), null, 5000L, 7000L),
                        point(2, 6000L)));

        service.refresh(EMAIL, ACCOUNT_ID);

        verify(alerts).resolveByUserAndDedupeKey(
                USER_ID,
                "CASH_SHORTFALL:" + ACCOUNT_ID,
                LocalDateTime.of(2026, 12, 7, 10, 0));

        verify(alerts, never()).saveOrRefresh(any());
    }

    @Test
    void rejectsAccountThatDoesNotBelongToUser() {
        when(accounts.findByIdAndUserId(ACCOUNT_ID, USER_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.refresh(EMAIL, ACCOUNT_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("active accounts");

        verifyNoInteractions(forecasts);
        verify(alerts, never()).saveOrRefresh(any());
    }

    @Test
    void rejectsMissingSignedInUser() {
        assertThatThrownBy(() -> service.refresh(null, ACCOUNT_ID))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("signed-in user");

        verifyNoInteractions(forecasts);
    }

    private ForecastPoint point(int offset, long p10) {
        return new ForecastPoint(
                offset,
                TODAY.plusDays(offset),
                p10,
                p10 + 1000,
                p10 + 2000);
    }
}
