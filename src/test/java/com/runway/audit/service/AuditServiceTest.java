package com.runway.audit.service;

import com.runway.audit.domain.AuditEvent;
import com.runway.audit.repository.AuditEventRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuditServiceTest {

    @Mock
    private AuditEventRepository auditEventRepository;

    private AuditService auditService;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(
                Instant.parse("2026-12-01T15:30:00Z"),
                ZoneOffset.UTC
        );

        auditService = new AuditService(
                auditEventRepository,
                fixedClock
        );
    }

    @Test
    void recordShouldSaveEventWithExpectedValues() {
        auditService.record(
                "user-123",
                "ACCOUNT_CREATED",
                "SUCCESS",
                "A financial account was created"
        );

        ArgumentCaptor<AuditEvent> captor =
                ArgumentCaptor.forClass(AuditEvent.class);

        verify(auditEventRepository).save(captor.capture());

        AuditEvent saved = captor.getValue();

        assertThat(saved.getId()).isNotBlank();
        assertThat(saved.getUserId()).isEqualTo("user-123");
        assertThat(saved.getAction()).isEqualTo("ACCOUNT_CREATED");
        assertThat(saved.getOutcome()).isEqualTo("SUCCESS");
        assertThat(saved.getDetails())
                .isEqualTo("A financial account was created");
        assertThat(saved.getOccurredAt()).isEqualTo(
                LocalDateTime.of(2026, 12, 1, 15, 30)
        );
    }

    @Test
    void findRecentEventsShouldUseTheRequestedUserId() {
        AuditEvent event = new AuditEvent(
                "user-123",
                "ACCOUNT_CREATED",
                "SUCCESS",
                LocalDateTime.of(2026, 12, 1, 15, 30),
                "A financial account was created"
        );

        when(auditEventRepository
                .findTop100ByUserIdOrderByOccurredAtDesc("user-123"))
                .thenReturn(List.of(event));

        List<AuditEvent> result =
                auditService.findRecentEvents("user-123");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getUserId()).isEqualTo("user-123");

        verify(auditEventRepository)
                .findTop100ByUserIdOrderByOccurredAtDesc("user-123");
    }

    @Test
    void findRecentEventsShouldRejectMissingUserId() {
        assertThatThrownBy(
                () -> auditService.findRecentEvents(" ")
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("User ID is required");
    }
}