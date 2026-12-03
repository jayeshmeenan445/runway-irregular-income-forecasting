package com.runway.audit.service;

import com.runway.audit.domain.AuditEvent;
import com.runway.audit.repository.AuditEventRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class AuditService {

    private final AuditEventRepository auditEventRepository;
    private final Clock clock;

    public AuditService(
            AuditEventRepository auditEventRepository,
            Clock clock
    ) {
        this.auditEventRepository = auditEventRepository;
        this.clock = clock;
    }

    @Transactional
    public void record(
            String userId,
            String action,
            String outcome,
            String details
    ) {
        AuditEvent event = new AuditEvent(
                userId,
                action,
                outcome,
                LocalDateTime.now(clock),
                details
        );

        auditEventRepository.save(event);
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> findRecentEvents(String userId) {

        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("User ID is required");
        }

        return auditEventRepository
                .findTop100ByUserIdOrderByOccurredAtDesc(userId);
    }
}