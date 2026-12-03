package com.runway.audit.repository;

import com.runway.audit.domain.AuditEvent;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditEventRepository
        extends JpaRepository<AuditEvent, String> {

    List<AuditEvent> findTop100ByUserIdOrderByOccurredAtDesc(String userId);
}