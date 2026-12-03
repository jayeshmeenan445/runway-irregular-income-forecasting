package com.runway.accounts.repository;

import com.runway.accounts.domain.Account;
import com.runway.audit.domain.AuditEvent;
import com.runway.audit.repository.AuditEventRepository;
import com.runway.identity.domain.AppUser;
import com.runway.identity.repository.AppUserRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
class AccountIsolationTest {

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Test
    void userShouldOnlySeeTheirOwnAccounts() {

        LocalDateTime timestamp =
                LocalDateTime.of(2026, 12, 1, 10, 0);

        AppUser userA = appUserRepository.save(
                new AppUser(
                        "usera@example.com",
                        "test-hash-a",
                        "User A",
                        timestamp
                )
        );

        AppUser userB = appUserRepository.save(
                new AppUser(
                        "userb@example.com",
                        "test-hash-b",
                        "User B",
                        timestamp
                )
        );

        Account accountA = accountRepository.save(
                new Account(
                        userA.getId(),
                        "Personal Account",
                        "INR",
                        500000,
                        LocalDate.of(2026, 12, 1),
                        timestamp
                )
        );

        accountRepository.save(
                new Account(
                        userB.getId(),
                        "Business Account",
                        "INR",
                        900000,
                        LocalDate.of(2026, 12, 1),
                        timestamp
                )
        );

        List<Account> accounts =
                accountRepository
                        .findAllByUserIdAndActiveTrueOrderByNameAsc(
                                userA.getId()
                        );

        assertEquals(1, accounts.size());
        assertEquals(accountA.getId(), accounts.get(0).getId());
        assertEquals(userA.getId(), accounts.get(0).getUserId());
    }

    @Test
    void userShouldNotRetrieveAnotherUsersAccountById() {

        LocalDateTime timestamp =
                LocalDateTime.of(2026, 12, 1, 10, 0);

        AppUser userA = appUserRepository.save(
                new AppUser(
                        "owner@example.com",
                        "test-hash-a",
                        "Owner",
                        timestamp
                )
        );

        AppUser userB = appUserRepository.save(
                new AppUser(
                        "another@example.com",
                        "test-hash-b",
                        "Another User",
                        timestamp
                )
        );

        Account accountB = accountRepository.save(
                new Account(
                        userB.getId(),
                        "Private Account",
                        "INR",
                        750000,
                        LocalDate.of(2026, 12, 1),
                        timestamp
                )
        );

        assertTrue(
                accountRepository
                        .findByIdAndUserId(
                                accountB.getId(),
                                userA.getId()
                        )
                        .isEmpty()
        );
    }

    @Test
    void userShouldOnlySeeTheirOwnAuditEvents() {

        LocalDateTime timestamp =
                LocalDateTime.of(2026, 12, 1, 10, 0);

        AppUser userA = appUserRepository.save(
                new AppUser(
                        "audita@example.com",
                        "test-hash-a",
                        "Audit A",
                        timestamp
                )
        );

        AppUser userB = appUserRepository.save(
                new AppUser(
                        "auditb@example.com",
                        "test-hash-b",
                        "Audit B",
                        timestamp
                )
        );

        auditEventRepository.save(
                new AuditEvent(
                        userA.getId(),
                        "LOGIN",
                        "SUCCESS",
                        timestamp,
                        "User logged in"
                )
        );

        auditEventRepository.save(
                new AuditEvent(
                        userB.getId(),
                        "LOGIN",
                        "SUCCESS",
                        timestamp,
                        "User logged in"
                )
        );

        List<AuditEvent> events =
                auditEventRepository
                        .findTop100ByUserIdOrderByOccurredAtDesc(
                                userA.getId()
                        );

        assertEquals(1, events.size());
        assertEquals(userA.getId(), events.get(0).getUserId());
    }
}